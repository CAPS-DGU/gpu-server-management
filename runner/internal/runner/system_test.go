package runner

import (
	"context"
	"errors"
	"os"
	"strings"
	"sync"
	"testing"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/api"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/spec"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/sysstate"
)

type fakeHomes struct {
	mu      sync.Mutex
	mounted map[string]bool
	ids     map[string]string
}

func (f *fakeHomes) Attach(_ context.Context, _ string, _, _, _ int, mountpoint string) error {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.mounted[mountpoint] = true
	return os.MkdirAll(mountpoint, 0o700)
}

func (f *fakeHomes) Detach(_ context.Context, mountpoint string) error {
	f.mu.Lock()
	defer f.mu.Unlock()
	delete(f.mounted, mountpoint)
	return nil
}

func (f *fakeHomes) Mounted(mountpoint string) (string, bool) {
	f.mu.Lock()
	defer f.mu.Unlock()
	return "/dev/loop7", f.mounted[mountpoint]
}

func (f *fakeHomes) ID(name string) (string, error) {
	if id, ok := f.ids[name]; ok {
		return id, nil
	}
	return "", errors.New("no such home")
}

type fakeSystem struct {
	mu sync.Mutex
	// state is what Restore finds; note and the errors are returned as set.
	state      *sysstate.Restored
	note       string
	saveErr    error
	restoreErr error
	// block, when set, holds Save until it is closed or the context ends.
	block chan struct{}

	// homes, when set, is looked at during Save: Docker needs the session's
	// mounts to read from the stopped container.
	homes         *fakeHomes
	mountedAtSave int

	saves     []sysstate.Meta
	skips     [][]string
	uploads   []string
	restores  []string
	deletions [][]string
	deleted   []string
}

func (f *fakeSystem) Save(ctx context.Context, m sysstate.Meta, _ string, skip []string) (sysstate.Meta, error) {
	f.mu.Lock()
	block := f.block
	f.mu.Unlock()
	if block != nil {
		select {
		case <-block:
		case <-ctx.Done():
			return m, ctx.Err()
		}
	}
	if err := ctx.Err(); err != nil {
		return m, err
	}
	f.mu.Lock()
	defer f.mu.Unlock()
	if f.saveErr != nil {
		return m, f.saveErr
	}
	if f.homes != nil {
		f.homes.mu.Lock()
		f.mountedAtSave = len(f.homes.mounted)
		f.homes.mu.Unlock()
	}
	m.Entries, m.Bytes, m.ArchiveBytes = 3, 300<<20, 100<<20
	f.saves = append(f.saves, m)
	f.skips = append(f.skips, skip)
	return m, nil
}

func (f *fakeSystem) Restore(_ context.Context, home, homeID, image, imageID, containerID string) (*sysstate.Restored, string, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.restores = append(f.restores, strings.Join([]string{home, homeID, image, imageID}, " "))
	return f.state, f.note, f.restoreErr
}

func (f *fakeSystem) Deletions(_ context.Context, _ string, paths []string) error {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.deletions = append(f.deletions, paths)
	return nil
}

func (f *fakeSystem) Pending() []sysstate.Meta { return nil }

func (f *fakeSystem) Trim() {}

func (f *fakeSystem) Delete(home string) error {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.deleted = append(f.deleted, home)
	f.state = nil
	return nil
}

func (f *fakeSystem) Upload(_ context.Context, home string) error {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.uploads = append(f.uploads, home)
	return nil
}

func (f *fakeSystem) saved() int {
	f.mu.Lock()
	defer f.mu.Unlock()
	return len(f.saves)
}

// systemHarness: a node with sudo, NAS homes and the store of saved systems.
func systemHarness(t *testing.T) (*harness, *fakeSystem) {
	h := newHarness(t)
	h.cfg.Session.Sudo = true
	h.docker.labels = map[string]map[string]string{testImage: {spec.LabelSudo: "1"}}
	sys := &fakeSystem{}
	homes := &fakeHomes{mounted: map[string]bool{}, ids: map[string]string{"h1": "uuid-1"}}
	sys.homes = homes
	h.homes = homes
	h.system = sys
	h.r = h.newRunner()
	h.init()
	return h, sys
}

