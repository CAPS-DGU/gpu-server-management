package runner

import (
	"context"
	"fmt"
	"os"
	"strings"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/api"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/classify"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/dockerapi"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/ledger"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/spec"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/state"
)

// reconcile adopts running session containers, classifies and cleans up
// ended ones, and reports sessions whose container vanished.
func (r *Runner) reconcile(ctx context.Context) error {
	probes, err := r.d.Docker.ListByLabel(ctx, spec.LabelProbe)
	if err != nil {
		return err
	}
	for _, p := range probes {
		r.log.Info("removing leftover probe container", "id", short(p.ID))
		_ = r.d.Docker.Remove(ctx, p.ID)
	}

	list, err := r.d.Docker.ListByLabel(ctx, spec.LabelJob)
	if err != nil {
		return err
	}
	var lastHB time.Time
	r.d.State.View(func(s *state.State) { lastHB = s.LastHeartbeat })

	seen := map[string]bool{}
	for _, c := range list {
		ins, err := r.d.Docker.Inspect(ctx, c.ID)
		if err != nil {
			r.log.Warn("inspect failed", "id", short(c.ID), "err", err)
			continue
		}
		p, err := spec.ParseLabels(ins.Config.Labels)
		if err != nil {
			r.log.Error("container with unreadable labels left in place", "id", short(c.ID), "err", err)
			r.event(api.Event{Kind: api.EvDrain, Message: fmt.Sprintf("container %s has broken tfx labels: %v", short(c.ID), err)})
			continue
		}
		seen[p.SessionID] = true
		s := r.sessionFromLabels(p, ins)
		if ins.State.Running && (p.BootID == "" || p.BootID == r.bootID) {
			r.adopt(ctx, s)
			continue
		}
		r.finish(ctx, s, ins, lastHB)
	}

	var lost []string
	r.d.State.View(func(st *state.State) {
		for id, ss := range st.Sessions {
			if !ss.Ended && !seen[id] {
				lost = append(lost, id)
			}
		}
	})
	for _, id := range lost {
		r.markLost(id, "container disappeared while the runner was not running")
	}
	return nil
}

func (r *Runner) sessionFromLabels(p spec.Parsed, ins *dockerapi.ContainerJSON) *session {
	s := &session{
		id: p.SessionID, requestID: p.RequestID, kind: p.Kind, containerID: ins.ID, pid: ins.State.Pid,
		devices: p.Devices, limits: p.Limits, margins: p.Margins, lossWarm: p.LossWarm,
		localPort: p.LocalPort, remotePort: p.RemotePort, nbLocalPort: p.NbLocalPort, nbRemotePort: p.NbRemotePort, deadline: p.Deadline,
		startedAt: ins.State.StartedAt, rateMbps: r.cfg.Session.RateLimitMbps,
	}
	s.sudo = ins.Config.Labels[spec.LabelSudo] == "1"
	s.home, s.homeID = p.Home, p.HomeID
	s.init()
	return s
}

func (s *session) init() {
	s.warned = map[string]int{}
	s.over = map[string]bool{}
	s.slope = map[string]float64{}
	s.lastMiB = map[string]int64{}
}

func (s *session) ledgerRequest() ledger.Request {
	req := ledger.Request{Session: s.id}
	for i, u := range s.devices {
		req.Shares = append(req.Shares, ledger.Share{UUID: u, LimitMiB: s.limits[i], MarginMiB: s.margins[i]})
	}
	return req
}

