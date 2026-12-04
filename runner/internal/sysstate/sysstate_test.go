package sysstate

import (
	"archive/tar"
	"bytes"
	"compress/gzip"
	"context"
	"errors"
	"fmt"
	"io"
	"os"
	"path"
	"path/filepath"
	"reflect"
	"strings"
	"testing"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/dockerapi"
)

// fakeDocker is one container: its change list, its file system for the
// export, what was copied in and what was run in it.
type fakeDocker struct {
	changes []dockerapi.Change
	files   []tar.Header // content of regular files is the name
	put     []byte
	fetched []string // paths asked from GetArchive
	exports int
	execs   [][]string
	exit    int
}

func (f *fakeDocker) Changes(context.Context, string) ([]dockerapi.Change, error) {
	return f.changes, nil
}

func (f *fakeDocker) Export(_ context.Context, _ string, w io.Writer) error {
	f.exports++
	tw := tar.NewWriter(w)
	for _, h := range f.files {
		h := h
		if h.Typeflag == tar.TypeReg {
			h.Size = int64(len(h.Name))
		}
		if err := tw.WriteHeader(&h); err != nil {
			return err
		}
		if h.Typeflag == tar.TypeReg {
			if _, err := io.WriteString(tw, h.Name); err != nil {
				return err
			}
		}
	}
	return tw.Close()
}

// GetArchive answers as Docker does: the entry at p and what is below it,
// named relative to the parent of p.
func (f *fakeDocker) GetArchive(_ context.Context, _, p string, w io.Writer) error {
	f.fetched = append(f.fetched, p)
	tw := tar.NewWriter(w)
	for _, h := range f.files {
		h := h
		full := path.Clean("/" + h.Name)
		if full != p && !strings.HasPrefix(full, p+"/") {
			continue
		}
		body := h.Name
		h.Name = strings.TrimPrefix(full, strings.TrimSuffix(path.Dir(p), "/")+"/")
		if h.Typeflag == tar.TypeReg {
			h.Size = int64(len(body))
		}
		if err := tw.WriteHeader(&h); err != nil {
			return err
		}
		if h.Typeflag == tar.TypeReg {
			if _, err := io.WriteString(tw, body); err != nil {
				return err
			}
		}
	}
	return tw.Close()
}

func (f *fakeDocker) PutArchive(_ context.Context, _, _ string, r io.Reader) error {
	b, err := io.ReadAll(r)
	f.put = b
	return err
}

func (f *fakeDocker) Exec(_ context.Context, _, user string, cmd []string) (int, error) {
	f.execs = append(f.execs, append([]string{user}, cmd...))
	return f.exit, nil
}

func names(t *testing.T, gz []byte) []string {
	t.Helper()
	zr, err := gzip.NewReader(bytes.NewReader(gz))
	if err != nil {
		t.Fatal(err)
	}
	tr := tar.NewReader(zr)
	var out []string
	for {
		h, err := tr.Next()
		if err == io.EOF {
			return out
		}
		if err != nil {
			t.Fatal(err)
		}
		out = append(out, h.Name)
	}
}

