package runner

import (
	"sort"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/api"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/state"
)

// Snapshot is the full node state sent on every sync.
func (r *Runner) Snapshot() api.Snapshot {
	now := r.now()
	devs := r.ledger.Devices()
	snap := api.Snapshot{TakenAt: now}
	alloc := map[string]map[string]int{} // session → uuid → index in devs
	for i, d := range devs {
		snap.Devices = append(snap.Devices, api.Device{
			UUID: d.UUID, Index: d.Index, Model: d.Model, PoolMiB: d.PoolMiB,
			FreeMiB: d.FreeMiB, ExternalMiB: d.ExternalMiB, Drains: d.Drains,
		})
		for _, a := range d.Allocs {
			if alloc[a.Session] == nil {
				alloc[a.Session] = map[string]int{}
			}
			alloc[a.Session][d.UUID] = i
		}
	}

	var st map[string]state.Session
	r.d.State.View(func(s *state.State) {
		st = make(map[string]state.Session, len(s.Sessions))
		for k, v := range s.Sessions {
			c := *v
			c.MiBSeconds = map[string]float64{}
			for u, x := range v.MiBSeconds {
				c.MiBSeconds[u] = x
			}
			st[k] = c
		}
	})

	r.mu.Lock()
	for _, s := range r.sessions {
		ss := api.Session{SessionID: s.id, RequestID: s.requestID, State: s.state, StartedAt: s.startedAt}
		for i, u := range s.devices {
			g := api.SessionGPU{UUID: u, LimitMiB: s.limits[i], UsableMiB: max(0, s.limits[i]-s.lossWarm[i])}
			if di, ok := alloc[s.id][u]; ok {
				for _, a := range devs[di].Allocs {
					if a.Session == s.id {
						g.ObservedMiB, g.PeakMiB, g.Over = a.ObservedMiB, a.PeakMiB, a.Over()
					}
				}
			}
			g.MiBSeconds = st[s.id].MiBSeconds[u]
			ss.Devices = append(ss.Devices, g)
			if s.over[u] {
				ss.Warnings = append(ss.Warnings, "over_share:"+u)
			}
		}
		if r.d.Homes != nil && r.d.HomeUsage != nil {
			if _, mounted := r.d.Homes.Mounted(r.homeDir(s.id)); mounted {
				if used, total, err := r.d.HomeUsage(r.homeDir(s.id)); err == nil {
					ss.Home = &api.HomeUsage{UsedMiB: used, TotalMiB: total}
				}
			}
		}
		if s.kind == api.KindInteractive && s.remotePort > 0 {
			ts := &api.TunnelStatus{RemotePort: s.remotePort}
			if t, ok := r.d.Tunnels.Status(s.id); ok {
				ts.Up, ts.Restarts, ts.LastError, ts.Since = t.Up, t.Restarts, t.LastError, t.Since
			}
			ss.Tunnel = ts
		}
		snap.Sessions = append(snap.Sessions, ss)
	}
	r.mu.Unlock()
	sort.Slice(snap.Sessions, func(i, j int) bool { return snap.Sessions[i].SessionID < snap.Sessions[j].SessionID })

	for _, p := range r.d.Profiles.All() {
		if p.Key.Driver != r.driver {
			continue
		}
		snap.Profiles = append(snap.Profiles, api.ProfileReport{
			Model: p.Key.Model, Driver: p.Key.Driver, ImageDigest: p.Key.ImageDigest,
			LossWarmMiB: p.LossWarmMiB, MarginMiB: p.MarginMiB, ContextDebitMiB: p.ContextDebitMiB, Estimated: p.Estimated,
		})
	}

	mem, _ := r.d.Host.MemAvailableMiB()
	snap.Host = api.Host{
		BootID: r.bootID, Kernel: r.kernel, Driver: r.driver, MemAvailableMiB: mem,
		HeadcountCap: r.ledger.HeadcountCap(), SessionCount: r.ledger.Sessions(), LinkSpeedMbps: r.link,
	}
	if r.cfg.Storage.Root != "" {
		ok := r.storageOK()
		snap.Host.StorageOK = &ok
	}
	// Accepting is the runner's own view; central should also treat a node
	// it has not heard from as not accepting.
	snap.Accepting = r.anyDeviceOpen(snap.Devices)
	return snap
}

func (r *Runner) anyDeviceOpen(ds []api.Device) bool {
	for _, d := range ds {
		if len(d.Drains) == 0 && d.FreeMiB > 0 {
			return true
		}
	}
	return false
}

// storageOK checks the NAS root at most once a minute.
func (r *Runner) storageOK() bool {
	r.mu.Lock()
	if !r.storageAt.IsZero() && r.now().Sub(r.storageAt) < time.Minute {
		ok := r.storageLast
		r.mu.Unlock()
		return ok
	}
	r.mu.Unlock()
	err := r.cfg.Storage.Mounted()
	if err == nil {
		err = r.d.StorageCheck(r.cfg.Storage.Root)
	}
	r.mu.Lock()
	prev, first := r.storageLast, r.storageAt.IsZero()
	r.storageLast, r.storageAt = err == nil, r.now()
	r.mu.Unlock()
	if err != nil && (prev || first) {
		r.event(api.Event{Kind: api.EvStorage, Message: "NAS check failed: " + err.Error()})
	}
	return err == nil
}
