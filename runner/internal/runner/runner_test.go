package runner

import (
	"context"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"testing"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/api"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/config"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/gpu"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/ledger"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/profile"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/spec"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/state"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/tunnel"
)

const (
	testImage  = "ghcr.io/caps-dgu/tfx-workload@sha256:1111111111111111111111111111111111111111111111111111111111111111"
	otherImage = "ghcr.io/caps-dgu/tfx-workload@sha256:2222222222222222222222222222222222222222222222222222222222222222"
	model      = "NVIDIA RTX A6000"
	driver     = "580.178.04"
	dev0       = "GPU-aaaaaaaa-0000-0000-0000-000000000000"
	dev1       = "GPU-bbbbbbbb-0000-0000-0000-000000000000"
)

type harness struct {
	t        *testing.T
	dir      string
	clk      *clock
	cfg      *config.Config
	docker   *fakeDocker
	central  *fakeCentral
	tunnels  *fakeTunnels
	shaper   *fakeShaper
	host     *fakeHost
	gpu      *gpu.Fake
	profiles *profile.Store
	r        *Runner
	// Optional: NAS homes and the saved systems (system_test.go).
	homes  Homes
	system System
}

func newHarness(t *testing.T) *harness {
	t.Helper()
	dir := t.TempDir()
	clk := &clock{t: time.Date(2026, 11, 17, 9, 0, 0, 0, time.UTC)}
	cfg := config.Default()
	cfg.NodeID = "a6000"
	cfg.StateDir = filepath.Join(dir, "state")
	cfg.Central.URL = "https://central.example"
	cfg.Tunnel.Host, cfg.Tunnel.User = "ec2.example", "tfx-node"
	cfg.Storage.Root = filepath.Join(dir, "nas")
	plainDir := false
	cfg.Storage.RequireMount = &plainDir
	cfg.Start.Interval = config.Duration{Duration: time.Millisecond}
	cfg.HeadcountCap = 0
	if err := os.MkdirAll(filepath.Join(cfg.Storage.Root, "users", "u1"), 0o755); err != nil {
		t.Fatal(err)
	}
	h := &harness{
		t: t, dir: dir, clk: clk, cfg: &cfg,
		docker:  newFakeDocker(clk.Now),
		central: &fakeCentral{},
		tunnels: &fakeTunnels{live: map[string]tunnel.Spec{}},
		shaper:  &fakeShaper{calls: map[int]int{}},
		host:    &fakeHost{boot: "boot-1", kernel: "6.8.0-88-generic", mem: 120000},
		gpu: gpu.NewFake(driver,
			gpu.Device{Index: 0, UUID: dev0, Name: model, TotalMiB: 49140, FreeMiB: 48538},
			gpu.Device{Index: 1, UUID: dev1, Name: model, TotalMiB: 49140, FreeMiB: 48538}),
	}
	h.docker.images[testImage] = true
	var err error
	h.profiles, err = profile.OpenStore(filepath.Join(dir, "profiles.json"))
	if err != nil {
		t.Fatal(err)
	}
	_ = h.profiles.Put(profile.Profile{
		Key:     profile.Key{Model: model, Driver: driver, ImageDigest: config.ImageDigest(testImage)},
		PoolMiB: 48538, ContextDebitMiB: 262, LossWarmMiB: 352, OverageMiB: 26, MarginMiB: profile.Margin(26),
		IdleHostAvailMiB: 120000,
	})
	h.r = h.newRunner()
	return h
}

// newRunner builds a runner over the same Docker, profiles and state file,
// as a restarted daemon would see them.
func (h *harness) newRunner() *Runner {
	st, err := state.Open(filepath.Join(h.cfg.StateDir, "state.json"))
	if err != nil {
		h.t.Fatal(err)
	}
	return New(Deps{
		Config: h.cfg, Docker: h.docker, GPU: h.gpu, Central: h.central, Tunnels: h.tunnels,
		Shaper: h.shaper, Host: h.host, Profiles: h.profiles, State: st, Version: "test",
		Now:        h.clk.Now,
		Homes:      h.homes,
		System:     h.system,
		PortFree:   func(int) bool { return true },
		PortOpen:   func(int) bool { return true },
		Chown:      func(string, int, int) error { return nil },
		VerifyHAMi: func(*config.Config) error { return nil },
		ProcName: func(pid int) string {
			if pid == 4683 {
				return "kwin_wayland"
			}
			return "python3"
		},
		ContainerOf: func(pid int) (string, bool) {
			h.docker.mu.Lock()
			defer h.docker.mu.Unlock()
			for _, c := range h.docker.byID {
				if c.state.Pid == pid && c.state.Running {
					return c.id, true
				}
			}
			return "", false
		},
	})
}

