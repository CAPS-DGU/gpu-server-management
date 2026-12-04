// Package sysstate keeps what a user changed in the system of an instance
// (packages installed with sudo, edited configuration) across stop and
// start, on the same node and on another one.
//
// A container is always created from its image. At the end of a session the
// changes of its container are packed into one archive: the added and
// modified entries of the container's export, plus the list of deleted
// paths. The next container of the same home gets the archive copied in
// before it starts and the deleted paths removed right after. Only Docker's
// own interfaces are used (changes, export, archive, exec), so Docker's
// storage driver does not matter.
//
// The state of a home is three files in a directory named after the home:
// the archive, the deleted paths and meta.json, which is written last. It
// lives in Local (the node's disk) and, once uploaded, in NAS next to the
// homes. The one made by the later instance (Meta.Seq) is the newer.
package sysstate

import (
	"archive/tar"
	"bytes"
	"compress/gzip"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"os"
	"path"
	"path/filepath"
	"sort"
	"strings"
	"sync"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/dockerapi"
)

const (
	// onNASFile marks a copy on the node as one the NAS has too. A copy
	// without it waits for its upload; a copy with it that the NAS no
	// longer has is stale (the home was deleted or its system reset from
	// another node, or another node saved a newer one) and is dropped.
	onNASFile   = "on_nas"
	metaFile    = "meta.json"
	archiveFile = "system.tar.gz"
	deletedFile = "deleted"
)

// ErrTooLarge: the changes are larger than Store.MaxBytes and were not saved.
var ErrTooLarge = errors.New("system changes are larger than the limit")

// NoteImage is why a saved state was not applied: it was made on another image.
const NoteImage = "image_changed"

// Volatile are paths that are never part of the saved system: scratch
// space, what the kernel and Docker provide, logs and package caches.
var Volatile = []string{
	"/tmp", "/var/tmp", "/run", "/dev", "/proc", "/sys", "/var/log",
	"/var/cache/apt/archives", "/var/lib/apt/lists",
	"/.dockerenv", "/etc/hostname", "/etc/hosts", "/etc/resolv.conf", "/etc/mtab",
}

// Docker is the part of the Docker API the store needs.
type Docker interface {
	Changes(ctx context.Context, id string) ([]dockerapi.Change, error)
	Export(ctx context.Context, id string, w io.Writer) error
	GetArchive(ctx context.Context, id, path string, w io.Writer) error
	PutArchive(ctx context.Context, id, path string, tar io.Reader) error
	Exec(ctx context.Context, id, user string, cmd []string) (int, error)
}

// Meta describes one saved state.
type Meta struct {
	Home string `json:"home"`
	// HomeID is the identity of the home's disk image (homes.Manager.ID). A
	// state with another one belongs to an earlier home of the same name.
	HomeID string `json:"homeId,omitempty"`
	// Seq orders the states of a home: the number of the backend instance
	// that produced it. A higher one is newer.
	Seq     int64     `json:"seq"`
	Image   string    `json:"image"`
	ImageID string    `json:"imageId,omitempty"`
	SavedAt time.Time `json:"savedAt"`
	// Entries and Deleted count added or modified and deleted paths; Bytes
	// is the content before compression, ArchiveBytes the archive.
	Entries      int   `json:"entries"`
	Deleted      int   `json:"deleted"`
	Bytes        int64 `json:"bytes"`
	ArchiveBytes int64 `json:"archiveBytes"`
}

// Empty: the container had no changes, so there is nothing to apply.
func (m Meta) Empty() bool { return m.Entries == 0 && m.Deleted == 0 }

func (m Meta) newerThan(o *Meta) bool {
	if o == nil {
		return true
	}
	if m.Seq != o.Seq {
		return m.Seq > o.Seq
	}
	return m.SavedAt.After(o.SavedAt)
}