func (r *Runner) adopt(ctx context.Context, s *session) {
	r.ledger.Adopt(s.ledgerRequest())
	if s.kind == api.KindInteractive {
		s.state = api.StateReady
	} else {
		s.state = api.StateRunning
	}
	r.mu.Lock()
	r.sessions[s.id] = s
	if s.localPort > 0 {
		r.ports[s.localPort] = s.id
	}
	if s.nbLocalPort > 0 {
		r.ports[s.nbLocalPort] = s.id
	}
	r.mu.Unlock()

	var needReady bool
	_ = r.d.State.Update(func(st *state.State) {
		ss, ok := st.Sessions[s.id]
		if !ok {
			ss = &state.Session{RequestID: s.requestID, CreatedAt: s.startedAt, StartedAt: s.startedAt}
			st.Sessions[s.id] = ss
		}
		if ss.ReadyAt.IsZero() {
			ss.ReadyAt = r.now()
			needReady = true
		}
		if ss.StopReason != "" {
			s.stopping = true
			s.state = api.StateStopping
		}
	})
	if needReady {
		r.addResult(api.Result{RequestID: s.requestID, SessionID: s.id, Phase: api.PhaseReady,
			Detail: "adopted after runner restart", Usable: r.usable(s)})
	}
	if s.kind == api.KindInteractive && s.remotePort > 0 && !s.stopping {
		r.ensureTunnels(s)
	}
	if s.pid > 0 && s.rateMbps > 0 {
		if _, err := r.d.Shaper.Apply(ctx, s.pid, s.rateMbps); err != nil {
			r.log.Warn("rate limit", "session", s.id, "err", err)
			r.event(api.Event{Kind: api.EvRateLimit, SessionID: s.id, Message: "rate limit not applied: " + err.Error()})
		}
	}
	r.log.Info("adopted session", "session", s.id, "devices", strings.Join(s.devices, ","))
}

func (r *Runner) usable(s *session) []api.SessionGPU {
	out := make([]api.SessionGPU, len(s.devices))
	for i, u := range s.devices {
		us := s.limits[i] - s.lossWarm[i]
		if us < 0 {
			us = 0
		}
		out[i] = api.SessionGPU{UUID: u, LimitMiB: s.limits[i], UsableMiB: us}
	}
	return out
}

// finish classifies an exited container, reports it and frees everything.
// For jobs that hit a CUDA OOM shortly after start it retries once instead:
// two containers starting at the same instant were once seen to fail
// context creation, and a retry is a cheap guard against that.
func (r *Runner) finish(ctx context.Context, s *session, ins *dockerapi.ContainerJSON, lastHB time.Time) {
	r.stopTunnels(s.id)
	var stopReason string
	var retries int
	r.d.State.View(func(st *state.State) {
		if ss, ok := st.Sessions[s.id]; ok {
			stopReason, retries = ss.StopReason, ss.Retries
		}
	})
	var logs string
	if ins.State.ExitCode != 0 && stopReason == "" {
		logs, _ = r.d.Docker.Logs(ctx, ins.ID, 200)
	}
	out := classify.Classify(classify.Input{
		State: ins.State, CreatedBootID: s.labelsBoot(ins), CurrentBootID: r.bootID,
		StopReason: stopReason, LastHeartbeat: lastHB, LogTail: logs,
	})

	retry := out.Reason == api.EndGPUOOM && s.create != nil && s.kind == api.KindJob &&
		retries < r.cfg.Start.OOMRetries &&
		!ins.State.StartedAt.IsZero() && ins.State.FinishedAt.Sub(ins.State.StartedAt) < r.cfg.Start.OOMRetryWindow.Duration

	// The system of an instance with sudo is saved from the stopped
	// container, so that one stays until then (system.go).
	keep := !retry && r.keepsSystem(s)
	if !keep {
		if err := r.d.Docker.Remove(ctx, ins.ID); err != nil {
			r.log.Warn("remove container", "session", s.id, "err", err)
		}
	}
	r.mu.Lock()
	delete(r.sessions, s.id)
	r.releasePorts(s)
	r.mu.Unlock()
	r.ledger.Release(s.id)

	if retry {
		r.log.Info("CUDA OOM shortly after start, retrying once", "session", s.id)
		_ = r.d.State.Update(func(st *state.State) {
			if ss, ok := st.Sessions[s.id]; ok {
				ss.Retries++
			}
		})
		shares := make([]spec.DeviceShare, len(s.devices))
		for i, u := range s.devices {
			p, err := r.profileFor(u, s.create.ProfileImage())
			if err != nil {
				retry = false
				break
			}
			shares[i] = spec.DeviceShare{UUID: u, LimitMiB: s.limits[i], Profile: p}
		}
		if retry {
			if err := r.ledger.Reserve(s.ledgerRequest()); err == nil {
				r.startQ <- startJob{requestID: s.requestID, create: *s.create, shares: shares, retry: retries + 1}
				return
			}
		}
	}

	if keep {
		// The GPU share and the ports are free already. The end is reported
		// when the system is saved and on the NAS: an instance the backend
		// shows as stopped can then start on any node. The session's files
		// and its home stay until then: Docker mounts them again to read
		// single paths out of the stopped container.
		go func() {
			info, done := r.saveSystem(ctx, s, ins, out.Reason)
			if done {
				r.cleanupFiles(s.id)
				r.reportEnd(s, out, info)
			}
		}()
		return
	}
	r.cleanupFiles(s.id)
	r.reportEnd(s, out, nil)
}

