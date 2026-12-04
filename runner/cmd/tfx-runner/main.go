// Command tfx-runner is the GPU node daemon and its operator commands.
package main

import (
	"context"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"log/slog"
	"os"
	"os/signal"
	"path/filepath"
	"sort"
	"strconv"
	"strings"
	"syscall"
	"text/tabwriter"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/backend"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/calib"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/central"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/config"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/dockerapi"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/gpu"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/homes"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/node"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/profile"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/runner"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/shaper"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/state"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/sysstate"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/tunnel"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/update"
)

var version = "dev"

const defaultConfig = "/etc/tfx-runner/config.json"

func usage() {
	fmt.Fprintf(os.Stderr, `tfx-runner %s

usage: tfx-runner <command> [flags]

  run           run the node daemon
  calibrate     measure card constants for an image (daemon must be stopped)
  smoke         short check after a kernel change (daemon must be stopped)
  devices       list GPUs and their processes as NVML sees them
  status        print local state, profiles and pending reports
  check-config  validate the config file
  version       print the version
`, version)
}

func main() {
	if len(os.Args) < 2 {
		usage()
		os.Exit(2)
	}
	cmd, args := os.Args[1], os.Args[2:]
	var err error
	switch cmd {
	case "run":
		err = cmdRun(args)
	case "calibrate":
		err = cmdCalibrate(args)
	case "smoke":
		err = cmdSmoke(args)
	case "devices":
		err = cmdDevices(args)
	case "status":
		err = cmdStatus(args)
	case "check-config":
		err = cmdCheck(args)
	case "version", "-v", "--version":
		fmt.Println(version)
	case "help", "-h", "--help":
		usage()
	default:
		usage()
		os.Exit(2)
	}
	if err != nil {
		fmt.Fprintln(os.Stderr, "tfx-runner:", err)
		os.Exit(1)
	}
}

func loadConfig(fs *flag.FlagSet, args []string) (*config.Config, error) {
	path := fs.String("config", defaultConfig, "config file")
	if err := fs.Parse(args); err != nil {
		return nil, err
	}
	c, err := config.Load(*path)
	if err != nil {
		return nil, err
	}
	return &c, nil
}

// lock prevents the daemon and calibrate/smoke from driving the same node
// at once. Session containers are unaffected by either holding it.
func lock(cfg *config.Config) (func(), error) {
	if err := os.MkdirAll(cfg.StateDir, 0o700); err != nil {
		return nil, err
	}
	f, err := os.OpenFile(filepath.Join(cfg.StateDir, "runner.lock"), os.O_CREATE|os.O_RDWR, 0o600)
	if err != nil {
		return nil, err
	}
	if err := syscall.Flock(int(f.Fd()), syscall.LOCK_EX|syscall.LOCK_NB); err != nil {
		f.Close()
		return nil, errors.New("another tfx-runner holds the lock (stop the daemon first: systemctl stop tfx-runner; sessions keep running)")
	}
	return func() { f.Close() }, nil
}

func newLogger(debug bool) *slog.Logger {
	lvl := slog.LevelInfo
	if debug {
		lvl = slog.LevelDebug
	}
	return slog.New(slog.NewTextHandler(os.Stderr, &slog.HandlerOptions{Level: lvl}))
}

