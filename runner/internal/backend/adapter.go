package backend

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"os"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/api"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/config"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/gpu"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/profile"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/state"
)

// SessionPrefix names runner sessions after backend instances: inst-<id>.
const SessionPrefix = "inst-"

const (
	reconnectEvery   = 30 * time.Second
	calibrationEvery = 30 * time.Second
	maxMessage       = 480
)

// SessionID is the runner session of a backend instance.
func SessionID(instanceID int64) string { return SessionPrefix + strconv.FormatInt(instanceID, 10) }

// InstanceID parses a session ID made by SessionID.
func InstanceID(sessionID string) (int64, bool) {
	if !strings.HasPrefix(sessionID, SessionPrefix) {
		return 0, false
	}
	id, err := strconv.ParseInt(strings.TrimPrefix(sessionID, SessionPrefix), 10, 64)
	return id, err == nil && id > 0
}

// Backend is what the adapter needs from the HTTP client (faked in tests).
type Backend interface {
	HasNodeToken() bool
	ForgetNodeToken()
	Connect(ctx context.Context, r ConnectReport) (*ConnectReply, error)
	Sync(ctx context.Context) (*SyncResponse, error)
	Heartbeat(ctx context.Context, r HeartbeatReport) error
	Calibration(ctx context.Context, nodeID int64, r CalibrationReport) (*NodeReply, error)
	Status(ctx context.Context, instanceID int64, r StatusReport) (*StatusReply, error)
	HomeDeleted(ctx context.Context, name string) error
	Update(ctx context.Context, nodeID int64, r UpdateReport) (*UpdateReply, error)
}

// HomeStore deletes NAS homes (internal/homes).
type HomeStore interface {
	Delete(ctx context.Context, name string) error
}

// HostInfo describes the machine for the connect report.
type HostInfo struct {
	MachineID string
	Hostname  string
	Address   string
	CPUCores  int
	RAMMiB    int64
	DiskGB    int64
}

type Deps struct {
	Config   *config.Config
	Backend  Backend
	GPU      gpu.Reader
	Profiles *profile.Store
	State    *state.Store
	Host     func() HostInfo
	Log      *slog.Logger
	Now      func() time.Time
	// Homes is nil on nodes without a NAS: they neither run sessions with
	// a home nor delete homes.
	Homes HomeStore
	// Busy, when set, says the node has work that a restart would cut off
	// (a system being saved): no update starts meanwhile.
	Busy func() bool
	// Version is this runner's version; Update the node's update job
	// (nil: the node neither updates itself nor reports a finished update).
	Version string
	Update  Updater
}

// Adapter implements central.Syncer on top of the backend Runner API.
type Adapter struct {
	d Deps

	mu            sync.Mutex
	nodeID        int64
	lastConnect   time.Time
	lastHeartbeat time.Time
	lastCalib     time.Time
	// stopping remembers instances a stop was already sent for.
	stopping map[int64]bool
	// deleteSeen counts consecutive rounds a home was listed for deletion;
	// it is deleted only on the second, so a home that a new instance takes
	// in between is not removed on a stale list.
	deleteSeen map[string]int
	// startedAt is when this runner process started; bootedAt when the machine
	// booted (zero if unknown). Both go with every heartbeat.
	startedAt time.Time
	bootedAt  time.Time
	// updating is set while an update job runs; updateNotBefore holds the
	// next one back after a refusal or a job that stopped early.
	updating        bool
	updateNotBefore time.Time
}

func NewAdapter(d Deps) *Adapter {
	if d.Now == nil {
		d.Now = time.Now
	}
	if d.Log == nil {
		d.Log = slog.Default()
	}
	return &Adapter{d: d, stopping: map[int64]bool{}, deleteSeen: map[string]int{},
		startedAt: d.Now().UTC().Truncate(time.Second), bootedAt: bootTime()}
}

// bootTime reads the machine's boot time (btime in /proc/stat). Zero if it
// cannot be read.
func bootTime() time.Time {
	b, err := os.ReadFile("/proc/stat")
	if err != nil {
		return time.Time{}
	}
	for _, line := range strings.Split(string(b), "\n") {
		if v, ok := strings.CutPrefix(line, "btime "); ok {
			if secs, err := strconv.ParseInt(strings.TrimSpace(v), 10, 64); err == nil {
				return time.Unix(secs, 0).UTC()
			}
		}
	}
	return time.Time{}
}