func (h *harness) init() {
	h.t.Helper()
	if err := h.r.Init(context.Background()); err != nil {
		h.t.Fatal(err)
	}
}

// step runs one sync, starts everything queued, and syncs again so the
// results reach central.
func (h *harness) step() {
	h.t.Helper()
	ctx := context.Background()
	if err := h.r.SyncOnce(ctx); err != nil {
		h.t.Fatal(err)
	}
	h.drainStarts()
	h.r.WatchOnce(ctx)
	h.drainStarts()
	if err := h.r.SyncOnce(ctx); err != nil {
		h.t.Fatal(err)
	}
}

func (h *harness) drainStarts() {
	for len(h.r.startQ) > 0 {
		h.r.start(context.Background(), <-h.r.startQ)
	}
}

func createCmd(req, sess string, devs ...api.DeviceReq) api.Command {
	return api.Command{RequestID: req, Type: api.CmdCreate, Create: &api.CreateSpec{
		SessionID: sess, Kind: api.KindInteractive, Image: testImage,
		User:    api.User{ID: "u1", Name: "user1", UID: 20001, GID: 20001},
		Devices: devs, SSHAuthorizedKeys: []string{"ssh-ed25519 AAAAC3 user1"},
		TunnelRemotePort: 50001, StorageSubdir: "users/u1",
	}}
}

func share(uuid string, mib int64) api.DeviceReq { return api.DeviceReq{UUID: uuid, LimitMiB: mib} }

func mustResult(t *testing.T, c *fakeCentral, req, phase string) api.Result {
	t.Helper()
	r, ok := c.result(req, phase)
	if !ok {
		t.Fatalf("no %s result for %s; have %+v", phase, req, c.results)
	}
	return r
}

func TestCreateReadyStop(t *testing.T) {
	h := newHarness(t)
	h.init()
	h.central.push(createCmd("r1", "s1", share(dev0, 2048)))
	h.step()

	mustResult(t, h.central, "r1", api.PhaseAccepted)
	ready := mustResult(t, h.central, "r1", api.PhaseReady)
	if len(ready.Usable) != 1 || ready.Usable[0].UsableMiB != 2048-352 {
		t.Errorf("usable %+v", ready.Usable)
	}
	c := h.docker.byName("tfx-s1")
	if c == nil {
		t.Fatal("container not created")
	}
	if c.body.HostConfig.DeviceRequests[0].DeviceIDs[0] != dev0 {
		t.Errorf("wrong device exposed")
	}
	sp, ok := h.tunnels.has("s1")
	if !ok || sp.RemotePort != 50001 || sp.LocalPort != h.cfg.Session.PortRangeStart {
		t.Errorf("tunnel %+v %v", sp, ok)
	}
	if h.shaper.calls[c.state.Pid] != 16 {
		t.Errorf("rate limit not applied: %v", h.shaper.calls)
	}
	if _, err := os.Stat(filepath.Join(h.cfg.StateDir, "sessions", "s1", "authorized_keys")); err != nil {
		t.Error(err)
	}
	if got := h.r.Ledger().Devices()[0].FreeMiB; got != 48538-2048-64 {
		t.Errorf("free %d", got)
	}

	h.central.push(api.Command{RequestID: "r2", Type: api.CmdStop, Stop: &api.StopSpec{SessionID: "s1"}})
	h.step()
	waitFor(t, func() bool { return !h.docker.running("tfx-s1") })
	h.step()
	end := mustResult(t, h.central, "r1", api.PhaseEnded)
	if end.Reason != api.EndCancelled {
		t.Errorf("end reason %s", end.Reason)
	}
	mustResult(t, h.central, "r2", api.PhaseDone)
	if h.docker.count() != 0 {
		t.Errorf("container not removed")
	}
	if _, ok := h.tunnels.has("s1"); ok {
		t.Errorf("tunnel still up")
	}
	if got := h.r.Ledger().Devices()[0].FreeMiB; got != 48538 {
		t.Errorf("capacity not returned: %d", got)
	}
	if _, err := os.Stat(filepath.Join(h.cfg.StateDir, "homes", "s1")); !os.IsNotExist(err) {
		t.Errorf("home dir left behind")
	}
}