// Store saves and restores system states. NAS may be empty: the state then
// stays on this node.
type Store struct {
	Local    string
	NAS      string
	MaxBytes int64
	Docker   Docker
	Now      func() time.Time
	// KeepLocal says whether the node has room to keep an uploaded state
	// as well (a start on the same node is then faster). Nil keeps it.
	KeepLocal func() bool
	// Ready says whether the NAS can be used: an error when its share is
	// not mounted, so nothing is written into the empty mount point and a
	// missing state is not taken for a deleted one. Nil: always.
	Ready func() error
	// PathLimit: up to this many changed paths are fetched one by one,
	// which takes time in proportion to the changes; above it the whole
	// file system is streamed once and the changes are picked out, which
	// takes the same time whatever changed (over a minute on a slow node).
	// 0 = 300, negative = always stream.
	PathLimit int

	mu     sync.Mutex
	locks  map[string]*sync.Mutex
	saving int
}

func (s *Store) lock(home string) func() {
	s.mu.Lock()
	if s.locks == nil {
		s.locks = map[string]*sync.Mutex{}
	}
	l, ok := s.locks[home]
	if !ok {
		l = &sync.Mutex{}
		s.locks[home] = l
	}
	s.mu.Unlock()
	l.Lock()
	return l.Unlock
}

func (s *Store) ready() error {
	if s.Ready != nil {
		return s.Ready()
	}
	return nil
}

func marked(dir string) bool {
	_, err := os.Stat(filepath.Join(dir, onNASFile))
	return err == nil
}

func mark(dir string) { _ = os.WriteFile(filepath.Join(dir, onNASFile), nil, 0o600) }

// same: two metas describe the same saved state.
func same(a, b *Meta) bool {
	return a != nil && b != nil && a.HomeID == b.HomeID && a.Seq == b.Seq && a.SavedAt.Equal(b.SavedAt)
}

func (s *Store) now() time.Time {
	if s.Now != nil {
		return s.Now()
	}
	return time.Now()
}

// Save packs the changes of a stopped container as the system state of
// m.Home (Home, Seq, Image and ImageID are given). skip lists paths that do
// not belong to the system, such as the container's mount points; Volatile
// is always skipped. The previous state is replaced only by a complete one;
// on ErrTooLarge it is left as it was.
func (s *Store) Save(ctx context.Context, m Meta, containerID string, skip []string) (Meta, error) {
	if err := checkName(m.Home); err != nil {
		return m, err
	}
	s.mu.Lock()
	s.saving++
	s.mu.Unlock()
	defer func() {
		s.mu.Lock()
		s.saving--
		s.mu.Unlock()
	}()
	defer s.lock(m.Home)()

	changes, err := s.Docker.Changes(ctx, containerID)
	if err != nil {
		return m, fmt.Errorf("list changes: %w", err)
	}
	skip = append(append([]string{}, Volatile...), skip...)
	keep, added, deleted := split(changes, skip)
	dir := filepath.Join(s.Local, m.Home)
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return m, err
	}
	tmp := filepath.Join(dir, archiveFile+".tmp")
	defer os.Remove(tmp)
	var nas *side
	if len(keep) > 0 {
		// The archive goes to the NAS while it is packed: a large system is
		// there when the packing ends, not a second pass later.
		nas = s.openSide(m)
		m.Entries, m.Bytes, err = s.packTo(ctx, containerID, keep, added, skip, tmp, nas)
		if err != nil {
			nas.close(false)
			return m, err
		}
		if st, err := os.Stat(tmp); err == nil {
			m.ArchiveBytes = st.Size()
		}
	}
	m.Deleted = len(deleted)
	m.SavedAt = s.now().UTC()

	// meta.json goes first and comes back last, so a half-written state is
	// never taken for a complete one.
	if err := os.Remove(filepath.Join(dir, metaFile)); err != nil && !os.IsNotExist(err) {
		return m, err
	}
	if err := os.Remove(filepath.Join(dir, onNASFile)); err != nil && !os.IsNotExist(err) {
		return m, err
	}
	if m.Entries > 0 {
		if err := os.Rename(tmp, filepath.Join(dir, archiveFile)); err != nil {
			return m, err
		}
	} else if err := os.Remove(filepath.Join(dir, archiveFile)); err != nil && !os.IsNotExist(err) {
		return m, err
	}
	list := []byte(strings.Join(deleted, "\x00"))
	if err := writeFile(filepath.Join(dir, deletedFile), list); err != nil {
		nas.close(false)
		return m, err
	}
	if err := writeMeta(dir, m); err != nil {
		nas.close(false)
		return m, err
	}
	if nas.close(true) {
		// Complete the state on the NAS. If that fails it has none, and
		// Upload copies this one later.
		to := filepath.Dir(nas.tmp)
		if err := os.Remove(filepath.Join(to, metaFile)); err == nil || os.IsNotExist(err) {
			if os.Rename(nas.tmp, filepath.Join(to, archiveFile)) == nil && writeFile(filepath.Join(to, deletedFile), list) == nil &&
				writeMeta(to, m) == nil {
				mark(dir)
			}
		}
	}
	return m, nil
}

