package backend

import (
	"context"
	"errors"
	"io"
	"log/slog"
	"path/filepath"
	"sync"
	"testing"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/api"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/config"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/gpu"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/profile"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/state"
)

const (
	testImage = "ghcr.io/caps-dgu/tfx-workload@sha256:1111111111111111111111111111111111111111111111111111111111111111"
	model3060 = "NVIDIA GeForce RTX 3060"
	uuid0     = "GPU-aaaa"
	driver    = "580.178.04"
)

type fakeBackend struct {
	mu         sync.Mutex
	token      bool
	connects   int
	issue      bool
	sync       SyncResponse
	statuses   []statusCall
	statusFn   func(id int64, r StatusReport) (*StatusReply, error)
	beats      []HeartbeatReport
	calibs     []CalibrationReport
	heartbeatE error
	deleted    []string
	updates    []UpdateReport
	refuse     bool
	updateE    error
}

func (f *fakeBackend) Update(ctx context.Context, nodeID int64, r UpdateReport) (*UpdateReply, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	if f.updateE != nil {
		return nil, f.updateE
	}
	f.updates = append(f.updates, r)
	return &UpdateReply{Granted: !f.refuse}, nil
}

func (f *fakeBackend) updatePhases() []string {
	f.mu.Lock()
	defer f.mu.Unlock()
	var out []string
	for _, u := range f.updates {
		out = append(out, u.Phase)
	}
	return out
}

func (f *fakeBackend) HomeDeleted(ctx context.Context, name string) error {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.deleted = append(f.deleted, name)
	return nil
}

type fakeHomes struct{ deleted []string }

func (h *fakeHomes) Delete(ctx context.Context, name string) error {
	h.deleted = append(h.deleted, name)
	return nil
}

type statusCall struct {
	id int64
	r  StatusReport
}

func (f *fakeBackend) HasNodeToken() bool { f.mu.Lock(); defer f.mu.Unlock(); return f.token }
func (f *fakeBackend) ForgetNodeToken()   { f.mu.Lock(); f.token = false; f.mu.Unlock() }
func (f *fakeBackend) Connect(ctx context.Context, r ConnectReport) (*ConnectReply, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.connects++
	reply := &ConnectReply{NodeID: 7, Status: "ACTIVE"}
	if f.issue {
		f.token = true
		reply.NodeToken = "tfxn_x"
	}
	return reply, nil
}
func (f *fakeBackend) Sync(ctx context.Context) (*SyncResponse, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	s := f.sync
	return &s, nil
}
func (f *fakeBackend) Heartbeat(ctx context.Context, r HeartbeatReport) error {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.beats = append(f.beats, r)
	return f.heartbeatE
}
func (f *fakeBackend) Calibration(ctx context.Context, id int64, r CalibrationReport) (*NodeReply, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.calibs = append(f.calibs, r)
	status := "READY"
	if !r.Success {
		status = "CALIBRATION_FAILED"
	}
	return &NodeReply{NodeID: id, Status: status}, nil
}
func (f *fakeBackend) Status(ctx context.Context, id int64, r StatusReport) (*StatusReply, error) {
	f.mu.Lock()
	f.statuses = append(f.statuses, statusCall{id, r})
	fn := f.statusFn
	f.mu.Unlock()
	if fn != nil {
		return fn(id, r)
	}
	return &StatusReply{InstanceID: id, Status: r.Status, VRAMLimitMiB: 3792, TunnelPort: 20041, ComputeLimitPct: 31}, nil
}

type fixture struct {
	t       *testing.T
	be      *fakeBackend
	a       *Adapter
	st      *state.Store
	now     time.Time
	profile *profile.Store
}