func waitFor(t *testing.T, f func() bool) {
	t.Helper()
	for i := 0; i < 200; i++ {
		if f() {
			return
		}
		time.Sleep(5 * time.Millisecond)
	}
	t.Fatal("condition not reached")
}

func TestDuplicateRequestRunsOnce(t *testing.T) {
	h := newHarness(t)
	h.init()
	h.central.push(createCmd("r1", "s1", share(dev0, 2048)))
	h.step()
	h.central.push(createCmd("r1", "s1", share(dev0, 2048)))
	h.step()
	if h.docker.count() != 1 {
		t.Fatalf("containers = %d", h.docker.count())
	}
	if n := h.central.countResults("r1", api.PhaseReady); n != 2 {
		t.Errorf("ready re-sent %d times, want 2 (original + resend)", n)
	}
	// A new request for the same session is a different command and is refused.
	h.central.push(createCmd("r9", "s1", share(dev1, 2048)))
	h.step()
	if r := mustResult(t, h.central, "r9", api.PhaseRejected); r.Reason != "duplicate_session" {
		t.Errorf("reason %s", r.Reason)
	}
}

func TestRejections(t *testing.T) {
	h := newHarness(t)
	h.init()
	expired := createCmd("r-exp", "s-exp", share(dev0, 2048))
	expired.NotAfter = h.clk.Now().Add(-time.Second)
	uncal := createCmd("r-img", "s-img", share(dev0, 2048))
	uncal.Create.Image = otherImage
	big := createCmd("r-big", "s-big", share(dev0, 48538))
	bad := createCmd("r-bad", "s-bad", share(dev0, 2048))
	bad.Create.Env = map[string]string{"LD_PRELOAD": "/x.so"}
	h.central.push(expired, uncal, big, bad)
	h.step()
	want := map[string]string{"r-exp": "expired", "r-img": "not_calibrated", "r-big": "no_capacity", "r-bad": "invalid"}
	for req, reason := range want {
		if r := mustResult(t, h.central, req, api.PhaseRejected); r.Reason != reason {
			t.Errorf("%s: reason %s, want %s (%s)", req, r.Reason, reason, r.Detail)
		}
	}
	if h.docker.count() != 0 {
		t.Errorf("rejected requests created containers")
	}
}

func TestStorageFailureNeverBecomesReady(t *testing.T) {
	h := newHarness(t)
	h.init()
	cmd := createCmd("r1", "s1", share(dev0, 2048))
	cmd.Create.StorageSubdir = "users/missing"
	h.central.push(cmd)
	h.step()
	f := mustResult(t, h.central, "r1", api.PhaseFailed)
	if f.Reason != api.EndStorageFailed {
		t.Errorf("reason %s", f.Reason)
	}
	if _, ok := h.central.result("r1", api.PhaseReady); ok {
		t.Error("session became ready without storage")
	}
	if h.r.Ledger().Devices()[0].FreeMiB != 48538 {
		t.Error("ledger not released")
	}
}

