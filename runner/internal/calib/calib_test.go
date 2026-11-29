package calib

import (
	"strings"
	"testing"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/gpu"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/profile"
)

func TestParseProbe(t *testing.T) {
	logs := "noise\nTFX-PROBE {\"mode\":\"calibrate\",\"total_mib\":2048,\"free_after_ctx_mib\":1786,\"usable_cold_mib\":1760,\"usable_warm_mib\":1696,\"sm_count\":84,\"max_threads_per_sm\":1536}\n"
	o, err := ParseProbe(logs)
	if err != nil {
		t.Fatal(err)
	}
	if o.TotalMiB != 2048 || o.UsableWarmMiB != 1696 || o.SMCount != 84 {
		t.Errorf("%+v", o)
	}
	if _, err := ParseProbe("TFX-PROBE {\"error\":\"CUDA not available in container\"}"); err == nil || !strings.Contains(err.Error(), "CUDA") {
		t.Errorf("error not surfaced: %v", err)
	}
	if _, err := ParseProbe("Traceback ..."); err == nil {
		t.Error("missing line accepted")
	}
}

// Measured RTX A6000 constants: debit 262, cold loss 288,
// warm loss 352, overage +26.
func TestCombineA6000(t *testing.T) {
	mk := func(limit int64) Measurement {
		return Derive(limit, ProbeOutput{
			TotalMiB: limit, FreeAfterCtxMiB: limit - 262,
			UsableColdMiB: limit - 288, UsableWarmMiB: limit - 352,
			PhysicalPeakMiB: limit + 26, SMCount: 84, MaxThreadsPerSM: 1536,
		})
	}
	dev := gpu.Device{UUID: "GPU-a", Name: "NVIDIA RTX A6000", FreeMiB: 48538, ReservedMiB: 600}
	p, err := Combine(profile.Key{Model: dev.Name, Driver: "580.178.04", ImageDigest: "sha256:x"}, dev, []Measurement{mk(2048), mk(4096)})
	if err != nil {
		t.Fatal(err)
	}
	if p.ContextDebitMiB != 262 || p.LossWarmMiB != 352 || p.OverageMiB != 26 || p.MarginMiB != 64 || p.PoolMiB != 48538 {
		t.Errorf("%+v", p)
	}
	if len(p.Notes) != 0 {
		t.Errorf("unexpected notes %v", p.Notes)
	}
}

func TestCombineRejectsMissedPeak(t *testing.T) {
	o := ProbeOutput{TotalMiB: 2048, FreeAfterCtxMiB: 1864, UsableColdMiB: 1856, UsableWarmMiB: 1728, PhysicalPeakMiB: 442}
	_, err := Combine(profile.Key{}, gpu.Device{}, []Measurement{Derive(2048, o)})
	if err == nil || !strings.Contains(err.Error(), "peak") {
		t.Errorf("got %v", err)
	}
}

func TestCombineRejectsMissingInjection(t *testing.T) {
	o := ProbeOutput{TotalMiB: 49140, FreeAfterCtxMiB: 48000, UsableColdMiB: 47000, UsableWarmMiB: 46000}
	_, err := Combine(profile.Key{}, gpu.Device{}, []Measurement{Derive(2048, o)})
	if err == nil || !strings.Contains(err.Error(), "HAMi") {
		t.Errorf("got %v", err)
	}
}