func homeCmd(req, sess string) api.Command {
	c := createCmd(req, sess, share(dev0, 2048))
	c.Create.StorageSubdir = ""
	c.Create.Home = &api.HomeSpec{Name: "h1", SizeGB: 10}
	return c
}

func TestSystemIsSavedBeforeTheEndIsReported(t *testing.T) {
	h, sys := systemHarness(t)
	sys.block = make(chan struct{})
	h.central.push(homeCmd("r1", "inst-12"))
	h.step()
	if r := mustResult(t, h.central, "r1", api.PhaseReady); r.System == nil || r.System.Outcome != api.SystemNone {
		t.Fatalf("ready: system = %+v", r.System)
	}
	c := h.docker.byName("tfx-inst-12")
	if c.body.Labels[spec.LabelHome] != "h1" || c.body.Labels[spec.LabelHomeID] != "uuid-1" {
		t.Fatalf("labels = %v", c.body.Labels)
	}

	// The container exits. While its system is being saved the GPU share is
	// free and another session can start, but the end is not reported and
	// the container stays.
	h.docker.exit(c.id, 0, false, "")
	h.step()
	if _, ok := h.central.result("r1", api.PhaseEnded); ok {
		t.Fatal("end reported before the system was saved")
	}
	if h.docker.byName("tfx-inst-12") == nil {
		t.Fatal("container removed before its system was saved")
	}
	h.central.push(createCmd("r2", "inst-13", share(dev0, 40000)))
	h.step()
	mustResult(t, h.central, "r2", api.PhaseReady)

	close(sys.block)
	waitFor(t, func() bool { h.step(); _, ok := h.central.result("r1", api.PhaseEnded); return ok })
	r := mustResult(t, h.central, "r1", api.PhaseEnded)
	if r.System == nil || r.System.Outcome != api.SystemSaved || !r.System.OnNAS || r.System.Bytes != 300<<20 {
		t.Fatalf("ended: system = %+v", r.System)
	}
	if h.docker.byName("tfx-inst-12") != nil {
		t.Fatal("container still there after the save")
	}
	if n := h.central.countResults("r1", api.PhaseEnded); n != 1 {
		t.Fatalf("%d end results", n)
	}
	m := sys.saves[0]
	if m.Home != "h1" || m.HomeID != "uuid-1" || m.Seq != 12 || m.Image != testImage || m.ImageID != "sha256:"+testImage {
		t.Fatalf("saved as %+v", m)
	}
	if !strings.Contains(strings.Join(sys.skips[0], " "), h.cfg.Session.HomeTarget) {
		t.Fatalf("the home mount is not skipped: %v", sys.skips[0])
	}
	if len(sys.uploads) != 1 || sys.uploads[0] != "h1" {
		t.Fatalf("uploads = %v", sys.uploads)
	}
	// The home was still attached during the save and is detached now.
	if n := len(h.homes.(*fakeHomes).mounted); sys.mountedAtSave != 1 || n != 0 {
		t.Fatalf("homes attached during the save: %d, after it: %d", sys.mountedAtSave, n)
	}
}

func TestSavedSystemIsAppliedAtStart(t *testing.T) {
	h, sys := systemHarness(t)
	sys.state = &sysstate.Restored{Meta: sysstate.Meta{Home: "h1", Bytes: 200 << 20}, DeletedPaths: []string{"/usr/bin/tmux"}}
	h.central.push(homeCmd("r1", "inst-14"))
	h.step()
	r := mustResult(t, h.central, "r1", api.PhaseReady)
	if r.System == nil || r.System.Outcome != api.SystemApplied || r.System.Bytes != 200<<20 {
		t.Fatalf("ready: system = %+v", r.System)
	}
	if len(sys.restores) != 1 || sys.restores[0] != "h1 uuid-1 "+testImage+" sha256:"+testImage {
		t.Fatalf("restores = %v", sys.restores)
	}
	if len(sys.deletions) != 1 || sys.deletions[0][0] != "/usr/bin/tmux" {
		t.Fatalf("deletions = %v", sys.deletions)
	}
}

