// Package homes keeps users' home directories on the NAS as one ext4 disk
// image per home (<storage.root>/<homes_dir>/<name>.img), loop-mounted on
// the node while an instance runs.
//
// Why an image and not a plain SMB directory: the NAS is mounted with one
// SMB account, so on the NAS every file has the same owner and the NAS's
// per-account quota cannot separate users. Inside an ext4 image files keep
// the user's uid, and the image size is a hard quota. The image is created
// with multi-mount protection (-O mmp): the kernel refuses to mount it while
// another node has it mounted, and a crashed node stops refreshing the MMP
// block so the next mount succeeds after the MMP interval.
package homes

import (
	"bufio"
	"context"
	"errors"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"strconv"
	"strings"
	"syscall"
	"time"
)

// NameRe is the home name: the backend's SSH username (studentNo or
// studentNo-name). It is also a file name on the NAS.
var NameRe = regexp.MustCompile(`^[a-z0-9][a-z0-9-]{0,44}$`)

const (
	MaxSizeGB = 2048
	gib       = int64(1) << 30
)

// Runner runs a system command; replaced in tests.
type Runner func(ctx context.Context, name string, args ...string) ([]byte, error)

func execRun(ctx context.Context, name string, args ...string) ([]byte, error) {
	out, err := exec.CommandContext(ctx, name, args...).CombinedOutput()
	if err != nil {
		return out, fmt.Errorf("%s %s: %w: %s", name, strings.Join(args, " "), err, strings.TrimSpace(string(out)))
	}
	return out, nil
}

type Manager struct {
	// Dir holds the images: <storage.root>/<homes_dir>.
	Dir string
	Run Runner
	// Mounts is the mount table to read (/proc/self/mounts).
	Mounts string
}

func New(dir string) *Manager { return &Manager{Dir: dir, Run: execRun, Mounts: "/proc/self/mounts"} }

func (m *Manager) Image(name string) string { return filepath.Join(m.Dir, name+".img") }

func Validate(name string, sizeGB int) error {
	if !NameRe.MatchString(name) {
		return fmt.Errorf("home name %q: want [a-z0-9-], ≤45 chars", name)
	}
	if sizeGB < 1 || sizeGB > MaxSizeGB {
		return fmt.Errorf("home size %d GB outside 1..%d", sizeGB, MaxSizeGB)
	}
	return nil
}

// Attach makes sure the image exists with at least sizeGB, checks it, and
// mounts it on mountpoint (nosuid,nodev). New images belong to uid:gid.
func (m *Manager) Attach(ctx context.Context, name string, sizeGB, uid, gid int, mountpoint string) error {
	if err := Validate(name, sizeGB); err != nil {
		return err
	}
	if err := os.MkdirAll(m.Dir, 0o700); err != nil {
		return err
	}
	img := m.Image(name)
	want := int64(sizeGB) * gib
	grew := false
	f, err := os.OpenFile(img, os.O_RDWR|os.O_CREATE|os.O_EXCL, 0o600)
	switch {
	case err == nil:
		terr := f.Truncate(want)
		f.Close()
		if terr != nil {
			os.Remove(img)
			return terr
		}
		if _, err := m.Run(ctx, "mkfs.ext4", "-q", "-F", "-m", "0", "-O", "mmp", "-L", "home",
			"-E", fmt.Sprintf("root_owner=%d:%d,lazy_itable_init=1,lazy_journal_init=1", uid, gid), img); err != nil {
			os.Remove(img)
			return err
		}
	case errors.Is(err, os.ErrExist):
		st, err := os.Stat(img)
		if err != nil {
			return err
		}
		if st.Size() < want {
			if err := os.Truncate(img, want); err != nil {
				return err
			}
			grew = true
		}
	default:
		return err
	}
	// e2fsck: 0 clean, 1 errors fixed; 2+ means reboot needed or not fixed,
	// 8 includes "in use elsewhere" (MMP). With MMP it also refuses an image
	// another node has mounted.
	if out, err := m.Run(ctx, "e2fsck", "-p", img); err != nil {
		var ee *exec.ExitError
		if !errors.As(err, &ee) || ee.ExitCode() != 1 {
			return fmt.Errorf("check home %s: %w", name, errWithOut(err, out))
		}
	}
	if grew {
		if _, err := m.Run(ctx, "resize2fs", img); err != nil {
			return fmt.Errorf("grow home %s: %w", name, err)
		}
	}
	loop, err := m.attachLoop(ctx, img)
	if err != nil {
		return err
	}
	if err := os.MkdirAll(mountpoint, 0o700); err != nil {
		m.Run(context.WithoutCancel(ctx), "losetup", "-d", loop)
		return err
	}
	if _, err := m.Run(ctx, "mount", "-t", "ext4", "-o", "nosuid,nodev", loop, mountpoint); err != nil {
		m.Run(context.WithoutCancel(ctx), "losetup", "-d", loop)
		return fmt.Errorf("mount home %s: %w", name, err)
	}
	return nil
}