// side is the copy of an archive that is written to the NAS during packing.
// An error only ends the side copy, never the packing.
type side struct {
	f   *os.File
	tmp string
	err error
}

// openSide returns nil when there is no NAS, when the NAS has a newer state
// of this home, or when the file cannot be created.
func (s *Store) openSide(m Meta) *side {
	if s.NAS == "" || s.ready() != nil {
		return nil
	}
	dir := filepath.Join(s.NAS, m.Home)
	if remote := readMeta(dir); remote != nil && remote.HomeID == m.HomeID && remote.Seq > m.Seq {
		return nil
	}
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return nil
	}
	tmp := filepath.Join(dir, archiveFile+".tmp")
	f, err := os.OpenFile(tmp, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, 0o600)
	if err != nil {
		return nil
	}
	return &side{f: f, tmp: tmp}
}

func (w *side) Write(p []byte) (int, error) {
	if w.err == nil {
		_, w.err = w.f.Write(p)
	}
	return len(p), nil
}

// close ends the side copy and says whether it is complete; keep false, or
// an error on the way, removes it.
func (w *side) close(keep bool) bool {
	if w == nil {
		return false
	}
	if w.err == nil {
		w.err = w.f.Sync()
	}
	if err := w.f.Close(); w.err == nil {
		w.err = err
	}
	if !keep || w.err != nil {
		os.Remove(w.tmp)
		return false
	}
	return true
}

func (s *Store) packTo(ctx context.Context, containerID string, keep, added map[string]bool, skip []string, file string, nas *side) (int, int64, error) {
	f, err := os.OpenFile(file, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, 0o600)
	if err != nil {
		return 0, 0, err
	}
	defer f.Close()
	var out io.Writer = f
	if nas != nil {
		out = io.MultiWriter(f, nas)
	}
	ctx, cancel := context.WithCancel(ctx)
	defer cancel()
	p, err := newPacker(out, s.MaxBytes)
	if err != nil {
		return 0, 0, err
	}
	limit := s.PathLimit
	if limit == 0 {
		limit = 300
	}
	if list := roots(keep, added); len(list) <= limit {
		err = s.packPaths(ctx, containerID, list, skip, p)
	} else {
		err = s.packExport(ctx, containerID, keep, p)
	}
	if err == nil {
		err = p.close()
	}
	if err != nil {
		return p.entries, p.size, err
	}
	return p.entries, p.size, f.Sync()
}

// split turns a change list into the paths to keep (added and modified;
// added also lists the added ones) and the paths that were deleted, without
// what is under skip.
func split(changes []dockerapi.Change, skip []string) (keep, added map[string]bool, deleted []string) {
	keep, added = map[string]bool{}, map[string]bool{}
	for _, c := range changes {
		p := path.Clean("/" + c.Path)
		if p == "/" || under(p, skip) {
			continue
		}
		switch c.Kind {
		case dockerapi.ChangeDeleted:
			deleted = append(deleted, p)
		case dockerapi.ChangeAdded:
			keep[p], added[p] = true, true
		default:
			keep[p] = true
		}
	}
	sort.Strings(deleted)
	return keep, added, deleted
}

