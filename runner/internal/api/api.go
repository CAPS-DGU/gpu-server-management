// Package api is the wire format between the runner and the central server.
// It is a proposal to be agreed with the backend team; see docs/central-api.md.
//
// One endpoint carries everything:
//
//	POST {central.url}/api/runner/v1/nodes/{node_id}/sync
//	Authorization: Bearer <node token>
//
// The runner sends a full snapshot plus any unacknowledged results and
// events on every call; the response carries commands and acknowledgements.
// Results and events are delivered at least once and must be deduplicated
// by ID on the central side. Commands are deduplicated by RequestID on the
// runner side.
package api

import "time"

const Version = 1

type SyncRequest struct {
	APIVersion    int       `json:"api_version"`
	NodeID        string    `json:"node_id"`
	RunnerVersion string    `json:"runner_version"`
	SentAt        time.Time `json:"sent_at"`
	Snapshot      Snapshot  `json:"snapshot"`
	Results       []Result  `json:"results,omitempty"`
	Events        []Event   `json:"events,omitempty"`
}

type SyncResponse struct {
	Commands   []Command `json:"commands,omitempty"`
	AckResults []string  `json:"ack_results,omitempty"`
	AckEvents  []string  `json:"ack_events,omitempty"`
	// PollAfterMs lets central slow down or speed up polling. 0 = default.
	PollAfterMs int `json:"poll_after_ms,omitempty"`
}

type Snapshot struct {
	TakenAt   time.Time       `json:"taken_at"`
	Accepting bool            `json:"accepting"`
	Host      Host            `json:"host"`
	Devices   []Device        `json:"devices"`
	Sessions  []Session       `json:"sessions"`
	Profiles  []ProfileReport `json:"profiles"`
}

type Host struct {
	BootID          string `json:"boot_id"`
	Kernel          string `json:"kernel"`
	Driver          string `json:"driver"`
	MemAvailableMiB int64  `json:"mem_available_mib"`
	HeadcountCap    int    `json:"headcount_cap"`
	SessionCount    int    `json:"session_count"`
	LinkSpeedMbps   int    `json:"link_speed_mbps,omitempty"`
	StorageOK       *bool  `json:"storage_ok,omitempty"`
}

type Device struct {
	UUID        string            `json:"uuid"`
	Index       int               `json:"index"`
	Model       string            `json:"model"`
	PoolMiB     int64             `json:"pool_mib"`
	FreeMiB     int64             `json:"free_mib"`
	ExternalMiB int64             `json:"external_mib"`
	Drains      map[string]string `json:"drains,omitempty"`
}

// ProfileReport tells central what a share of size L really gives a user on
// a given card model and image: usable = L − loss_warm_mib, debit = L + margin_mib.
type ProfileReport struct {
	Model           string `json:"model"`
	Driver          string `json:"driver"`
	ImageDigest     string `json:"image_digest"`
	LossWarmMiB     int64  `json:"loss_warm_mib"`
	MarginMiB       int64  `json:"margin_mib"`
	ContextDebitMiB int64  `json:"context_debit_mib"`
	Estimated       bool   `json:"estimated,omitempty"`
}

type SessionState string

const (
	StateStarting SessionState = "starting"
	StateReady    SessionState = "ready"
	StateRunning  SessionState = "running" // jobs (no SSH)
	StateStopping SessionState = "stopping"
)

type Session struct {
	SessionID string        `json:"session_id"`
	RequestID string        `json:"request_id"`
	State     SessionState  `json:"state"`
	StartedAt time.Time     `json:"started_at"`
	Devices   []SessionGPU  `json:"devices"`
	Tunnel    *TunnelStatus `json:"tunnel,omitempty"`
	Warnings  []string      `json:"warnings,omitempty"`
	// Home is the space used on a NAS home mounted for the session.
	Home *HomeUsage `json:"home,omitempty"`
}

type HomeUsage struct {
	UsedMiB  int64 `json:"used_mib"`
	TotalMiB int64 `json:"total_mib"`
}

type SessionGPU struct {
	UUID        string `json:"uuid"`
	LimitMiB    int64  `json:"limit_mib"`
	UsableMiB   int64  `json:"usable_mib"`
	ObservedMiB int64  `json:"observed_mib"`
	PeakMiB     int64  `json:"peak_mib"`
	// MiBSeconds integrates host-side physical usage; the billing basis.
	MiBSeconds float64 `json:"mib_seconds"`
	Over       bool    `json:"over,omitempty"`
}