func TestResetStartsWithTheSystemOfTheImage(t *testing.T) {
	h, sys := systemHarness(t)
	sys.state = &sysstate.Restored{Meta: sysstate.Meta{Home: "h1", Bytes: 200 << 20}}
	c := homeCmd("r1", "inst-22")
	c.Create.Home.ResetSystem = true
	h.central.push(c)
	h.step()
	if r := mustResult(t, h.central, "r1", api.PhaseReady); r.System == nil || r.System.Outcome != api.SystemNone {
		t.Fatalf("ready: system = %+v", r.System)
	}
	if len(sys.deleted) != 1 || sys.deleted[0] != "h1" {
		t.Fatalf("deleted = %v", sys.deleted)
	}
}

func TestSystemOfAnotherImageStartsClean(t *testing.T) {
	h, sys := systemHarness(t)
	sys.note = sysstate.NoteImage
	h.central.push(homeCmd("r1", "inst-15"))
	h.step()
	if r := mustResult(t, h.central, "r1", api.PhaseReady); r.System == nil || r.System.Outcome != api.SystemImageChanged {
		t.Fatalf("ready: system = %+v", r.System)
	}
}

// A start that cannot apply the saved system fails and saves nothing: a
// clean start would replace the saved system when it ends.
func TestStartFailsWhenTheSavedSystemCannotBeApplied(t *testing.T) {
	h, sys := systemHarness(t)
	sys.restoreErr = errors.New("NAS is away")
	h.central.push(homeCmd("r1", "inst-16"))
	h.step()
	if r := mustResult(t, h.central, "r1", api.PhaseFailed); !strings.Contains(r.Detail, "saved system") {
		t.Fatalf("failed with %q", r.Detail)
	}
	if h.docker.count() != 0 || sys.saved() != 0 {
		t.Fatalf("containers %d, saves %d", h.docker.count(), sys.saved())
	}
}

func TestSystemIsNotSavedAfterAFullSystemLayer(t *testing.T) {
	h, sys := systemHarness(t)
	h.central.push(homeCmd("r1", "inst-17"))
	h.step()
	c := h.docker.byName("tfx-inst-17")
	h.r.stopSession(context.Background(), "inst-17", api.EndSystemFull)
	waitFor(t, func() bool { return !h.docker.running("tfx-inst-17") })
	waitFor(t, func() bool { h.step(); _, ok := h.central.result("r1", api.PhaseEnded); return ok })
	r := mustResult(t, h.central, "r1", api.PhaseEnded)
	if r.Reason != api.EndSystemFull || r.System == nil || r.System.Outcome != api.SystemFull {
		t.Fatalf("ended: %s, system = %+v", r.Reason, r.System)
	}
	if sys.saved() != 0 || h.docker.byName(c.name) != nil {
		t.Fatalf("saves %d, container left: %v", sys.saved(), h.docker.byName(c.name) != nil)
	}
}

func TestSystemTooLargeKeepsThePreviousOne(t *testing.T) {
	h, sys := systemHarness(t)
	sys.saveErr = sysstate.ErrTooLarge
	h.central.push(homeCmd("r1", "inst-18"))
	h.step()
	h.docker.exit(h.docker.byName("tfx-inst-18").id, 0, false, "")
	waitFor(t, func() bool { h.step(); _, ok := h.central.result("r1", api.PhaseEnded); return ok })
	if r := mustResult(t, h.central, "r1", api.PhaseEnded); r.System == nil || r.System.Outcome != api.SystemTooLarge {
		t.Fatalf("ended: system = %+v", r.System)
	}
	if len(sys.uploads) != 0 || h.docker.count() != 0 {
		t.Fatalf("uploads %v, containers %d", sys.uploads, h.docker.count())
	}
}