func cmdRun(args []string) error {
	fs := flag.NewFlagSet("run", flag.ExitOnError)
	debug := fs.Bool("debug", false, "debug logging")
	cfg, err := loadConfig(fs, args)
	if err != nil {
		return err
	}
	log := newLogger(*debug)
	unlock, err := lock(cfg)
	if err != nil {
		return err
	}
	defer unlock()

	nv, err := gpu.OpenNVML()
	if err != nil {
		return err
	}
	defer nv.Close()
	profiles, err := profile.OpenStore(filepath.Join(cfg.StateDir, "profiles.json"))
	if err != nil {
		return err
	}
	st, err := state.Open(filepath.Join(cfg.StateDir, "state.json"))
	if err != nil {
		return err
	}
	dk := dockerapi.New(cfg.Docker.Socket)
	tm := tunnel.New(cfg.Tunnel)
	tm.OnDown = func(id, msg string) { log.Warn("tunnel down", "session", id, "err", msg) }
	host := node.Default()
	// Persistent homes on the NAS (one ext4 image per home), when the node has one.
	var hm *homes.Manager
	if p := cfg.Storage.HomesPath(); p != "" {
		hm = homes.New(p)
	}
	// What a user with sudo changes in the system is kept between runs: on
	// this node, and on the NAS next to the homes so it follows the home.
	var sys *sysstate.Store
	if hm != nil && cfg.Session.KeepsSystem() {
		sys = &sysstate.Store{Local: filepath.Join(cfg.StateDir, "system"), NAS: cfg.Storage.SystemPath(),
			MaxBytes: cfg.Session.KeepSystemBytes(), Docker: dk,
			// A copy on this node makes the next start here faster, when
			// the disk has room for it.
			KeepLocal: func() bool { return freeBytes(cfg.StateDir) >= cfg.Storage.SystemCacheFreeBytes() },
			Ready:     cfg.Storage.Mounted}
	}
	// The team backend's Runner API by default; the legacy command protocol
	// only for tfx-fakecentral.
	var cc central.Syncer
	if cfg.Central.UsesBackend() {
		bc, err := backend.NewClient(cfg.Central, cfg.StateDir, version)
		if err != nil {
			return err
		}
		ad := backend.Deps{Config: cfg, Backend: bc, GPU: nv, Profiles: profiles, State: st,
			Host: backend.LocalHost(host.DefaultRouteInterface, cfg.StateDir), Log: log, Version: version}
		if exe, err := os.Executable(); err == nil {
			if real, err := filepath.EvalSymlinks(exe); err == nil {
				exe = real
			}
			// A replaced runner starts through systemd (Restart=always) after
			// this process ends the way a stop request ends it.
			ad.Update = &update.Job{Version: version, SystemUpdate: cfg.Maintenance.SystemUpdate, AllowReboot: cfg.Maintenance.Reboot,
				BinaryPath: exe, ConfigPath: fs.Lookup("config").Value.String(), StateDir: cfg.StateDir, Log: log,
				Exit: func() { _ = syscall.Kill(os.Getpid(), syscall.SIGTERM) }}
		}
		if hm != nil {
			ad.Homes = homeStore{hm, sys, cfg.Storage.Mounted}
		}
		if sys != nil {
			// No update while a system is being saved or waits for the NAS.
			ad.Busy = sys.Busy
		}
		cc = backend.NewAdapter(ad)
	} else {
		lc, err := central.New(cfg.Central, cfg.NodeID)
		if err != nil {
			return err
		}
		cc = lc
	}

	ctx, stop := signal.NotifyContext(context.Background(), syscall.SIGINT, syscall.SIGTERM)
	defer stop()
	if err := dk.Ping(ctx); err != nil {
		return fmt.Errorf("docker: %w", err)
	}

	var r *runner.Runner
	cal := &calib.Calibrator{Config: cfg, Docker: dk, GPU: nv, MemAvailableMiB: host.MemAvailableMiB,
		Track:    func(id string, active bool) { r.TrackProbe(id, active) },
		ProcName: gpu.ProcName("/proc"),
		Log:      func(f string, a ...any) { log.Info(fmt.Sprintf(f, a...)) }}
	r = runner.New(runner.Deps{
		Config: cfg, Docker: dk, GPU: nv, ContainerOf: gpu.ProcContainerID("/proc"), ProcName: gpu.ProcName("/proc"), Central: cc,
		Tunnels: tm, Shaper: shaper.New(host), Host: host, Profiles: profiles, State: st,
		Log: log, Version: version, Smoke: smokeFunc(cfg, profiles, nv, cal),
		Homes: homesOrNil(hm), HomeUsage: homes.Usage, System: systemOrNil(sys),
	})
	if err := r.Init(ctx); err != nil {
		return err
	}
	if fw := cfg.Central.ControlForward; fw != nil {
		tm.Ensure("control", tunnel.Spec{LocalPort: fw.LocalPort, RemoteHost: fw.RemoteHost, RemotePort: fw.RemotePort})
	}
	for _, d := range r.Ledger().Devices() {
		log.Info("device", "index", d.Index, "uuid", d.UUID, "model", d.Model, "pool_mib", d.PoolMiB, "drains", fmt.Sprint(d.Drains))
	}
	log.Info("runner started", "node", cfg.NodeID, "version", version, "central", cfg.Central.URL)
	return r.Run(ctx)
}

// smokeFunc picks, for a device, an allowed image that has a profile for
// its model and the current driver.
func smokeFunc(cfg *config.Config, profiles *profile.Store, nv gpu.Reader, cal *calib.Calibrator) runner.Smoker {
	return func(ctx context.Context, uuid string) error {
		drv, err := nv.DriverVersion()
		if err != nil {
			return err
		}
		devs, err := nv.Devices()
		if err != nil {
			return err
		}
		var model string
		for _, d := range devs {
			if d.UUID == uuid {
				model = d.Name
			}
		}
		for _, img := range cfg.Images {
			if _, ok := profiles.Get(profile.Key{Model: model, Driver: drv, ImageDigest: config.ImageDigest(img)}); ok {
				return cal.Smoke(ctx, img, uuid)
			}
		}
		return errors.New("no allowed image with a profile for this device; run `tfx-runner smoke --image ...`")
	}
}

