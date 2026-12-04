// Package runner is the node-resident daemon: it polls the central server,
// accepts or rejects placements against its own device ledger, runs and
// watches session containers, and rebuilds its state from Docker labels and
// boot_id after a restart.
package runner

import (
	"context"
	"crypto/sha256"
	"encoding/hex"
	"fmt"
	"io"
	"log/slog"
	"net"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/api"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/central"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/config"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/dockerapi"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/gpu"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/ledger"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/profile"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/spec"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/state"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/tunnel"
)

type Docker interface {
	ListByLabel(ctx context.Context, label string) ([]dockerapi.ContainerSummary, error)
	Inspect(ctx context.Context, id string) (*dockerapi.ContainerJSON, error)
	Create(ctx context.Context, name string, body *dockerapi.CreateBody) (string, error)
	Start(ctx context.Context, id string) error
	Stop(ctx context.Context, id string, timeout time.Duration) error
	Kill(ctx context.Context, id string) error
	Remove(ctx context.Context, id string) error
	ImagePresent(ctx context.Context, ref string) (bool, error)
	ImageLabels(ctx context.Context, ref string) (map[string]string, error)
	SizeRw(ctx context.Context, id string) (int64, error)
	Pull(ctx context.Context, ref string) error
	Logs(ctx context.Context, id string, tail int) (string, error)
	EnsureNetwork(ctx context.Context, name string) error
}

type Tunnels interface {
	Ensure(id string, s tunnel.Spec)
	Stop(id string)
	Status(id string) (tunnel.Status, bool)
	StopAll()
}

type Shaper interface {
	Apply(ctx context.Context, pid, mbps int) (string, error)
}

type Host interface {
	BootID() (string, error)
	Kernel() (string, error)
	MemAvailableMiB() (int64, error)
	DefaultRouteInterface() (string, error)
	LinkSpeedMbps(iface string) (int, error)
}

// Smoker runs the short post-kernel-change check on one device.
type Smoker func(ctx context.Context, uuid string) error

// Homes keeps persistent homes on the NAS (internal/homes).
type Homes interface {
	Attach(ctx context.Context, name string, sizeGB, uid, gid int, mountpoint string) error
	Detach(ctx context.Context, mountpoint string) error
	Mounted(mountpoint string) (loop string, ok bool)
	// ID identifies the disk image of a home; it changes when the home is
	// deleted and created again.
	ID(name string) (string, error)
}

type Deps struct {
	Config      *config.Config
	Docker      Docker
	GPU         gpu.Reader
	ContainerOf gpu.ContainerID
	ProcName    func(pid int) string
	Central     central.Syncer
	Tunnels     Tunnels
	Shaper      Shaper
	Host        Host
	Profiles    *profile.Store
	State       *state.Store
	Log         *slog.Logger
	Version     string

	// Optional; production defaults are used when nil.
	Now          func() time.Time
	PortFree     func(port int) bool
	PortOpen     func(port int) bool
	StorageCheck func(dir string) error
	Chown        func(path string, uid, gid int) error
	Smoke        Smoker
	VerifyHAMi   func(*config.Config) error
	// Homes is nil on nodes without a NAS; sessions then get scratch homes.
	Homes     Homes
	HomeUsage func(mountpoint string) (usedMiB, totalMiB int64, err error)
	// System keeps what the user of an instance with sudo changed in the
	// system between runs (system.go). Nil: every start is a clean image.
	System System
}

type session struct {
	id          string
	requestID   string
	kind        api.SessionKind
	containerID string
	pid         int
	devices     []string
	limits      []int64
	margins     []int64
	lossWarm    []int64
	localPort   int
	remotePort  int
	// Notebook (JupyterLab) ports; 0 when the session has none.
	nbLocalPort  int
	nbRemotePort int
	rateMbps     int
	state        api.SessionState
	startedAt    time.Time
	deadline     time.Time
	create       *api.CreateSpec
	warned       map[string]int
	over         map[string]bool
	slope        map[string]float64
	lastMiB      map[string]int64
	lastSample   time.Time
	stopping     bool
	finishing    bool
	// sudo: started as root with a writable system layer (spec.Input.Sudo).
	sudo bool
	// home and homeID: the NAS home and the identity of its disk image, ""
	// without one. The saved system belongs to them.
	home   string
	homeID string
}