// Only instances with sudo and a NAS home have a system to keep.
func TestNothingIsSavedWithoutSudoOrHome(t *testing.T) {
	h, sys := systemHarness(t)
	h.central.push(createCmd("r1", "inst-19", share(dev0, 2048)))
	h.step()
	h.docker.exit(h.docker.byName("tfx-inst-19").id, 0, false, "")
	h.step()
	if r := mustResult(t, h.central, "r1", api.PhaseEnded); r.System != nil {
		t.Fatalf("no home: system = %+v", r.System)
	}
	h.docker.mu.Lock()
	h.docker.labels = nil
	h.docker.mu.Unlock()
	h.central.push(homeCmd("r2", "inst-20"))
	h.step()
	h.docker.exit(h.docker.byName("tfx-inst-20").id, 0, false, "")
	h.step()
	if r := mustResult(t, h.central, "r2", api.PhaseEnded); r.System != nil {
		t.Fatalf("no sudo: system = %+v", r.System)
	}
	if sys.saved() != 0 || len(sys.restores) != 0 || h.docker.count() != 0 {
		t.Fatalf("saves %d, restores %v, containers %d", sys.saved(), sys.restores, h.docker.count())
	}
}

// The runner stops while a system is being saved (an update, a reboot): the
// container stays, and the next runner saves it and reports the end once.
func TestSaveInterruptedByARestartIsDoneByTheNextRunner(t *testing.T) {
	h, sys := systemHarness(t)
	sys.block = make(chan struct{})
	h.central.push(homeCmd("r1", "inst-21"))
	h.step()
	c := h.docker.byName("tfx-inst-21")
	h.docker.exit(c.id, 0, false, "")

	ctx, stop := context.WithCancel(context.Background())
	h.r.WatchOnce(ctx)
	stop()
	waitFor(t, func() bool {
		h.r.mu.Lock()
		defer h.r.mu.Unlock()
		return len(h.r.sessions) == 0
	})
	if err := h.r.SyncOnce(context.Background()); err != nil {
		t.Fatal(err)
	}
	if _, ok := h.central.result("r1", api.PhaseEnded); ok || h.docker.byName(c.name) == nil || sys.saved() != 0 {
		t.Fatal("the interrupted save reported an end, removed the container or saved")
	}

	sys.mu.Lock()
	sys.block = nil
	sys.mu.Unlock()
	h.r = h.newRunner()
	h.init()
	waitFor(t, func() bool { h.step(); _, ok := h.central.result("r1", api.PhaseEnded); return ok })
	r := mustResult(t, h.central, "r1", api.PhaseEnded)
	if r.System == nil || r.System.Outcome != api.SystemSaved || sys.saved() != 1 || sys.saves[0].HomeID != "uuid-1" {
		t.Fatalf("after the restart: system = %+v, saves = %+v", r.System, sys.saves)
	}
	if h.docker.count() != 0 || h.central.countResults("r1", api.PhaseEnded) != 1 {
		t.Fatalf("containers %d, end results %d", h.docker.count(), h.central.countResults("r1", api.PhaseEnded))
	}
}

// The NAS share is not mounted: a start that needs a home fails with a
// storage error instead of making a new, empty home on the node's disk.
func TestNoHomeOnAnUnmountedShare(t *testing.T) {
	h, _ := systemHarness(t)
	h.cfg.Storage.RequireMount = nil
	h.central.push(homeCmd("r1", "inst-30"))
	h.step()
	r := mustResult(t, h.central, "r1", api.PhaseFailed)
	if r.Reason != api.EndStorageFailed || !strings.Contains(r.Detail, "not mounted") {
		t.Fatalf("failed with %s: %q", r.Reason, r.Detail)
	}
	if n := len(h.homes.(*fakeHomes).mounted); n != 0 || h.docker.count() != 0 {
		t.Fatalf("homes attached %d, containers %d", n, h.docker.count())
	}
}
