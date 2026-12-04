package runner

import (
	"context"
	"fmt"
	"sort"
	"strconv"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/api"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/config"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/ledger"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/spec"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/state"
)

const watchInterval = time.Second

// watchLoop notices exited containers and deadlines.
func (r *Runner) watchLoop(ctx context.Context) {
	t := time.NewTicker(watchInterval)
	defer t.Stop()
	for {
		select {
		case <-ctx.Done():
			return
		case <-t.C:
			r.WatchOnce(ctx)
		}
	}
}

func (r *Runner) WatchOnce(ctx context.Context) {
	list, err := r.d.Docker.ListByLabel(ctx, spec.LabelJob)
	if err != nil {
		r.warnLimited("docker-list", "docker list failed", "err", err)
		return
	}
	byID := map[string]string{}
	for _, c := range list {
		byID[c.ID] = c.State
	}
	now := r.now()
	var exited, missing, expired []*session
	r.mu.Lock()
	for _, s := range r.sessions {
		if s.state == api.StateStarting || s.finishing || s.containerID == "" {
			continue
		}
		st, ok := byID[s.containerID]
		switch {
		case !ok:
			s.finishing = true
			missing = append(missing, s)
		case st != "running" && st != "restarting":
			s.finishing = true
			exited = append(exited, s)
		case !s.deadline.IsZero() && now.After(s.deadline) && !s.stopping:
			expired = append(expired, s)
		}
	}
	r.mu.Unlock()

	for _, s := range expired {
		r.log.Info("session reached its time limit", "session", s.id)
		r.stopSession(ctx, s.id, api.EndTimeout)
	}
	for _, s := range exited {
		ins, err := r.d.Docker.Inspect(ctx, s.containerID)
		if err != nil {
			r.mu.Lock()
			s.finishing = false
			r.mu.Unlock()
			continue
		}
		r.finish(ctx, s, ins, time.Time{})
	}
	for _, s := range missing {
		r.stopTunnels(s.id)
		r.mu.Lock()
		delete(r.sessions, s.id)
		r.releasePorts(s)
		r.mu.Unlock()
		r.ledger.Release(s.id)
		r.markLost(s.id, "container removed outside the runner")
	}
}

func (r *Runner) monitorLoop(ctx context.Context) {
	t := time.NewTicker(r.cfg.Monitor.Interval.Duration)
	defer t.Stop()
	for {
		select {
		case <-ctx.Done():
			return
		case <-t.C:
			r.MonitorOnce(ctx)
		}
	}
}

func (r *Runner) systemLoop(ctx context.Context) {
	every := r.cfg.Monitor.SystemInterval.Duration
	if every <= 0 || r.cfg.Session.SystemMiB <= 0 {
		return
	}
	t := time.NewTicker(every)
	defer t.Stop()
	for {
		select {
		case <-ctx.Done():
			return
		case <-t.C:
			r.SystemOnce(ctx)
		}
	}
}

// SystemOnce measures what each instance with sudo has written to its
// system layer and stops one above session.system_mib. The layer lies on
// the node's disk, which every instance and Docker itself share, and
// Docker cannot limit it on this file system, so the runner checks. An
// instance can still fill the disk between two checks; the stop removes
// the container and gives the space back.
func (r *Runner) SystemOnce(ctx context.Context) {
	limit := r.cfg.Session.SystemMiB
	if limit <= 0 {
		return
	}
	type item struct{ id, cid string }
	var items []item
	r.mu.Lock()
	for _, s := range r.sessions {
		if s.sudo && s.containerID != "" && !s.stopping {
			items = append(items, item{s.id, s.containerID})
		}
	}
	r.mu.Unlock()
	for _, it := range items {
		b, err := r.d.Docker.SizeRw(ctx, it.cid)
		if err != nil {
			continue
		}
		if mib := b >> 20; mib > limit {
			r.log.Warn("stopping session over its system layer limit", "session", it.id, "mib", mib, "limit_mib", limit)
			r.event(api.Event{Kind: api.EvSystemFull, SessionID: it.id,
				Message: fmt.Sprintf("system layer %d MiB exceeds the limit of %d MiB", mib, limit),
				Data:    map[string]string{"observed_mib": strconv.FormatInt(mib, 10), "limit_mib": strconv.FormatInt(limit, 10)}})
			r.stopSession(ctx, it.id, api.EndSystemFull)
		}
	}
}

