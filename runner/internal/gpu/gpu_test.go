package gpu

import (
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestParseCgroup(t *testing.T) {
	id := strings.Repeat("ab", 32)
	cases := map[string]bool{
		"0::/system.slice/docker-" + id + ".scope\n":       true,
		"12:memory:/docker/" + id + "\n":                   true,
		"0::/user.slice/user-1000.slice/session-3.scope\n": false,
	}
	for in, want := range cases {
		got, ok := ParseCgroup(in)
		if ok != want || (ok && got != id) {
			t.Errorf("ParseCgroup(%q) = %q,%v", in, got, ok)
		}
	}
}

func TestProcContainerID(t *testing.T) {
	root := t.TempDir()
	id := strings.Repeat("0f", 32)
	_ = os.MkdirAll(filepath.Join(root, "42"), 0o755)
	_ = os.WriteFile(filepath.Join(root, "42", "cgroup"), []byte("0::/system.slice/docker-"+id+".scope\n"), 0o644)
	f := ProcContainerID(root)
	if got, ok := f(42); !ok || got != id {
		t.Errorf("got %q %v", got, ok)
	}
	if _, ok := f(43); ok {
		t.Errorf("missing pid should not map")
	}
}