type TunnelStatus struct {
	RemotePort int       `json:"remote_port"`
	Up         bool      `json:"up"`
	Restarts   int       `json:"restarts"`
	LastError  string    `json:"last_error,omitempty"`
	Since      time.Time `json:"since,omitempty"`
}

type CommandType string

const (
	CmdCreate CommandType = "create_session"
	CmdStop   CommandType = "stop_session"
	CmdDrain  CommandType = "drain_device"
	CmdResume CommandType = "resume_device"
)

type Command struct {
	RequestID string      `json:"request_id"`
	Type      CommandType `json:"type"`
	// NotAfter: commands delivered after this instant are rejected, so a
	// create queued during an outage is not executed hours later.
	NotAfter time.Time     `json:"not_after,omitempty"`
	Create   *CreateSpec   `json:"create,omitempty"`
	Stop     *StopSpec     `json:"stop,omitempty"`
	Device   *DeviceTarget `json:"device,omitempty"`
}

type SessionKind string

const (
	KindInteractive SessionKind = "interactive" // sshd in the container, reachable via tunnel
	KindJob         SessionKind = "job"         // runs Command to completion
)

type CreateSpec struct {
	SessionID string      `json:"session_id"`
	Kind      SessionKind `json:"kind"`
	User      User        `json:"user"`
	Image     string      `json:"image"` // repo@sha256:...
	// CalibrationImage is the image whose calibration profile applies to
	// this session; empty means Image's own.
	CalibrationImage string      `json:"calibration_image,omitempty"`
	Devices          []DeviceReq `json:"devices"`

	HostMemMiB int64 `json:"host_mem_mib,omitempty"`
	ShmMiB     int64 `json:"shm_mib,omitempty"`
	// SMLimitPercent sets CUDA_DEVICE_SM_LIMIT. Only for giving the owning
	// lab priority under contention; never a fairness default: the limit
	// throttles the limited job but does not speed up its neighbours, and
	// the GPU time it gives up is wasted when nobody else is waiting.
	SMLimitPercent int `json:"sm_limit_percent,omitempty"`

	Command []string          `json:"command,omitempty"` // job only
	Env     map[string]string `json:"env,omitempty"`

	SSHAuthorizedKeys []string `json:"ssh_authorized_keys,omitempty"`
	// TunnelRemotePort is the EC2 loopback port central assigned for this
	// session; EC2 sshd's AuthorizedKeysCommand routes the user there.
	TunnelRemotePort int `json:"tunnel_remote_port,omitempty"`

	// StorageSubdir is the user's directory under the NAS share root.
	StorageSubdir string `json:"storage_subdir,omitempty"`

	MaxDurationSec int `json:"max_duration_sec,omitempty"`

	// Home, if set, is the user's persistent home on the NAS: an ext4 image
	// named after the home, at least SizeGB large, mounted as the session's
	// home directory (internal/homes). Without it the home is a scratch
	// directory on the node that is removed with the session.
	Home *HomeSpec `json:"home,omitempty"`

	// Notebook, if set on an interactive session, also starts JupyterLab in
	// the container (the image does it when TFX_NB_PORT is set; the token is
	// Env["JUPYTER_TOKEN"]) and opens a second reverse tunnel for it.
	Notebook *NotebookSpec `json:"notebook,omitempty"`
}

// NotebookSpec places the session's JupyterLab behind central's notebook proxy.
type NotebookSpec struct {
	// BasePath is the URL path the proxy serves this notebook under, e.g. "/i/42/".
	BasePath string `json:"base_path"`
	// TunnelRemotePort is the EC2 loopback port for the notebook tunnel.
	TunnelRemotePort int `json:"tunnel_remote_port"`
}

type HomeSpec struct {
	Name   string `json:"name"`
	SizeGB int    `json:"size_gb"`
	// ResetSystem deletes the system saved for this home before the start,
	// so an instance with sudo begins with the system of its image.
	ResetSystem bool `json:"reset_system,omitempty"`
}

type User struct {
	ID   string `json:"id"`
	Name string `json:"name"`
	UID  int    `json:"uid"`
	GID  int    `json:"gid"`
}

type DeviceReq struct {
	UUID     string `json:"uuid"`
	LimitMiB int64  `json:"limit_mib"`
}