// NodeID is the backend's id of this node (0 before the first connect).
func (a *Adapter) NodeID() int64 {
	a.mu.Lock()
	defer a.mu.Unlock()
	return a.nodeID
}

// Sync is one round: report results, heartbeat, fetch the desired state,
// report calibration when asked, and turn the desired state into commands.
func (a *Adapter) Sync(ctx context.Context, req *api.SyncRequest) (*api.SyncResponse, error) {
	if err := a.ensureConnected(ctx, req.Snapshot); err != nil {
		return nil, err
	}
	out := &api.SyncResponse{}
	acked, err := a.reportResults(ctx, req)
	out.AckResults = acked
	for _, e := range req.Events {
		a.d.Log.Info("runner event", "kind", e.Kind, "session", e.SessionID, "device", e.Device, "msg", e.Message)
		out.AckEvents = append(out.AckEvents, e.ID)
	}
	if err != nil {
		return a.unauthorized(out, err)
	}
	if err := a.heartbeat(ctx, req.Snapshot); err != nil {
		return a.unauthorized(out, err)
	}
	desired, err := a.d.Backend.Sync(ctx)
	if err != nil {
		return a.unauthorized(out, err)
	}
	var self *SyncNode
	for i := range desired.Nodes {
		if desired.Nodes[i].NodeID == a.NodeID() {
			self = &desired.Nodes[i]
		}
	}
	if self == nil {
		return out, fmt.Errorf("backend: sync has no entry for node %d", a.NodeID())
	}
	if self.Status == NodePending {
		a.reportCalibration(ctx, req.Snapshot)
	}
	out.Commands = a.plan(ctx, req.Snapshot, self, desired)
	a.deleteHomes(ctx, desired.HomesToDelete)
	a.maintain(ctx, req.Snapshot, self, desired, len(out.Commands))
	return out, nil
}

// unauthorized forgets a node token the backend rejects, so the next round
// connects again. Acks gathered so far are still returned.
func (a *Adapter) unauthorized(out *api.SyncResponse, err error) (*api.SyncResponse, error) {
	if IsUnauthorized(err) {
		a.d.Log.Warn("backend rejected the node token; reconnecting")
		a.d.Backend.ForgetNodeToken()
		a.mu.Lock()
		a.nodeID = 0
		a.mu.Unlock()
	}
	if len(out.AckResults) > 0 || len(out.AckEvents) > 0 {
		// The runner applies acks only from a successful sync; the failed
		// part is retried next round anyway.
		a.d.Log.Debug("partial round", "err", err)
		return out, nil
	}
	return nil, err
}

func (a *Adapter) ensureConnected(ctx context.Context, snap api.Snapshot) error {
	a.mu.Lock()
	connected := a.nodeID != 0 && a.d.Backend.HasNodeToken()
	recent := !a.lastConnect.IsZero() && a.d.Now().Sub(a.lastConnect) < reconnectEvery
	a.mu.Unlock()
	if connected {
		return nil
	}
	if recent && !a.d.Backend.HasNodeToken() {
		return ErrNoNodeToken
	}
	a.mu.Lock()
	a.lastConnect = a.d.Now()
	a.mu.Unlock()
	h := a.d.Host()
	r := ConnectReport{MachineID: h.MachineID, Hostname: h.Hostname, Address: h.Address, DriverVersion: snap.Host.Driver,
		CPUCores: h.CPUCores, RAMMiB: h.RAMMiB, DiskGB: h.DiskGB, GPUs: []ConnectedGPU{}}
	devs, _ := a.d.GPU.Devices()
	for _, d := range devs {
		r.GPUs = append(r.GPUs, ConnectedGPU{Index: d.Index, UUID: d.UUID, Model: d.Name, TotalMiB: d.TotalMiB})
	}
	reply, err := a.d.Backend.Connect(ctx, r)
	if err != nil {
		return fmt.Errorf("connect: %w", err)
	}
	if !a.d.Backend.HasNodeToken() {
		return ErrNoNodeToken
	}
	a.mu.Lock()
	a.nodeID = reply.NodeID
	a.mu.Unlock()
	a.d.Log.Info("connected to backend", "node_id", reply.NodeID, "status", reply.Status, "new_token", reply.NodeToken != "")
	return nil
}

