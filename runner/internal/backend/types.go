// Package backend connects the runner to the team backend's Runner API
// (/internal/runner/** in CAPS-GPU-Server-Manage).
//
// The runner core still speaks the command protocol of internal/api
// (snapshot + results + events in, commands out). Adapter sits behind the
// central.Syncer seam and translates both ways:
//
//   - backend desired state (GET /internal/runner/sync) → create_session /
//     stop_session commands, after claiming the placement with a
//     PROVISIONING status report;
//   - runner results → instance status reports, runner snapshot →
//     heartbeat (card availability, per-instance VRAM usage);
//   - node status PENDING → calibration report from the stored profiles.
//
// The shared registration token is used only for POST /nodes/connect; the
// per-node token it returns once is stored next to the state and used for
// everything else.
package backend

import (
	"time"
)

// Instance statuses and end reasons as the backend names them.
const (
	StatusRequested    = "REQUESTED"
	StatusProvisioning = "PROVISIONING"
	StatusRunning      = "RUNNING"
	StatusStopping     = "STOPPING"
	StatusStopped      = "STOPPED"
	StatusFailed       = "FAILED"
	StatusLost         = "LOST"

	DesiredRunning = "RUNNING"
	DesiredStopped = "STOPPED"

	EndUserStop    = "USER_STOP"
	EndHostOOM     = "HOST_OOM"
	EndKilled      = "KILLED"
	EndVRAMOveruse = "VRAM_OVERUSE"
	EndDiskOveruse = "DISK_OVERUSE"
	EndInitFailed  = "INIT_FAILED"
	EndNodeLost    = "NODE_LOST"

	NodePending = "PENDING"
	NodeActive  = "ACTIVE"
)

type ConnectReport struct {
	MachineID     string         `json:"machineId"`
	Hostname      string         `json:"hostname"`
	Address       string         `json:"address"`
	DriverVersion string         `json:"driverVersion,omitempty"`
	CPUCores      int            `json:"cpuCores,omitempty"`
	RAMMiB        int64          `json:"ramMib,omitempty"`
	DiskGB        int64          `json:"diskGb,omitempty"`
	GPUs          []ConnectedGPU `json:"gpus"`
}

type ConnectedGPU struct {
	Index    int    `json:"index"`
	UUID     string `json:"uuid,omitempty"`
	Model    string `json:"model"`
	TotalMiB int64  `json:"totalMib,omitempty"`
}

type ConnectReply struct {
	NodeID    int64  `json:"nodeId"`
	Status    string `json:"status"`
	NodeToken string `json:"nodeToken,omitempty"`
}

type HeartbeatReport struct {
	SentAt time.Time  `json:"sentAt"`
	Nodes  []NodeBeat `json:"nodes"`
}

type NodeBeat struct {
	NodeID    int64          `json:"nodeId"`
	Reachable bool           `json:"reachable"`
	Cards     []CardBeat     `json:"cards,omitempty"`
	Instances []InstanceBeat `json:"instances,omitempty"`
	// RunnerStartedAt and BootedAt let the backend tell, after a gap in
	// heartbeats, whether the runner restarted, the machine rebooted or only
	// the connection was lost.
	RunnerStartedAt *time.Time `json:"runnerStartedAt,omitempty"`
	BootedAt        *time.Time `json:"bootedAt,omitempty"`
	// RunnerVersion is this runner's version (the release tag).
	RunnerVersion string `json:"runnerVersion,omitempty"`
}

type CardBeat struct {
	Index     int    `json:"index"`
	UUID      string `json:"uuid,omitempty"`
	Available bool   `json:"available"`
	Reason    string `json:"reason,omitempty"`
}

type InstanceBeat struct {
	InstanceID int64 `json:"instanceId"`
	UsedMiB    int64 `json:"usedMib"`
	PeakMiB    int64 `json:"peakMib"`
	// Pointers: 0 MiB used is a value to report, not an absent one.
	HomeUsedMiB  *int64 `json:"homeUsedMib,omitempty"`
	HomeTotalMiB *int64 `json:"homeTotalMib,omitempty"`
}

type CalibrationReport struct {
	Success                 bool            `json:"success"`
	DurationSec             int             `json:"durationSec,omitempty"`
	DriverVersion           string          `json:"driverVersion,omitempty"`
	CPUCores                int             `json:"cpuCores,omitempty"`
	RAMMiB                  int64           `json:"ramMib,omitempty"`
	DiskGB                  int64           `json:"diskGb,omitempty"`
	RecommendedMaxInstances int             `json:"recommendedMaxInstances,omitempty"`
	GPUs                    []CalibratedGPU `json:"gpus,omitempty"`
	Error                   string          `json:"error,omitempty"`
}

