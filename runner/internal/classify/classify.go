// Package classify decides why a session's container ended.
package classify

import (
	"strings"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/api"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/dockerapi"
)

type Input struct {
	State dockerapi.ContainerState
	// CreatedBootID is the boot_id label written at create time.
	CreatedBootID string
	CurrentBootID string
	// StopReason is what the runner recorded before stopping it itself.
	StopReason string
	// LastHeartbeat is the end time used after a reboot, because Docker's
	// FinishedAt is then the daemon start time, not the power-cut time.
	LastHeartbeat time.Time
	LogTail       string
}

type Outcome struct {
	Reason   string
	ExitCode int
	EndedAt  time.Time
	Detail   string
}

// cudaOOMHints are substrings PyTorch / CUDA print when an allocation fails
// inside the share.
var cudaOOMHints = []string{
	"CUDA out of memory",
	"torch.OutOfMemoryError",
	"cudaErrorMemoryAllocation",
	"CUDA_ERROR_OUT_OF_MEMORY",
	"out of memory",
}

func IsCUDAOOM(logs string) bool {
	for _, h := range cudaOOMHints {
		if strings.Contains(logs, h) {
			return true
		}
	}
	return false
}

func Classify(in Input) Outcome {
	o := Outcome{ExitCode: in.State.ExitCode, EndedAt: in.State.FinishedAt}
	if in.CreatedBootID != "" && in.CurrentBootID != "" && in.CreatedBootID != in.CurrentBootID {
		o.Reason = api.EndNodeReboot
		if !in.LastHeartbeat.IsZero() {
			o.EndedAt = in.LastHeartbeat
		}
		o.Detail = "node rebooted while the session was running"
		return o
	}
	switch in.StopReason {
	case api.EndCancelled, api.EndTimeout, api.EndGPUOverage, api.EndSystemFull:
		o.Reason = in.StopReason
		return o
	}
	if in.State.OOMKilled {
		o.Reason = api.EndHostOOM
		o.Detail = "host memory limit reached"
		return o
	}
	if in.State.ExitCode == 0 {
		o.Reason = api.EndCompleted
		return o
	}
	if IsCUDAOOM(in.LogTail) {
		o.Reason = api.EndGPUOOM
		o.Detail = "배정받은 GPU 메모리가 부족합니다"
		return o
	}
	if in.State.ExitCode == 137 || in.State.ExitCode == 143 {
		o.Reason = api.EndKilled
		o.Detail = "terminated by a signal not sent by the runner"
		return o
	}
	o.Reason = api.EndFailed
	if in.State.Error != "" {
		o.Detail = in.State.Error
	}
	return o
}