// ── results → status reports ──

// reportResults delivers results in order and returns the IDs that the
// backend took or permanently refused. It stops at the first transient
// failure so that the order of reports for one instance is kept.
func (a *Adapter) reportResults(ctx context.Context, req *api.SyncRequest) ([]string, error) {
	started := map[string]time.Time{}
	for _, s := range req.Snapshot.Sessions {
		started[s.SessionID] = s.StartedAt
	}
	var acked []string
	for _, res := range req.Results {
		id, ok := InstanceID(res.SessionID)
		if !ok {
			id, ok = InstanceID(strings.TrimSuffix(res.RequestID, stopSuffix(res.RequestID)))
		}
		if !ok {
			acked = append(acked, res.ID)
			continue
		}
		reports := a.translate(res, req.Snapshot, started[res.SessionID])
		err := a.deliver(ctx, id, reports)
		var ae *APIError
		switch {
		case err == nil:
			acked = append(acked, res.ID)
		case errors.As(err, &ae) && ae.Permanent():
			a.d.Log.Warn("backend refused a status report; dropping it", "instance", id, "phase", res.Phase, "err", err)
			acked = append(acked, res.ID)
		default:
			return acked, err
		}
	}
	return acked, nil
}

// deliver sends the reports in order: the first is the preferred one, the
// rest are fallbacks used when the backend answers 409 (e.g. a session that
// ended before it was ever RUNNING is reported FAILED instead of STOPPED).
func (a *Adapter) deliver(ctx context.Context, id int64, reports []StatusReport) error {
	var err error
	for i, r := range reports {
		_, err = a.d.Backend.Status(ctx, id, r)
		if err == nil || !IsConflict(err) || i == len(reports)-1 {
			return err
		}
	}
	return err
}

func stopSuffix(requestID string) string {
	if i := strings.Index(requestID, "-stop"); i >= 0 {
		return requestID[i:]
	}
	return ""
}

func (a *Adapter) translate(res api.Result, snap api.Snapshot, startedAt time.Time) []StatusReport {
	at := res.At
	if at.IsZero() {
		at = a.d.Now()
	}
	msg := resultMessage(res)
	switch res.Phase {
	case api.PhaseReady:
		if !startedAt.IsZero() {
			at = startedAt
		}
		port := 0
		for _, s := range snap.Sessions {
			if s.SessionID == res.SessionID && s.Tunnel != nil {
				port = s.Tunnel.RemotePort
			}
		}
		return []StatusReport{{Status: StatusRunning, AccessInfo: &AccessInfo{SSHHost: "127.0.0.1", SSHPort: port}, OccurredAt: at, System: systemReport(res.System)}}
	case api.PhaseFailed, api.PhaseRejected:
		return []StatusReport{{Status: StatusFailed, EndReason: EndInitFailed, Message: clip(res.Phase + " " + msg), OccurredAt: at}}
	case api.PhaseEnded:
		if res.EndedAt != nil {
			at = *res.EndedAt
		}
		failed := StatusReport{Status: StatusFailed, EndReason: EndInitFailed, Message: clip("ended before running: " + msg), OccurredAt: at}
		switch res.Reason {
		case api.EndNodeReboot, api.EndLost:
			return []StatusReport{{Status: StatusLost, EndReason: EndNodeLost, Message: msg, OccurredAt: at}, failed}
		}
		reason := EndKilled
		switch res.Reason {
		case api.EndCancelled:
			// The backend keeps the reason recorded when the stop was asked.
			reason = EndUserStop
		case api.EndHostOOM:
			reason = EndHostOOM
		case api.EndGPUOverage:
			reason = EndVRAMOveruse
		case api.EndSystemFull:
			reason = EndDiskOveruse
		}
		return []StatusReport{{Status: StatusStopped, EndReason: reason, Message: msg, ExitCode: res.ExitCode, OccurredAt: at, System: systemReport(res.System)}, failed}
	}
	// accepted, done: nothing to tell the backend.
	return nil
}