func newFixture(t *testing.T) *fixture {
	t.Helper()
	dir := t.TempDir()
	cfg := config.Default()
	cfg.Monitor.Heartbeat = config.Duration{Duration: 5 * time.Second}
	ps, err := profile.OpenStore(filepath.Join(dir, "profiles.json"))
	if err != nil {
		t.Fatal(err)
	}
	if err := ps.Put(profile.Profile{Key: profile.Key{Model: model3060, Driver: driver, ImageDigest: config.ImageDigest(testImage)},
		PoolMiB: 11891, ContextDebitMiB: 104, LossWarmMiB: 192, OverageMiB: 40, MarginMiB: 96, IdleHostAvailMiB: 13000}); err != nil {
		t.Fatal(err)
	}
	st, err := state.Open(filepath.Join(dir, "state.json"))
	if err != nil {
		t.Fatal(err)
	}
	f := &fixture{t: t, be: &fakeBackend{token: true}, st: st, now: time.Date(2026, 11, 29, 9, 0, 0, 0, time.UTC), profile: ps}
	f.be.sync = SyncResponse{Nodes: []SyncNode{{NodeID: 7, Status: NodeActive, GPUs: []SyncGPU{{Index: 0, UUID: uuid0,
		Tiers: []TierSlots{{TierID: 3, Slots: 2, Used: 0}}}}}},
		GPUModels: []ModelConstant{{Name: model3060, LossMiB: 192, MarginMiB: 96}}}
	f.a = NewAdapter(Deps{Config: &cfg, Backend: f.be, GPU: gpu.NewFake(driver, gpu.Device{Index: 0, UUID: uuid0, Name: model3060, TotalMiB: 12288}),
		Profiles: ps, State: st, Log: slog.New(slog.NewTextHandler(io.Discard, nil)), Now: func() time.Time { return f.now },
		Host: func() HostInfo {
			return HostInfo{MachineID: "m1", Hostname: "gpu1", Address: "10.0.0.1", CPUCores: 8, RAMMiB: 15872, DiskGB: 98}
		}})
	return f
}

func (f *fixture) snapshot(sessions ...api.Session) api.Snapshot {
	return api.Snapshot{
		Host:     api.Host{Driver: driver, HeadcountCap: 9, SessionCount: len(sessions)},
		Devices:  []api.Device{{UUID: uuid0, Index: 0, Model: model3060, PoolMiB: 11891, FreeMiB: 11891}},
		Sessions: sessions,
	}
}

func (f *fixture) round(snap api.Snapshot, results ...api.Result) *api.SyncResponse {
	f.t.Helper()
	out, err := f.a.Sync(context.Background(), &api.SyncRequest{Snapshot: snap, Results: results})
	if err != nil {
		f.t.Fatalf("sync: %v", err)
	}
	return out
}

func waitingInstance(id int64) SyncInstance {
	return SyncInstance{InstanceID: id, Status: StatusRequested, Desired: DesiredRunning, CreatedAt: time.Date(2026, 11, 29, 8, 0, 0, 0, time.UTC),
		Spec: Spec{SSHUsername: "2023111111", User: SpecUser{UserID: 5, UID: 10005}, Image: testImage, TierID: 3, UsableMiB: 3600,
			Env: map[string]string{"JUPYTER_TOKEN": "t"}},
		SSHPublicKeys: []string{"ssh-ed25519 AAAA me"}}
}

func TestConnectsOnFirstRoundAndNeedsANodeToken(t *testing.T) {
	f := newFixture(t)
	f.be.token = false
	if _, err := f.a.Sync(context.Background(), &api.SyncRequest{Snapshot: f.snapshot()}); !errors.Is(err, ErrNoNodeToken) {
		t.Fatalf("want ErrNoNodeToken without an issued token, got %v", err)
	}
	// Within the reconnect interval it does not call connect again.
	if _, err := f.a.Sync(context.Background(), &api.SyncRequest{Snapshot: f.snapshot()}); !errors.Is(err, ErrNoNodeToken) {
		t.Fatal(err)
	}
	if f.be.connects != 1 {
		t.Fatalf("connects = %d, want 1", f.be.connects)
	}
	f.now = f.now.Add(time.Minute)
	f.be.issue = true
	f.round(f.snapshot())
	if f.a.NodeID() != 7 || f.be.connects != 2 {
		t.Fatalf("node %d connects %d", f.a.NodeID(), f.be.connects)
	}
}