// attachLoop puts the image on a loop device. Direct I/O first: the loop
// device writes straight to the SMB file instead of through its page cache;
// measured on gpu1 (kernel 6.8) it is faster (line rate) and avoids the CIFS
// cache invalidation errors seen right after a detach. Older kernels' CIFS
// client (5.15 on the A6000 server) fails every direct read, so the first block
// is read back and, if that fails, the image is attached with buffered I/O.
func (m *Manager) attachLoop(ctx context.Context, img string) (string, error) {
	out, err := m.Run(ctx, "losetup", "--find", "--show", "--direct-io=on", img)
	if err != nil {
		return "", err
	}
	loop := strings.TrimSpace(string(out))
	if _, err := m.Run(ctx, "dd", "if="+loop, "of=/dev/null", "bs=4096", "count=1", "status=none"); err == nil {
		return loop, nil
	}
	m.Run(context.WithoutCancel(ctx), "losetup", "-d", loop)
	out, err = m.Run(ctx, "losetup", "--find", "--show", "--direct-io=off", img)
	if err != nil {
		return "", err
	}
	return strings.TrimSpace(string(out)), nil
}

func errWithOut(err error, out []byte) error {
	if len(out) == 0 {
		return err
	}
	return fmt.Errorf("%w: %s", err, strings.TrimSpace(string(out)))
}

// Mounted reports whether a loop-mounted home is on mountpoint, and its
// loop device.
func (m *Manager) Mounted(mountpoint string) (loop string, ok bool) {
	f, err := os.Open(m.Mounts)
	if err != nil {
		return "", false
	}
	defer f.Close()
	clean := filepath.Clean(mountpoint)
	sc := bufio.NewScanner(f)
	for sc.Scan() {
		fields := strings.Fields(sc.Text())
		if len(fields) >= 2 && unescape(fields[1]) == clean {
			return fields[0], true
		}
	}
	return "", false
}

// unescape decodes the octal escapes of /proc/mounts (\040 for a space).
func unescape(s string) string {
	if !strings.Contains(s, `\`) {
		return s
	}
	var b strings.Builder
	for i := 0; i < len(s); i++ {
		if s[i] == '\\' && i+3 < len(s) {
			if v, err := strconv.ParseUint(s[i+1:i+4], 8, 8); err == nil {
				b.WriteByte(byte(v))
				i += 3
				continue
			}
		}
		b.WriteByte(s[i])
	}
	return b.String()
}

// Detach unmounts the home on mountpoint and frees its loop device. It does
// not fall back to a lazy unmount: a home that is still busy stays mounted
// (and is never deleted) rather than being released behind a live process.
func (m *Manager) Detach(ctx context.Context, mountpoint string) error {
	loop, ok := m.Mounted(mountpoint)
	if !ok {
		return nil
	}
	var err error
	for i := 0; i < 5; i++ {
		if _, err = m.Run(ctx, "umount", mountpoint); err == nil {
			break
		}
		select {
		case <-ctx.Done():
			return ctx.Err()
		case <-time.After(time.Second):
		}
	}
	if err != nil {
		return err
	}
	if strings.HasPrefix(loop, "/dev/loop") {
		if _, err := m.Run(ctx, "losetup", "-d", loop); err != nil {
			return err
		}
	}
	return nil
}

// Usage returns used and total MiB of the file system on mountpoint.
func Usage(mountpoint string) (usedMiB, totalMiB int64, err error) {
	var st syscall.Statfs_t
	if err := syscall.Statfs(mountpoint, &st); err != nil {
		return 0, 0, err
	}
	bs := int64(st.Bsize)
	total := int64(st.Blocks) * bs
	free := int64(st.Bfree) * bs
	return (total - free) >> 20, total >> 20, nil
}

// ID returns the identity of a home's disk image: the UUID of its ext4 file
// system, which mkfs chooses at random. A home deleted and created again
// under the same name has another one, so what was saved for the old home
// (the system of its instance) is never taken for the new one's.
func (m *Manager) ID(name string) (string, error) {
	if !NameRe.MatchString(name) {
		return "", fmt.Errorf("home name %q", name)
	}
	f, err := os.Open(m.Image(name))
	if err != nil {
		return "", err
	}
	defer f.Close()
	// The superblock starts at byte 1024; magic at +0x38, UUID at +0x68.
	sb := make([]byte, 0x78)
	if _, err := f.ReadAt(sb, 1024); err != nil {
		return "", fmt.Errorf("read superblock of home %s: %w", name, err)
	}
	if sb[0x38] != 0x53 || sb[0x39] != 0xEF {
		return "", fmt.Errorf("home %s is not an ext4 image", name)
	}
	u := sb[0x68:0x78]
	return fmt.Sprintf("%x-%x-%x-%x-%x", u[0:4], u[4:6], u[6:8], u[8:10], u[10:16]), nil
}

// Delete removes a home image that is not attached on this node. The
// backend asks for it only when no active instance uses the home.
func (m *Manager) Delete(ctx context.Context, name string) error {
	if !NameRe.MatchString(name) {
		return fmt.Errorf("home name %q", name)
	}
	img := m.Image(name)
	if out, err := m.Run(ctx, "losetup", "-j", img); err == nil && strings.TrimSpace(string(out)) != "" {
		return fmt.Errorf("home %s is attached on this node", name)
	}
	if err := os.Remove(img); err != nil && !errors.Is(err, os.ErrNotExist) {
		return err
	}
	return nil
}