func systemReport(s *api.SystemInfo) *SystemReport {
	if s == nil {
		return nil
	}
	return &SystemReport{Outcome: strings.ToUpper(s.Outcome), Bytes: s.Bytes, ArchiveBytes: s.ArchiveBytes, OnNAS: s.OnNAS}
}

// resultMessage is the detail sent with a status report: the runner's
// reason and detail, or nothing for an ordinary stop the user or an admin
// asked for (the backend already records why).
func resultMessage(res api.Result) string {
	if res.Reason == api.EndCancelled && strings.TrimSpace(res.Detail) == "" {
		return ""
	}
	parts := []string{}
	for _, p := range []string{res.Reason, strings.TrimSpace(res.Detail)} {
		if p != "" {
			parts = append(parts, p)
		}
	}
	return clip(strings.Join(parts, ": "))
}

func clip(s string) string {
	s = strings.TrimPrefix(strings.TrimSpace(s), ": ")
	if len(s) > maxMessage {
		return s[:maxMessage]
	}
	return s
}

// ── snapshot → heartbeat ──

var drainReasons = map[string]string{
	"needs_calibration": "NEEDS_CALIBRATION",
	"smoke_pending":     "SMOKE_PENDING",
	"external_process":  "EXTERNAL_PROCESS",
	"overage":           "OVER_SHARE",
	"xid":               "XID",
	"operator":          "OPERATOR",
}

func (a *Adapter) heartbeat(ctx context.Context, snap api.Snapshot) error {
	a.mu.Lock()
	due := a.lastHeartbeat.IsZero() || a.d.Now().Sub(a.lastHeartbeat) >= a.d.Config.Monitor.Heartbeat.Duration
	a.mu.Unlock()
	if !due {
		return nil
	}
	beat := NodeBeat{NodeID: a.NodeID(), Reachable: true, RunnerStartedAt: &a.startedAt, RunnerVersion: a.d.Version}
	if !a.bootedAt.IsZero() {
		beat.BootedAt = &a.bootedAt
	}
	for _, d := range snap.Devices {
		c := CardBeat{Index: d.Index, UUID: d.UUID, Available: len(d.Drains) == 0}
		if !c.Available {
			keys := make([]string, 0, len(d.Drains))
			for k := range d.Drains {
				keys = append(keys, k)
			}
			sort.Strings(keys)
			c.Reason = drainReasons[keys[0]]
			if c.Reason == "" {
				c.Reason = strings.ToUpper(keys[0])
			}
		}
		beat.Cards = append(beat.Cards, c)
	}
	for _, s := range snap.Sessions {
		id, ok := InstanceID(s.SessionID)
		if !ok {
			continue
		}
		ib := InstanceBeat{InstanceID: id}
		for _, g := range s.Devices {
			ib.UsedMiB += g.ObservedMiB
			ib.PeakMiB += g.PeakMiB
		}
		if s.Home != nil {
			used, total := s.Home.UsedMiB, s.Home.TotalMiB
			ib.HomeUsedMiB, ib.HomeTotalMiB = &used, &total
		}
		beat.Instances = append(beat.Instances, ib)
	}
	if err := a.d.Backend.Heartbeat(ctx, HeartbeatReport{SentAt: a.d.Now(), Nodes: []NodeBeat{beat}}); err != nil {
		return err
	}
	a.mu.Lock()
	a.lastHeartbeat = a.d.Now()
	a.mu.Unlock()
	return nil
}

// ── calibration ──

// reportCalibration answers a PENDING node with the profiles measured by
// `tfx-runner calibrate`. The daemon does not re-measure by itself: a card
// without a profile for the current driver makes the report fail with a
// message telling the operator what to run.
func (a *Adapter) reportCalibration(ctx context.Context, snap api.Snapshot) {
	a.mu.Lock()
	recent := !a.lastCalib.IsZero() && a.d.Now().Sub(a.lastCalib) < calibrationEvery
	if !recent {
		a.lastCalib = a.d.Now()
	}
	a.mu.Unlock()
	if recent {
		return
	}
	r := a.calibrationReport(snap)
	reply, err := a.d.Backend.Calibration(ctx, a.NodeID(), r)
	if err != nil {
		a.d.Log.Warn("calibration report failed", "err", err)
		return
	}
	a.d.Log.Info("calibration reported", "success", r.Success, "status", reply.Status, "error", r.Error)
}

