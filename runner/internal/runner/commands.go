package runner

import (
	"context"
	"errors"
	"fmt"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/api"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/ledger"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/spec"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/state"
)

const (
	maxResultsPerSync = 200
	maxEventsPerSync  = 200
	// maxBackoff caps the wait between failed syncs. Short, so that after a
	// backend restart the runner is back within seconds (users see a gap in
	// heartbeats as their instance being down).
	maxBackoff = 8 * time.Second
)

func (r *Runner) syncLoop(ctx context.Context) {
	wait := time.Duration(0)
	fails := 0
	for {
		select {
		case <-ctx.Done():
			return
		case <-time.After(wait):
		}
		err := r.SyncOnce(ctx)
		if err == nil {
			fails = 0
			r.syncMu.Lock()
			wait = r.pollEvery
			r.syncMu.Unlock()
			continue
		}
		if ctx.Err() != nil {
			return
		}
		fails++
		wait = r.cfg.Central.PollInterval.Duration << min(fails, 4)
		if wait > maxBackoff {
			wait = maxBackoff
		}
		r.warnLimited("sync", "central sync failed", "err", err, "retry_in", wait)
	}
}

// Connected reports whether central was reached recently.
func (r *Runner) Connected() bool {
	r.syncMu.Lock()
	defer r.syncMu.Unlock()
	return !r.lastSync.IsZero() && r.now().Sub(r.lastSync) < r.cfg.Central.OfflineAfter.Duration
}

// SyncOnce sends one snapshot with pending results/events and executes the
// returned commands.
func (r *Runner) SyncOnce(ctx context.Context) error {
	req := &api.SyncRequest{
		APIVersion:    api.Version,
		NodeID:        r.cfg.NodeID,
		RunnerVersion: r.d.Version,
		SentAt:        r.now(),
		Snapshot:      r.Snapshot(),
	}
	r.d.State.View(func(s *state.State) {
		n := min(len(s.Results), maxResultsPerSync)
		req.Results = append([]api.Result(nil), s.Results[:n]...)
		m := min(len(s.Events), maxEventsPerSync)
		req.Events = append([]api.Event(nil), s.Events[:m]...)
	})
	resp, err := r.d.Central.Sync(ctx, req)
	if err != nil {
		return err
	}
	wasOffline := !r.Connected()
	r.syncMu.Lock()
	r.lastSync = r.now()
	if resp.PollAfterMs > 0 {
		r.pollEvery = time.Duration(resp.PollAfterMs) * time.Millisecond
	} else {
		r.pollEvery = r.cfg.Central.PollInterval.Duration
	}
	r.syncMu.Unlock()
	if wasOffline {
		r.log.Info("connected to central")
	}
	if len(resp.AckResults) > 0 || len(resp.AckEvents) > 0 {
		_ = r.d.State.Update(func(s *state.State) { s.Ack(resp.AckResults, resp.AckEvents) })
	}
	for _, c := range resp.Commands {
		r.handle(ctx, c)
	}
	return nil
}

func (r *Runner) handle(ctx context.Context, c api.Command) {
	if c.RequestID == "" {
		r.log.Warn("command without request_id ignored", "type", c.Type)
		return
	}
	dup := false
	_ = r.d.State.Update(func(s *state.State) {
		if q, ok := s.Requests[c.RequestID]; ok {
			dup = true
			if q.LastResult != nil {
				s.AddResult(*q.LastResult)
			}
			return
		}
		rec := &state.Request{Type: c.Type, At: r.now()}
		if c.Create != nil {
			rec.SessionID = c.Create.SessionID
		}
		if c.Stop != nil {
			rec.SessionID = c.Stop.SessionID
		}
		s.Requests[c.RequestID] = rec
	})
	if dup {
		r.log.Info("duplicate request ignored", "request", c.RequestID)
		return
	}
	if !c.NotAfter.IsZero() && r.now().After(c.NotAfter) {
		r.addResult(api.Result{RequestID: c.RequestID, Phase: api.PhaseRejected, Reason: "expired",
			Detail: fmt.Sprintf("received after not_after %s", c.NotAfter.Format(time.RFC3339))})
		return
	}
	switch c.Type {
	case api.CmdCreate:
		r.handleCreate(c)
	case api.CmdStop:
		r.handleStop(ctx, c)
	case api.CmdDrain, api.CmdResume:
		r.handleDevice(c)
	default:
		r.addResult(api.Result{RequestID: c.RequestID, Phase: api.PhaseRejected, Reason: "unknown_command", Detail: string(c.Type)})
	}
}

func (r *Runner) reject(reqID, sessionID, reason string, err error) {
	r.addResult(api.Result{RequestID: reqID, SessionID: sessionID, Phase: api.PhaseRejected, Reason: reason, Detail: err.Error()})
	r.log.Info("rejected", "request", reqID, "session", sessionID, "reason", reason, "err", err)
}