func TestRestartAdoptsRunningSessions(t *testing.T) {
	h := newHarness(t)
	h.init()
	h.central.push(createCmd("r1", "s1", share(dev0, 4096)), createCmd("r2", "s2", share(dev1, 8192)))
	h.step()
	if h.docker.count() != 2 {
		t.Fatalf("containers %d", h.docker.count())
	}
	h.tunnels.StopAll() // the old runner's ssh children die with it

	h.r = h.newRunner()
	h.init()
	devs := h.r.Ledger().Devices()
	if devs[0].FreeMiB != 48538-4096-64 || devs[1].FreeMiB != 48538-8192-64 {
		t.Errorf("adopted debits wrong: %d %d", devs[0].FreeMiB, devs[1].FreeMiB)
	}
	for _, s := range []string{"s1", "s2"} {
		if _, ok := h.tunnels.has(s); !ok {
			t.Errorf("tunnel for %s not reopened", s)
		}
	}
	h.step()
	if n := h.central.countResults("r1", api.PhaseReady); n != 1 {
		t.Errorf("adoption re-reported ready %d times", n)
	}
	if h.docker.count() != 2 {
		t.Errorf("adoption touched containers")
	}
}

func TestPowerLossClassifiedAsReboot(t *testing.T) {
	h := newHarness(t)
	h.init()
	h.central.push(createCmd("r1", "s1", share(dev0, 2048)))
	h.step()
	hb := h.clk.Now().Add(10 * time.Second)
	h.clk.Add(10 * time.Second)
	_ = h.r.d.State.Update(func(s *state.State) { s.LastHeartbeat = hb })

	// Power cut: container dies with 255, Docker records FinishedAt at its
	// own start time 26 minutes later.
	h.clk.Add(26 * time.Minute)
	c := h.docker.byName("tfx-s1")
	h.docker.exit(c.id, 255, false, "")
	h.host.boot = "boot-2"
	h.tunnels.StopAll()

	h.r = h.newRunner()
	h.init()
	h.step()
	end := mustResult(t, h.central, "r1", api.PhaseEnded)
	if end.Reason != api.EndNodeReboot {
		t.Fatalf("reason %s", end.Reason)
	}
	if end.EndedAt == nil || !end.EndedAt.Equal(hb) {
		t.Errorf("ended_at %v, want last heartbeat %v", end.EndedAt, hb)
	}
	if h.docker.count() != 0 || h.r.Ledger().Devices()[0].FreeMiB != 48538 {
		t.Error("not cleaned up")
	}
}

func TestMonitorOverageExternalAndBilling(t *testing.T) {
	h := newHarness(t)
	h.cfg.Enforce.KillOnOverage = false
	h.init()
	h.central.push(createCmd("r1", "s1", share(dev0, 2048)))
	h.step()
	c := h.docker.byName("tfx-s1")
	ctx := context.Background()

	h.gpu.SetProcesses(dev0, gpu.Process{PID: c.state.Pid, UsedMiB: 1800})
	h.r.MonitorOnce(ctx)
	h.clk.Add(time.Second)
	h.r.MonitorOnce(ctx)
	// Raising the CUDA stack limit: a 2 GiB share at ~10 GB physical.
	h.gpu.SetProcesses(dev0, gpu.Process{PID: c.state.Pid, UsedMiB: 10010})
	h.clk.Add(time.Second)
	h.r.MonitorOnce(ctx)

	h.central.push(createCmd("r2", "s2", share(dev0, 1024)))
	h.step()
	if r := mustResult(t, h.central, "r2", api.PhaseRejected); r.Reason != "device_over_share" {
		t.Errorf("reason %s", r.Reason)
	}
	if k := h.central.eventKinds(); !strings.Contains(k, api.EvOverage) || !strings.Contains(k, api.EvShareWarning) {
		t.Errorf("events %s", k)
	}
	if h.docker.byName("tfx-s1") == nil {
		t.Error("the session must stay when the stop is switched off")
	}
	snap := h.r.Snapshot()
	g := snap.Sessions[0].Devices[0]
	if g.ObservedMiB != 10010 || !g.Over || g.MiBSeconds != 1800+10010 {
		t.Errorf("session gpu %+v", g)
	}

	// Owner lab starts a process on dev1: device closes.
	h.gpu.SetProcesses(dev1, gpu.Process{PID: 777, UsedMiB: 3000})
	h.r.MonitorOnce(ctx)
	h.central.push(createCmd("r3", "s3", share(dev1, 1024)))
	h.step()
	if r := mustResult(t, h.central, "r3", api.PhaseRejected); r.Reason != "device_drained" {
		t.Errorf("reason %s", r.Reason)
	}
	h.gpu.SetProcesses(dev1)
	h.r.MonitorOnce(ctx)
	if d := h.r.Ledger().Devices()[1]; len(d.Drains) != 0 || d.ExternalMiB != 0 {
		t.Errorf("external drain not lifted: %+v", d)
	}
}

