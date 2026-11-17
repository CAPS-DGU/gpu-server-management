package tunnel

import (
	"context"
	"os/exec"
	"slices"
	"strings"
	"sync/atomic"
	"testing"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/config"
)

func cfg() config.Tunnel {
	c := config.Default().Tunnel
	c.Host, c.User = "ec2.example", "tfx-node"
	return c
}

func TestArgs(t *testing.T) {
	m := New(cfg())
	a := m.Args(Spec{Reverse: true, RemotePort: 50001, LocalPort: 42001})
	s := strings.Join(a, " ")
	for _, want := range []string{"-N", "-F /dev/null", "ExitOnForwardFailure=yes", "StrictHostKeyChecking=yes",
		"-R 127.0.0.1:50001:127.0.0.1:42001", "tfx-node@ec2.example"} {
		if !strings.Contains(s, want) {
			t.Errorf("args missing %q: %s", want, s)
		}
	}
	if a[len(a)-1] != "tfx-node@ec2.example" {
		t.Errorf("destination must be last")
	}
	l := m.Args(Spec{LocalPort: 18443, RemoteHost: "127.0.0.1", RemotePort: 443})
	if !slices.Contains(l, "127.0.0.1:18443:127.0.0.1:443") {
		t.Errorf("local forward args %v", l)
	}
}

func fast(m *Manager) {
	m.UpAfter = 50 * time.Millisecond
	m.MinBackoff = 10 * time.Millisecond
	m.MaxBackoff = 20 * time.Millisecond
}

func TestReconnectAndStop(t *testing.T) {
	m := New(cfg())
	fast(m)
	var runs atomic.Int32
	var downs atomic.Int32
	m.OnDown = func(string, string) { downs.Add(1) }
	m.SetCommand(func(ctx context.Context, _ string, _ ...string) *exec.Cmd {
		n := runs.Add(1)
		if n < 3 {
			return exec.CommandContext(ctx, "sh", "-c", "echo 'remote port forwarding failed' >&2; exit 255")
		}
		return exec.CommandContext(ctx, "sleep", "30")
	})
	m.Ensure("s1", Spec{Reverse: true, RemotePort: 50001, LocalPort: 42001})
	deadline := time.Now().Add(3 * time.Second)
	for {
		st, _ := m.Status("s1")
		if st.Up {
			if st.Restarts != 2 {
				t.Errorf("restarts = %d", st.Restarts)
			}
			break
		}
		if time.Now().After(deadline) {
			t.Fatalf("tunnel never came up: %+v", st)
		}
		time.Sleep(10 * time.Millisecond)
	}
	if downs.Load() != 2 {
		t.Errorf("downs = %d", downs.Load())
	}
	start := time.Now()
	m.Stop("s1")
	if time.Since(start) > 2*time.Second {
		t.Errorf("stop took %v", time.Since(start))
	}
	if _, ok := m.Status("s1"); ok {
		t.Errorf("status after stop")
	}
	if n := runs.Load(); n != 3 {
		t.Errorf("runs after stop = %d", n)
	}
}

func TestEnsureIdempotent(t *testing.T) {
	m := New(cfg())
	fast(m)
	var runs atomic.Int32
	m.SetCommand(func(ctx context.Context, _ string, _ ...string) *exec.Cmd {
		runs.Add(1)
		return exec.CommandContext(ctx, "sleep", "30")
	})
	s := Spec{Reverse: true, RemotePort: 50001, LocalPort: 42001}
	m.Ensure("s1", s)
	m.Ensure("s1", s)
	time.Sleep(100 * time.Millisecond)
	if runs.Load() != 1 {
		t.Errorf("runs = %d", runs.Load())
	}
	m.StopAll()
}