func under(p string, roots []string) bool {
	for _, r := range roots {
		if p == r || strings.HasPrefix(p, strings.TrimSuffix(r, "/")+"/") {
			return true
		}
	}
	return false
}

// root is one path to fetch from the container. whole: an added path, taken
// with everything below it. Otherwise a modified one, taken as the single
// entry it is (a file with its content, a directory with its attributes).
type root struct {
	path  string
	whole bool
}

// roots reduces the paths to keep to the ones to fetch: each added path that
// is not inside another added one, and each modified path with nothing
// changed below it. A modified directory with changes below it is skipped:
// it is in the image, and only its time stamp moved.
func roots(keep, added map[string]bool) []root {
	parent := map[string]bool{}
	for p := range keep {
		parent[path.Dir(p)] = true
	}
	var out []root
	for p := range keep {
		switch {
		case added[p]:
			if !added[path.Dir(p)] {
				out = append(out, root{p, true})
			}
		case !parent[p]:
			out = append(out, root{p, false})
		}
	}
	sort.Slice(out, func(i, j int) bool { return out[i].path < out[j].path })
	return out
}

// packer writes the archive of a state and watches its size.
type packer struct {
	gz      *gzip.Writer
	tw      *tar.Writer
	max     int64
	entries int
	size    int64
}

func newPacker(w io.Writer, max int64) (*packer, error) {
	gz, err := gzip.NewWriterLevel(w, gzip.BestSpeed)
	if err != nil {
		return nil, err
	}
	return &packer{gz: gz, tw: tar.NewWriter(gz), max: max}, nil
}

func (p *packer) add(h *tar.Header, body io.Reader) error {
	if p.size += h.Size; p.max > 0 && p.size > p.max {
		return ErrTooLarge
	}
	if err := p.tw.WriteHeader(h); err != nil {
		return fmt.Errorf("pack %s: %w", h.Name, err)
	}
	if h.Typeflag == tar.TypeReg {
		if _, err := io.Copy(p.tw, body); err != nil {
			return fmt.Errorf("pack %s: %w", h.Name, err)
		}
	}
	p.entries++
	return nil
}

func (p *packer) close() error {
	if err := p.tw.Close(); err != nil {
		return err
	}
	return p.gz.Close()
}

// packExport streams the whole file system of the container and keeps the
// entries in keep.
func (s *Store) packExport(ctx context.Context, containerID string, keep map[string]bool, p *packer) error {
	pr, pw := io.Pipe()
	go func() { pw.CloseWithError(s.Docker.Export(ctx, containerID, pw)) }()
	err := func() error {
		tr := tar.NewReader(pr)
		for {
			h, err := tr.Next()
			if err == io.EOF {
				return nil
			}
			if err != nil {
				return fmt.Errorf("read export: %w", err)
			}
			if !keep[path.Clean("/"+h.Name)] {
				continue
			}
			if err := p.add(h, tr); err != nil {
				return err
			}
		}
	}()
	// Stops the export when packing gave up early.
	pr.CloseWithError(err)
	return err
}

// errEnough ends the stream of a root when its first entry was all that
// was wanted.
var errEnough = errors.New("enough")