func TestClaimsAWaitingInstanceAndCreatesTheSession(t *testing.T) {
	f := newFixture(t)
	f.be.sync.Instances = []SyncInstance{waitingInstance(41)}
	out := f.round(f.snapshot())
	if len(f.be.statuses) != 1 || f.be.statuses[0].r.Status != StatusProvisioning || *f.be.statuses[0].r.GPUIndex != 0 || f.be.statuses[0].r.GPUUUID != uuid0 {
		t.Fatalf("claim = %+v", f.be.statuses)
	}
	if len(out.Commands) != 1 {
		t.Fatalf("commands = %+v", out.Commands)
	}
	c := out.Commands[0].Create
	if out.Commands[0].Type != api.CmdCreate || c.SessionID != "inst-41" || c.User.UID != 10005 || c.Devices[0].LimitMiB != 3792 ||
		c.Devices[0].UUID != uuid0 || c.TunnelRemotePort != 20041 || c.SMLimitPercent != 31 || c.Image != testImage || len(c.SSHAuthorizedKeys) != 1 {
		t.Fatalf("create = %+v", c)
	}
}

func TestDoesNotClaimWhenTheBackendSaysNoOrTheCardIsFull(t *testing.T) {
	f := newFixture(t)
	f.be.sync.Instances = []SyncInstance{waitingInstance(41)}
	f.be.statusFn = func(id int64, r StatusReport) (*StatusReply, error) {
		return nil, &APIError{Status: 409, Code: "ALREADY_PLACED"}
	}
	if out := f.round(f.snapshot()); len(out.Commands) != 0 {
		t.Fatalf("commands after 409: %+v", out.Commands)
	}
	// Full card: no free slot left, so no claim at all.
	f.be.statuses = nil
	f.be.sync.Nodes[0].GPUs[0].Tiers[0].Used = 2
	f.round(f.snapshot())
	if len(f.be.statuses) != 0 {
		t.Fatalf("claimed on a full card: %+v", f.be.statuses)
	}
	// Drained device (e.g. Xid): no claim.
	f.be.sync.Nodes[0].GPUs[0].Tiers[0].Used = 0
	snap := f.snapshot()
	snap.Devices[0].Drains = map[string]string{"xid": "Xid 79"}
	f.round(snap)
	if len(f.be.statuses) != 0 {
		t.Fatalf("claimed on a drained card: %+v", f.be.statuses)
	}
	// An image without a calibration profile on this card: left to other nodes.
	in := waitingInstance(42)
	in.Spec.Image = "ghcr.io/caps-dgu/other@sha256:2222222222222222222222222222222222222222222222222222222222222222"
	f.be.sync.Instances = []SyncInstance{in}
	f.round(f.snapshot())
	if len(f.be.statuses) != 0 {
		t.Fatalf("claimed an uncalibrated image: %+v", f.be.statuses)
	}
}

func TestTranslatesResultsToStatusReports(t *testing.T) {
	f := newFixture(t)
	start := f.now.Add(-time.Minute)
	live := api.Session{SessionID: "inst-41", RequestID: "inst-41", State: api.StateReady, StartedAt: start,
		Tunnel: &api.TunnelStatus{RemotePort: 20041, Up: true}}
	exit := 0
	end := f.now
	results := []api.Result{
		{ID: "inst-41:accepted", RequestID: "inst-41", SessionID: "inst-41", Phase: api.PhaseAccepted, At: start},
		{ID: "inst-41:ready", RequestID: "inst-41", SessionID: "inst-41", Phase: api.PhaseReady, At: f.now},
		{ID: "inst-41:ended", RequestID: "inst-41", SessionID: "inst-41", Phase: api.PhaseEnded, Reason: api.EndHostOOM, ExitCode: &exit, EndedAt: &end},
		{ID: "legacy:ready", RequestID: "legacy", SessionID: "s-1", Phase: api.PhaseReady},
	}
	out := f.round(f.snapshot(live), results...)
	if len(out.AckResults) != 4 {
		t.Fatalf("acks = %v", out.AckResults)
	}
	if len(f.be.statuses) != 2 {
		t.Fatalf("reports = %+v", f.be.statuses)
	}
	run := f.be.statuses[0].r
	if run.Status != StatusRunning || run.AccessInfo.SSHPort != 20041 || !run.OccurredAt.Equal(start) {
		t.Fatalf("running = %+v", run)
	}
	if stop := f.be.statuses[1].r; stop.Status != StatusStopped || stop.EndReason != EndHostOOM || !stop.OccurredAt.Equal(end) {
		t.Fatalf("stopped = %+v", stop)
	}
}

