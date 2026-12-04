package backend

import (
	"context"
	"errors"
	"reflect"
	"sync"
	"testing"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/api"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/update"
)

type fakeUpdater struct {
	mu      sync.Mutex
	pending *update.Pending
	runs    []update.Plan
	before  update.State
	result  update.Result
	err     error
	applied []update.Outcome
	applyE  error
	cleared int
	// systemAt is the node's own record of its last system update.
	systemAt time.Time
}

func (u *fakeUpdater) SystemRunAt() time.Time { u.mu.Lock(); defer u.mu.Unlock(); return u.systemAt }

func (u *fakeUpdater) Pending() (*update.Pending, bool) {
	u.mu.Lock()
	defer u.mu.Unlock()
	return u.pending, u.pending != nil
}
func (u *fakeUpdater) Clear() { u.mu.Lock(); u.pending = nil; u.cleared++; u.mu.Unlock() }
func (u *fakeUpdater) Run(ctx context.Context, plan update.Plan, before update.State) (update.Result, error) {
	u.mu.Lock()
	defer u.mu.Unlock()
	u.runs = append(u.runs, plan)
	u.before = before
	return u.result, u.err
}
func (u *fakeUpdater) Apply(ctx context.Context, o update.Outcome) error {
	u.mu.Lock()
	defer u.mu.Unlock()
	u.applied = append(u.applied, o)
	return u.applyE
}
func (u *fakeUpdater) count() (runs, applied int) {
	u.mu.Lock()
	defer u.mu.Unlock()
	return len(u.runs), len(u.applied)
}

// updating gives the fixture a node that updates itself, running v1.0.0.
func (f *fixture) updating(system bool) *fakeUpdater {
	u := &fakeUpdater{}
	f.a.d.Update, f.a.d.Version = u, "v1.0.0"
	f.a.d.Config.Maintenance.Enabled, f.a.d.Config.Maintenance.SystemUpdate = true, system
	f.be.sync.Update = &UpdatePlan{IntervalHours: 72}
	return u
}

// settle waits until no update job runs any more.
func (f *fixture) settle() {
	f.t.Helper()
	for i := 0; i < 400; i++ {
		f.a.mu.Lock()
		busy := f.a.updating
		f.a.mu.Unlock()
		if !busy {
			return
		}
		time.Sleep(5 * time.Millisecond)
	}
	f.t.Fatal("the update job did not end")
}

func (f *fixture) approve(version string) {
	f.be.sync.Update.RunnerVersion = version
	f.be.sync.Update.BundleURL = "https://example.invalid/" + version + "/bundle.tar.gz"
	f.be.sync.Update.BundleSHA256 = "ab"
}

func TestAnIdleNodeMovesToTheApprovedRunner(t *testing.T) {
	f := newFixture(t)
	u := f.updating(false)
	u.result = update.Result{Outcome: update.Restart}
	f.round(f.snapshot())
	f.settle()
	if got := f.be.updatePhases(); len(got) != 0 {
		t.Fatalf("nothing is approved and the system is not updated here, yet: %v", got)
	}
	if v := f.be.beats[0].Nodes[0].RunnerVersion; v != "v1.0.0" {
		t.Fatalf("heartbeat says runner %q", v)
	}
	f.approve("v1.1.0")
	f.round(f.snapshot())
	f.settle()
	if got := f.be.updatePhases(); !reflect.DeepEqual(got, []string{UpdateRequest}) {
		t.Fatalf("reports: %v", got)
	}
	want := update.Plan{RunnerVersion: "v1.1.0", BundleURL: "https://example.invalid/v1.1.0/bundle.tar.gz", BundleSHA256: "ab"}
	if len(u.runs) != 1 || u.runs[0] != want || u.before != (update.State{GPUs: 1, Driver: driver}) {
		t.Fatalf("job: %+v before %+v", u.runs, u.before)
	}
	if !reflect.DeepEqual(u.applied, []update.Outcome{update.Restart}) {
		t.Fatalf("applied: %v", u.applied)
	}
}