type CalibratedGPU struct {
	Index        int    `json:"index"`
	UUID         string `json:"uuid,omitempty"`
	Model        string `json:"model"`
	TotalMiB     int64  `json:"totalMib"`
	PoolMiB      int64  `json:"poolMib"`
	ContextMiB   int64  `json:"contextMib"`
	LossMiB      int64  `json:"lossMib"`
	OvershootMiB int64  `json:"overshootMib"`
	MarginMiB    int64  `json:"marginMib"`
}

type NodeReply struct {
	NodeID int64  `json:"nodeId"`
	Status string `json:"status"`
}

type StatusReport struct {
	Status   string `json:"status"`
	NodeID   int64  `json:"nodeId,omitempty"`
	GPUIndex *int   `json:"gpuIndex,omitempty"`
	GPUUUID  string `json:"gpuUuid,omitempty"`
	// GPUIndexes and GPUUUIDs list every card of a multi-card claim (the first
	// is GPUIndex); empty for one card.
	GPUIndexes []int       `json:"gpuIndexes,omitempty"`
	GPUUUIDs   []string    `json:"gpuUuids,omitempty"`
	AccessInfo *AccessInfo `json:"accessInfo,omitempty"`
	EndReason  string      `json:"endReason,omitempty"`
	Message    string      `json:"message,omitempty"`
	ExitCode   *int        `json:"exitCode,omitempty"`
	OccurredAt time.Time   `json:"occurredAt"`
	// System, with RUNNING and STOPPED of an instance with sudo: what
	// happened to the system saved for its home.
	System *SystemReport `json:"system,omitempty"`
}

// SystemReport: Outcome is APPLIED, NONE or IMAGE_CHANGED with RUNNING and
// SAVED, TOO_LARGE, SYSTEM_FULL or FAILED with STOPPED (api.SystemInfo).
// Bytes is the size before compression, ArchiveBytes the size on the NAS.
type SystemReport struct {
	Outcome      string `json:"outcome"`
	Bytes        int64  `json:"bytes,omitempty"`
	ArchiveBytes int64  `json:"archiveBytes,omitempty"`
	OnNAS        bool   `json:"onNas,omitempty"`
}

type AccessInfo struct {
	SSHHost         string `json:"sshHost,omitempty"`
	SSHPort         int    `json:"sshPort,omitempty"`
	JupyterPort     int    `json:"jupyterPort,omitempty"`
	TensorboardPort int    `json:"tensorboardPort,omitempty"`
}

type StatusReply struct {
	InstanceID      int64  `json:"instanceId"`
	Status          string `json:"status"`
	Desired         string `json:"desired"`
	ComputeLimitPct int    `json:"computeLimitPct,omitempty"`
	VRAMLimitMiB    int64  `json:"vramLimitMib,omitempty"`
	TunnelPort      int    `json:"tunnelPort,omitempty"`
	// NotebookTunnelPort is set when the instance has a notebook (JupyterLab).
	NotebookTunnelPort int `json:"notebookTunnelPort,omitempty"`
}

type SyncResponse struct {
	ServerTime          time.Time       `json:"serverTime"`
	Nodes               []SyncNode      `json:"nodes"`
	Instances           []SyncInstance  `json:"instances"`
	SmallerToleranceMiB int             `json:"smallerToleranceMib"`
	GPUModels           []ModelConstant `json:"gpuModels"`
	Images              []ImageRef      `json:"images"`
	// HomesToDelete are NAS homes no active instance uses that are due for
	// deletion (retention, or the owner or an admin asked).
	HomesToDelete []string `json:"homesToDelete,omitempty"`
	// Update is the automatic update planned for this node.
	Update *UpdatePlan `json:"update,omitempty"`
}

// UpdatePlan is the administrators' setting for automatic updates: how often
// an idle node applies the system's updates (0 = automatic updates are off),
// the runner release they approved, and when this node last finished one.
type UpdatePlan struct {
	IntervalHours int        `json:"intervalHours"`
	RunnerVersion string     `json:"runnerVersion,omitempty"`
	BundleURL     string     `json:"bundleUrl,omitempty"`
	BundleSHA256  string     `json:"bundleSha256,omitempty"`
	LastUpdateAt  *time.Time `json:"lastUpdateAt,omitempty"`
}

// Phases of an update report.
const (
	UpdateRequest  = "REQUEST"
	UpdateFinished = "FINISHED"
	UpdateFailed   = "FAILED"
	UpdateAborted  = "ABORTED"
)

// UpdateReport asks for permission to update (REQUEST) or says how the
// update ended. While a node is updating, and after a FAILED report until an
// administrator clears it, the backend places nothing on it.
type UpdateReport struct {
	Phase         string `json:"phase"`
	Message       string `json:"message,omitempty"`
	RunnerVersion string `json:"runnerVersion,omitempty"`
}

type UpdateReply struct {
	Granted bool `json:"granted"`
}

