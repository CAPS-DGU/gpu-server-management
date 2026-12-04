package runner

import (
	"context"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/api"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/spec"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/state"
)

const pullTimeout = 30 * time.Minute

// startLoop starts sessions one at a time with a per-node interval, so two
// containers never create their GPU context in the same instant.
func (r *Runner) startLoop(ctx context.Context) {
	for {
		select {
		case <-ctx.Done():
			return
		case j := <-r.startQ:
			if gap := r.cfg.Start.Interval.Duration - time.Since(r.lastStart); gap > 0 {
				select {
				case <-ctx.Done():
					r.ledger.Release(j.create.SessionID)
					return
				case <-time.After(gap):
				}
			}
			r.lastStart = time.Now()
			r.start(ctx, j)
		}
	}
}

type startErr struct {
	reason string
	err    error
}

func (e *startErr) Error() string { return e.reason + ": " + e.err.Error() }

func fail(reason string, err error) error { return &startErr{reason, err} }

func (r *Runner) start(ctx context.Context, j startJob) {
	c := j.create
	s, err := r.launch(ctx, j)
	if err == nil {
		return
	}
	reason := api.EndStartFailed
	var se *startErr
	if errors.As(err, &se) {
		reason = se.reason
	}
	r.log.Warn("start failed", "session", c.SessionID, "reason", reason, "err", err)
	if s != nil {
		r.stopTunnels(c.SessionID)
		if s.containerID != "" {
			_ = r.d.Docker.Remove(context.WithoutCancel(ctx), s.containerID)
		}
		r.mu.Lock()
		delete(r.sessions, c.SessionID)
		r.releasePorts(s)
		r.mu.Unlock()
	}
	r.ledger.Release(c.SessionID)
	r.cleanupFiles(c.SessionID)
	r.addResult(api.Result{RequestID: j.requestID, SessionID: c.SessionID, Phase: api.PhaseFailed, Reason: reason, Detail: err.Error()})
	_ = r.d.State.Update(func(st *state.State) {
		if ss, ok := st.Sessions[c.SessionID]; ok {
			ss.Ended = true
		}
	})
	if reason == api.EndStorageFailed {
		r.event(api.Event{Kind: api.EvStorage, SessionID: c.SessionID, Message: err.Error()})
	}
}

