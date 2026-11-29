// Package tunnel supervises one `ssh -N -R` process per session (and an
// optional `-L` control forward). A dropped tunnel is reconnected with
// backoff; a dropped tunnel never stops the session itself.
package tunnel

import (
	"context"
	"fmt"
	"io"
	"os/exec"
	"strings"
	"sync"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/config"
)

type Status struct {
	Up        bool
	Restarts  int
	LastError string
	Since     time.Time
}

// Spec is the forwarding a tunnel provides.
type Spec struct {
	// Remote: -R bind:RemotePort:127.0.0.1:LocalPort
	// Local:  -L 127.0.0.1:LocalPort:RemoteHost:RemotePort
	Reverse    bool
	RemotePort int
	LocalPort  int
	RemoteHost string
}

type CommandFunc func(ctx context.Context, name string, args ...string) *exec.Cmd

type Manager struct {
	cfg     config.Tunnel
	command CommandFunc
	// UpAfter is how long ssh must stay alive before the tunnel counts as
	// up. With ExitOnForwardFailure=yes a failed -R makes ssh exit early.
	UpAfter    time.Duration
	MinBackoff time.Duration
	MaxBackoff time.Duration
	// StableAfter resets the backoff once a connection lasted this long.
	StableAfter time.Duration
	OnDown      func(id string, err string)

	mu sync.Mutex
	t  map[string]*entry
}

type entry struct {
	spec   Spec
	cancel context.CancelFunc
	done   chan struct{}
	st     Status
}

func New(cfg config.Tunnel) *Manager {
	return &Manager{
		cfg:         cfg,
		command:     exec.CommandContext,
		UpAfter:     3 * time.Second,
		MinBackoff:  1 * time.Second,
		MaxBackoff:  30 * time.Second,
		StableAfter: 60 * time.Second,
		t:           map[string]*entry{},
	}
}

func (m *Manager) SetCommand(f CommandFunc) { m.command = f }

// Args builds the ssh command line. The user's ~/.ssh/config is ignored
// (-F /dev/null) so a shared account's settings cannot change behaviour.
func (m *Manager) Args(s Spec) []string {
	c := m.cfg
	a := []string{
		"-N", "-T", "-F", "/dev/null",
		"-o", "BatchMode=yes",
		"-o", "ExitOnForwardFailure=yes",
		"-o", fmt.Sprintf("ServerAliveInterval=%d", c.AliveInterval),
		"-o", "ServerAliveCountMax=3",
		"-o", "ConnectTimeout=10",
		"-o", "StrictHostKeyChecking=yes",
		"-o", "UserKnownHostsFile=" + c.KnownHostsFile,
		"-o", "IdentitiesOnly=yes",
		"-o", "IdentityFile=" + c.IdentityFile,
		"-o", "ForwardAgent=no",
		"-o", "ForwardX11=no",
		"-o", "PermitLocalCommand=no",
	}
	for _, o := range c.ExtraOptions {
		a = append(a, "-o", o)
	}
	a = append(a, "-p", fmt.Sprint(c.Port))
	if s.Reverse {
		a = append(a, "-R", fmt.Sprintf("%s:%d:127.0.0.1:%d", c.RemoteBind, s.RemotePort, s.LocalPort))
	} else {
		a = append(a, "-L", fmt.Sprintf("127.0.0.1:%d:%s:%d", s.LocalPort, s.RemoteHost, s.RemotePort))
	}
	return append(a, c.User+"@"+c.Host)
}

// Ensure starts the tunnel if it is not running with the same spec.
func (m *Manager) Ensure(id string, s Spec) {
	m.mu.Lock()
	if e, ok := m.t[id]; ok {
		if e.spec == s {
			m.mu.Unlock()
			return
		}
		m.mu.Unlock()
		m.Stop(id)
		m.mu.Lock()
	}
	ctx, cancel := context.WithCancel(context.Background())
	e := &entry{spec: s, cancel: cancel, done: make(chan struct{})}
	m.t[id] = e
	m.mu.Unlock()
	go m.loop(ctx, id, e)
}

// Stop ends reconnection and kills the ssh process.
func (m *Manager) Stop(id string) {
	m.mu.Lock()
	e, ok := m.t[id]
	delete(m.t, id)
	m.mu.Unlock()
	if ok {
		e.cancel()
		<-e.done
	}
}

func (m *Manager) StopAll() {
	m.mu.Lock()
	ids := make([]string, 0, len(m.t))
	for id := range m.t {
		ids = append(ids, id)
	}
	m.mu.Unlock()
	for _, id := range ids {
		m.Stop(id)
	}
}

func (m *Manager) Status(id string) (Status, bool) {
	m.mu.Lock()
	defer m.mu.Unlock()
	e, ok := m.t[id]
	if !ok {
		return Status{}, false
	}
	return e.st, true
}

func (m *Manager) set(e *entry, f func(*Status)) {
	m.mu.Lock()
	f(&e.st)
	m.mu.Unlock()
}

func (m *Manager) loop(ctx context.Context, id string, e *entry) {
	defer close(e.done)
	backoff := m.MinBackoff
	first := true
	for ctx.Err() == nil {
		if !first {
			m.set(e, func(s *Status) { s.Restarts++ })
		}
		first = false
		start := time.Now()
		err := m.runOnce(ctx, e)
		if ctx.Err() != nil {
			return
		}
		msg := "exited"
		if err != nil {
			msg = err.Error()
		}
		m.set(e, func(s *Status) { s.Up = false; s.LastError = msg; s.Since = time.Now() })
		if m.OnDown != nil {
			m.OnDown(id, msg)
		}
		if time.Since(start) >= m.StableAfter {
			backoff = m.MinBackoff
		}
		select {
		case <-ctx.Done():
			return
		case <-time.After(backoff):
		}
		backoff *= 2
		if backoff > m.MaxBackoff {
			backoff = m.MaxBackoff
		}
	}
}

func (m *Manager) runOnce(ctx context.Context, e *entry) error {
	cmd := m.command(ctx, m.cfg.SSHPath, m.Args(e.spec)...)
	var stderr strings.Builder
	cmd.Stderr = &limitWriter{w: &stderr, n: 4096}
	cmd.Stdout = io.Discard
	if err := cmd.Start(); err != nil {
		return err
	}
	exited := make(chan error, 1)
	go func() { exited <- cmd.Wait() }()
	select {
	case err := <-exited:
		return wrap(err, stderr.String())
	case <-time.After(m.UpAfter):
		m.set(e, func(s *Status) { s.Up = true; s.LastError = ""; s.Since = time.Now() })
	case <-ctx.Done():
		return <-exited
	}
	return wrap(<-exited, stderr.String())
}

func wrap(err error, stderr string) error {
	stderr = strings.TrimSpace(stderr)
	if err == nil && stderr == "" {
		return nil
	}
	if stderr == "" {
		return err
	}
	if i := strings.LastIndex(stderr, "\n"); i >= 0 {
		stderr = stderr[i+1:]
	}
	if err == nil {
		return fmt.Errorf("%s", stderr)
	}
	return fmt.Errorf("%v: %s", err, stderr)
}

type limitWriter struct {
	w io.Writer
	n int
}

func (l *limitWriter) Write(p []byte) (int, error) {
	if l.n <= 0 {
		return len(p), nil
	}
	q := p
	if len(q) > l.n {
		q = q[:l.n]
	}
	l.n -= len(q)
	_, _ = l.w.Write(q)
	return len(p), nil
}