type startJob struct {
	requestID string
	create    api.CreateSpec
	shares    []spec.DeviceShare
	retry     int
}

type Runner struct {
	d      Deps
	cfg    *config.Config
	log    *slog.Logger
	ledger *ledger.Ledger

	bootID string
	// sudoOff: why session.sudo is not honoured on this node ("" = it is).
	sudoOff string
	kernel  string
	driver  string
	link    int

	mu       sync.Mutex
	sessions map[string]*session
	ports    map[int]string
	probes   map[string]bool
	devices  map[string]gpu.Device

	startQ    chan startJob
	lastStart time.Time

	syncMu    sync.Mutex
	lastSync  time.Time
	pollEvery time.Duration

	logLimit map[string]time.Time

	storageAt   time.Time
	storageLast bool
}

func New(d Deps) *Runner {
	if d.Now == nil {
		d.Now = time.Now
	}
	if d.PortFree == nil {
		d.PortFree = portFree
	}
	if d.PortOpen == nil {
		d.PortOpen = portOpen
	}
	if d.StorageCheck == nil {
		d.StorageCheck = storageCheck
	}
	if d.Chown == nil {
		d.Chown = os.Chown
	}
	if d.ProcName == nil {
		d.ProcName = func(int) string { return "" }
	}
	if d.VerifyHAMi == nil {
		d.VerifyHAMi = VerifyHAMi
	}
	if d.Log == nil {
		d.Log = slog.New(slog.NewTextHandler(io.Discard, nil))
	}
	return &Runner{
		d:         d,
		cfg:       d.Config,
		log:       d.Log,
		ledger:    ledger.New(),
		sessions:  map[string]*session{},
		ports:     map[int]string{},
		probes:    map[string]bool{},
		devices:   map[string]gpu.Device{},
		startQ:    make(chan startJob, 256),
		pollEvery: d.Config.Central.PollInterval.Duration,
		logLimit:  map[string]time.Time{},
	}
}

// TrackProbe marks a calibration/smoke container so the monitor does not
// count it as a foreign process.
func (r *Runner) TrackProbe(id string, active bool) {
	r.mu.Lock()
	defer r.mu.Unlock()
	if active {
		r.probes[id] = true
	} else {
		delete(r.probes, id)
	}
}

// Ledger exposes the ledger for status output and tests.
func (r *Runner) Ledger() *ledger.Ledger { return r.ledger }

func (r *Runner) now() time.Time { return r.d.Now() }

func (r *Runner) preloadPath() string { return filepath.Join(r.cfg.StateDir, "ld.so.preload") }

// sudoPreloadPath is the preload list of instances with sudo (spec.SudoVGPUTarget).
func (r *Runner) sudoPreloadPath() string { return filepath.Join(r.cfg.StateDir, "ld.so.preload.sudo") }
func (r *Runner) homeDir(id string) string {
	return filepath.Join(r.cfg.StateDir, "homes", id)
}
func (r *Runner) sessionDir(id string) string {
	return filepath.Join(r.cfg.StateDir, "sessions", id)
}

// VerifyHAMi checks the injected library against the pinned digest.
func VerifyHAMi(cfg *config.Config) error {
	f, err := os.Open(cfg.HAMi.LibPath)
	if err != nil {
		return err
	}
	defer f.Close()
	h := sha256.New()
	if _, err := io.Copy(h, f); err != nil {
		return err
	}
	got := hex.EncodeToString(h.Sum(nil))
	if got != cfg.HAMi.SHA256 {
		return fmt.Errorf("%s sha256 %s, config expects %s", cfg.HAMi.LibPath, got, cfg.HAMi.SHA256)
	}
	return nil
}