type devFlags []string

func (d *devFlags) String() string     { return strings.Join(*d, ",") }
func (d *devFlags) Set(v string) error { *d = append(*d, v); return nil }

func offlineDeps(cfg *config.Config) (*gpu.NVML, *dockerapi.Client, *profile.Store, *state.Store, error) {
	nv, err := gpu.OpenNVML()
	if err != nil {
		return nil, nil, nil, nil, err
	}
	profiles, err := profile.OpenStore(filepath.Join(cfg.StateDir, "profiles.json"))
	if err != nil {
		return nil, nil, nil, nil, err
	}
	st, err := state.Open(filepath.Join(cfg.StateDir, "state.json"))
	if err != nil {
		return nil, nil, nil, nil, err
	}
	if err := runner.VerifyHAMi(cfg); err != nil {
		return nil, nil, nil, nil, fmt.Errorf("hami: %w", err)
	}
	return nv, dockerapi.New(cfg.Docker.Socket), profiles, st, nil
}

func targetDevices(nv gpu.Reader, want []string) ([]gpu.Device, error) {
	devs, err := nv.Devices()
	if err != nil {
		return nil, err
	}
	if len(want) == 0 {
		return devs, nil
	}
	var out []gpu.Device
	for _, w := range want {
		found := false
		for _, d := range devs {
			if d.UUID == w || strconv.Itoa(d.Index) == w {
				out = append(out, d)
				found = true
			}
		}
		if !found {
			return nil, fmt.Errorf("device %s not found", w)
		}
	}
	return out, nil
}

func parseLimits(s string) ([]int64, error) {
	var out []int64
	for _, p := range strings.Split(s, ",") {
		v, err := strconv.ParseInt(strings.TrimSpace(p), 10, 64)
		if err != nil || v < 512 {
			return nil, fmt.Errorf("bad limit %q", p)
		}
		out = append(out, v)
	}
	return out, nil
}

func cmdCalibrate(args []string) error {
	fs := flag.NewFlagSet("calibrate", flag.ExitOnError)
	image := fs.String("image", "", "work image, repo@sha256:...")
	limits := fs.String("limits", "2048,4096", "share sizes to probe, MiB")
	dryRun := fs.Bool("dry-run", false, "measure and print, do not save")
	var devs devFlags
	fs.Var(&devs, "device", "device UUID or index (repeatable; default all)")
	cfg, err := loadConfig(fs, args)
	if err != nil {
		return err
	}
	if *image == "" && len(cfg.Images) == 1 {
		*image = cfg.Images[0]
	}
	if !cfg.ImageAllowed(*image) {
		return fmt.Errorf("--image %q is not an allowed digest reference", *image)
	}
	ls, err := parseLimits(*limits)
	if err != nil {
		return err
	}
	unlock, err := lock(cfg)
	if err != nil {
		return err
	}
	defer unlock()
	nv, dk, profiles, st, err := offlineDeps(cfg)
	if err != nil {
		return err
	}
	defer nv.Close()
	drv, err := nv.DriverVersion()
	if err != nil {
		return err
	}
	targets, err := targetDevices(nv, devs)
	if err != nil {
		return err
	}
	host := node.Default()
	cal := &calib.Calibrator{Config: cfg, Docker: dk, GPU: nv, MemAvailableMiB: host.MemAvailableMiB, ProcName: gpu.ProcName("/proc"),
		Log: func(f string, a ...any) { fmt.Fprintf(os.Stderr, f+"\n", a...) }}
	ctx, stop := signal.NotifyContext(context.Background(), syscall.SIGINT, syscall.SIGTERM)
	defer stop()
	done := map[string]bool{}
	for _, d := range targets {
		key := d.Name + "|" + drv
		if done[key] && len(devs) == 0 {
			fmt.Fprintf(os.Stderr, "%s: same model as an already calibrated card, sharing its profile\n", d.UUID)
			continue
		}
		p, _, err := cal.Calibrate(ctx, *image, d.UUID, drv, ls)
		if err != nil {
			return fmt.Errorf("%s: %w", d.UUID, err)
		}
		done[key] = true
		b, _ := json.MarshalIndent(p, "", "  ")
		fmt.Println(string(b))
		if *dryRun {
			continue
		}
		if err := profiles.Put(p); err != nil {
			return err
		}
	}
	if *dryRun {
		return nil
	}
	kernel, _ := host.Kernel()
	return st.Update(func(s *state.State) { s.SmokeKernel = kernel })
}