func (a *Adapter) calibrationReport(snap api.Snapshot) CalibrationReport {
	h := a.d.Host()
	r := CalibrationReport{DriverVersion: snap.Host.Driver, CPUCores: h.CPUCores, RAMMiB: h.RAMMiB, DiskGB: h.DiskGB}
	devs, err := a.d.GPU.Devices()
	if err != nil {
		r.Error = "read GPUs: " + err.Error()
		return r
	}
	var idle int64
	var missing []string
	for _, d := range devs {
		p, ok := a.bestProfile(d.Name, snap.Host.Driver)
		if !ok {
			missing = append(missing, fmt.Sprintf("GPU %d (%s)", d.Index, d.Name))
			continue
		}
		if p.IdleHostAvailMiB > idle {
			idle = p.IdleHostAvailMiB
		}
		r.GPUs = append(r.GPUs, CalibratedGPU{Index: d.Index, UUID: d.UUID, Model: d.Name, TotalMiB: d.TotalMiB,
			PoolMiB: p.PoolMiB, ContextMiB: p.ContextDebitMiB, LossMiB: p.LossWarmMiB, OvershootMiB: p.OverageMiB,
			MarginMiB: p.MarginMiB})
	}
	if len(missing) > 0 || len(devs) == 0 {
		r.GPUs = nil
		r.Error = fmt.Sprintf("no calibration profile for driver %s on %s; run `tfx-runner calibrate` on the node (daemon stopped), start the runner again, then ask for calibration in the admin console",
			snap.Host.Driver, strings.Join(missing, ", "))
		if len(devs) == 0 {
			r.Error = "no GPUs visible to NVML"
		}
		return r
	}
	r.Success = true
	r.RecommendedMaxInstances = profile.NodeHeadcountCap(idle)
	if cap := a.d.Config.HeadcountCap; cap > 0 {
		r.RecommendedMaxInstances = cap
	}
	return r
}

// profileImage is the image whose calibration profile an instance uses.
func profileImage(s Spec) string {
	if s.CalibrationImage != "" {
		return s.CalibrationImage
	}
	return s.Image
}

// bestProfile picks, for a card model and driver, the profile with the
// largest warm loss among the allowed images (the safest numbers).
func (a *Adapter) bestProfile(model, driver string) (profile.Profile, bool) {
	var best profile.Profile
	found := false
	for _, p := range a.d.Profiles.All() {
		if p.Key.Model != model || p.Key.Driver != driver {
			continue
		}
		if !found || p.LossWarmMiB > best.LossWarmMiB {
			best, found = p, true
		}
	}
	return best, found
}

// ── desired state → commands ──

