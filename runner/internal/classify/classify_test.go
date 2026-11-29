package classify

import (
	"testing"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/api"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/dockerapi"
)

func TestClassify(t *testing.T) {
	hb := time.Date(2026, 10, 14, 13, 0, 0, 0, time.UTC)
	dockerStart := hb.Add(26 * time.Minute)
	cases := []struct {
		name string
		in   Input
		want string
	}{
		{"reboot uses heartbeat", Input{State: dockerapi.ContainerState{ExitCode: 255, FinishedAt: dockerStart},
			CreatedBootID: "a", CurrentBootID: "b", LastHeartbeat: hb}, api.EndNodeReboot},
		{"cancel", Input{State: dockerapi.ContainerState{ExitCode: 143}, StopReason: api.EndCancelled}, api.EndCancelled},
		{"timeout", Input{State: dockerapi.ContainerState{ExitCode: 137}, StopReason: api.EndTimeout}, api.EndTimeout},
		{"host oom", Input{State: dockerapi.ContainerState{ExitCode: 137, OOMKilled: true}}, api.EndHostOOM},
		{"ok", Input{State: dockerapi.ContainerState{ExitCode: 0}}, api.EndCompleted},
		{"gpu oom", Input{State: dockerapi.ContainerState{ExitCode: 1}, LogTail: "torch.OutOfMemoryError: CUDA out of memory. Tried to allocate"}, api.EndGPUOOM},
		{"signal", Input{State: dockerapi.ContainerState{ExitCode: 137}}, api.EndKilled},
		{"fail", Input{State: dockerapi.ContainerState{ExitCode: 2}}, api.EndFailed},
	}
	for _, c := range cases {
		o := Classify(c.in)
		if o.Reason != c.want {
			t.Errorf("%s: got %s want %s", c.name, o.Reason, c.want)
		}
	}
	o := Classify(cases[0].in)
	if !o.EndedAt.Equal(hb) {
		t.Errorf("reboot end time %v, want last heartbeat %v", o.EndedAt, hb)
	}
}