// packPaths fetches the roots one by one. Docker names the entries of each
// fetch relative to the parent of its path; they are stored relative to /.
func (s *Store) packPaths(ctx context.Context, containerID string, list []root, skip []string, p *packer) error {
	for _, r := range list {
		pr, pw := io.Pipe()
		go func() { pw.CloseWithError(s.Docker.GetArchive(ctx, containerID, r.path, pw)) }()
		base := path.Dir(r.path)
		err := func() error {
			tr := tar.NewReader(pr)
			for {
				h, err := tr.Next()
				if err == io.EOF {
					return nil
				}
				if err != nil {
					return fmt.Errorf("read %s: %w", r.path, err)
				}
				full := path.Join(base, h.Name)
				if under(full, skip) {
					continue
				}
				h.Name = strings.TrimPrefix(full, "/")
				if h.Typeflag == tar.TypeDir {
					h.Name += "/"
				}
				if h.Typeflag == tar.TypeLink {
					h.Linkname = strings.TrimPrefix(path.Join(base, h.Linkname), "/")
				}
				if err := p.add(h, tr); err != nil {
					return err
				}
				if !r.whole {
					return errEnough
				}
			}
		}()
		pr.CloseWithError(err)
		if err != nil && err != errEnough {
			return err
		}
	}
	return nil
}

// Restored is a state that was copied into a container, with the paths
// that are still to be removed once the container runs (Deletions).
type Restored struct {
	Meta
	DeletedPaths []string
}

// Restore copies the saved state of home into a container that is created
// but not started. It returns the state it applied; nil with NoteImage when
// the state was made on another image, nil with "" when there is none.
func (s *Store) Restore(ctx context.Context, home, homeID, image, imageID, containerID string) (*Restored, string, error) {
	if err := checkName(home); err != nil {
		return nil, "", err
	}
	defer s.lock(home)()
	s.dropForeign(home, homeID)
	m, onNAS, err := s.fetch(ctx, home)
	if err != nil || m == nil || m.Empty() {
		return nil, "", err
	}
	if !sameImage(m, image, imageID) {
		return nil, NoteImage, nil
	}
	dir := filepath.Join(s.Local, home)
	out := &Restored{Meta: *m}
	if b, err := os.ReadFile(filepath.Join(dir, deletedFile)); err == nil && len(b) > 0 {
		out.DeletedPaths = strings.Split(string(b), "\x00")
	}
	if m.Entries > 0 {
		f, err := os.Open(filepath.Join(dir, archiveFile))
		if err != nil {
			return nil, "", err
		}
		defer f.Close()
		if err := s.Docker.PutArchive(ctx, containerID, "/", f); err != nil {
			return nil, "", fmt.Errorf("copy saved system into the container: %w", err)
		}
	}
	if onNAS && s.KeepLocal != nil && !s.KeepLocal() {
		// The NAS has the same state and this node is short of disk.
		_ = removeState(dir)
	}
	return out, "", nil
}

// dropForeign removes states of home that were saved for another disk image
// of that name: the home was deleted and the name is in use again, perhaps
// by another person.
func (s *Store) dropForeign(home, homeID string) {
	dirs := []string{filepath.Join(s.Local, home)}
	if s.NAS != "" && s.ready() == nil {
		dirs = append(dirs, filepath.Join(s.NAS, home))
	}
	for _, d := range dirs {
		if m := readMeta(d); m != nil && m.HomeID != homeID {
			_ = removeState(d)
		}
	}
}

func sameImage(m *Meta, image, imageID string) bool {
	if m.ImageID != "" && imageID != "" {
		return m.ImageID == imageID
	}
	return m.Image == image
}

// Deletions removes, in the running container, the paths a restored state
// had deleted (Restored.DeletedPaths).
func (s *Store) Deletions(ctx context.Context, containerID string, paths []string) error {
	const batch = 200
	for i := 0; i < len(paths); i += batch {
		cmd := append([]string{"rm", "-rf", "--"}, paths[i:min(i+batch, len(paths))]...)
		code, err := s.Docker.Exec(ctx, containerID, "0", cmd)
		if err != nil {
			return err
		}
		if code != 0 {
			return fmt.Errorf("removing deleted paths ended with %d", code)
		}
	}
	return nil
}