func (a *Adapter) plan(ctx context.Context, snap api.Snapshot, self *SyncNode, desired *SyncResponse) []api.Command {
	live := map[string]api.Session{}
	for _, s := range snap.Sessions {
		live[s.SessionID] = s
	}
	known := map[string]state.Session{}
	requests := map[string]bool{}
	a.d.State.View(func(st *state.State) {
		for k, v := range st.Sessions {
			known[k] = *v
		}
		for k := range st.Requests {
			requests[k] = true
		}
	})
	var cmds []api.Command
	var waiting []SyncInstance
	seen := map[int64]bool{}
	for _, in := range desired.Instances {
		seen[in.InstanceID] = true
		if in.Placement == nil {
			if in.Status == StatusRequested && in.Desired == DesiredRunning {
				waiting = append(waiting, in)
			}
			continue
		}
		if in.Placement.NodeID != self.NodeID {
			continue
		}
		sid := SessionID(in.InstanceID)
		s, isLive := live[sid]
		ks, isKnown := known[sid]
		switch {
		case in.Desired == DesiredStopped:
			if isLive {
				if s.State != api.StateStopping && !a.stopSent(in.InstanceID) {
					cmds = append(cmds, api.Command{
						RequestID: fmt.Sprintf("%s-stop-%d", sid, a.d.Now().UnixNano()),
						Type:      api.CmdStop, Stop: &api.StopSpec{SessionID: sid}})
					a.markStop(in.InstanceID)
				}
				continue
			}
			if isKnown && !ks.Ended {
				// accepted, waiting in the start queue: stop once it is live.
				continue
			}
			// Nothing runs here for it (never created, or already reported):
			// tell the backend the stop is done.
			if in.Status == StatusStopping {
				a.reportNow(ctx, in.InstanceID, StatusReport{Status: StatusStopped, EndReason: EndUserStop,
					Message: "no session on the node", OccurredAt: a.d.Now()})
			}
		case in.Status == StatusProvisioning && !isLive && !isKnown && !requests[sid]:
			// Claimed but never handed to the runner (e.g. a restart in
			// between): create it now with the values recorded at the claim.
			if c, ok := a.createCommand(in, self, in.Placement.Indexes(), in.Spec.VRAMLimitMiB, in.TunnelPort, in.NotebookTunnelPort, in.Spec.ComputeLimitPct, snap); ok {
				cmds = append(cmds, c)
			}
		case in.Status == StatusRunning && !isLive && !isKnown:
			// No container and no record (state lost, container removed by hand).
			a.reportNow(ctx, in.InstanceID, StatusReport{Status: StatusLost, EndReason: EndNodeLost,
				Message: "session not found on the node", OccurredAt: a.d.Now()})
		case in.Status == StatusRunning && !isLive && ks.Ended:
			// The end was reported this round or earlier and the backend did not
			// take it; results are delivered before planning, so none is pending.
			a.reportNow(ctx, in.InstanceID, StatusReport{Status: StatusStopped, EndReason: EndKilled,
				Message: "session ended on the node", OccurredAt: a.d.Now()})
		}
	}
	a.forgetStops(seen)
	if self.Status == NodeActive {
		cmds = append(cmds, a.claim(ctx, snap, self, desired, waiting, requests)...)
	}
	return cmds
}

func (a *Adapter) stopSent(id int64) bool {
	a.mu.Lock()
	defer a.mu.Unlock()
	return a.stopping[id]
}

func (a *Adapter) markStop(id int64) {
	a.mu.Lock()
	a.stopping[id] = true
	a.mu.Unlock()
}

func (a *Adapter) forgetStops(seen map[int64]bool) {
	a.mu.Lock()
	for id := range a.stopping {
		if !seen[id] {
			delete(a.stopping, id)
		}
	}
	a.mu.Unlock()
}

func (a *Adapter) reportNow(ctx context.Context, id int64, r StatusReport) {
	if _, err := a.d.Backend.Status(ctx, id, r); err != nil {
		a.d.Log.Warn("status report", "instance", id, "status", r.Status, "err", err)
	}
}