func TestKillOnOverageByDefault(t *testing.T) {
	h := newHarness(t)
	if !h.cfg.Enforce.KillOnOverage || h.cfg.Enforce.KillSlackMiB != 512 {
		t.Fatalf("defaults %+v", h.cfg.Enforce)
	}
	h.init()
	h.central.push(createCmd("r1", "s1", share(dev0, 2048)))
	h.step()
	c := h.docker.byName("tfx-s1")
	// Honest use: several processes each hold a little memory HAMi does not count. Within the slack it is
	// marked as over, not stopped.
	h.gpu.SetProcesses(dev0, gpu.Process{PID: c.state.Pid, UsedMiB: 2048 + 400})
	h.r.MonitorOnce(context.Background())
	if !h.docker.running("tfx-s1") || h.docker.kills != 0 {
		t.Fatal("usage within the slack must not stop the session")
	}
	h.gpu.SetProcesses(dev0, gpu.Process{PID: c.state.Pid, UsedMiB: 4000})
	h.r.MonitorOnce(context.Background())
	waitFor(t, func() bool { return !h.docker.running("tfx-s1") })
	h.step()
	if r := mustResult(t, h.central, "r1", api.PhaseEnded); r.Reason != api.EndGPUOverage {
		t.Errorf("reason %s", r.Reason)
	}
	if h.docker.kills != 1 {
		t.Errorf("overage must SIGKILL, kills = %d", h.docker.kills)
	}
}

func TestJobOOMRetriedOnce(t *testing.T) {
	h := newHarness(t)
	h.init()
	cmd := createCmd("r1", "j1", share(dev0, 2048))
	cmd.Create.Kind = api.KindJob
	cmd.Create.Command = []string{"python", "train.py"}
	cmd.Create.SSHAuthorizedKeys = nil
	cmd.Create.TunnelRemotePort = 0
	h.central.push(cmd)
	h.step()
	oom := "torch.OutOfMemoryError: CUDA out of memory. Tried to allocate 20.00 MiB"
	h.clk.Add(5 * time.Second)
	h.docker.exit(h.docker.byName("tfx-j1").id, 1, false, oom)
	h.step()
	if _, ok := h.central.result("r1", api.PhaseEnded); ok {
		t.Fatal("first OOM within the window should retry, not end")
	}
	if h.docker.byName("tfx-j1") == nil {
		t.Fatal("job not restarted")
	}
	h.clk.Add(5 * time.Second)
	h.docker.exit(h.docker.byName("tfx-j1").id, 1, false, oom)
	h.step()
	if r := mustResult(t, h.central, "r1", api.PhaseEnded); r.Reason != api.EndGPUOOM {
		t.Errorf("reason %s", r.Reason)
	}
}

func TestMultiDeviceIsExclusive(t *testing.T) {
	h := newHarness(t)
	h.init()
	h.central.push(createCmd("r1", "ddp", share(dev0, 4096), share(dev1, 8192)))
	h.step()
	c := h.docker.byName("tfx-ddp")
	if c == nil {
		t.Fatal("not created")
	}
	env := strings.Join(c.body.Env, " ")
	for _, want := range []string{"CUDA_DEVICE_MEMORY_LIMIT=4096m", "CUDA_DEVICE_MEMORY_LIMIT_0=4096m", "CUDA_DEVICE_MEMORY_LIMIT_1=8192m", "MASTER_ADDR=127.0.0.1"} {
		if !strings.Contains(env, want) {
			t.Errorf("env missing %s", want)
		}
	}
	cmd := createCmd("r2", "s2", share(dev1, 1024))
	cmd.Create.TunnelRemotePort = 50002
	h.central.push(cmd)
	h.step()
	if r := mustResult(t, h.central, "r2", api.PhaseRejected); r.Reason != "device_busy" {
		t.Errorf("reason %s", r.Reason)
	}
}