func TestAnEndBeforeRunningFallsBackToFailedAndTransientErrorsAreNotAcked(t *testing.T) {
	f := newFixture(t)
	f.be.statusFn = func(id int64, r StatusReport) (*StatusReply, error) {
		if r.Status == StatusStopped {
			return nil, &APIError{Status: 409, Code: "INVALID_TRANSITION"}
		}
		return &StatusReply{}, nil
	}
	end := f.now
	out := f.round(f.snapshot(), api.Result{ID: "inst-9:ended", SessionID: "inst-9", RequestID: "inst-9", Phase: api.PhaseEnded,
		Reason: api.EndKilled, EndedAt: &end})
	if len(out.AckResults) != 1 || len(f.be.statuses) != 2 || f.be.statuses[1].r.Status != StatusFailed || f.be.statuses[1].r.EndReason != EndInitFailed {
		t.Fatalf("acks %v reports %+v", out.AckResults, f.be.statuses)
	}

	f.be.statusFn = func(id int64, r StatusReport) (*StatusReply, error) { return nil, errors.New("connection reset") }
	_, err := f.a.Sync(context.Background(), &api.SyncRequest{Snapshot: f.snapshot(), Results: []api.Result{
		{ID: "inst-10:failed", SessionID: "inst-10", RequestID: "inst-10", Phase: api.PhaseFailed, Reason: "start_failed"}}})
	if err == nil {
		t.Fatal("a transient failure with nothing acked should fail the round")
	}
}

func TestStopsALiveSessionOnce(t *testing.T) {
	f := newFixture(t)
	f.be.sync.Instances = []SyncInstance{{InstanceID: 41, Status: StatusStopping, Desired: DesiredStopped, StopReason: EndUserStop,
		Placement: &Placement{NodeID: 7, GPUIndex: 0}, Spec: waitingInstance(41).Spec}}
	live := api.Session{SessionID: "inst-41", State: api.StateReady}
	out := f.round(f.snapshot(live))
	if len(out.Commands) != 1 || out.Commands[0].Type != api.CmdStop || out.Commands[0].Stop.SessionID != "inst-41" {
		t.Fatalf("commands = %+v", out.Commands)
	}
	if out := f.round(f.snapshot(live)); len(out.Commands) != 0 {
		t.Fatalf("stop sent twice: %+v", out.Commands)
	}
	// Once the session is gone and nothing is known about it, the stop is reported done.
	f.be.statuses = nil
	f.round(f.snapshot())
	if len(f.be.statuses) != 1 || f.be.statuses[0].r.Status != StatusStopped {
		t.Fatalf("reports = %+v", f.be.statuses)
	}
}

func TestRecreatesAClaimTheRunnerNeverSaw(t *testing.T) {
	f := newFixture(t)
	in := waitingInstance(41)
	in.Status, in.Placement, in.TunnelPort = StatusProvisioning, &Placement{NodeID: 7, GPUIndex: 0}, 20041
	in.Spec.VRAMLimitMiB = 3792
	f.be.sync.Instances = []SyncInstance{in}
	out := f.round(f.snapshot())
	if len(out.Commands) != 1 || out.Commands[0].Create.TunnelRemotePort != 20041 {
		t.Fatalf("commands = %+v", out.Commands)
	}
	// After the runner recorded the request, it is not sent again.
	_ = f.st.Update(func(s *state.State) { s.Requests["inst-41"] = &state.Request{Type: api.CmdCreate} })
	if out := f.round(f.snapshot()); len(out.Commands) != 0 {
		t.Fatalf("create sent twice: %+v", out.Commands)
	}
}