// claim places waiting instances on this node's cards, oldest request
// first: check the card's free tier slots, the runner's own ledger view
// and the image calibration, then claim with PROVISIONING. Only a claim the
// backend accepts becomes a create_session command.
// claim takes waiting instances, oldest first, for this node's cards. The
// backend sends, per card, how many more of each option fit (from the cards'
// free memory); the runner checks its own measured free memory too, picks the
// best cards and asks the backend to confirm (PROVISIONING). A slice goes on
// the fullest card it fits (keeping whole cards free); a whole-card option
// takes empty cards, smallest first, CardCount of the same model.
func (a *Adapter) claim(ctx context.Context, snap api.Snapshot, self *SyncNode, desired *SyncResponse,
	waiting []SyncInstance, requests map[string]bool) []api.Command {
	if len(waiting) == 0 {
		return nil
	}
	sort.SliceStable(waiting, func(i, j int) bool { return waiting[i].CreatedAt.Before(waiting[j].CreatedAt) })
	models := map[string]ModelConstant{}
	for _, m := range desired.GPUModels {
		models[m.Name] = m
	}
	devByIndex := map[int]api.Device{}
	for _, d := range snap.Devices {
		devByIndex[d.Index] = d
	}
	taken := map[[2]int64]int{} // (gpu index, tier) → claimed this round
	freeMiB := map[int]int64{}
	for _, d := range snap.Devices {
		freeMiB[d.Index] = d.FreeMiB
	}
	sliced := map[int]bool{}     // a slice was claimed on the card this round
	wholeTaken := map[int]bool{} // the card was claimed whole this round
	sessions := snap.Host.SessionCount
	var cmds []api.Command
	for _, in := range waiting {
		sid := SessionID(in.InstanceID)
		if requests[sid] {
			continue
		}
		if cap := snap.Host.HeadcountCap; cap > 0 && sessions >= cap {
			break
		}
		want := in.Spec.CardCount
		if want < 1 || !in.Spec.Whole {
			want = 1
		}
		type candidate struct {
			gpu  SyncGPU
			dev  api.Device
			need int64
		}
		var cands []candidate
		for _, g := range self.GPUs {
			d, ok := devByIndex[g.Index]
			if !ok || g.UnavailableReason != "" || len(d.Drains) > 0 || wholeTaken[g.Index] {
				continue
			}
			free := 0
			for _, t := range g.Tiers {
				if t.TierID == in.Spec.TierID {
					free = t.Slots - t.Used - taken[[2]int64{int64(g.Index), t.TierID}]
				}
			}
			if free <= 0 {
				continue
			}
			m := models[d.Model]
			need := in.Spec.UsableMiB + m.LossMiB + m.MarginMiB
			if in.Spec.Whole {
				// The whole card: nothing else on it, ours or anyone's.
				need = d.PoolMiB - m.MarginMiB
				if sliced[g.Index] {
					continue
				}
			}
			if freeMiB[g.Index] < need {
				continue
			}
			if _, ok := a.d.Profiles.Get(profile.Key{Model: d.Model, Driver: snap.Host.Driver, ImageDigest: config.ImageDigest(profileImage(in.Spec))}); !ok {
				a.d.Log.Debug("image not calibrated on this card; leaving the instance to other nodes",
					"instance", in.InstanceID, "image", in.Spec.Image, "gpu", g.Index)
				continue
			}
			cands = append(cands, candidate{gpu: g, dev: d, need: need})
		}
		sort.SliceStable(cands, func(i, j int) bool {
			if in.Spec.Whole {
				return cands[i].dev.PoolMiB < cands[j].dev.PoolMiB
			}
			return freeMiB[cands[i].gpu.Index] < freeMiB[cands[j].gpu.Index]
		})
		picked := pickCards(cands, want, func(c candidate) string { return c.dev.Model })
		if len(picked) < want {
			continue
		}
		first := picked[0]
		idx := first.gpu.Index
		report := StatusReport{Status: StatusProvisioning, NodeID: self.NodeID, GPUIndex: &idx, GPUUUID: first.dev.UUID,
			OccurredAt: a.d.Now()}
		indexes := make([]int, 0, len(picked))
		for _, c := range picked {
			indexes = append(indexes, c.gpu.Index)
			if want > 1 {
				report.GPUIndexes = append(report.GPUIndexes, c.gpu.Index)
				report.GPUUUIDs = append(report.GPUUUIDs, c.dev.UUID)
			}
		}
		reply, err := a.d.Backend.Status(ctx, in.InstanceID, report)
		if err != nil {
			a.d.Log.Info("claim not taken", "instance", in.InstanceID, "gpus", indexes, "err", err)
			continue
		}
		c, ok := a.createCommand(in, self, indexes, reply.VRAMLimitMiB, reply.TunnelPort, reply.NotebookTunnelPort, reply.ComputeLimitPct, snap)
		if !ok {
			continue
		}
		cmds = append(cmds, c)
		for _, p := range picked {
			taken[[2]int64{int64(p.gpu.Index), in.Spec.TierID}]++
			if in.Spec.Whole {
				wholeTaken[p.gpu.Index] = true
				freeMiB[p.gpu.Index] = 0
			} else {
				sliced[p.gpu.Index] = true
				freeMiB[p.gpu.Index] -= p.need
			}
		}
		sessions++
		a.d.Log.Info("claimed", "instance", in.InstanceID, "gpus", indexes, "limit_mib", reply.VRAMLimitMiB, "tunnel_port", reply.TunnelPort)
	}
	return cmds
}