func TestLostContainerAndDrainCommands(t *testing.T) {
	h := newHarness(t)
	h.init()
	h.central.push(createCmd("r1", "s1", share(dev0, 2048)))
	h.step()
	_ = h.docker.Remove(context.Background(), h.docker.byName("tfx-s1").id)
	h.step()
	if r := mustResult(t, h.central, "r1", api.PhaseEnded); r.Reason != api.EndLost {
		t.Errorf("reason %s", r.Reason)
	}

	h.central.push(api.Command{RequestID: "d1", Type: api.CmdDrain, Device: &api.DeviceTarget{UUID: dev0, Reason: "maintenance"}})
	h.step()
	if _, ok := h.r.Ledger().Devices()[0].Drains[ledger.DrainOperator]; !ok {
		t.Fatal("not drained")
	}
	// Operator drains survive a restart.
	h.r = h.newRunner()
	h.init()
	if _, ok := h.r.Ledger().Devices()[0].Drains[ledger.DrainOperator]; !ok {
		t.Fatal("drain lost across restart")
	}
	h.central.push(api.Command{RequestID: "d2", Type: api.CmdResume, Device: &api.DeviceTarget{UUID: dev0}})
	h.step()
	if len(h.r.Ledger().Devices()[0].Drains) != 0 {
		t.Error("resume failed")
	}
}

func TestCentralOutageKeepsSessions(t *testing.T) {
	h := newHarness(t)
	h.init()
	h.central.push(createCmd("r1", "s1", share(dev0, 2048)))
	h.step()
	h.central.mu.Lock()
	h.central.down = true
	h.central.mu.Unlock()
	if err := h.r.SyncOnce(context.Background()); err == nil {
		t.Fatal("expected sync error")
	}
	h.clk.Add(time.Minute)
	if h.r.Connected() {
		t.Error("should report disconnected")
	}
	h.r.WatchOnce(context.Background())
	if c := h.docker.byName("tfx-s1"); c == nil || !c.state.Running {
		t.Error("outage must not touch running sessions")
	}
	h.central.mu.Lock()
	h.central.down = false
	h.central.mu.Unlock()
	h.step()
	if !h.r.Connected() {
		t.Error("not reconnected")
	}
}

func TestKernelChangeDrainsUntilSmoke(t *testing.T) {
	h := newHarness(t)
	h.init()
	_ = h.r.d.State.Update(func(s *state.State) { s.SmokeKernel = "6.8.0-88-generic" })
	h.host.kernel = "6.8.0-90-generic"
	h.host.boot = "boot-2"
	h.r = h.newRunner()
	var smoked []string
	h.r.d.Smoke = func(_ context.Context, u string) error { smoked = append(smoked, u); return nil }
	h.init()
	if _, ok := h.r.Ledger().Devices()[0].Drains[ledger.DrainSmokePending]; !ok {
		t.Fatal("kernel change should drain")
	}
	h.r.smokeOnce(context.Background())
	if len(smoked) != 2 || len(h.r.Ledger().Devices()[0].Drains) != 0 {
		t.Errorf("smoked %v drains %v", smoked, h.r.Ledger().Devices()[0].Drains)
	}
	var sk string
	h.r.d.State.View(func(s *state.State) { sk = s.SmokeKernel })
	if sk != "6.8.0-90-generic" {
		t.Errorf("smoke kernel %s", sk)
	}
}

func TestUncalibratedDriverDrains(t *testing.T) {
	h := newHarness(t)
	h.gpu.Driver = "590.10.00"
	h.init()
	for _, d := range h.r.Ledger().Devices() {
		if _, ok := d.Drains[ledger.DrainNeedsCalibration]; !ok {
			t.Errorf("%s not drained after driver change", d.UUID)
		}
	}
}