func TestHeartbeatCarriesCardStateAndUsage(t *testing.T) {
	f := newFixture(t)
	snap := f.snapshot(api.Session{SessionID: "inst-41", Devices: []api.SessionGPU{{UUID: uuid0, ObservedMiB: 1500, PeakMiB: 1700}}})
	snap.Devices[0].Drains = map[string]string{"external_process": "pid 1234"}
	f.round(snap)
	if len(f.be.beats) != 1 {
		t.Fatalf("beats = %d", len(f.be.beats))
	}
	b := f.be.beats[0].Nodes[0]
	if b.NodeID != 0 && b.NodeID != 7 {
		t.Fatalf("node id %d", b.NodeID)
	}
	if b.Cards[0].Available || b.Cards[0].Reason != "EXTERNAL_PROCESS" || b.Instances[0].InstanceID != 41 || b.Instances[0].UsedMiB != 1500 {
		t.Fatalf("beat = %+v", b)
	}
	// Not again within the heartbeat interval.
	f.now = f.now.Add(2 * time.Second)
	f.round(snap)
	if len(f.be.beats) != 1 {
		t.Fatalf("beats = %d", len(f.be.beats))
	}
}

func TestReportsCalibrationFromProfilesWhenPending(t *testing.T) {
	f := newFixture(t)
	f.be.sync.Nodes[0].Status = NodePending
	f.round(f.snapshot())
	if len(f.be.calibs) != 1 || !f.be.calibs[0].Success {
		t.Fatalf("calibrations = %+v", f.be.calibs)
	}
	g := f.be.calibs[0].GPUs[0]
	if g.PoolMiB != 11891 || g.LossMiB != 192 || g.OvershootMiB != 40 || g.MarginMiB != 96 || g.TotalMiB != 12288 || f.be.calibs[0].RecommendedMaxInstances < 1 {
		t.Fatalf("report = %+v", f.be.calibs[0])
	}
	// A driver without profiles fails with instructions.
	f.now = f.now.Add(time.Minute)
	snap := f.snapshot()
	snap.Host.Driver = "590.0"
	f.round(snap)
	if len(f.be.calibs) != 2 || f.be.calibs[1].Success || f.be.calibs[1].Error == "" {
		t.Fatalf("calibrations = %+v", f.be.calibs)
	}
}

func TestUnauthorizedForgetsTheToken(t *testing.T) {
	f := newFixture(t)
	f.round(f.snapshot())
	f.be.heartbeatE = &APIError{Status: 401, Code: "TOKEN_INVALID"}
	f.now = f.now.Add(time.Minute)
	if _, err := f.a.Sync(context.Background(), &api.SyncRequest{Snapshot: f.snapshot()}); err == nil {
		t.Fatal("want an error")
	}
	if f.be.HasNodeToken() || f.a.NodeID() != 0 {
		t.Fatal("token not forgotten")
	}
}

func TestPassesTheNASHomeAndDeletesListedHomesOnTheSecondRound(t *testing.T) {
	f := newFixture(t)
	hs := &fakeHomes{}
	f.a.d.Homes = hs
	in := waitingInstance(41)
	in.Spec.Home = &HomeRef{Name: "2023111111", SizeGB: 20}
	f.be.sync.Instances = []SyncInstance{in}
	f.be.sync.HomesToDelete = []string{"old-home"}
	out := f.round(f.snapshot())
	if len(out.Commands) != 1 || out.Commands[0].Create.Home == nil || out.Commands[0].Create.Home.Name != "2023111111" ||
		out.Commands[0].Create.Home.SizeGB != 20 {
		t.Fatalf("create = %+v", out.Commands)
	}
	if len(hs.deleted) != 0 {
		t.Fatalf("deleted on the first listing: %v", hs.deleted)
	}
	f.be.sync.Instances = nil
	f.round(f.snapshot())
	if len(hs.deleted) != 1 || hs.deleted[0] != "old-home" || len(f.be.deleted) != 1 {
		t.Fatalf("deleted %v reported %v", hs.deleted, f.be.deleted)
	}
	// A home dropped from the list resets its count.
	f.be.sync.HomesToDelete = []string{"other"}
	f.round(f.snapshot())
	f.be.sync.HomesToDelete = nil
	f.round(f.snapshot())
	f.be.sync.HomesToDelete = []string{"other"}
	f.round(f.snapshot())
	if len(hs.deleted) != 1 {
		t.Fatalf("deleted %v", hs.deleted)
	}
}