// pickCards returns the first want candidates (in their order) that share a
// model, or fewer if no model has enough.
func pickCards[T any](cands []T, want int, model func(T) string) []T {
	if want <= 1 {
		if len(cands) == 0 {
			return nil
		}
		return cands[:1]
	}
	byModel := map[string][]T{}
	for _, c := range cands {
		m := model(c)
		byModel[m] = append(byModel[m], c)
		if len(byModel[m]) == want {
			return byModel[m]
		}
	}
	return nil
}

func (a *Adapter) createCommand(in SyncInstance, self *SyncNode, gpuIndexes []int, limitMiB int64, tunnelPort, nbTunnelPort, computePct int,
	snap api.Snapshot) (api.Command, bool) {
	uuids := map[int]string{}
	for _, d := range snap.Devices {
		uuids[d.Index] = d.UUID
	}
	var devices []api.DeviceReq
	for _, i := range gpuIndexes {
		if uuids[i] == "" {
			devices = nil
			break
		}
		devices = append(devices, api.DeviceReq{UUID: uuids[i], LimitMiB: limitMiB})
	}
	if len(devices) == 0 || limitMiB <= 0 || tunnelPort <= 0 {
		a.d.Log.Warn("cannot build the session", "instance", in.InstanceID, "gpus", gpuIndexes, "limit", limitMiB, "port", tunnelPort)
		return api.Command{}, false
	}
	sid := SessionID(in.InstanceID)
	cs := &api.CreateSpec{
		SessionID:         sid,
		Kind:              api.KindInteractive,
		User:              api.User{ID: strconv.FormatInt(in.Spec.User.UserID, 10), Name: in.Spec.SSHUsername, UID: in.Spec.User.UID, GID: in.Spec.User.UID},
		Image:             in.Spec.Image,
		CalibrationImage:  in.Spec.CalibrationImage,
		Devices:           devices,
		SSHAuthorizedKeys: in.SSHPublicKeys,
		TunnelRemotePort:  tunnelPort,
		Env:               in.Spec.Env,
	}
	if computePct > 0 && computePct < 100 {
		cs.SMLimitPercent = computePct
	}
	if h := in.Spec.Home; h != nil && a.d.Homes != nil {
		cs.Home = &api.HomeSpec{Name: h.Name, SizeGB: h.SizeGB, ResetSystem: h.ResetSystem}
	}
	// A notebook needs its path, its tunnel port and the token; without all
	// three the instance starts with SSH only.
	if nb := in.Spec.Notebook; nb != nil && nbTunnelPort > 0 && in.Spec.Env["JUPYTER_TOKEN"] != "" {
		cs.Notebook = &api.NotebookSpec{BasePath: nb.BasePath, TunnelRemotePort: nbTunnelPort}
	}
	return api.Command{RequestID: sid, Type: api.CmdCreate, Create: cs}, true
}

// deleteHomes removes NAS homes the backend lists in two consecutive rounds
// and reports each deletion. Any node with the NAS may do it.
func (a *Adapter) deleteHomes(ctx context.Context, names []string) {
	if a.d.Homes == nil {
		return
	}
	listed := map[string]bool{}
	for _, n := range names {
		listed[n] = true
	}
	a.mu.Lock()
	var due []string
	for n := range listed {
		a.deleteSeen[n]++
		if a.deleteSeen[n] >= 2 {
			due = append(due, n)
		}
	}
	for n := range a.deleteSeen {
		if !listed[n] {
			delete(a.deleteSeen, n)
		}
	}
	a.mu.Unlock()
	for _, n := range due {
		if err := a.d.Homes.Delete(ctx, n); err != nil {
			a.d.Log.Warn("delete home", "home", n, "err", err)
			continue
		}
		if err := a.d.Backend.HomeDeleted(ctx, n); err != nil {
			a.d.Log.Warn("report deleted home", "home", n, "err", err)
			continue
		}
		a.mu.Lock()
		delete(a.deleteSeen, n)
		a.mu.Unlock()
		a.d.Log.Info("home deleted", "home", n)
	}
}