type StopSpec struct {
	SessionID string `json:"session_id"`
}

type DeviceTarget struct {
	UUID   string `json:"uuid"`
	Reason string `json:"reason,omitempty"`
}

// Result phases.
const (
	PhaseAccepted = "accepted"
	PhaseRejected = "rejected"
	PhaseReady    = "ready"
	PhaseFailed   = "failed"
	PhaseEnded    = "ended"
	PhaseDone     = "done" // stop/drain/resume commands
)

// End classifications: why a session's container stopped.
const (
	EndCompleted     = "completed"
	EndGPUOOM        = "gpu_oom"  // CUDA OOM inside the share: "배정받은 GPU 메모리가 부족합니다"
	EndHostOOM       = "host_oom" // cgroup memory limit
	EndTimeout       = "timeout"
	EndCancelled     = "cancelled"
	EndNodeReboot    = "node_reboot"
	EndLost          = "lost"
	EndGPUOverage    = "gpu_overage"
	EndKilled        = "killed_external"
	EndFailed        = "failed"
	EndStartFailed   = "start_failed"
	EndStorageFailed = "storage_unavailable"
	EndSystemFull    = "system_full" // the system layer of an instance with sudo grew over session.system_mib
)

type Result struct {
	ID        string    `json:"id"` // request_id + ":" + phase
	RequestID string    `json:"request_id"`
	SessionID string    `json:"session_id,omitempty"`
	Phase     string    `json:"phase"`
	Reason    string    `json:"reason,omitempty"`
	Detail    string    `json:"detail,omitempty"`
	At        time.Time `json:"at"`

	// Ended only.
	ExitCode  *int         `json:"exit_code,omitempty"`
	StartedAt *time.Time   `json:"started_at,omitempty"`
	EndedAt   *time.Time   `json:"ended_at,omitempty"`
	Usage     []SessionGPU `json:"usage,omitempty"`
	// Ready only.
	Usable []SessionGPU `json:"usable,omitempty"`
	// System tells what happened to the saved system of an instance with
	// sudo: at ready whether it was applied, at the end whether it was saved.
	System *SystemInfo `json:"system,omitempty"`
}

// Outcomes of SystemInfo. At ready: applied, none (nothing was saved) or
// image_changed (saved on another image, so the instance starts from the
// image as it is). At the end: saved, or the reason the changes of this run
// were not kept: too_large, system_full (stopped for a full system layer) or
// failed.
const (
	SystemApplied      = "applied"
	SystemNone         = "none"
	SystemImageChanged = "image_changed"
	SystemSaved        = "saved"
	SystemTooLarge     = "too_large"
	SystemFull         = "system_full"
	SystemFailed       = "failed"
)

type SystemInfo struct {
	Outcome string `json:"outcome"`
	// Bytes is the size of what was applied or saved, before compression;
	// ArchiveBytes what it takes on the NAS.
	Bytes        int64 `json:"bytes,omitempty"`
	ArchiveBytes int64 `json:"archive_bytes,omitempty"`
	// OnNAS: the saved system is on the NAS, so any node can apply it.
	OnNAS   bool    `json:"on_nas,omitempty"`
	Seconds float64 `json:"seconds,omitempty"`
}

type Event struct {
	ID        string            `json:"id"`
	At        time.Time         `json:"at"`
	Kind      string            `json:"kind"`
	SessionID string            `json:"session_id,omitempty"`
	Device    string            `json:"device,omitempty"`
	Message   string            `json:"message"`
	Data      map[string]string `json:"data,omitempty"`
}

// Event kinds.
const (
	EvShareWarning  = "share_warning"
	EvSystemFull    = "system_full"
	EvOverage       = "overage"
	EvOverageClear  = "overage_cleared"
	EvExternal      = "external_process"
	EvExternalClear = "external_cleared"
	EvXid           = "xid"
	EvTunnelDown    = "tunnel_down"
	EvStorage       = "storage_error"
	EvDrain         = "device_drained"
	EvRateLimit     = "rate_limit_failed"
	EvRunnerStart   = "runner_started"
)

func ResultID(requestID, phase string) string { return requestID + ":" + phase }

// ProfileImage is the image whose calibration profile the session uses.
func (c *CreateSpec) ProfileImage() string {
	if c.CalibrationImage != "" {
		return c.CalibrationImage
	}
	return c.Image
}