func (r *Runner) reportEnd(s *session, out classify.Outcome, system *api.SystemInfo) {
	exit := out.ExitCode
	end := out.EndedAt
	if end.IsZero() {
		end = r.now()
	}
	res := api.Result{RequestID: s.requestID, SessionID: s.id, Phase: api.PhaseEnded,
		Reason: out.Reason, Detail: out.Detail, ExitCode: &exit, EndedAt: &end, System: system}
	if !s.startedAt.IsZero() {
		st := s.startedAt
		res.StartedAt = &st
	}
	res.Usage = r.usage(s)
	r.addResult(res)
	_ = r.d.State.Update(func(st *state.State) {
		if ss, ok := st.Sessions[s.id]; ok {
			ss.Ended = true
		}
	})
	r.log.Info("session ended", "session", s.id, "reason", out.Reason, "exit", exit)
}

func (s *session) labelsBoot(ins *dockerapi.ContainerJSON) string {
	return ins.Config.Labels[spec.LabelBootID]
}

func (r *Runner) usage(s *session) []api.SessionGPU {
	out := r.usable(s)
	r.d.State.View(func(st *state.State) {
		ss, ok := st.Sessions[s.id]
		if !ok {
			return
		}
		for i := range out {
			out[i].MiBSeconds = ss.MiBSeconds[out[i].UUID]
			out[i].PeakMiB = ss.PeakMiB[out[i].UUID]
		}
	})
	return out
}

func (r *Runner) markLost(id, detail string) {
	var reqID string
	r.d.State.View(func(st *state.State) {
		if ss, ok := st.Sessions[id]; ok {
			reqID = ss.RequestID
		}
	})
	r.cleanupFiles(id)
	now := r.now()
	r.addResult(api.Result{RequestID: reqID, SessionID: id, Phase: api.PhaseEnded, Reason: api.EndLost, Detail: detail, EndedAt: &now})
	_ = r.d.State.Update(func(st *state.State) {
		if ss, ok := st.Sessions[id]; ok {
			ss.Ended = true
		}
	})
}

func (r *Runner) cleanupFiles(id string) {
	home := r.homeDir(id)
	if r.d.Homes != nil {
		if _, mounted := r.d.Homes.Mounted(home); mounted {
			// A NAS home: unmount it and keep the data. If it cannot be
			// unmounted it stays mounted; it is never removed recursively.
			ctx, cancel := context.WithTimeout(context.Background(), 30*time.Second)
			err := r.d.Homes.Detach(ctx, home)
			cancel()
			if err != nil {
				r.log.Error("home stays mounted", "session", id, "err", err)
				r.event(api.Event{Kind: api.EvStorage, SessionID: id, Message: "home could not be unmounted: " + err.Error()})
			} else if err := os.Remove(home); err != nil && !os.IsNotExist(err) {
				r.log.Warn("remove home mountpoint", "session", id, "err", err)
			}
			_ = os.RemoveAll(r.sessionDir(id))
			return
		}
	}
	if err := os.RemoveAll(home); err != nil {
		r.log.Warn("remove home", "session", id, "err", err)
	}
	_ = os.RemoveAll(r.sessionDir(id))
}

func (r *Runner) addResult(res api.Result) {
	if res.At.IsZero() {
		res.At = r.now()
	}
	_ = r.d.State.Update(func(st *state.State) { st.AddResult(res) })
}

func short(id string) string {
	if len(id) > 12 {
		return id[:12]
	}
	return id
}