// WritePreload writes the ld.so.preload file that is bind-mounted read-only.
func WritePreload(path string) error {
	return writePreload(path, spec.VGPUTarget)
}

func writePreload(path, target string) error {
	if err := os.MkdirAll(filepath.Dir(path), 0o755); err != nil {
		return err
	}
	return os.WriteFile(path, []byte(target+"\n"), 0o644)
}

// overlayRedirectDir is where the kernel says whether overlayfs lets a
// directory of a lower layer be renamed.
const overlayRedirectDir = "/sys/module/overlay/parameters/redirect_dir"

// sudoBlocked returns why this node cannot run instances with sudo, or "".
// /etc/ld.so.preload is a mount point that root in the container cannot
// remove, but with redirect_dir on root could rename /etc itself and build
// a new one without the file. With it off (the default) the kernel refuses
// to rename a directory that comes from the image.
func sudoBlocked() string {
	b, err := os.ReadFile(overlayRedirectDir)
	if err != nil {
		return ""
	}
	if v := strings.TrimSpace(string(b)); v == "Y" || v == "on" || v == "follow" {
		return "overlayfs redirect_dir is " + v
	}
	return ""
}

// Init prepares the node and rebuilds state. It must succeed before Run.
func (r *Runner) Init(ctx context.Context) error {
	if err := r.d.VerifyHAMi(r.cfg); err != nil {
		return fmt.Errorf("hami: %w", err)
	}
	if err := WritePreload(r.preloadPath()); err != nil {
		return err
	}
	if err := writePreload(r.sudoPreloadPath(), spec.SudoVGPUTarget); err != nil {
		return err
	}
	if r.cfg.Session.Sudo {
		if why := sudoBlocked(); why != "" {
			r.sudoOff = why
			r.log.Error("instances start without sudo on this node", "reason", why)
		}
	}
	var err error
	if r.bootID, err = r.d.Host.BootID(); err != nil {
		return fmt.Errorf("boot_id: %w", err)
	}
	if r.kernel, err = r.d.Host.Kernel(); err != nil {
		return fmt.Errorf("kernel: %w", err)
	}
	if r.driver, err = r.d.GPU.DriverVersion(); err != nil {
		return fmt.Errorf("driver: %w", err)
	}
	iface := r.cfg.NetInterface
	if iface == "" {
		iface, _ = r.d.Host.DefaultRouteInterface()
	}
	if iface != "" {
		r.link, _ = r.d.Host.LinkSpeedMbps(iface)
	}
	if err := r.d.Docker.EnsureNetwork(ctx, r.cfg.Docker.Network); err != nil {
		return fmt.Errorf("docker network: %w", err)
	}
	if err := r.loadDevices(); err != nil {
		return err
	}
	if err := r.reconcile(ctx); err != nil {
		return fmt.Errorf("reconcile: %w", err)
	}
	r.setHeadcountCap()
	err = r.d.State.Update(func(s *state.State) {
		s.BootID, s.Kernel, s.Driver = r.bootID, r.kernel, r.driver
		s.LastHeartbeat = r.now()
		s.AddEvent(api.Event{At: r.now(), Kind: api.EvRunnerStart,
			Message: fmt.Sprintf("runner %s started (kernel %s, driver %s)", r.d.Version, r.kernel, r.driver)})
	})
	if err != nil {
		return err
	}
	r.lastSync = time.Time{}
	return nil
}