func container() *fakeDocker {
	return &fakeDocker{
		changes: []dockerapi.Change{
			{Path: "/usr", Kind: dockerapi.ChangeModified},
			{Path: "/usr/bin", Kind: dockerapi.ChangeModified},
			{Path: "/usr/bin/cowsay", Kind: dockerapi.ChangeAdded},
			{Path: "/usr/bin/tmux", Kind: dockerapi.ChangeDeleted},
			{Path: "/etc/motd", Kind: dockerapi.ChangeModified},
			{Path: "/opt/link", Kind: dockerapi.ChangeAdded},
			{Path: "/tmp/scratch", Kind: dockerapi.ChangeAdded},
			{Path: "/var/lib/apt/lists/x", Kind: dockerapi.ChangeAdded},
			{Path: "/etc/hosts", Kind: dockerapi.ChangeAdded},
			{Path: "/home/user", Kind: dockerapi.ChangeAdded},
			{Path: "/home/user/.bashrc", Kind: dockerapi.ChangeDeleted},
			{Path: "/etc/ld.so.preload", Kind: dockerapi.ChangeAdded},
		},
		files: []tar.Header{
			{Name: "usr/", Typeflag: tar.TypeDir, Mode: 0o755},
			{Name: "usr/bin/", Typeflag: tar.TypeDir, Mode: 0o755},
			{Name: "usr/bin/bash", Typeflag: tar.TypeReg, Mode: 0o755},
			{Name: "usr/bin/cowsay", Typeflag: tar.TypeReg, Mode: 0o4755, Uid: 12, Gid: 34,
				PAXRecords: map[string]string{"SCHILY.xattr.security.capability": "cap"}},
			{Name: "etc/motd", Typeflag: tar.TypeReg, Mode: 0o644},
			{Name: "etc/hosts", Typeflag: tar.TypeReg, Mode: 0o644},
			{Name: "etc/ld.so.preload", Typeflag: tar.TypeReg, Mode: 0o644},
			{Name: "opt/link", Typeflag: tar.TypeSymlink, Linkname: "/usr/bin"},
			{Name: "tmp/scratch", Typeflag: tar.TypeReg, Mode: 0o644},
			{Name: "var/lib/apt/lists/x", Typeflag: tar.TypeReg, Mode: 0o644},
			{Name: "home/user/", Typeflag: tar.TypeDir, Mode: 0o755},
		},
	}
}

var mounts = []string{"/home/user", "/etc/ld.so.preload"}

func TestSaveKeepsOnlyTheUsersChanges(t *testing.T) {
	d := container()
	s := &Store{Local: t.TempDir(), Docker: d, Now: func() time.Time { return time.Unix(1000, 0) }}
	m, err := s.Save(context.Background(), Meta{Home: "h1", HomeID: "u1", Seq: 7, Image: "img", ImageID: "sha256:a"}, "c1", mounts)
	if err != nil {
		t.Fatal(err)
	}
	// Only the changed paths were fetched; the directories above them are
	// in the image and are left out.
	if m.Entries != 3 || m.Deleted != 1 || m.Bytes != int64(len("usr/bin/cowsay")+len("etc/motd")) || m.ArchiveBytes == 0 {
		t.Fatalf("meta = %+v", m)
	}
	gz, _ := os.ReadFile(filepath.Join(s.Local, "h1", archiveFile))
	if got, want := names(t, gz), []string{"etc/motd", "opt/link", "usr/bin/cowsay"}; !reflect.DeepEqual(got, want) {
		t.Fatalf("archive has %v, want %v", got, want)
	}
	if d.exports != 0 || !reflect.DeepEqual(d.fetched, []string{"/etc/motd", "/opt/link", "/usr/bin/cowsay"}) {
		t.Fatalf("exports %d, fetched %v", d.exports, d.fetched)
	}

	// The same state goes into the next container: owner, mode and the
	// extended attribute as they were, and the deleted path is removed.
	next := &fakeDocker{}
	s.Docker = next
	r, note, err := s.Restore(context.Background(), "h1", "u1", "img", "sha256:a", "c2")
	if err != nil || note != "" || r == nil {
		t.Fatalf("restore: %v %q %v", r, note, err)
	}
	zr, _ := gzip.NewReader(bytes.NewReader(next.put))
	tr := tar.NewReader(zr)
	for {
		h, err := tr.Next()
		if err != nil {
			t.Fatal("cowsay not in the restored archive")
		}
		if h.Name == "usr/bin/cowsay" {
			if h.Mode != 0o4755 || h.Uid != 12 || h.Gid != 34 || h.PAXRecords["SCHILY.xattr.security.capability"] != "cap" {
				t.Fatalf("cowsay header = %+v", h)
			}
			break
		}
	}
	if err := s.Deletions(context.Background(), "c2", r.DeletedPaths); err != nil {
		t.Fatal(err)
	}
	if want := [][]string{{"0", "rm", "-rf", "--", "/usr/bin/tmux"}}; !reflect.DeepEqual(next.execs, want) {
		t.Fatalf("execs = %v", next.execs)
	}
}