func (r *Runner) launch(ctx context.Context, j startJob) (*session, error) {
	c := j.create
	cfg := r.cfg

	var storageDir string
	if c.StorageSubdir != "" || c.Home != nil {
		// Never into the empty mount point of a share that is not mounted.
		if err := cfg.Storage.Mounted(); err != nil {
			return nil, fail(api.EndStorageFailed, err)
		}
	}
	if c.StorageSubdir != "" {
		storageDir = filepath.Join(cfg.Storage.Root, c.StorageSubdir)
		if err := r.d.StorageCheck(storageDir); err != nil {
			return nil, fail(api.EndStorageFailed, err)
		}
	}

	present, err := r.d.Docker.ImagePresent(ctx, c.Image)
	if err != nil {
		return nil, fail(api.EndStartFailed, err)
	}
	if !present {
		pctx, cancel := context.WithTimeout(ctx, pullTimeout)
		err := r.d.Docker.Pull(pctx, c.Image)
		cancel()
		if err != nil {
			return nil, fail("image_pull_failed", err)
		}
	}

	home := r.homeDir(c.SessionID)
	if c.Home != nil {
		// Persistent home on the NAS: the image is mounted on the session's
		// home directory and unmounted before the end is reported.
		if r.d.Homes == nil {
			return nil, fail(api.EndStorageFailed, errors.New("this node has no NAS for homes"))
		}
		if err := r.d.Homes.Attach(ctx, c.Home.Name, c.Home.SizeGB, c.User.UID, c.User.GID, home); err != nil {
			return nil, fail(api.EndStorageFailed, err)
		}
	} else {
		if err := os.MkdirAll(home, 0o700); err != nil {
			return nil, fail(api.EndStartFailed, err)
		}
		if err := r.d.Chown(home, c.User.UID, c.User.GID); err != nil {
			return nil, fail(api.EndStartFailed, fmt.Errorf("chown home: %w", err))
		}
	}

	s := &session{
		id: c.SessionID, requestID: j.requestID, kind: c.Kind, create: &c,
		remotePort: c.TunnelRemotePort, rateMbps: cfg.Session.RateLimitMbps, state: api.StateStarting,
	}
	if c.Notebook != nil {
		s.nbRemotePort = c.Notebook.TunnelRemotePort
	}
	s.init()
	for _, sh := range j.shares {
		s.devices = append(s.devices, sh.UUID)
		s.limits = append(s.limits, sh.LimitMiB)
		s.margins = append(s.margins, sh.Profile.MarginMiB)
		s.lossWarm = append(s.lossWarm, sh.Profile.LossWarmMiB)
	}

	dir := r.sessionDir(c.SessionID)
	if err := os.MkdirAll(dir, 0o755); err != nil {
		return nil, fail(api.EndStartFailed, err)
	}
	passwd, group := spec.PasswdLines(cfg.Session.LoginName, cfg.Session.HomeTarget, c.User.UID, c.User.GID)
	passwdFile, groupFile := filepath.Join(dir, "passwd"), filepath.Join(dir, "group")
	if err := os.WriteFile(passwdFile, []byte(passwd), 0o644); err != nil {
		return nil, fail(api.EndStartFailed, err)
	}
	if err := os.WriteFile(groupFile, []byte(group), 0o644); err != nil {
		return nil, fail(api.EndStartFailed, err)
	}
	var authKeys string
	if c.Kind == api.KindInteractive {
		authKeys = filepath.Join(dir, "authorized_keys")
		if err := os.WriteFile(authKeys, []byte(strings.Join(c.SSHAuthorizedKeys, "\n")+"\n"), 0o644); err != nil {
			return nil, fail(api.EndStartFailed, err)
		}
		port, err := r.allocPort(c.SessionID)
		if err != nil {
			return nil, fail(api.EndStartFailed, err)
		}
		s.localPort = port
		if c.Notebook != nil {
			nbPort, err := r.allocPort(c.SessionID)
			if err != nil {
				return nil, fail(api.EndStartFailed, err)
			}
			s.nbLocalPort = nbPort
		}
	}

	r.mu.Lock()
	r.sessions[c.SessionID] = s
	r.mu.Unlock()

	if cfg.Session.Sudo && r.sudoOff == "" {
		// Only an image whose entry point knows the root start; an older
		// image would run its sshd as root with no account for the user.
		labels, err := r.d.Docker.ImageLabels(ctx, c.Image)
		if err != nil {
			return s, fail(api.EndStartFailed, fmt.Errorf("image labels: %w", err))
		}
		s.sudo = labels[spec.LabelSudo] == "1"
	}
	if c.Home != nil {
		s.home = c.Home.Name
		if r.d.System != nil && s.sudo {
			// The saved system belongs to this disk image of the home.
			if s.homeID, err = r.d.Homes.ID(c.Home.Name); err != nil {
				return s, fail(api.EndStorageFailed, fmt.Errorf("identity of the home: %w", err))
			}
		}
	}
	name, body, err := spec.Build(cfg, spec.Input{
		RequestID: j.requestID, Create: c, Shares: j.shares, BootID: r.bootID, LocalPort: s.localPort, NotebookLocalPort: s.nbLocalPort,
		PreloadFile: r.preloadPath(), HomeDir: home, AuthKeysFile: authKeys, StorageDir: storageDir, Now: r.now(),
		DatasetsDir: cfg.Storage.DatasetsRoot,
		PasswdFile:  passwdFile, GroupFile: groupFile, Sudo: s.sudo, SudoPreloadFile: r.sudoPreloadPath(),
		HomeID: s.homeID,
	})
	if err != nil {
		return s, fail(api.EndStartFailed, err)
	}
	if c.MaxDurationSec > 0 {
		s.deadline, _ = time.Parse(time.RFC3339, body.Labels[spec.LabelDeadline])
	}
	id, err := r.d.Docker.Create(ctx, name, body)
	if err != nil {
		return s, fail(api.EndStartFailed, fmt.Errorf("create: %w", err))
	}
	r.mu.Lock()
	s.containerID = id
	r.mu.Unlock()
	var system *api.SystemInfo
	var deleted []string
	if r.keepsSystem(s) && c.Home.ResetSystem {
		// The user asked for the system of the image.
		if err := r.d.System.Delete(s.home); err != nil {
			return s, fail(api.EndStartFailed, fmt.Errorf("reset the saved system: %w", err))
		}
		r.log.Info("saved system deleted on request", "session", s.id, "home", s.home)
	}
	if r.keepsSystem(s) {
		// What the user changed in the system during earlier runs goes in
		// before the container starts. A start that cannot apply it fails:
		// a clean start would replace the saved system when it ends.
		if system, deleted, err = r.restoreSystem(ctx, s, c.Image); err != nil {
			return s, fail(api.EndStartFailed, fmt.Errorf("saved system: %w", err))
		}
	}
	if err := r.d.Docker.Start(ctx, id); err != nil {
		return s, fail(api.EndStartFailed, fmt.Errorf("start: %w", err))
	}
	r.removeDeleted(ctx, s, deleted)
	ins, err := r.d.Docker.Inspect(ctx, id)
	if err != nil {
		return s, fail(api.EndStartFailed, err)
	}
	r.mu.Lock()
	s.pid = ins.State.Pid
	s.startedAt = ins.State.StartedAt
	if s.startedAt.IsZero() {
		s.startedAt = r.now()
	}
	r.mu.Unlock()
	_ = r.d.State.Update(func(st *state.State) {
		if ss, ok := st.Sessions[c.SessionID]; ok {
			ss.StartedAt = s.startedAt
		}
	})

	if s.rateMbps > 0 && s.pid > 0 {
		if iface, err := r.d.Shaper.Apply(ctx, s.pid, s.rateMbps); err != nil {
			r.event(api.Event{Kind: api.EvRateLimit, SessionID: s.id, Message: "rate limit not applied: " + err.Error()})
			r.log.Warn("rate limit", "session", s.id, "err", err)
		} else if iface != "" {
			r.log.Debug("rate limited", "session", s.id, "iface", iface, "mbps", s.rateMbps)
		}
	}

	if c.Kind == api.KindInteractive {
		if err := r.waitPort(ctx, s); err != nil {
			return s, err
		}
		r.ensureTunnels(s)
	}
	detail := ""
	if c.Kind == api.KindInteractive {
		if err := r.waitTunnel(ctx, s.id); err != nil {
			detail = err.Error()
			r.log.Warn("ready before tunnel", "session", s.id, "err", err)
		}
	}

	r.mu.Lock()
	if c.Kind == api.KindInteractive {
		s.state = api.StateReady
	} else {
		s.state = api.StateRunning
	}
	r.mu.Unlock()
	_ = r.d.State.Update(func(st *state.State) {
		if ss, ok := st.Sessions[c.SessionID]; ok {
			ss.ReadyAt = r.now()
		}
	})
	if j.retry > 0 {
		detail = strings.TrimPrefix(detail+fmt.Sprintf("; retry %d after CUDA OOM at start", j.retry), "; ")
	}
	r.addResult(api.Result{RequestID: j.requestID, SessionID: s.id, Phase: api.PhaseReady, Detail: detail, Usable: r.usable(s), System: system})
	r.log.Info("session ready", "session", s.id, "devices", strings.Join(s.devices, ","), "port", s.localPort)
	return s, nil
}