// fetch makes the newest state of home present in Local and returns it;
// nil when there is none. onNAS says the NAS holds that same state.
func (s *Store) fetch(ctx context.Context, home string) (m *Meta, onNAS bool, err error) {
	dir := filepath.Join(s.Local, home)
	local := readMeta(dir)
	if s.NAS == "" {
		return local, false, nil
	}
	if err := s.ready(); err != nil {
		return nil, false, fmt.Errorf("saved systems on the NAS: %w", err)
	}
	remote := readMeta(filepath.Join(s.NAS, home))
	if local != nil && marked(dir) && !same(local, remote) {
		// A copy of what the NAS no longer has (see onNASFile).
		if err := removeState(dir); err != nil {
			return nil, false, err
		}
		local = nil
	}
	if remote == nil || !remote.newerThan(local) {
		return local, same(local, remote), nil
	}
	if err := copyState(ctx, filepath.Join(s.NAS, home), dir, *remote); err != nil {
		return nil, false, fmt.Errorf("fetch saved system from the NAS: %w", err)
	}
	mark(dir)
	return remote, true, nil
}

// Pending lists the local states that are not on the NAS yet, oldest first.
func (s *Store) Pending() []Meta {
	if s.NAS == "" {
		return nil
	}
	var out []Meta
	for _, m := range s.List() {
		if !marked(filepath.Join(s.Local, m.Home)) {
			out = append(out, m)
		}
	}
	sort.Slice(out, func(i, j int) bool { return out[i].SavedAt.Before(out[j].SavedAt) })
	return out
}

// List returns the states on this node.
func (s *Store) List() []Meta {
	entries, err := os.ReadDir(s.Local)
	if err != nil {
		return nil
	}
	var out []Meta
	for _, e := range entries {
		if !e.IsDir() {
			continue
		}
		if m := readMeta(filepath.Join(s.Local, e.Name())); m != nil {
			out = append(out, *m)
		}
	}
	return out
}

// Busy: a state is being packed or waits for its upload. The node should
// not restart for an update meanwhile.
func (s *Store) Busy() bool {
	s.mu.Lock()
	saving := s.saving
	s.mu.Unlock()
	return saving > 0 || len(s.Pending()) > 0
}

// Upload copies the local state of home to the NAS. A state on the NAS
// that is newer wins: the local one is then stale and is dropped.
func (s *Store) Upload(ctx context.Context, home string) error {
	if s.NAS == "" {
		return nil
	}
	if err := checkName(home); err != nil {
		return err
	}
	defer s.lock(home)()
	dir := filepath.Join(s.Local, home)
	local := readMeta(dir)
	if local == nil {
		return nil
	}
	if err := s.ready(); err != nil {
		return fmt.Errorf("upload saved system to the NAS: %w", err)
	}
	if remote := readMeta(filepath.Join(s.NAS, home)); remote != nil && !local.newerThan(remote) {
		if !same(local, remote) || (s.KeepLocal != nil && !s.KeepLocal()) {
			return removeState(dir)
		}
		mark(dir)
		return nil
	}
	if err := os.MkdirAll(filepath.Join(s.NAS, home), 0o700); err != nil {
		return err
	}
	if err := copyState(ctx, dir, filepath.Join(s.NAS, home), *local); err != nil {
		return fmt.Errorf("upload saved system to the NAS: %w", err)
	}
	if s.KeepLocal != nil && !s.KeepLocal() {
		return removeState(dir)
	}
	mark(dir)
	return nil
}

// Trim drops copies on the node that are no longer wanted: stale ones (the
// NAS has no such state any more, see onNASFile) and, on a node short of
// disk (KeepLocal false), the ones the NAS has, oldest first, until there is
// room. Copies that wait for their upload always stay.
func (s *Store) Trim() {
	if s.NAS == "" || s.ready() != nil {
		return
	}
	list := s.List()
	sort.Slice(list, func(i, j int) bool { return list[i].SavedAt.Before(list[j].SavedAt) })
	for _, m := range list {
		func() {
			defer s.lock(m.Home)()
			dir := filepath.Join(s.Local, m.Home)
			local := readMeta(dir)
			if local == nil || !marked(dir) {
				return
			}
			if !same(local, readMeta(filepath.Join(s.NAS, m.Home))) || (s.KeepLocal != nil && !s.KeepLocal()) {
				_ = removeState(dir)
			}
		}()
	}
}