func (r *Runner) handleCreate(c api.Command) {
	if c.Create == nil {
		r.reject(c.RequestID, "", "invalid", errors.New("create_session without create"))
		return
	}
	cs := *c.Create
	if err := spec.Validate(r.cfg, &cs); err != nil {
		r.reject(c.RequestID, cs.SessionID, "invalid", err)
		return
	}
	var known bool
	r.d.State.View(func(s *state.State) { _, known = s.Sessions[cs.SessionID] })
	r.mu.Lock()
	_, live := r.sessions[cs.SessionID]
	r.mu.Unlock()
	if known || live {
		r.reject(c.RequestID, cs.SessionID, "duplicate_session", fmt.Errorf("session %s already exists on this node", cs.SessionID))
		return
	}
	shares := make([]spec.DeviceShare, len(cs.Devices))
	req := ledger.Request{Session: cs.SessionID}
	for i, d := range cs.Devices {
		p, err := r.profileFor(d.UUID, cs.ProfileImage())
		if err != nil {
			r.reject(c.RequestID, cs.SessionID, "not_calibrated", err)
			return
		}
		shares[i] = spec.DeviceShare{UUID: d.UUID, LimitMiB: d.LimitMiB, Profile: p}
		req.Shares = append(req.Shares, ledger.ShareFor(d.UUID, d.LimitMiB, &p))
	}
	if err := r.ledger.Reserve(req); err != nil {
		r.reject(c.RequestID, cs.SessionID, rejectReason(err), err)
		return
	}
	_ = r.d.State.Update(func(s *state.State) {
		s.Sessions[cs.SessionID] = &state.Session{RequestID: c.RequestID, CreatedAt: r.now()}
	})
	r.addResult(api.Result{RequestID: c.RequestID, SessionID: cs.SessionID, Phase: api.PhaseAccepted})
	r.startQ <- startJob{requestID: c.RequestID, create: cs, shares: shares}
}

func rejectReason(err error) string {
	switch {
	case errors.Is(err, ledger.ErrDrained):
		return "device_drained"
	case errors.Is(err, ledger.ErrNoCapacity):
		return "no_capacity"
	case errors.Is(err, ledger.ErrOverShare):
		return "device_over_share"
	case errors.Is(err, ledger.ErrExclusive), errors.Is(err, ledger.ErrNotEmpty):
		return "device_busy"
	case errors.Is(err, ledger.ErrNodeFull):
		return "node_full"
	case errors.Is(err, ledger.ErrUnknownDevice):
		return "unknown_device"
	case errors.Is(err, ledger.ErrDuplicate):
		return "duplicate_session"
	}
	return "rejected"
}

func (r *Runner) handleStop(ctx context.Context, c api.Command) {
	if c.Stop == nil {
		r.reject(c.RequestID, "", "invalid", errors.New("stop_session without stop"))
		return
	}
	id := c.Stop.SessionID
	found := r.stopSession(ctx, id, api.EndCancelled)
	detail := "stopping"
	if !found {
		detail = "session not running on this node"
	}
	r.addResult(api.Result{RequestID: c.RequestID, SessionID: id, Phase: api.PhaseDone, Detail: detail})
}

// stopSession records why the runner stops a session, closes its tunnel
// and stops the container in the background. The watcher then classifies
// the exit and cleans up.
func (r *Runner) stopSession(ctx context.Context, id, reason string) bool {
	r.mu.Lock()
	s, ok := r.sessions[id]
	if ok {
		if s.stopping {
			r.mu.Unlock()
			return true
		}
		s.stopping = true
		s.state = api.StateStopping
	}
	r.mu.Unlock()
	if !ok {
		return false
	}
	_ = r.d.State.Update(func(st *state.State) {
		if ss, ok := st.Sessions[id]; ok && ss.StopReason == "" {
			ss.StopReason = reason
		}
	})
	r.stopTunnels(id)
	cid := s.containerID
	go func() {
		sctx, cancel := context.WithTimeout(context.WithoutCancel(ctx), r.cfg.Session.StopTimeout.Duration+30*time.Second)
		defer cancel()
		if cid == "" {
			return
		}
		var err error
		if reason == api.EndGPUOverage {
			err = r.d.Docker.Kill(sctx, cid)
		} else {
			err = r.d.Docker.Stop(sctx, cid, r.cfg.Session.StopTimeout.Duration)
		}
		if err != nil {
			r.log.Warn("stop container", "session", id, "err", err)
		}
	}()
	return true
}

func (r *Runner) handleDevice(c api.Command) {
	if c.Device == nil || c.Device.UUID == "" {
		r.reject(c.RequestID, "", "invalid", errors.New("device command without device"))
		return
	}
	u := c.Device.UUID
	r.mu.Lock()
	_, ok := r.devices[u]
	r.mu.Unlock()
	if !ok {
		r.reject(c.RequestID, "", "unknown_device", fmt.Errorf("device %s not on this node", u))
		return
	}
	if c.Type == api.CmdDrain {
		why := c.Device.Reason
		if why == "" {
			why = "operator"
		}
		r.ledger.Drain(u, ledger.DrainOperator, why)
		_ = r.d.State.Update(func(s *state.State) { s.OperatorDrains[u] = why })
	} else {
		r.ledger.Undrain(u, ledger.DrainOperator)
		r.ledger.Undrain(u, ledger.DrainXid)
		_ = r.d.State.Update(func(s *state.State) { delete(s.OperatorDrains, u) })
	}
	r.addResult(api.Result{RequestID: c.RequestID, Phase: api.PhaseDone})
}