// waitPort waits for the container's sshd. A container that exits during
// the wait is left for the watcher to classify.
func (r *Runner) waitPort(ctx context.Context, s *session) error {
	deadline := time.Now().Add(r.cfg.Session.ReadyTimeout.Duration)
	for {
		if r.d.PortOpen(s.localPort) {
			return nil
		}
		if time.Now().After(deadline) {
			return fail(api.EndStartFailed, fmt.Errorf("sshd did not listen on 127.0.0.1:%d within %v", s.localPort, r.cfg.Session.ReadyTimeout.Duration))
		}
		ins, err := r.d.Docker.Inspect(ctx, s.containerID)
		if err == nil && !ins.State.Running {
			logs, _ := r.d.Docker.Logs(ctx, s.containerID, 20)
			return fail(api.EndStartFailed, fmt.Errorf("container exited with %d during start: %s", ins.State.ExitCode, lastLine(logs)))
		}
		select {
		case <-ctx.Done():
			return fail(api.EndStartFailed, ctx.Err())
		case <-time.After(250 * time.Millisecond):
		}
	}
}

// waitTunnel waits until the session's reverse tunnel counts as up, so
// "ready" means the user can actually connect.
func (r *Runner) waitTunnel(ctx context.Context, id string) error {
	wait := min(r.cfg.Session.ReadyTimeout.Duration, 20*time.Second)
	deadline := time.Now().Add(wait)
	for {
		st, ok := r.d.Tunnels.Status(id)
		if ok && st.Up {
			return nil
		}
		if time.Now().After(deadline) {
			msg := "tunnel not up yet"
			if st.LastError != "" {
				msg += ": " + st.LastError
			}
			return errors.New(msg)
		}
		select {
		case <-ctx.Done():
			return ctx.Err()
		case <-time.After(100 * time.Millisecond):
		}
	}
}

func lastLine(s string) string {
	s = strings.TrimSpace(s)
	if i := strings.LastIndex(s, "\n"); i >= 0 {
		return s[i+1:]
	}
	return s
}

func (r *Runner) allocPort(sessionID string) (int, error) {
	r.mu.Lock()
	defer r.mu.Unlock()
	for p := r.cfg.Session.PortRangeStart; p <= r.cfg.Session.PortRangeEnd; p++ {
		if _, used := r.ports[p]; used {
			continue
		}
		if !r.d.PortFree(p) {
			continue
		}
		r.ports[p] = sessionID
		return p, nil
	}
	return 0, errors.New("no free local port in session range")
}