// MonitorOnce samples host NVML, attributes usage to sessions through the
// cgroup of each process, and updates the ledger, billing integrals,
// warnings, external-process drains and (if enabled) overage kills.
func (r *Runner) MonitorOnce(ctx context.Context) {
	now := r.now()
	r.mu.Lock()
	uuids := make([]string, 0, len(r.devices))
	for u := range r.devices {
		uuids = append(uuids, u)
	}
	byContainer := map[string]*session{}
	for _, s := range r.sessions {
		if s.containerID != "" {
			byContainer[s.containerID] = s
		}
	}
	probes := map[string]bool{}
	for id := range r.probes {
		probes[id] = true
	}
	r.mu.Unlock()
	sort.Strings(uuids)

	usage := map[string]map[string]int64{} // session → uuid → MiB
	for _, u := range uuids {
		procs, err := r.d.GPU.Processes(u)
		if err != nil {
			r.warnLimited("nvml-"+u, "nvml processes failed", "device", u, "err", err)
			continue
		}
		var external int64
		var extPIDs []string
		for _, p := range procs {
			cid, ok := r.d.ContainerOf(p.PID)
			if ok && probes[cid] {
				continue
			}
			if s, ok := byContainer[cid]; ok && cid != "" {
				if usage[s.id] == nil {
					usage[s.id] = map[string]int64{}
				}
				usage[s.id][u] += p.UsedMiB
				continue
			}
			external += p.UsedMiB
			if r.cfg.Monitor.Ignored(r.d.ProcName(p.PID)) {
				continue
			}
			extPIDs = append(extPIDs, strconv.Itoa(p.PID))
		}
		r.ledger.SetExternal(u, external)
		// Default policy: any foreign GPU process stops new placements on the
		// device (agreed with the A6000 owners: "다른 프로세스가 보이면 멈춘다").
		if len(extPIDs) > 0 && r.cfg.Monitor.ExternalPolicy != config.ExternalSubtract {
			if r.ledger.Drain(u, ledger.DrainExternalProcess, "pids "+joinMax(extPIDs, 8)) {
				r.event(api.Event{Kind: api.EvExternal, Device: u,
					Message: fmt.Sprintf("external GPU process (%d MiB); new placements stopped", external)})
			}
		} else if r.ledger.Undrain(u, ledger.DrainExternalProcess) {
			r.event(api.Event{Kind: api.EvExternalClear, Device: u, Message: "external GPU processes gone"})
		}
	}

	type kill struct{ id, msg string }
	var kills []kill
	r.mu.Lock()
	for _, s := range r.sessions {
		if s.state == api.StateStarting && s.containerID == "" {
			continue
		}
		dt := 0.0
		if !s.lastSample.IsZero() {
			dt = now.Sub(s.lastSample).Seconds()
		}
		s.lastSample = now
		for i, u := range s.devices {
			mib := usage[s.id][u]
			a, ok := r.ledger.Observe(u, s.id, mib)
			if !ok {
				continue
			}
			r.integrate(s, u, mib, dt)
			r.warnings(s, i, u, mib, dt)
			if a.Over() && !s.over[u] {
				s.over[u] = true
				r.event(api.Event{Kind: api.EvOverage, SessionID: s.id, Device: u,
					Message: fmt.Sprintf("physical usage %d MiB exceeds share %d + margin %d MiB; device closed to new sessions", mib, a.LimitMiB, a.MarginMiB),
					Data:    map[string]string{"observed_mib": strconv.FormatInt(mib, 10), "limit_mib": strconv.FormatInt(a.LimitMiB, 10)}})
			} else if !a.Over() && s.over[u] {
				s.over[u] = false
				r.event(api.Event{Kind: api.EvOverageClear, SessionID: s.id, Device: u, Message: "usage back within share"})
			}
			if r.cfg.Enforce.KillOnOverage && !s.stopping && mib > a.LimitMiB+a.MarginMiB+r.cfg.Enforce.KillSlackMiB {
				kills = append(kills, kill{s.id, fmt.Sprintf("%d MiB on %s, share %d MiB", mib, u, a.LimitMiB)})
			}
		}
	}
	r.mu.Unlock()
	for _, k := range kills {
		r.log.Warn("stopping session over its share", "session", k.id, "detail", k.msg)
		r.stopSession(ctx, k.id, api.EndGPUOverage)
	}
}

// integrate accumulates MiB·s and the peak; caller holds r.mu.
func (r *Runner) integrate(s *session, uuid string, mib int64, dt float64) {
	r.d.State.Mutate(func(st *state.State) {
		ss, ok := st.Sessions[s.id]
		if !ok {
			return
		}
		if ss.MiBSeconds == nil {
			ss.MiBSeconds = map[string]float64{}
			ss.PeakMiB = map[string]int64{}
		}
		ss.MiBSeconds[uuid] += float64(mib) * dt
		if mib > ss.PeakMiB[uuid] {
			ss.PeakMiB[uuid] = mib
		}
	})
}

// warnings emits share-usage warnings at the configured levels with a
// linear time-to-full estimate, so a job that will run out of its share
// near the end is told early; caller holds r.mu.
func (r *Runner) warnings(s *session, i int, uuid string, mib int64, dt float64) {
	limit := s.limits[i]
	if limit <= 0 {
		return
	}
	if dt > 0 {
		inst := float64(mib-s.lastMiB[uuid]) / dt
		s.slope[uuid] = 0.9*s.slope[uuid] + 0.1*inst
	}
	s.lastMiB[uuid] = mib
	pct := int(mib * 100 / limit)
	level := 0
	for _, w := range r.cfg.Monitor.WarnPercents {
		if pct >= w {
			level = w
		}
	}
	prev := s.warned[uuid]
	switch {
	case level > prev:
		s.warned[uuid] = level
		msg := fmt.Sprintf("GPU memory at %d%% of the %d MiB share", pct, limit)
		data := map[string]string{"percent": strconv.Itoa(pct)}
		if sl := s.slope[uuid]; sl > 0.5 {
			secs := float64(limit-mib) / sl
			if secs > 0 {
				msg += fmt.Sprintf("; full in about %ds at the current rate", int(secs))
				data["eta_sec"] = strconv.Itoa(int(secs))
			}
		}
		r.d.State.Mutate(func(st *state.State) {
			st.AddEvent(api.Event{At: r.now(), Kind: api.EvShareWarning, SessionID: s.id, Device: uuid, Message: msg, Data: data})
		})
	case level < prev && pct < prev-5:
		s.warned[uuid] = level
	}
}

func joinMax(v []string, n int) string {
	if len(v) > n {
		v = append(v[:n:n], "…")
	}
	out := ""
	for i, x := range v {
		if i > 0 {
			out += ","
		}
		out += x
	}
	return out
}