func TestStateOfAnotherImageIsNotApplied(t *testing.T) {
	d := container()
	s := &Store{Local: t.TempDir(), Docker: d}
	if _, err := s.Save(context.Background(), Meta{Home: "h1", HomeID: "u1", Seq: 1, Image: "img:1", ImageID: "sha256:a"}, "c1", nil); err != nil {
		t.Fatal(err)
	}
	d.put = nil
	if r, note, err := s.Restore(context.Background(), "h1", "u1", "img:2", "sha256:b", "c2"); r != nil || note != NoteImage || err != nil || d.put != nil {
		t.Fatalf("restore on another image: %v %q %v", r, note, err)
	}
	// A clean run on the new image replaces the old state with an empty one.
	clean := &fakeDocker{}
	s.Docker = clean
	m, err := s.Save(context.Background(), Meta{Home: "h1", HomeID: "u1", Seq: 2, Image: "img:2", ImageID: "sha256:b"}, "c2", nil)
	if err != nil || !m.Empty() {
		t.Fatalf("save: %+v %v", m, err)
	}
	if _, err := os.Stat(filepath.Join(s.Local, "h1", archiveFile)); !os.IsNotExist(err) {
		t.Fatal("old archive still there")
	}
	if r, note, err := s.Restore(context.Background(), "h1", "u1", "img:1", "sha256:a", "c3"); r != nil || note != "" || err != nil {
		t.Fatalf("restore after a clean run: %v %q %v", r, note, err)
	}
}

func TestTooLargeLeavesThePreviousState(t *testing.T) {
	d := container()
	s := &Store{Local: t.TempDir(), Docker: d}
	if _, err := s.Save(context.Background(), Meta{Home: "h1", HomeID: "u1", Seq: 1, Image: "img"}, "c1", nil); err != nil {
		t.Fatal(err)
	}
	s.MaxBytes = 10
	if _, err := s.Save(context.Background(), Meta{Home: "h1", HomeID: "u1", Seq: 2, Image: "img"}, "c2", nil); !errors.Is(err, ErrTooLarge) {
		t.Fatalf("err = %v", err)
	}
	if m := readMeta(filepath.Join(s.Local, "h1")); m == nil || m.Seq != 1 {
		t.Fatalf("previous state = %+v", m)
	}
}

func TestNASCarriesTheStateToAnotherNode(t *testing.T) {
	nas := t.TempDir()
	d := container()
	a := &Store{Local: t.TempDir(), NAS: nas, Docker: d}
	if _, err := a.Save(context.Background(), Meta{Home: "h1", HomeID: "u1", Seq: 5, Image: "img"}, "c1", nil); err != nil {
		t.Fatal(err)
	}
	// It was written to the NAS during the packing.
	if m := readMeta(filepath.Join(nas, "h1")); m == nil || m.Seq != 5 || len(a.Pending()) != 0 || a.Busy() {
		t.Fatalf("on the NAS: %+v, pending %+v", m, a.Pending())
	}
	if _, err := os.Stat(filepath.Join(nas, "h1", archiveFile+".tmp")); !os.IsNotExist(err) {
		t.Fatalf("temporary file left on the NAS: %v", err)
	}

	// Another node, short of disk: it fetches, applies and keeps no copy.
	other := &fakeDocker{}
	b := &Store{Local: t.TempDir(), NAS: nas, Docker: other, KeepLocal: func() bool { return false }}
	r, _, err := b.Restore(context.Background(), "h1", "u1", "img", "", "c2")
	if err != nil || r == nil || r.Seq != 5 || len(names(t, other.put)) != 5 || !reflect.DeepEqual(r.DeletedPaths, []string{"/home/user/.bashrc", "/usr/bin/tmux"}) {
		t.Fatalf("restore on the other node: %+v %v", r, err)
	}
	if len(b.List()) != 0 {
		t.Fatal("copy kept on a node that is short of disk")
	}

	// It saves a newer state and uploads it; the first node's copy is now
	// stale: its upload gives way and a start there fetches the newer one.
	b.Docker = container()
	if _, err := b.Save(context.Background(), Meta{Home: "h1", HomeID: "u1", Seq: 6, Image: "img"}, "c2", nil); err != nil {
		t.Fatal(err)
	}
	if err := b.Upload(context.Background(), "h1"); err != nil {
		t.Fatal(err)
	}
	if err := a.Upload(context.Background(), "h1"); err != nil || len(a.List()) != 0 {
		t.Fatalf("stale copy: %v %+v", err, a.List())
	}
	a.Docker = &fakeDocker{}
	if r, _, err := a.Restore(context.Background(), "h1", "u1", "img", "", "c3"); err != nil || r == nil || r.Seq != 6 {
		t.Fatalf("restore on the first node: %+v %v", r, err)
	}

	if err := a.Delete("h1"); err != nil {
		t.Fatal(err)
	}
	if _, err := os.Stat(filepath.Join(nas, "h1")); !os.IsNotExist(err) {
		t.Fatal("state still on the NAS after delete")
	}
}