func TestHeartbeatCarriesHomeUsage(t *testing.T) {
	f := newFixture(t)
	f.round(f.snapshot(api.Session{SessionID: "inst-41", Home: &api.HomeUsage{UsedMiB: 120, TotalMiB: 20480}}))
	ib := f.be.beats[0].Nodes[0].Instances[0]
	if ib.HomeUsedMiB == nil || *ib.HomeUsedMiB != 120 || *ib.HomeTotalMiB != 20480 {
		t.Fatalf("beat = %+v", ib)
	}
}

func TestResultMessage(t *testing.T) {
	cases := []struct {
		res  api.Result
		want string
	}{
		{api.Result{Reason: api.EndCancelled}, ""},
		{api.Result{Reason: api.EndHostOOM}, "host_oom"},
		{api.Result{Reason: "start_failed", Detail: "sshd did not listen"}, "start_failed: sshd did not listen"},
		{api.Result{Detail: "adopted"}, "adopted"},
	}
	for _, c := range cases {
		if got := resultMessage(c.res); got != c.want {
			t.Errorf("%+v: got %q want %q", c.res, got, c.want)
		}
	}
}

func TestPassesTheNotebookOnlyWithPathPortAndToken(t *testing.T) {
	f := newFixture(t)
	f.be.statusFn = func(id int64, r StatusReport) (*StatusReply, error) {
		return &StatusReply{InstanceID: id, Status: r.Status, VRAMLimitMiB: 3792, TunnelPort: 20041, NotebookTunnelPort: 30041}, nil
	}
	in := waitingInstance(41)
	in.Spec.Notebook = &NotebookRef{BasePath: "/i/41/"}
	f.be.sync.Instances = []SyncInstance{in}
	out := f.round(f.snapshot())
	if len(out.Commands) != 1 {
		t.Fatalf("commands %+v", out.Commands)
	}
	nb := out.Commands[0].Create.Notebook
	if nb == nil || nb.BasePath != "/i/41/" || nb.TunnelRemotePort != 30041 {
		t.Fatalf("notebook %+v", nb)
	}

	// No token: SSH only.
	g := newFixture(t)
	g.be.statusFn = f.be.statusFn
	in2 := waitingInstance(42)
	in2.Spec.Notebook = &NotebookRef{BasePath: "/i/42/"}
	in2.Spec.Env = nil
	g.be.sync.Instances = []SyncInstance{in2}
	out = g.round(g.snapshot())
	if len(out.Commands) != 1 || out.Commands[0].Create.Notebook != nil {
		t.Fatalf("notebook without a token: %+v", out.Commands)
	}
}

// twoCardFixture is the fixture with a second card of the same model.
func twoCardFixture(t *testing.T) (*fixture, api.Snapshot) {
	f := newFixture(t)
	const uuid1 = "GPU-11111111-1111-1111-1111-111111111111"
	f.be.sync.Nodes[0].GPUs = []SyncGPU{
		{Index: 0, UUID: uuid0, Tiers: []TierSlots{{TierID: 3, Slots: 2, Used: 0}, {TierID: 9, Slots: 1, Used: 0}}},
		{Index: 1, UUID: uuid1, Tiers: []TierSlots{{TierID: 3, Slots: 2, Used: 0}, {TierID: 9, Slots: 1, Used: 0}}},
	}
	snap := f.snapshot()
	snap.Devices = append(snap.Devices, api.Device{UUID: uuid1, Index: 1, Model: model3060, PoolMiB: 11891, FreeMiB: 11891})
	return f, snap
}

func TestClaimsTwoWholeCardsInOneReport(t *testing.T) {
	f, snap := twoCardFixture(t)
	in := waitingInstance(51)
	in.Spec.TierID, in.Spec.Whole, in.Spec.CardCount, in.Spec.UsableMiB = 9, true, 2, 12288
	f.be.sync.Instances = []SyncInstance{in}
	f.be.statusFn = func(id int64, r StatusReport) (*StatusReply, error) {
		return &StatusReply{InstanceID: id, Status: r.Status, VRAMLimitMiB: 11891 - 96, TunnelPort: 20051}, nil
	}
	out := f.round(snap)
	if len(f.be.statuses) != 1 {
		t.Fatalf("reports = %+v", f.be.statuses)
	}
	r := f.be.statuses[0].r
	if *r.GPUIndex != 0 || len(r.GPUIndexes) != 2 || r.GPUIndexes[1] != 1 || len(r.GPUUUIDs) != 2 || r.GPUUUIDs[0] != uuid0 {
		t.Fatalf("claim = %+v", r)
	}
	if len(out.Commands) != 1 || len(out.Commands[0].Create.Devices) != 2 || out.Commands[0].Create.Devices[1].LimitMiB != 11891-96 ||
		out.Commands[0].Create.SMLimitPercent != 0 {
		t.Fatalf("create = %+v", out.Commands)
	}
}