func (r *Runner) loadDevices() error {
	devs, err := r.d.GPU.Devices()
	if err != nil {
		return fmt.Errorf("gpu devices: %w", err)
	}
	var smokeKernel string
	var opDrains map[string]string
	r.d.State.View(func(s *state.State) {
		smokeKernel = s.SmokeKernel
		opDrains = map[string]string{}
		for k, v := range s.OperatorDrains {
			opDrains[k] = v
		}
	})
	r.mu.Lock()
	defer r.mu.Unlock()
	for _, d := range devs {
		r.devices[d.UUID] = d
		pool, ok := r.poolFor(d)
		r.ledger.SetDevice(d.UUID, d.Index, d.Name, pool)
		if !ok {
			r.ledger.Drain(d.UUID, ledger.DrainNeedsCalibration,
				fmt.Sprintf("no calibration for %s on driver %s", d.Name, r.driver))
		}
		if smokeKernel != "" && smokeKernel != r.kernel {
			r.ledger.Drain(d.UUID, ledger.DrainSmokePending,
				fmt.Sprintf("kernel changed %s → %s", smokeKernel, r.kernel))
		}
		if why, ok := opDrains[d.UUID]; ok {
			r.ledger.Drain(d.UUID, ledger.DrainOperator, why)
		}
	}
	return nil
}

// poolFor uses the calibrated idle pool of this model+driver.
func (r *Runner) poolFor(d gpu.Device) (int64, bool) {
	for _, p := range r.d.Profiles.All() {
		if p.Key.Model == d.Name && p.Key.Driver == r.driver {
			return p.PoolMiB, true
		}
	}
	return 0, false
}

func (r *Runner) profileFor(uuid, image string) (profile.Profile, error) {
	r.mu.Lock()
	d, ok := r.devices[uuid]
	r.mu.Unlock()
	if !ok {
		return profile.Profile{}, fmt.Errorf("%w %s", ledger.ErrUnknownDevice, uuid)
	}
	k := profile.Key{Model: d.Name, Driver: r.driver, ImageDigest: config.ImageDigest(image)}
	p, ok := r.d.Profiles.Get(k)
	if !ok {
		return profile.Profile{}, fmt.Errorf("%s: device %s needs calibration for this image", ledger.DrainNeedsCalibration, uuid)
	}
	return p, nil
}

func (r *Runner) setHeadcountCap() {
	if r.cfg.HeadcountCap > 0 {
		r.ledger.SetHeadcountCap(r.cfg.HeadcountCap)
		return
	}
	var idle int64
	for _, p := range r.d.Profiles.All() {
		if p.IdleHostAvailMiB > idle {
			idle = p.IdleHostAvailMiB
		}
	}
	if idle == 0 && r.ledger.Sessions() == 0 {
		idle, _ = r.d.Host.MemAvailableMiB()
	}
	if idle > 0 {
		r.ledger.SetHeadcountCap(profile.NodeHeadcountCap(idle))
	}
}

// Run starts the loops and blocks until ctx is cancelled. Containers are
// left running on exit; the next runner adopts them.
func (r *Runner) Run(ctx context.Context) error {
	var wg sync.WaitGroup
	loops := []func(context.Context){r.syncLoop, r.startLoop, r.watchLoop, r.monitorLoop, r.systemLoop, r.keepLoop, r.heartbeatLoop, r.xidLoop, r.smokeOnce}
	for _, f := range loops {
		wg.Add(1)
		go func(f func(context.Context)) { defer wg.Done(); f(ctx) }(f)
	}
	<-ctx.Done()
	wg.Wait()
	r.d.Tunnels.StopAll()
	r.d.State.Update(func(s *state.State) { s.LastHeartbeat = r.now() })
	return nil
}

func (r *Runner) heartbeatLoop(ctx context.Context) {
	t := time.NewTicker(r.cfg.Monitor.Heartbeat.Duration)
	defer t.Stop()
	for {
		select {
		case <-ctx.Done():
			return
		case <-t.C:
			if err := r.d.State.Update(func(s *state.State) {
				s.LastHeartbeat = r.now()
				s.Prune(r.now())
			}); err != nil {
				r.warnLimited("state", "state write failed", "err", err)
			}
		}
	}
}