func TestNamesThatLeaveTheStoreAreRefused(t *testing.T) {
	s := &Store{Local: t.TempDir(), Docker: container()}
	for _, n := range []string{"", "..", "a/b", "../x"} {
		if _, err := s.Save(context.Background(), Meta{Home: n}, "c", nil); err == nil || !strings.Contains(err.Error(), "invalid home name") {
			t.Fatalf("%q: %v", n, err)
		}
		if err := s.Delete(n); err == nil {
			t.Fatalf("delete %q accepted", n)
		}
	}
}

// A home that was deleted and created again under the same name (perhaps by
// another person) has another disk image: what was saved for the old one is
// removed, on this node and on the NAS, and never applied.
func TestStateOfAnEarlierHomeOfTheSameNameIsDropped(t *testing.T) {
	nas := t.TempDir()
	d := container()
	s := &Store{Local: t.TempDir(), NAS: nas, Docker: d}
	if _, err := s.Save(context.Background(), Meta{Home: "h1", HomeID: "u1", Seq: 3, Image: "img"}, "c1", nil); err != nil {
		t.Fatal(err)
	}
	if err := s.Upload(context.Background(), "h1"); err != nil {
		t.Fatal(err)
	}
	d.put = nil
	if r, note, err := s.Restore(context.Background(), "h1", "u2", "img", "", "c2"); r != nil || note != "" || err != nil || d.put != nil {
		t.Fatalf("restore = %+v %q %v, put = %v", r, note, err, d.put != nil)
	}
	if len(s.List()) != 0 || readMeta(filepath.Join(nas, "h1")) != nil {
		t.Fatal("the earlier home's state is still there")
	}
}

// The NAS cannot be written while a system is saved: the state stays on the
// node, counts as pending, and Upload copies it when the NAS is back.
func TestStateWaitsOnTheNodeWhileTheNASIsAway(t *testing.T) {
	if os.Geteuid() == 0 {
		t.Skip("root writes to a read-only directory")
	}
	nas := t.TempDir()
	s := &Store{Local: t.TempDir(), NAS: nas, Docker: container()}
	if err := os.Chmod(nas, 0o500); err != nil {
		t.Fatal(err)
	}
	if _, err := s.Save(context.Background(), Meta{Home: "h1", HomeID: "u1", Seq: 5, Image: "img"}, "c1", nil); err != nil {
		t.Fatal(err)
	}
	if p := s.Pending(); len(p) != 1 || p[0].Home != "h1" || !s.Busy() {
		t.Fatalf("pending = %+v", p)
	}
	if err := s.Upload(context.Background(), "h1"); err == nil {
		t.Fatal("upload to a NAS that cannot be written succeeded")
	}
	if err := os.Chmod(nas, 0o700); err != nil {
		t.Fatal(err)
	}
	if err := s.Upload(context.Background(), "h1"); err != nil {
		t.Fatal(err)
	}
	if m := readMeta(filepath.Join(nas, "h1")); m == nil || m.Seq != 5 || len(s.Pending()) != 0 || s.Busy() {
		t.Fatalf("after the upload: %+v, pending %+v", m, s.Pending())
	}
}

