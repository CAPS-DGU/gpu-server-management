package shaper

import (
	"context"
	"os"
	"path/filepath"
	"strings"
	"testing"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/node"
)

func TestApplyFindsVethAndRunsTC(t *testing.T) {
	root := t.TempDir()
	proc, sys := filepath.Join(root, "proc"), filepath.Join(root, "sys")
	w := func(p, s string) {
		_ = os.MkdirAll(filepath.Dir(p), 0o755)
		_ = os.WriteFile(p, []byte(s), 0o644)
	}
	w(filepath.Join(proc, "4242/root/sys/class/net/eth0/iflink"), "17\n")
	w(filepath.Join(sys, "class/net/eno1/ifindex"), "2\n")
	w(filepath.Join(sys, "class/net/veth9a1b/ifindex"), "17\n")

	var calls []string
	s := NewWith(node.Host{Proc: proc, Sys: sys}, func(_ context.Context, a ...string) error {
		calls = append(calls, strings.Join(a, " "))
		return nil
	})
	iface, err := s.Apply(context.Background(), 4242, 16)
	if err != nil || iface != "veth9a1b" {
		t.Fatalf("%q %v", iface, err)
	}
	if len(calls) != 2 || !strings.HasPrefix(calls[0], "tc qdisc replace dev veth9a1b root tbf rate 16mbit") ||
		!strings.HasPrefix(calls[1], "nsenter -t 4242 -n tc qdisc replace dev eth0 root tbf rate 16mbit") {
		t.Errorf("calls %v", calls)
	}
	if _, err := s.Apply(context.Background(), 1, 0); err != nil {
		t.Errorf("rate 0 should be a no-op: %v", err)
	}
}