// Delete removes the state of home from this node and from the NAS.
func (s *Store) Delete(home string) error {
	if err := checkName(home); err != nil {
		return err
	}
	defer s.lock(home)()
	err := removeState(filepath.Join(s.Local, home))
	if s.NAS != "" {
		if rerr := s.ready(); rerr != nil {
			return errors.Join(err, fmt.Errorf("delete saved system on the NAS: %w", rerr))
		}
		err = errors.Join(err, removeState(filepath.Join(s.NAS, home)))
	}
	return err
}

// checkName refuses a home name that would leave the store's directories.
func checkName(home string) error {
	if home == "" || home == "." || home == ".." || strings.ContainsAny(home, "/\\\x00") {
		return fmt.Errorf("invalid home name %q", home)
	}
	return nil
}

// removeState removes the files of one state and its directory, and
// nothing else that may be in there.
func removeState(dir string) error {
	var errs error
	for _, n := range []string{metaFile, onNASFile, archiveFile, archiveFile + ".tmp", deletedFile, deletedFile + ".tmp", metaFile + ".tmp"} {
		if err := os.Remove(filepath.Join(dir, n)); err != nil && !os.IsNotExist(err) {
			errs = errors.Join(errs, err)
		}
	}
	if err := os.Remove(dir); err != nil && !os.IsNotExist(err) {
		errs = errors.Join(errs, err)
	}
	return errs
}

func readMeta(dir string) *Meta {
	b, err := os.ReadFile(filepath.Join(dir, metaFile))
	if err != nil {
		return nil
	}
	var m Meta
	if json.Unmarshal(b, &m) != nil || m.Home == "" {
		return nil
	}
	return &m
}

func writeMeta(dir string, m Meta) error {
	b, err := json.MarshalIndent(m, "", "  ")
	if err != nil {
		return err
	}
	return writeFile(filepath.Join(dir, metaFile), b)
}

func writeFile(name string, b []byte) error {
	return copyTo(context.Background(), bytes.NewReader(b), name)
}

// copyState copies a complete state from one directory to another; the
// destination's meta.json is removed first and written last.
func copyState(ctx context.Context, from, to string, m Meta) error {
	if err := os.MkdirAll(to, 0o700); err != nil {
		return err
	}
	if err := os.Remove(filepath.Join(to, metaFile)); err != nil && !os.IsNotExist(err) {
		return err
	}
	for _, n := range []string{archiveFile, deletedFile} {
		src, err := os.Open(filepath.Join(from, n))
		if os.IsNotExist(err) {
			if err := os.Remove(filepath.Join(to, n)); err != nil && !os.IsNotExist(err) {
				return err
			}
			continue
		}
		if err != nil {
			return err
		}
		err = copyTo(ctx, src, filepath.Join(to, n))
		src.Close()
		if err != nil {
			return err
		}
	}
	return writeMeta(to, m)
}

// copyTo writes r to name through a temporary file, so name is either the
// old content or the complete new one.
func copyTo(ctx context.Context, r io.Reader, name string) error {
	tmp := name + ".tmp"
	f, err := os.OpenFile(tmp, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, 0o600)
	if err != nil {
		return err
	}
	_, err = io.Copy(f, &ctxReader{ctx, r})
	if err == nil {
		err = f.Sync()
	}
	if cerr := f.Close(); err == nil {
		err = cerr
	}
	if err != nil {
		os.Remove(tmp)
		return err
	}
	return os.Rename(tmp, name)
}

// ctxReader stops a long copy when its context ends.
type ctxReader struct {
	ctx context.Context
	r   io.Reader
}

func (c *ctxReader) Read(p []byte) (int, error) {
	if err := c.ctx.Err(); err != nil {
		return 0, err
	}
	return c.r.Read(p)
}