func TestNoUpdateWhileTheNodeIsNotIdleOrNotAllowed(t *testing.T) {
	cases := map[string]func(f *fixture) api.Snapshot{
		"session here": func(f *fixture) api.Snapshot { return f.snapshot(api.Session{SessionID: "inst-41"}) },
		"instance on the way": func(f *fixture) api.Snapshot {
			f.be.sync.Instances = []SyncInstance{waitingInstance(41)}
			return f.snapshot()
		},
		"switched off on the node":           func(f *fixture) api.Snapshot { f.a.d.Config.Maintenance.Enabled = false; return f.snapshot() },
		"switched off by the administrators": func(f *fixture) api.Snapshot { f.be.sync.Update.IntervalHours = 0; return f.snapshot() },
		"no plan":                            func(f *fixture) api.Snapshot { f.be.sync.Update = nil; return f.snapshot() },
		"node pending":                       func(f *fixture) api.Snapshot { f.be.sync.Nodes[0].Status = NodePending; return f.snapshot() },
		"other people's GPU work, system update": func(f *fixture) api.Snapshot {
			f.be.sync.Update.RunnerVersion = ""
			s := f.snapshot()
			s.Devices[0].ExternalMiB = 900
			return s
		},
		"updated an hour ago": func(f *fixture) api.Snapshot {
			f.be.sync.Update.RunnerVersion = ""
			f.a.d.Update.(*fakeUpdater).systemAt = f.now.Add(-time.Hour)
			return f.snapshot()
		},
	}
	for name, prepare := range cases {
		t.Run(name, func(t *testing.T) {
			f := newFixture(t)
			u := f.updating(true)
			f.approve("v1.1.0")
			f.round(prepare(f))
			f.settle()
			if runs, _ := u.count(); runs != 0 || len(f.be.updatePhases()) != 0 {
				t.Fatalf("an update started: %v", f.be.updatePhases())
			}
		})
	}
}

func TestSystemUpdatesWhenDue(t *testing.T) {
	f := newFixture(t)
	u := f.updating(true)
	// The node's own record decides. The backend's time also moves when a
	// job only replaced the runner, as it did a moment ago here.
	u.systemAt = f.now.Add(-73 * time.Hour)
	at := f.now
	f.be.sync.Update.LastUpdateAt = &at
	u.result = update.Result{Outcome: update.Done, Note: "reboot held back: kernel 6.8.0-200-generic has no NVIDIA module"}
	f.round(f.snapshot())
	f.settle()
	if got := f.be.updatePhases(); !reflect.DeepEqual(got, []string{UpdateRequest, UpdateFinished}) {
		t.Fatalf("reports: %v", got)
	}
	if len(u.runs) != 1 || u.runs[0] != (update.Plan{System: true}) || len(u.applied) != 0 {
		t.Fatalf("job: %+v applied %v", u.runs, u.applied)
	}
	if last := f.be.updates[1]; last.Message != u.result.Note || last.RunnerVersion != "v1.0.0" {
		t.Fatalf("report: %+v", last)
	}
	// Other people's GPU work does not stop the runner's own update: it only
	// restarts the runner.
	f2 := newFixture(t)
	u2 := f2.updating(true)
	u2.systemAt = f2.now
	f2.approve("v1.1.0")
	u2.result = update.Result{Outcome: update.Restart}
	s := f2.snapshot()
	s.Devices[0].ExternalMiB = 900
	f2.round(s)
	f2.settle()
	if runs, applied := u2.count(); runs != 1 || applied != 1 {
		t.Fatalf("runs %d applied %d", runs, applied)
	}
	// The system was updated a moment ago, so this job is about the runner only.
	if u2.runs[0].System {
		t.Fatal("the system's updates were asked for although they are not due")
	}
}

