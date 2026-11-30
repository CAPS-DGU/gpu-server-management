package homes

import (
	"context"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

type call struct {
	name string
	args []string
}

func fakeRunner(calls *[]call, outputs map[string]string) Runner {
	return func(ctx context.Context, name string, args ...string) ([]byte, error) {
		*calls = append(*calls, call{name, args})
		return []byte(outputs[name]), nil
	}
}

func TestValidate(t *testing.T) {
	for _, ok := range []string{"2023111111", "2023111111-llm", "abc"} {
		if err := Validate(ok, 20); err != nil {
			t.Errorf("%s: %v", ok, err)
		}
	}
	for _, bad := range []string{"", "../x", "A", "a/b", "-a", strings.Repeat("a", 46)} {
		if Validate(bad, 20) == nil {
			t.Errorf("%q accepted", bad)
		}
	}
	if Validate("a", 0) == nil || Validate("a", MaxSizeGB+1) == nil {
		t.Error("size bounds")
	}
}

func TestAttachCreatesChecksAndMountsAndGrowsLater(t *testing.T) {
	dir := t.TempDir()
	var calls []call
	m := &Manager{Dir: filepath.Join(dir, "homes"), Run: fakeRunner(&calls, map[string]string{"losetup": "/dev/loop7\n"}),
		Mounts: filepath.Join(dir, "mounts")}
	mp := filepath.Join(dir, "mnt", "inst-1")
	if err := m.Attach(context.Background(), "2023111111", 1, 10005, 10005, mp); err != nil {
		t.Fatal(err)
	}
	st, err := os.Stat(m.Image("2023111111"))
	if err != nil || st.Size() != 1<<30 {
		t.Fatalf("image %v %v", st, err)
	}
	var names []string
	for _, c := range calls {
		names = append(names, c.name)
	}
	if strings.Join(names, ",") != "mkfs.ext4,e2fsck,losetup,dd,mount" {
		t.Fatalf("calls %v", names)
	}
	if !strings.Contains(strings.Join(calls[0].args, " "), "-O mmp") || !strings.Contains(strings.Join(calls[0].args, " "), "root_owner=10005:10005") {
		t.Fatalf("mkfs args %v", calls[0].args)
	}
	if strings.Join(calls[4].args, " ") != "-t ext4 -o nosuid,nodev /dev/loop7 "+mp {
		t.Fatalf("mount args %v", calls[4].args)
	}

	// Second attach with a larger quota: no mkfs, the image grows and is resized.
	calls = nil
	if err := m.Attach(context.Background(), "2023111111", 2, 10005, 10005, mp); err != nil {
		t.Fatal(err)
	}
	names = nil
	for _, c := range calls {
		names = append(names, c.name)
	}
	if strings.Join(names, ",") != "e2fsck,resize2fs,losetup,dd,mount" {
		t.Fatalf("calls %v", names)
	}
	if st, _ := os.Stat(m.Image("2023111111")); st.Size() != 2<<30 {
		t.Fatalf("size %d", st.Size())
	}
	// A smaller quota never shrinks it.
	calls = nil
	_ = m.Attach(context.Background(), "2023111111", 1, 10005, 10005, mp)
	if st, _ := os.Stat(m.Image("2023111111")); st.Size() != 2<<30 || calls[0].name != "e2fsck" || calls[1].name != "losetup" {
		t.Fatalf("size %d calls %v", st.Size(), calls)
	}
}

// Older kernels' CIFS client cannot do direct I/O: the probe read fails and
// the image is attached again with buffered I/O.
func TestAttachFallsBackToBufferedIOWhenDirectReadsFail(t *testing.T) {
	dir := t.TempDir()
	var calls []call
	run := func(ctx context.Context, name string, args ...string) ([]byte, error) {
		calls = append(calls, call{name, args})
		switch name {
		case "losetup":
			if len(args) > 0 && args[0] == "-d" {
				return nil, nil
			}
			return []byte("/dev/loop6\n"), nil
		case "dd":
			return []byte("dd: error reading '/dev/loop6': Input/output error"), os.ErrInvalid
		}
		return nil, nil
	}
	m := &Manager{Dir: filepath.Join(dir, "homes"), Run: run, Mounts: filepath.Join(dir, "mounts")}
	if err := m.Attach(context.Background(), "2026990002-pair", 1, 10002, 10002, filepath.Join(dir, "mnt")); err != nil {
		t.Fatal(err)
	}
	var got []string
	for _, c := range calls[2:] {
		got = append(got, c.name+" "+strings.Join(c.args, " "))
	}
	want := []string{
		"losetup --find --show --direct-io=on " + m.Image("2026990002-pair"),
		"dd if=/dev/loop6 of=/dev/null bs=4096 count=1 status=none",
		"losetup -d /dev/loop6",
		"losetup --find --show --direct-io=off " + m.Image("2026990002-pair"),
		"mount -t ext4 -o nosuid,nodev /dev/loop6 " + filepath.Join(dir, "mnt"),
	}
	if strings.Join(got, "\n") != strings.Join(want, "\n") {
		t.Fatalf("calls:\n%s", strings.Join(got, "\n"))
	}
}

func TestDetachUnmountsOnlyAMountedHome(t *testing.T) {
	dir := t.TempDir()
	mounts := filepath.Join(dir, "mounts")
	mp := filepath.Join(dir, "homes dir", "inst-1")
	os.WriteFile(mounts, []byte("/dev/loop7 "+strings.ReplaceAll(mp, " ", `\040`)+" ext4 rw,nosuid,nodev 0 0\n"), 0o644)
	var calls []call
	m := &Manager{Dir: dir, Run: fakeRunner(&calls, nil), Mounts: mounts}
	if loop, ok := m.Mounted(mp); !ok || loop != "/dev/loop7" {
		t.Fatalf("mounted = %q %v", loop, ok)
	}
	if err := m.Detach(context.Background(), mp); err != nil {
		t.Fatal(err)
	}
	if len(calls) != 2 || calls[0].name != "umount" || calls[1].name != "losetup" || calls[1].args[1] != "/dev/loop7" {
		t.Fatalf("calls %v", calls)
	}
	calls = nil
	if err := m.Detach(context.Background(), filepath.Join(dir, "other")); err != nil || len(calls) != 0 {
		t.Fatalf("detach of an unmounted dir: %v %v", err, calls)
	}
}

func TestDeleteRefusesAnAttachedHome(t *testing.T) {
	dir := t.TempDir()
	var calls []call
	m := &Manager{Dir: dir, Run: fakeRunner(&calls, map[string]string{"losetup": "/dev/loop7: []: (" + dir + "/a.img)\n"})}
	os.WriteFile(m.Image("a"), nil, 0o600)
	if err := m.Delete(context.Background(), "a"); err == nil {
		t.Fatal("deleted an attached home")
	}
	m.Run = fakeRunner(&calls, nil)
	if err := m.Delete(context.Background(), "a"); err != nil {
		t.Fatal(err)
	}
	if _, err := os.Stat(m.Image("a")); !os.IsNotExist(err) {
		t.Fatal("image still there")
	}
	if m.Delete(context.Background(), "../x") == nil {
		t.Fatal("bad name accepted")
	}
}