type SyncNode struct {
	NodeID       int64     `json:"nodeId"`
	Name         string    `json:"name"`
	Status       string    `json:"status"`
	MaxInstances *int      `json:"maxInstances"`
	GPUs         []SyncGPU `json:"gpus"`
}

type SyncGPU struct {
	Index             int         `json:"index"`
	UUID              string      `json:"uuid"`
	Tiers             []TierSlots `json:"tiers"`
	UnavailableReason string      `json:"unavailableReason,omitempty"`
}

type TierSlots struct {
	TierID int64 `json:"tierId"`
	Slots  int   `json:"slots"`
	Used   int   `json:"used"`
}

type SyncInstance struct {
	InstanceID int64      `json:"instanceId"`
	Status     string     `json:"status"`
	Desired    string     `json:"desired"`
	CreatedAt  time.Time  `json:"createdAt"`
	Placement  *Placement `json:"placement,omitempty"`
	TunnelPort int        `json:"tunnelPort,omitempty"`
	// NotebookTunnelPort is the notebook's EC2 loopback port, recorded at the claim.
	NotebookTunnelPort int      `json:"notebookTunnelPort,omitempty"`
	Spec               Spec     `json:"spec"`
	Tools              Tools    `json:"tools"`
	SSHPublicKeys      []string `json:"sshPublicKeys"`
	StopReason         string   `json:"stopReason,omitempty"`
}

type Placement struct {
	NodeID   int64  `json:"nodeId"`
	GPUIndex int    `json:"gpuIndex"`
	GPUUUID  string `json:"gpuUuid,omitempty"`
	// GPUIndexes lists every card of a multi-card instance, the first being
	// GPUIndex; empty for one card.
	GPUIndexes []int    `json:"gpuIndexes,omitempty"`
	GPUUUIDs   []string `json:"gpuUuids,omitempty"`
}

// Indexes returns the instance's cards, first card first.
func (p *Placement) Indexes() []int {
	if len(p.GPUIndexes) > 0 {
		return p.GPUIndexes
	}
	return []int{p.GPUIndex}
}

type Spec struct {
	SSHUsername string   `json:"sshUsername"`
	User        SpecUser `json:"user"`
	Image       string   `json:"image"`
	// CalibrationImage, when set, is the image whose calibration profile is
	// used for this instance instead of Image's own (images without the
	// probe's packages, or that differ only in the distribution).
	CalibrationImage string `json:"calibrationImage,omitempty"`
	TierID           int64  `json:"tierId"`
	UsableMiB        int64  `json:"usableMib"`
	// Whole asks for whole cards (CardCount of them, on one node, same
	// model); the memory limit then comes from the claim reply.
	Whole           bool              `json:"whole,omitempty"`
	CardCount       int               `json:"cardCount,omitempty"`
	VRAMLimitMiB    int64             `json:"vramLimitMib,omitempty"`
	ComputeLimitPct int               `json:"computeLimitPct,omitempty"`
	DiskQuotaGB     int               `json:"diskQuotaGb"`
	Env             map[string]string `json:"env,omitempty"`
	Home            *HomeRef          `json:"home,omitempty"`
	// Notebook, if set, asks for JupyterLab behind the notebook proxy; the
	// token is Env["JUPYTER_TOKEN"].
	Notebook *NotebookRef `json:"notebook,omitempty"`
}

// NotebookRef is where the notebook proxy serves the instance's JupyterLab.
type NotebookRef struct {
	BasePath string `json:"basePath"`
}

// HomeRef is the instance's persistent home on the NAS.
type HomeRef struct {
	Name   string `json:"name"`
	SizeGB int    `json:"sizeGb"`
	// ResetSystem: the user asked for the system as the image has it. The
	// system saved for this home is deleted before the instance starts.
	ResetSystem bool `json:"resetSystem,omitempty"`
}

type SpecUser struct {
	UserID    int64  `json:"userId"`
	StudentNo string `json:"studentNo"`
	UID       int    `json:"uid"`
}

type Tools struct {
	Jupyter     bool `json:"jupyter"`
	Tensorboard bool `json:"tensorboard"`
}

type ModelConstant struct {
	Name      string `json:"name"`
	LossMiB   int64  `json:"lossMib"`
	MarginMiB int64  `json:"marginMib"`
}

type ImageRef struct {
	ImageID   int64  `json:"imageId"`
	Reference string `json:"reference"`
}

// APIError is a non-2xx answer with the backend's error body.
type APIError struct {
	Status  int
	Code    string `json:"code"`
	Message string `json:"message"`
}

func (e *APIError) Error() string {
	if e.Code != "" {
		return e.Code + ": " + e.Message
	}
	return e.Message
}

// Permanent reports whether retrying the same request cannot succeed.
func (e *APIError) Permanent() bool {
	return e.Status >= 400 && e.Status < 500 && e.Status != 401 && e.Status != 408 && e.Status != 429
}