func (r *Runner) xidLoop(ctx context.Context) {
	err := r.d.GPU.WatchXid(ctx, func(e gpu.XidEvent) {
		detail := fmt.Sprintf("Xid %d", e.Xid)
		r.ledger.Drain(e.UUID, ledger.DrainXid, detail)
		r.event(api.Event{Kind: api.EvXid, Device: e.UUID, Message: detail + "; device drained"})
		r.log.Warn("xid", "device", e.UUID, "xid", e.Xid)
	})
	if err != nil && ctx.Err() == nil {
		r.log.Warn("xid watch unavailable", "err", err)
	}
}

// smokeOnce runs the kernel-change smoke test at startup when configured.
func (r *Runner) smokeOnce(ctx context.Context) {
	if r.d.Smoke == nil {
		return
	}
	var pending []string
	for _, d := range r.ledger.Devices() {
		if _, ok := d.Drains[ledger.DrainSmokePending]; ok && len(d.Allocs) == 0 {
			pending = append(pending, d.UUID)
		}
	}
	if len(pending) == 0 {
		return
	}
	ok := true
	for _, u := range pending {
		if err := r.d.Smoke(ctx, u); err != nil {
			ok = false
			r.event(api.Event{Kind: api.EvDrain, Device: u, Message: "smoke test failed: " + err.Error()})
			continue
		}
		r.ledger.Undrain(u, ledger.DrainSmokePending)
	}
	if ok {
		_ = r.d.State.Update(func(s *state.State) { s.SmokeKernel = r.kernel })
	}
}

func (r *Runner) event(e api.Event) {
	if e.At.IsZero() {
		e.At = r.now()
	}
	r.d.State.Mutate(func(s *state.State) { s.AddEvent(e) })
}

func (r *Runner) warnLimited(key, msg string, args ...any) {
	r.mu.Lock()
	last := r.logLimit[key]
	ok := r.now().Sub(last) > time.Minute
	if ok {
		r.logLimit[key] = r.now()
	}
	r.mu.Unlock()
	if ok {
		r.log.Warn(msg, args...)
	}
}

func portFree(port int) bool {
	l, err := net.Listen("tcp", "127.0.0.1:"+strconv.Itoa(port))
	if err != nil {
		return false
	}
	l.Close()
	return true
}

func portOpen(port int) bool {
	c, err := net.DialTimeout("tcp", "127.0.0.1:"+strconv.Itoa(port), 500*time.Millisecond)
	if err != nil {
		return false
	}
	c.Close()
	return true
}

// storageCheck requires an existing directory that accepts a write.
func storageCheck(dir string) error {
	st, err := os.Stat(dir)
	if err != nil {
		return err
	}
	if !st.IsDir() {
		return fmt.Errorf("%s is not a directory", dir)
	}
	f, err := os.CreateTemp(dir, ".tfx-probe-*")
	if err != nil {
		return fmt.Errorf("write test: %w", err)
	}
	name := f.Name()
	f.Close()
	return os.Remove(name)
}

// nbTunnelID names a session's notebook tunnel in the tunnel manager.
func nbTunnelID(sessionID string) string { return sessionID + "/nb" }

// stopTunnels stops the session's SSH tunnel and, if any, its notebook tunnel.
func (r *Runner) stopTunnels(id string) {
	r.d.Tunnels.Stop(id)
	r.d.Tunnels.Stop(nbTunnelID(id))
}

// ensureTunnels (re)starts the reverse tunnels of an interactive session.
func (r *Runner) ensureTunnels(s *session) {
	r.d.Tunnels.Ensure(s.id, tunnel.Spec{Reverse: true, RemotePort: s.remotePort, LocalPort: s.localPort})
	if s.nbLocalPort > 0 && s.nbRemotePort > 0 {
		r.d.Tunnels.Ensure(nbTunnelID(s.id), tunnel.Spec{Reverse: true, RemotePort: s.nbRemotePort, LocalPort: s.nbLocalPort})
	}
}

// releasePorts frees the session's node loopback ports. Caller holds r.mu.
func (r *Runner) releasePorts(s *session) {
	if s.localPort > 0 {
		delete(r.ports, s.localPort)
	}
	if s.nbLocalPort > 0 {
		delete(r.ports, s.nbLocalPort)
	}
}