// A node short of disk keeps no copy of what the NAS has; one with room
// keeps it, and gives up the oldest copies when the disk fills.
func TestCopiesOnTheNodeGiveWayWhenTheDiskIsShort(t *testing.T) {
	nas := t.TempDir()
	room := true
	s := &Store{Local: t.TempDir(), NAS: nas, Docker: container(), KeepLocal: func() bool { return room }}
	for i, h := range []string{"h1", "h2"} {
		if _, err := s.Save(context.Background(), Meta{Home: h, HomeID: "u", Seq: int64(i + 1), Image: "img"}, "c", nil); err != nil {
			t.Fatal(err)
		}
		if err := s.Upload(context.Background(), h); err != nil {
			t.Fatal(err)
		}
	}
	s.Trim()
	if len(s.List()) != 2 {
		t.Fatalf("copies dropped although the disk has room: %+v", s.List())
	}
	room = false
	s.Trim()
	if len(s.List()) != 0 || readMeta(filepath.Join(nas, "h1")) == nil || readMeta(filepath.Join(nas, "h2")) == nil {
		t.Fatalf("after the trim: local %+v", s.List())
	}
	// Saved while the disk is short: on the NAS, and no copy stays here.
	if _, err := s.Save(context.Background(), Meta{Home: "h3", HomeID: "u", Seq: 3, Image: "img"}, "c", nil); err != nil {
		t.Fatal(err)
	}
	if err := s.Upload(context.Background(), "h3"); err != nil || len(s.List()) != 0 || readMeta(filepath.Join(nas, "h3")) == nil {
		t.Fatalf("upload: %v, local %+v", err, s.List())
	}
}

// The system of a home is deleted (the home was deleted, or its system
// reset) through one node while another still has a copy: that copy is
// never applied and never uploaded again.
func TestCopyOfAStateDeletedElsewhereIsNotUsed(t *testing.T) {
	nas := t.TempDir()
	a := &Store{Local: t.TempDir(), NAS: nas, Docker: container()}
	if _, err := a.Save(context.Background(), Meta{Home: "h1", HomeID: "u1", Seq: 5, Image: "img"}, "c1", nil); err != nil {
		t.Fatal(err)
	}
	if len(a.List()) != 1 || len(a.Pending()) != 0 {
		t.Fatalf("copy on the first node: %+v, pending %+v", a.List(), a.Pending())
	}
	b := &Store{Local: t.TempDir(), NAS: nas, Docker: &fakeDocker{}}
	if err := b.Delete("h1"); err != nil {
		t.Fatal(err)
	}

	if len(a.Pending()) != 0 || a.Busy() {
		t.Fatal("the copy of a deleted state waits for an upload")
	}
	d := &fakeDocker{}
	a.Docker = d
	if r, note, err := a.Restore(context.Background(), "h1", "u1", "img", "", "c2"); r != nil || note != "" || err != nil || d.put != nil {
		t.Fatalf("restore = %+v %q %v", r, note, err)
	}
	if len(a.List()) != 0 || readMeta(filepath.Join(nas, "h1")) != nil {
		t.Fatal("the deleted state is still somewhere")
	}

	// The same through Trim, without a start.
	a.Docker = container()
	if _, err := a.Save(context.Background(), Meta{Home: "h2", HomeID: "u2", Seq: 6, Image: "img"}, "c3", nil); err != nil {
		t.Fatal(err)
	}
	if err := b.Delete("h2"); err != nil {
		t.Fatal(err)
	}
	a.Trim()
	if len(a.List()) != 0 {
		t.Fatalf("stale copy after the trim: %+v", a.List())
	}
}

// The NAS share is not mounted: nothing is written into its mount point,
// a start does not take the missing state for "no saved system", and the
// state saved meanwhile goes up when the share is back.
func TestNothingTouchesTheMountPointWhileTheShareIsNotMounted(t *testing.T) {
	nas := t.TempDir()
	var away error = errors.New("not mounted")
	s := &Store{Local: t.TempDir(), NAS: nas, Docker: container(), Ready: func() error { return away }}
	if _, err := s.Save(context.Background(), Meta{Home: "h1", HomeID: "u1", Seq: 5, Image: "img"}, "c1", nil); err != nil {
		t.Fatal(err)
	}
	if err := s.Upload(context.Background(), "h1"); err == nil {
		t.Fatal("upload without the share succeeded")
	}
	if _, _, err := s.Restore(context.Background(), "h1", "u1", "img", "", "c2"); err == nil {
		t.Fatal("restore without the share succeeded")
	}
	if err := s.Delete("h9"); err == nil {
		t.Fatal("delete without the share succeeded")
	}
	s.Trim()
	if e, _ := os.ReadDir(nas); len(e) != 0 {
		t.Fatalf("written into the mount point: %v", e)
	}
	if len(s.Pending()) != 1 {
		t.Fatalf("pending = %+v", s.Pending())
	}
	away = nil
	if err := s.Upload(context.Background(), "h1"); err != nil || len(s.Pending()) != 0 || readMeta(filepath.Join(nas, "h1")) == nil {
		t.Fatalf("upload after the share is back: %v", err)
	}
}