func TestWholeNeedsEmptyCardsAndSlicesFillTheFullestCard(t *testing.T) {
	f, snap := twoCardFixture(t)
	// Card 0 already holds someone's slice: a two-card instance does not fit, one card does not either for want=2.
	snap.Devices[0].FreeMiB = 11891 - 3888
	in := waitingInstance(52)
	in.Spec.TierID, in.Spec.Whole, in.Spec.CardCount = 9, true, 2
	f.be.sync.Instances = []SyncInstance{in}
	f.round(snap)
	if len(f.be.statuses) != 0 {
		t.Fatalf("claimed whole cards that are not empty: %+v", f.be.statuses)
	}
	// A slice goes on the fuller card 0, keeping card 1 whole.
	f.be.sync.Instances = []SyncInstance{waitingInstance(53)}
	f.round(snap)
	if len(f.be.statuses) != 1 || *f.be.statuses[0].r.GPUIndex != 0 || len(f.be.statuses[0].r.GPUIndexes) != 0 {
		t.Fatalf("slice claim = %+v", f.be.statuses)
	}
}

func TestRecreatesAMultiCardClaimOnAllItsCards(t *testing.T) {
	f, snap := twoCardFixture(t)
	in := waitingInstance(54)
	in.Status, in.TunnelPort = StatusProvisioning, 20054
	in.Placement = &Placement{NodeID: 7, GPUIndex: 0, GPUIndexes: []int{0, 1}}
	in.Spec.Whole, in.Spec.CardCount, in.Spec.VRAMLimitMiB = true, 2, 11795
	f.be.sync.Instances = []SyncInstance{in}
	out := f.round(snap)
	if len(out.Commands) != 1 || len(out.Commands[0].Create.Devices) != 2 {
		t.Fatalf("commands = %+v", out.Commands)
	}
}

// An image the probe cannot measure (no packages) or that differs only in
// the distribution borrows the calibration of another image.
func TestUsesTheCalibrationImageForTheProfile(t *testing.T) {
	const uncalibrated = "caps-gpu/tfx-os@sha256:" + "2222222222222222222222222222222222222222222222222222222222222222"
	f := newFixture(t)
	in := waitingInstance(51)
	in.Spec.Image = uncalibrated
	f.be.sync.Instances = []SyncInstance{in}
	// No profile for this image and no calibration image named: left alone
	if out := f.round(f.snapshot()); len(f.be.statuses) != 0 || len(out.Commands) != 0 {
		t.Fatalf("claimed without a profile: %+v %+v", f.be.statuses, out.Commands)
	}
	in.Spec.CalibrationImage = testImage
	f.be.sync.Instances = []SyncInstance{in}
	out := f.round(f.snapshot())
	if len(f.be.statuses) != 1 || len(out.Commands) != 1 {
		t.Fatalf("claim = %+v commands = %+v", f.be.statuses, out.Commands)
	}
	c := out.Commands[0].Create
	if c.Image != uncalibrated || c.CalibrationImage != testImage || c.ProfileImage() != testImage {
		t.Fatalf("create = %+v", c)
	}
}

func TestSystemFullIsReportedAsDiskOveruse(t *testing.T) {
	f := newFixture(t)
	end := f.now
	out := f.a.translate(api.Result{RequestID: "inst-7", SessionID: "inst-7", Phase: api.PhaseEnded, Reason: api.EndSystemFull, EndedAt: &end}, api.Snapshot{}, f.now)
	if len(out) == 0 || out[0].Status != StatusStopped || out[0].EndReason != EndDiskOveruse {
		t.Fatalf("reports = %+v", out)
	}
}