func TestARefusalOrAStoppedJobWaitsBeforeTheNextTry(t *testing.T) {
	f := newFixture(t)
	u := f.updating(false)
	f.approve("v1.1.0")
	f.be.refuse = true
	f.round(f.snapshot())
	f.settle()
	f.round(f.snapshot())
	f.settle()
	if runs, _ := u.count(); runs != 0 || len(f.be.updatePhases()) != 1 {
		t.Fatalf("runs %d, reports %v", runs, f.be.updatePhases())
	}
	f.be.refuse = false
	u.err = errors.New("sha256 of the downloaded bundle is 00, the approved release says ab")
	f.now = f.now.Add(updateAskAgain)
	f.round(f.snapshot())
	f.settle()
	if got := f.be.updatePhases(); !reflect.DeepEqual(got, []string{UpdateRequest, UpdateRequest, UpdateAborted}) {
		t.Fatalf("reports: %v", got)
	}
	if m := f.be.updates[2].Message; m != u.err.Error() {
		t.Fatalf("message %q", m)
	}
	f.now = f.now.Add(updateRetry - time.Minute)
	f.round(f.snapshot())
	f.settle()
	if runs, _ := u.count(); runs != 1 {
		t.Fatalf("tried again after %s: %d runs", updateRetry-time.Minute, runs)
	}
	f.now = f.now.Add(time.Minute)
	f.round(f.snapshot())
	f.settle()
	if runs, _ := u.count(); runs != 2 {
		t.Fatalf("%d runs after the wait", runs)
	}
}

func TestReportsAfterTheRestart(t *testing.T) {
	note := func() *update.Pending {
		return &update.Pending{FromVersion: "v0.9.0", WantVersion: "v1.0.0", GPUs: 1, Driver: driver, Rebooted: true}
	}
	f := newFixture(t)
	u := f.updating(true)
	u.pending = note()
	f.round(f.snapshot())
	if got := f.be.updatePhases(); !reflect.DeepEqual(got, []string{UpdateFinished}) || u.cleared != 1 {
		t.Fatalf("reports %v, cleared %d", got, u.cleared)
	}

	f = newFixture(t)
	u = f.updating(true)
	u.pending = note()
	u.pending.GPUs = 2
	f.round(f.snapshot())
	if got := f.be.updates; len(got) != 1 || got[0].Phase != UpdateFailed || got[0].Message != "1 of 2 GPUs are visible after the update" || u.cleared != 1 {
		t.Fatalf("reports %+v, cleared %d", got, u.cleared)
	}
	if runs, _ := u.count(); runs != 0 {
		t.Fatal("a new job started in the round that reports the last one")
	}

	// A report that does not arrive is sent again; one the backend refuses is dropped.
	f = newFixture(t)
	u = f.updating(true)
	u.pending = note()
	f.be.updateE = errors.New("connection refused")
	f.round(f.snapshot())
	if u.cleared != 0 {
		t.Fatal("the note was cleared although the report did not arrive")
	}
	f.be.updateE = &APIError{Status: 409, Message: "not updating"}
	f.round(f.snapshot())
	if u.cleared != 1 {
		t.Fatal("the note stays although the backend refused the report")
	}
}

func TestAFailedRebootIsReportedAndTheNewRunnerStillStarts(t *testing.T) {
	f := newFixture(t)
	u := f.updating(true)
	u.result = update.Result{Outcome: update.Reboot}
	u.applyE = errors.New("systemctl reboot: Failed to reboot system via logind")
	u.pending = nil
	f.round(f.snapshot())
	f.settle()
	if got := f.be.updatePhases(); !reflect.DeepEqual(got, []string{UpdateRequest, UpdateFinished}) {
		t.Fatalf("reports: %v", got)
	}
	if m := f.be.updates[1].Message; m != u.applyE.Error() {
		t.Fatalf("message %q", m)
	}
}