// A change list longer than PathLimit is picked out of one stream of the
// whole file system; both ways keep the same files.
func TestLongChangeListsAreTakenFromOneStream(t *testing.T) {
	d := container()
	s := &Store{Local: t.TempDir(), Docker: d, PathLimit: 2}
	m, err := s.Save(context.Background(), Meta{Home: "h1", HomeID: "u1", Seq: 7, Image: "img"}, "c1", mounts)
	if err != nil {
		t.Fatal(err)
	}
	gz, _ := os.ReadFile(filepath.Join(s.Local, "h1", archiveFile))
	if got, want := names(t, gz), []string{"usr/", "usr/bin/", "usr/bin/cowsay", "etc/motd", "opt/link"}; !reflect.DeepEqual(got, want) {
		t.Fatalf("archive has %v, want %v", got, want)
	}
	if d.exports != 1 || len(d.fetched) != 0 || m.Entries != 5 {
		t.Fatalf("exports %d, fetched %v, entries %d", d.exports, d.fetched, m.Entries)
	}
}

// An added directory comes with everything below it in one fetch, hard
// links and all; a directory of which only the attributes changed comes as
// its entry alone, not with the files of the image below it.
func TestAddedTreesAndChangedDirectories(t *testing.T) {
	d := &fakeDocker{
		changes: []dockerapi.Change{
			{Path: "/opt", Kind: dockerapi.ChangeModified},
			{Path: "/opt/tool", Kind: dockerapi.ChangeAdded},
			{Path: "/opt/tool/bin", Kind: dockerapi.ChangeAdded},
			{Path: "/opt/tool/bin/run", Kind: dockerapi.ChangeAdded},
			{Path: "/opt/tool/bin/run2", Kind: dockerapi.ChangeAdded},
			{Path: "/srv", Kind: dockerapi.ChangeModified},
		},
		files: []tar.Header{
			{Name: "opt/", Typeflag: tar.TypeDir, Mode: 0o755},
			{Name: "opt/tool/", Typeflag: tar.TypeDir, Mode: 0o750, Uid: 7},
			{Name: "opt/tool/bin/", Typeflag: tar.TypeDir, Mode: 0o755},
			{Name: "opt/tool/bin/run", Typeflag: tar.TypeReg, Mode: 0o755},
			{Name: "opt/tool/bin/run2", Typeflag: tar.TypeLink, Linkname: "tool/bin/run"},
			{Name: "srv/", Typeflag: tar.TypeDir, Mode: 0o1777, Gid: 50},
			{Name: "srv/from-the-image", Typeflag: tar.TypeReg, Mode: 0o644},
		},
	}
	s := &Store{Local: t.TempDir(), Docker: d}
	if _, err := s.Save(context.Background(), Meta{Home: "h1", HomeID: "u1", Seq: 1, Image: "img"}, "c1", nil); err != nil {
		t.Fatal(err)
	}
	if !reflect.DeepEqual(d.fetched, []string{"/opt/tool", "/srv"}) {
		t.Fatalf("fetched %v", d.fetched)
	}
	gz, _ := os.ReadFile(filepath.Join(s.Local, "h1", archiveFile))
	zr, _ := gzip.NewReader(bytes.NewReader(gz))
	tr := tar.NewReader(zr)
	var got []string
	for {
		h, err := tr.Next()
		if err != nil {
			break
		}
		got = append(got, fmt.Sprintf("%s %o %d:%d %s", h.Name, h.Mode, h.Uid, h.Gid, h.Linkname))
	}
	want := []string{"opt/tool/ 750 7:0 ", "opt/tool/bin/ 755 0:0 ", "opt/tool/bin/run 755 0:0 ", "opt/tool/bin/run2 0 0:0 opt/tool/bin/run", "srv/ 1777 0:50 "}
	if !reflect.DeepEqual(got, want) {
		t.Fatalf("archive has\n%v, want\n%v", got, want)
	}
}