func cmdSmoke(args []string) error {
	fs := flag.NewFlagSet("smoke", flag.ExitOnError)
	image := fs.String("image", "", "work image, repo@sha256:...")
	var devs devFlags
	fs.Var(&devs, "device", "device UUID or index (repeatable; default all)")
	cfg, err := loadConfig(fs, args)
	if err != nil {
		return err
	}
	if *image == "" && len(cfg.Images) == 1 {
		*image = cfg.Images[0]
	}
	if !cfg.ImageAllowed(*image) {
		return fmt.Errorf("--image %q is not an allowed digest reference", *image)
	}
	unlock, err := lock(cfg)
	if err != nil {
		return err
	}
	defer unlock()
	nv, dk, _, st, err := offlineDeps(cfg)
	if err != nil {
		return err
	}
	defer nv.Close()
	targets, err := targetDevices(nv, devs)
	if err != nil {
		return err
	}
	cal := &calib.Calibrator{Config: cfg, Docker: dk, GPU: nv, ProcName: gpu.ProcName("/proc")}
	ctx, stop := signal.NotifyContext(context.Background(), syscall.SIGINT, syscall.SIGTERM)
	defer stop()
	var errs []error
	for _, d := range targets {
		if err := cal.Smoke(ctx, *image, d.UUID); err != nil {
			errs = append(errs, fmt.Errorf("%s: %w", d.UUID, err))
			fmt.Printf("%s  FAIL  %v\n", d.UUID, err)
			continue
		}
		fmt.Printf("%s  ok\n", d.UUID)
	}
	if len(errs) > 0 {
		return errors.Join(errs...)
	}
	kernel, _ := node.Default().Kernel()
	return st.Update(func(s *state.State) { s.SmokeKernel = kernel })
}

func cmdDevices(args []string) error {
	fs := flag.NewFlagSet("devices", flag.ExitOnError)
	asJSON := fs.Bool("json", false, "JSON output")
	if err := fs.Parse(args); err != nil {
		return err
	}
	nv, err := gpu.OpenNVML()
	if err != nil {
		return err
	}
	defer nv.Close()
	drv, _ := nv.DriverVersion()
	devs, err := nv.Devices()
	if err != nil {
		return err
	}
	cid := gpu.ProcContainerID("/proc")
	type proc struct {
		PID       int    `json:"pid"`
		UsedMiB   int64  `json:"used_mib"`
		Container string `json:"container,omitempty"`
	}
	type dev struct {
		gpu.Device
		Processes []proc `json:"processes"`
	}
	var out []dev
	for _, d := range devs {
		ps, err := nv.Processes(d.UUID)
		if err != nil {
			return err
		}
		x := dev{Device: d}
		for _, p := range ps {
			c, _ := cid(p.PID)
			if len(c) > 12 {
				c = c[:12]
			}
			x.Processes = append(x.Processes, proc{p.PID, p.UsedMiB, c})
		}
		out = append(out, x)
	}
	if *asJSON {
		return json.NewEncoder(os.Stdout).Encode(map[string]any{"driver": drv, "devices": out})
	}
	fmt.Printf("driver %s\n", drv)
	w := tabwriter.NewWriter(os.Stdout, 0, 4, 2, ' ', 0)
	fmt.Fprintln(w, "IDX\tUUID\tNAME\tTOTAL\tRESERVED\tUSED\tFREE\tPROCS")
	for _, d := range out {
		var ps []string
		for _, p := range d.Processes {
			s := fmt.Sprintf("%d:%dMiB", p.PID, p.UsedMiB)
			if p.Container != "" {
				s += "@" + p.Container
			}
			ps = append(ps, s)
		}
		fmt.Fprintf(w, "%d\t%s\t%s\t%d\t%d\t%d\t%d\t%s\n", d.Index, d.UUID, d.Name, d.TotalMiB, d.ReservedMiB, d.UsedMiB, d.FreeMiB, strings.Join(ps, " "))
	}
	return w.Flush()
}