func TestIgnoredDesktopProcessSubtractsButDoesNotDrain(t *testing.T) {
	h := newHarness(t)
	h.cfg.Monitor.IgnoreProcesses = []string{"kwin_wayland"}
	h.init()
	h.gpu.SetProcesses(dev0, gpu.Process{PID: 4683, UsedMiB: 180})
	h.r.MonitorOnce(context.Background())
	d := h.r.Ledger().Devices()[0]
	if len(d.Drains) != 0 || d.ExternalMiB != 180 || d.FreeMiB != 48538-180 {
		t.Fatalf("%+v", d)
	}
	h.cfg.Monitor.IgnoreProcesses = nil
	h.cfg.Monitor.ExternalPolicy = config.ExternalSubtract
	h.gpu.SetProcesses(dev0, gpu.Process{PID: 900, UsedMiB: 500})
	h.r.MonitorOnce(context.Background())
	if d := h.r.Ledger().Devices()[0]; len(d.Drains) != 0 || d.ExternalMiB != 500 {
		t.Fatalf("subtract policy: %+v", d)
	}
}

func TestReadyWaitsForTunnel(t *testing.T) {
	h := newHarness(t)
	h.cfg.Session.ReadyTimeout = config.Duration{Duration: 300 * time.Millisecond}
	h.init()
	h.tunnels.down = true
	h.central.push(createCmd("r1", "s1", share(dev0, 2048)))
	start := time.Now()
	h.step()
	if time.Since(start) < 250*time.Millisecond {
		t.Errorf("ready did not wait for the tunnel (%v)", time.Since(start))
	}
	r := mustResult(t, h.central, "r1", api.PhaseReady)
	if !strings.Contains(r.Detail, "tunnel not up yet") || !strings.Contains(r.Detail, "remote port forwarding failed") {
		t.Errorf("ready detail %q", r.Detail)
	}
	if h.docker.byName("tfx-s1") == nil {
		t.Error("a slow tunnel must not fail the session")
	}
}

func TestPasswdWrittenForSession(t *testing.T) {
	h := newHarness(t)
	h.init()
	h.central.push(createCmd("r1", "s1", share(dev0, 2048)))
	h.step()
	b, err := os.ReadFile(filepath.Join(h.cfg.StateDir, "sessions", "s1", "passwd"))
	if err != nil || !strings.Contains(string(b), "tfx:x:20001:20001:") {
		t.Fatalf("passwd %q %v", b, err)
	}
}

// A session with a notebook gets a second node port and a second reverse
// tunnel; both come back after a runner restart and both go at the end.
func TestNotebookTunnelLifecycle(t *testing.T) {
	h := newHarness(t)
	h.init()
	cmd := createCmd("r1", "s1", share(dev0, 2048))
	cmd.Create.Env = map[string]string{"JUPYTER_TOKEN": "tok"}
	cmd.Create.Notebook = &api.NotebookSpec{BasePath: "/i/1/", TunnelRemotePort: 50101}
	h.central.push(cmd)
	h.step()
	mustResult(t, h.central, "r1", api.PhaseReady)

	ssh, ok := h.tunnels.has("s1")
	if !ok || ssh.RemotePort != 50001 {
		t.Fatalf("ssh tunnel %+v %v", ssh, ok)
	}
	nb, ok := h.tunnels.has("s1/nb")
	if !ok || nb.RemotePort != 50101 || nb.LocalPort == 0 || nb.LocalPort == ssh.LocalPort {
		t.Fatalf("notebook tunnel %+v %v (ssh local %d)", nb, ok, ssh.LocalPort)
	}
	c := h.docker.byName("tfx-s1")
	pb := c.body.HostConfig.PortBindings["8888/tcp"]
	if len(pb) != 1 || pb[0].HostIP != "127.0.0.1" || pb[0].HostPort != strconv.Itoa(nb.LocalPort) {
		t.Errorf("notebook port binding %+v", pb)
	}

	h.tunnels.StopAll()
	h.r = h.newRunner()
	h.init()
	if got, ok := h.tunnels.has("s1/nb"); !ok || got != nb {
		t.Errorf("notebook tunnel not reopened after restart: %+v %v", got, ok)
	}

	h.central.push(api.Command{RequestID: "r2", Type: api.CmdStop, Stop: &api.StopSpec{SessionID: "s1"}})
	h.step()
	waitFor(t, func() bool { return !h.docker.running("tfx-s1") })
	h.step()
	mustResult(t, h.central, "r1", api.PhaseEnded)
	if _, ok := h.tunnels.has("s1/nb"); ok {
		t.Errorf("notebook tunnel still up")
	}

	// Both node ports are free again: a new session gets the first two.
	cmd2 := createCmd("r3", "s2", share(dev0, 2048))
	cmd2.Create.Env = map[string]string{"JUPYTER_TOKEN": "tok"}
	cmd2.Create.Notebook = &api.NotebookSpec{BasePath: "/i/2/", TunnelRemotePort: 50102}
	h.central.push(cmd2)
	h.step()
	mustResult(t, h.central, "r3", api.PhaseReady)
	s2, _ := h.tunnels.has("s2")
	nb2, _ := h.tunnels.has("s2/nb")
	if s2.LocalPort != ssh.LocalPort || nb2.LocalPort != nb.LocalPort {
		t.Errorf("ports not reused: ssh %d→%d nb %d→%d", ssh.LocalPort, s2.LocalPort, nb.LocalPort, nb2.LocalPort)
	}
}

