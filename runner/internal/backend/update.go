package backend

import (
	"context"
	"errors"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/api"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/update"
)

// Updater is the node's update job (internal/update).
type Updater interface {
	Pending() (*update.Pending, bool)
	Clear()
	Run(ctx context.Context, plan update.Plan, before update.State) (update.Result, error)
	Apply(ctx context.Context, o update.Outcome) error
	// SystemRunAt is when the node last applied the system's updates.
	SystemRunAt() time.Time
}

const (
	// updateAskAgain is the wait after the backend refused an update (an
	// instance was just placed, or an earlier failure is not cleared yet);
	// updateRetry the wait after a job that stopped before it finished.
	updateAskAgain = 10 * time.Minute
	updateRetry    = time.Hour
)

// maintain is the automatic update's part of a round. A node that came back
// from a restart or reboot of an update reports how it went. Otherwise an
// idle node starts an update when the system's updates are due or the
// administrators approved a runner release other than the one running.
// Idle means no instance here, none on the way, and, when the system is to
// be updated too, no GPU process from outside the platform.
func (a *Adapter) maintain(ctx context.Context, snap api.Snapshot, self *SyncNode, desired *SyncResponse, commands int) {
	u := a.d.Update
	if u == nil {
		return
	}
	if p, ok := u.Pending(); ok {
		a.reportUpdate(ctx, snap, p)
		return
	}
	m := a.d.Config.Maintenance
	plan := desired.Update
	if !m.Enabled || plan == nil || plan.IntervalHours <= 0 || self.Status != NodeActive {
		return
	}
	if len(snap.Sessions) > 0 || len(desired.Instances) > 0 || commands > 0 {
		return
	}
	if a.d.Busy != nil && a.d.Busy() {
		return
	}
	now := a.d.Now()
	newer := plan.RunnerVersion != "" && plan.RunnerVersion != a.d.Version
	// When the system's updates are due is the node's own record: the
	// backend's last update also counts jobs that only replaced the runner.
	due := false
	if m.SystemUpdate {
		last := u.SystemRunAt()
		due = last.IsZero() || now.Sub(last) >= time.Duration(plan.IntervalHours)*time.Hour
	}
	if due {
		for _, d := range snap.Devices {
			if d.ExternalMiB > 0 {
				due = false
			}
		}
	}
	if !newer && !due {
		return
	}
	a.mu.Lock()
	if a.updating || now.Before(a.updateNotBefore) {
		a.mu.Unlock()
		return
	}
	a.updating = true
	a.mu.Unlock()
	// The system's updates only when they are due: a newly approved runner
	// alone replaces the program and restarts it, nothing else.
	p := update.Plan{System: due}
	if newer {
		p.RunnerVersion, p.BundleURL, p.BundleSHA256 = plan.RunnerVersion, plan.BundleURL, plan.BundleSHA256
	}
	// The job outlives this round: the rounds go on beside it, and the
	// backend places nothing here once it has granted the request.
	go a.runUpdate(context.WithoutCancel(ctx), p, update.State{GPUs: len(snap.Devices), Driver: snap.Host.Driver})
}

func (a *Adapter) runUpdate(ctx context.Context, plan update.Plan, before update.State) {
	defer func() {
		a.mu.Lock()
		a.updating = false
		a.mu.Unlock()
	}()
	hold := func(d time.Duration) {
		a.mu.Lock()
		a.updateNotBefore = a.d.Now().Add(d)
		a.mu.Unlock()
	}
	reply, err := a.d.Backend.Update(ctx, a.NodeID(), UpdateReport{Phase: UpdateRequest, RunnerVersion: a.d.Version})
	if err != nil {
		a.d.Log.Warn("update: asking the backend failed", "err", err)
		hold(updateAskAgain)
		return
	}
	if !reply.Granted {
		a.d.Log.Info("update: the backend does not allow an update now")
		hold(updateAskAgain)
		return
	}
	a.d.Log.Info("update: started", "runner", plan.RunnerVersion, "system", plan.System)
	res, err := a.d.Update.Run(ctx, plan, before)
	if err != nil {
		a.d.Log.Warn("update: stopped", "err", err)
		hold(updateRetry)
		a.sendUpdate(ctx, UpdateReport{Phase: UpdateAborted, Message: clipMessage(err.Error()), RunnerVersion: a.d.Version})
		return
	}
	if res.Outcome == update.Done {
		a.sendUpdate(ctx, UpdateReport{Phase: UpdateFinished, Message: clipMessage(res.Note), RunnerVersion: a.d.Version})
		return
	}
	if err := a.d.Update.Apply(ctx, res.Outcome); err != nil {
		// The reboot did not start. The node is as it was, except for a
		// runner program that may have been replaced: report, and restart
		// into it.
		a.d.Log.Warn("update: reboot failed", "err", err)
		p, _ := a.d.Update.Pending()
		a.d.Update.Clear()
		a.sendUpdate(ctx, UpdateReport{Phase: UpdateFinished, Message: clipMessage(err.Error()), RunnerVersion: a.d.Version})
		if p != nil && p.WantVersion != "" {
			_ = a.d.Update.Apply(ctx, update.Restart)
		}
	}
}

// reportUpdate checks the node after the restart or reboot of an update and
// tells the backend. The note stays until the backend has the report.
func (a *Adapter) reportUpdate(ctx context.Context, snap api.Snapshot, p *update.Pending) {
	r := UpdateReport{Phase: UpdateFinished, Message: clipMessage(p.Note), RunnerVersion: a.d.Version}
	if err := update.Check(*p, update.State{GPUs: len(snap.Devices), Driver: snap.Host.Driver}, a.d.Version); err != nil {
		r.Phase, r.Message = UpdateFailed, clipMessage(err.Error())
		a.d.Log.Error("update: the node does not pass the check after the update", "err", err)
	} else {
		a.d.Log.Info("update: finished", "from", p.FromVersion, "version", a.d.Version, "rebooted", p.Rebooted)
	}
	if _, err := a.d.Backend.Update(ctx, a.NodeID(), r); err != nil {
		var e *APIError
		if !errors.As(err, &e) || e.Status < 400 || e.Status >= 500 || IsUnauthorized(err) {
			a.d.Log.Warn("update: report not delivered, trying again next round", "err", err)
			return
		}
		a.d.Log.Warn("update: the backend refused the report", "err", err)
	}
	a.d.Update.Clear()
}

func (a *Adapter) sendUpdate(ctx context.Context, r UpdateReport) {
	if _, err := a.d.Backend.Update(ctx, a.NodeID(), r); err != nil {
		a.d.Log.Warn("update: report not delivered", "phase", r.Phase, "err", err)
	}
}

// clipMessage keeps a message within the backend's 300 characters.
func clipMessage(s string) string {
	if r := []rune(s); len(r) > 300 {
		return string(r[:300])
	}
	return s
}