func cmdStatus(args []string) error {
	fs := flag.NewFlagSet("status", flag.ExitOnError)
	cfg, err := loadConfig(fs, args)
	if err != nil {
		return err
	}
	st, err := state.Open(filepath.Join(cfg.StateDir, "state.json"))
	if err != nil {
		return err
	}
	profiles, err := profile.OpenStore(filepath.Join(cfg.StateDir, "profiles.json"))
	if err != nil {
		return err
	}
	w := tabwriter.NewWriter(os.Stdout, 0, 4, 2, ' ', 0)
	st.View(func(s *state.State) {
		fmt.Fprintf(w, "node\t%s\n", cfg.NodeID)
		fmt.Fprintf(w, "boot_id\t%s\nkernel\t%s (smoke-tested: %s)\ndriver\t%s\n", s.BootID, s.Kernel, s.SmokeKernel, s.Driver)
		if !s.LastHeartbeat.IsZero() {
			fmt.Fprintf(w, "last heartbeat\t%s (%s ago)\n", s.LastHeartbeat.Format(time.RFC3339), time.Since(s.LastHeartbeat).Round(time.Second))
		}
		fmt.Fprintf(w, "pending results\t%d\npending events\t%d\n", len(s.Results), len(s.Events))
		for u, why := range s.OperatorDrains {
			fmt.Fprintf(w, "operator drain\t%s: %s\n", u, why)
		}
		var ids []string
		for id, ss := range s.Sessions {
			if !ss.Ended {
				ids = append(ids, id)
			}
		}
		sort.Strings(ids)
		fmt.Fprintf(w, "live sessions\t%d\n", len(ids))
		for _, id := range ids {
			ss := s.Sessions[id]
			fmt.Fprintf(w, "  %s\trequest %s, started %s, stop=%s\n", id, ss.RequestID, ss.StartedAt.Format(time.RFC3339), ss.StopReason)
		}
	})
	w.Flush()
	ps := profiles.All()
	fmt.Printf("\nprofiles (%d)\n", len(ps))
	w = tabwriter.NewWriter(os.Stdout, 0, 4, 2, ' ', 0)
	fmt.Fprintln(w, "MODEL\tDRIVER\tIMAGE\tPOOL\tDEBIT\tWARM LOSS\tOVERAGE\tMARGIN\tCAP(RAM)\tMEASURED")
	for _, p := range ps {
		img := p.Key.ImageDigest
		if len(img) > 19 {
			img = img[:19]
		}
		est := ""
		if p.Estimated {
			est = " (estimated)"
		}
		fmt.Fprintf(w, "%s\t%s\t%s\t%d\t%d\t%d\t%+d\t%d\t%d\t%s%s\n", p.Key.Model, p.Key.Driver, img, p.PoolMiB,
			p.ContextDebitMiB, p.LossWarmMiB, p.OverageMiB, p.MarginMiB, profile.NodeHeadcountCap(p.IdleHostAvailMiB),
			p.MeasuredAt.Format("2006-01-02"), est)
	}
	return w.Flush()
}

func cmdCheck(args []string) error {
	fs := flag.NewFlagSet("check-config", flag.ExitOnError)
	cfg, err := loadConfig(fs, args)
	if err != nil {
		return err
	}
	if err := runner.VerifyHAMi(cfg); err != nil {
		return fmt.Errorf("hami: %w", err)
	}
	for _, f := range []string{cfg.Central.TokenFile, cfg.Tunnel.IdentityFile, cfg.Tunnel.KnownHostsFile} {
		if _, err := os.Stat(f); err != nil {
			return err
		}
	}
	fmt.Printf("config ok: node %s, central %s, tunnel %s@%s:%d\n", cfg.NodeID, cfg.Central.URL, cfg.Tunnel.User, cfg.Tunnel.Host, cfg.Tunnel.Port)
	return nil
}

func freeBytes(dir string) int64 {
	var st syscall.Statfs_t
	if err := syscall.Statfs(dir, &st); err != nil {
		return 0
	}
	return int64(st.Bavail) * int64(st.Bsize)
}

// homeStore deletes a home together with the system saved for it.
type homeStore struct {
	homes  *homes.Manager
	system *sysstate.Store
	// mounted fails while the NAS share is not mounted: the home is then
	// not there to delete, and must not be reported as deleted.
	mounted func() error
}

func (h homeStore) Delete(ctx context.Context, name string) error {
	if err := h.mounted(); err != nil {
		return err
	}
	if err := h.homes.Delete(ctx, name); err != nil {
		return err
	}
	if h.system != nil {
		return h.system.Delete(name)
	}
	return nil
}

func systemOrNil(s *sysstate.Store) runner.System {
	if s == nil {
		return nil
	}
	return s
}

// homesOrNil keeps the runner's Homes interface nil (not a typed nil) on
// nodes without a NAS.
func homesOrNil(m *homes.Manager) runner.Homes {
	if m == nil {
		return nil
	}
	return m
}