func TestSudoOnlyForImagesThatSupportIt(t *testing.T) {
	h := newHarness(t)
	h.cfg.Session.Sudo = true
	h.init()
	h.central.push(createCmd("r1", "s1", share(dev0, 2048)))
	h.step()
	if b := h.docker.byName("tfx-s1").body; b.User == "0:0" || !b.HostConfig.ReadonlyRootfs {
		t.Errorf("an image without the label must run as before: user %q, read-only %v", b.User, b.HostConfig.ReadonlyRootfs)
	}
	h.docker.mu.Lock()
	h.docker.labels = map[string]map[string]string{testImage: {spec.LabelSudo: "1"}}
	h.docker.mu.Unlock()
	h.central.push(createCmd("r2", "s2", share(dev0, 2048)))
	h.step()
	if b := h.docker.byName("tfx-s2").body; b.User != "0:0" || b.HostConfig.ReadonlyRootfs || len(b.HostConfig.CapAdd) == 0 {
		t.Errorf("a labelled image must start in sudo mode: user %q, read-only %v, caps %v", b.User, b.HostConfig.ReadonlyRootfs, b.HostConfig.CapAdd)
	}
}

func TestSystemLayerLimitStops(t *testing.T) {
	h := newHarness(t)
	h.cfg.Session.Sudo = true
	h.cfg.Session.SystemMiB = 100
	h.docker.labels = map[string]map[string]string{testImage: {spec.LabelSudo: "1"}}
	h.init()
	h.central.push(createCmd("r1", "s1", share(dev0, 2048)))
	h.step()
	c := h.docker.byName("tfx-s1")
	h.docker.mu.Lock()
	h.docker.sizeRw = map[string]int64{c.id: 99 << 20}
	h.docker.mu.Unlock()
	h.r.SystemOnce(context.Background())
	if !h.docker.running("tfx-s1") {
		t.Fatal("stopped below the limit")
	}
	h.docker.mu.Lock()
	h.docker.sizeRw[c.id] = 101 << 20
	h.docker.mu.Unlock()
	h.r.SystemOnce(context.Background())
	waitFor(t, func() bool { return !h.docker.running("tfx-s1") })
	h.step()
	if r := mustResult(t, h.central, "r1", api.PhaseEnded); r.Reason != api.EndSystemFull {
		t.Errorf("reason %s", r.Reason)
	}
}

// The NAS share is not mounted (the NAS was away at boot): its mount point
// is an empty directory on the node's own disk. A start that needs storage
// fails with a storage error instead of writing there.
func TestNoStartOnAnUnmountedShare(t *testing.T) {
	h := newHarness(t)
	h.cfg.Storage.RequireMount = nil
	h.init()
	h.central.push(createCmd("r1", "s1", share(dev0, 2048)))
	h.step()
	r := mustResult(t, h.central, "r1", api.PhaseFailed)
	if r.Reason != api.EndStorageFailed || !strings.Contains(r.Detail, "not mounted") {
		t.Fatalf("failed with %s: %q", r.Reason, r.Detail)
	}
	if h.docker.count() != 0 {
		t.Fatalf("%d containers", h.docker.count())
	}
}
