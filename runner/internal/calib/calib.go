// Package calib measures the per-card constants a share costs (context
// debit, usable memory, physical overage) and runs the short smoke test
// used after a kernel-only change, when a full calibration is not needed.
//
// Both run probe.py in the work image under the production injection with
// one device and a fixed limit, while the host samples physical usage of
// that device through NVML every 100 ms.
package calib

import (
	"context"
	_ "embed"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/config"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/dockerapi"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/gpu"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/profile"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/spec"
)

//go:embed probe.py
var probeScript []byte

const (
	probeUID      = 65534
	sampleEvery   = 50 * time.Millisecond
	probeTimeout  = 5 * time.Minute
	agreementMiB  = 32
	idleSettleFor = 2 * time.Second
)

type Docker interface {
	Create(ctx context.Context, name string, body *dockerapi.CreateBody) (string, error)
	Start(ctx context.Context, id string) error
	Inspect(ctx context.Context, id string) (*dockerapi.ContainerJSON, error)
	Logs(ctx context.Context, id string, tail int) (string, error)
	Remove(ctx context.Context, id string) error
	ImagePresent(ctx context.Context, ref string) (bool, error)
	Pull(ctx context.Context, ref string) error
}

type Calibrator struct {
	Config *config.Config
	Docker Docker
	GPU    gpu.Reader
	// MemAvailableMiB reads host MemAvailable (for the headcount cap).
	MemAvailableMiB func() (int64, error)
	// Track is told about probe containers so a running daemon does not
	// count them as foreign GPU processes.
	Track func(containerID string, active bool)
	// ProcName resolves /proc/<pid>/comm for the ignore list.
	ProcName func(pid int) string
	Log      func(format string, args ...any)
}

type ProbeOutput struct {
	Mode             string `json:"mode"`
	Error            string `json:"error,omitempty"`
	TotalMiB         int64  `json:"total_mib"`
	FreeAfterCtxMiB  int64  `json:"free_after_ctx_mib"`
	UsableColdMiB    int64  `json:"usable_cold_mib"`
	UsableWarmMiB    int64  `json:"usable_warm_mib"`
	UsableMiB        int64  `json:"usable_mib"`
	LimitOK          bool   `json:"limit_ok"`
	ComputeAfterOOM  bool   `json:"compute_after_oom_ok"`
	SMCount          int    `json:"sm_count"`
	MaxThreadsPerSM  int    `json:"max_threads_per_sm"`
	Torch            string `json:"torch"`
	CUDA             string `json:"cuda"`
	PhysicalPeakMiB  int64  `json:"-"`
	ExitCode         int    `json:"-"`
	IdleBeforeMiB    int64  `json:"-"`
	IdleAfterMiB     int64  `json:"-"`
	ContainerLogTail string `json:"-"`
}

func (c *Calibrator) logf(f string, a ...any) {
	if c.Log != nil {
		c.Log(f, a...)
	}
}

// ParseProbe finds the TFX-PROBE line in container output.
func ParseProbe(logs string) (ProbeOutput, error) {
	var out ProbeOutput
	for _, line := range strings.Split(logs, "\n") {
		if i := strings.Index(line, "TFX-PROBE "); i >= 0 {
			if err := json.Unmarshal([]byte(line[i+len("TFX-PROBE "):]), &out); err != nil {
				return out, fmt.Errorf("probe output: %w", err)
			}
			if out.Error != "" {
				return out, errors.New("probe: " + out.Error)
			}
			return out, nil
		}
	}
	return out, errors.New("probe printed no result")
}

func (c *Calibrator) device(uuid string) (gpu.Device, error) {
	devs, err := c.GPU.Devices()
	if err != nil {
		return gpu.Device{}, err
	}
	for _, d := range devs {
		if d.UUID == uuid {
			return d, nil
		}
	}
	return gpu.Device{}, fmt.Errorf("device %s not found", uuid)
}

// requireIdle allows only processes on the ignore list and returns their
// total usage, which is added back to the pool (the runner subtracts it
// again at run time as external usage).
func (c *Calibrator) requireIdle(uuid string) (int64, error) {
	ps, err := c.GPU.Processes(uuid)
	if err != nil {
		return 0, err
	}
	var ignored int64
	var busy []string
	for _, p := range ps {
		name := ""
		if c.ProcName != nil {
			name = c.ProcName(p.PID)
		}
		if c.Config.Monitor.Ignored(name) {
			ignored += p.UsedMiB
			continue
		}
		busy = append(busy, fmt.Sprintf("%d(%s)", p.PID, name))
	}
	if len(busy) > 0 {
		return 0, fmt.Errorf("device %s is not idle: %s; calibration needs an empty card (or list the process in monitor.ignore_processes)", uuid, strings.Join(busy, " "))
	}
	return ignored, nil
}

func (c *Calibrator) ensureImage(ctx context.Context, image string) error {
	ok, err := c.Docker.ImagePresent(ctx, image)
	if err != nil || ok {
		return err
	}
	c.logf("pulling %s", image)
	return c.Docker.Pull(ctx, image)
}

func (c *Calibrator) files() (preload, probe string, err error) {
	dir := c.Config.StateDir
	preload = filepath.Join(dir, "ld.so.preload")
	if err = os.MkdirAll(dir, 0o755); err != nil {
		return
	}
	if err = os.WriteFile(preload, []byte(spec.VGPUTarget+"\n"), 0o644); err != nil {
		return
	}
	probe = filepath.Join(dir, "probe.py")
	err = os.WriteFile(probe, probeScript, 0o644)
	return
}

// RunProbe runs one probe container and samples the device meanwhile.
func (c *Calibrator) RunProbe(ctx context.Context, image, uuid string, limitMiB int64, mode string) (ProbeOutput, error) {
	var out ProbeOutput
	preload, probe, err := c.files()
	if err != nil {
		return out, err
	}
	if before, err := c.device(uuid); err == nil {
		out.IdleBeforeMiB = before.UsedMiB
	}
	tag := strings.TrimPrefix(uuid, "GPU-")
	if len(tag) > 8 {
		tag = tag[:8]
	}
	name := fmt.Sprintf("tfx-probe-%s-%s-%d", mode, tag, limitMiB)
	body := spec.BuildProbe(c.Config, spec.ProbeInput{
		Image: image, UID: probeUID, GID: probeUID,
		Share:       spec.DeviceShare{UUID: uuid, LimitMiB: limitMiB},
		PreloadFile: preload, ProbeFile: probe, Args: []string{mode}, Name: name,
	})
	id, err := c.Docker.Create(ctx, name, body)
	if err != nil {
		return out, fmt.Errorf("create probe: %w", err)
	}
	if c.Track != nil {
		c.Track(id, true)
		defer c.Track(id, false)
	}
	defer c.Docker.Remove(context.WithoutCancel(ctx), id)
	if err := c.Docker.Start(ctx, id); err != nil {
		return out, fmt.Errorf("start probe: %w", err)
	}
	deadline := time.Now().Add(probeTimeout)
	peakCh := make(chan int64, 1)
	sctx, stopSampling := context.WithCancel(ctx)
	defer stopSampling()
	go func() {
		var peak int64
		t := time.NewTicker(sampleEvery)
		defer t.Stop()
		for {
			if ps, err := c.GPU.Processes(uuid); err == nil {
				var sum int64
				for _, p := range ps {
					if c.ProcName != nil && c.Config.Monitor.Ignored(c.ProcName(p.PID)) {
						continue
					}
					sum += p.UsedMiB
				}
				peak = max(peak, sum)
			}
			select {
			case <-sctx.Done():
				peakCh <- peak
				return
			case <-t.C:
			}
		}
	}()
	for {
		ins, err := c.Docker.Inspect(ctx, id)
		if err != nil {
			return out, err
		}
		if !ins.State.Running && !ins.State.FinishedAt.IsZero() {
			out.ExitCode = ins.State.ExitCode
			break
		}
		if time.Now().After(deadline) {
			return out, fmt.Errorf("probe did not finish within %v", probeTimeout)
		}
		select {
		case <-ctx.Done():
			return out, ctx.Err()
		case <-time.After(200 * time.Millisecond):
		}
	}
	stopSampling()
	peak := <-peakCh
	logs, _ := c.Docker.Logs(ctx, id, 200)
	parsed, perr := ParseProbe(logs)
	parsed.IdleBeforeMiB, parsed.ExitCode = out.IdleBeforeMiB, out.ExitCode
	parsed.PhysicalPeakMiB = peak
	parsed.ContainerLogTail = tail(logs, 15)
	if perr != nil {
		return parsed, fmt.Errorf("%w (exit %d)\n%s", perr, out.ExitCode, parsed.ContainerLogTail)
	}
	time.Sleep(idleSettleFor)
	if after, err := c.device(uuid); err == nil {
		parsed.IdleAfterMiB = after.UsedMiB
	}
	return parsed, nil
}

func tail(s string, n int) string {
	lines := strings.Split(strings.TrimRight(s, "\n"), "\n")
	if len(lines) > n {
		lines = lines[len(lines)-n:]
	}
	return strings.Join(lines, "\n")
}

// Measurement is the derived constants of one probe run.
type Measurement struct {
	LimitMiB        int64
	ContextDebitMiB int64
	LossColdMiB     int64
	LossWarmMiB     int64
	OverageMiB      int64
	Out             ProbeOutput
}

func Derive(limit int64, o ProbeOutput) Measurement {
	return Measurement{
		LimitMiB:        limit,
		ContextDebitMiB: o.TotalMiB - o.FreeAfterCtxMiB,
		LossColdMiB:     limit - o.UsableColdMiB,
		LossWarmMiB:     limit - o.UsableWarmMiB,
		OverageMiB:      o.PhysicalPeakMiB - limit,
		Out:             o,
	}
}

// Combine merges measurements at several limits. The constants must not
// depend on the share size (measured equal from 2 to 16 GiB); the most
// conservative value is kept and disagreement is noted.
func Combine(key profile.Key, dev gpu.Device, ms []Measurement) (profile.Profile, error) {
	if len(ms) == 0 {
		return profile.Profile{}, errors.New("no measurements")
	}
	p := profile.Profile{Key: key, PoolMiB: dev.FreeMiB, ReservedMiB: dev.ReservedMiB, MeasuredAt: time.Now().UTC()}
	first := ms[0]
	for i, m := range ms {
		if m.Out.TotalMiB != m.LimitMiB {
			return p, fmt.Errorf("limit %d MiB: container saw %d MiB total; is the HAMi library injected?", m.LimitMiB, m.Out.TotalMiB)
		}
		if m.Out.UsableWarmMiB <= 0 || m.Out.UsableColdMiB <= 0 {
			return p, fmt.Errorf("limit %d MiB: probe could not allocate", m.LimitMiB)
		}
		if m.Out.PhysicalPeakMiB < m.LimitMiB*9/10 {
			return p, fmt.Errorf("limit %d MiB: host saw a physical peak of only %d MiB; the sampler missed the filled share", m.LimitMiB, m.Out.PhysicalPeakMiB)
		}
		if i == 0 {
			p.ContextDebitMiB, p.LossColdMiB, p.LossWarmMiB, p.OverageMiB = m.ContextDebitMiB, m.LossColdMiB, m.LossWarmMiB, m.OverageMiB
		}
		p.ContextDebitMiB = max(p.ContextDebitMiB, m.ContextDebitMiB)
		p.LossColdMiB = max(p.LossColdMiB, m.LossColdMiB)
		p.LossWarmMiB = max(p.LossWarmMiB, m.LossWarmMiB)
		p.OverageMiB = max(p.OverageMiB, m.OverageMiB)
		for _, d := range []struct {
			name string
			a, b int64
		}{
			{"context debit", first.ContextDebitMiB, m.ContextDebitMiB},
			{"warm loss", first.LossWarmMiB, m.LossWarmMiB},
			{"overage", first.OverageMiB, m.OverageMiB},
		} {
			if diff := d.a - d.b; diff > agreementMiB || diff < -agreementMiB {
				p.Notes = append(p.Notes, fmt.Sprintf("%s differs between %d and %d MiB shares (%d vs %d MiB)", d.name, first.LimitMiB, m.LimitMiB, d.a, d.b))
			}
		}
		p.SMCount, p.MaxThreadsPerSM = m.Out.SMCount, m.Out.MaxThreadsPerSM
	}
	p.MarginMiB = profile.Margin(p.OverageMiB)
	if est := profile.EstimateContextDebit(p.SMCount, p.MaxThreadsPerSM); p.SMCount > 0 {
		if d := est - p.ContextDebitMiB; d > 8 || d < -8 {
			p.Notes = append(p.Notes, fmt.Sprintf("context debit %d MiB differs from the SM-based estimate %d MiB", p.ContextDebitMiB, est))
		}
	}
	return p, nil
}

// Calibrate measures one device for one image and returns the profile.
func (c *Calibrator) Calibrate(ctx context.Context, image, uuid, driver string, limits []int64) (profile.Profile, []Measurement, error) {
	if !config.IsDigestRef(image) {
		return profile.Profile{}, nil, fmt.Errorf("image %q must be a repo@sha256 reference", image)
	}
	baseline, err := c.requireIdle(uuid)
	if err != nil {
		return profile.Profile{}, nil, err
	}
	dev, err := c.device(uuid)
	if err != nil {
		return profile.Profile{}, nil, err
	}
	dev.FreeMiB += baseline
	if err := c.ensureImage(ctx, image); err != nil {
		return profile.Profile{}, nil, err
	}
	var ms []Measurement
	for _, l := range limits {
		c.logf("%s: probing %d MiB share", uuid, l)
		o, err := c.RunProbe(ctx, image, uuid, l, "calibrate")
		if err != nil {
			return profile.Profile{}, ms, err
		}
		m := Derive(l, o)
		c.logf("  debit %d, cold loss %d, warm loss %d, overage %+d MiB (peak %d)", m.ContextDebitMiB, m.LossColdMiB, m.LossWarmMiB, m.OverageMiB, o.PhysicalPeakMiB)
		ms = append(ms, m)
	}
	key := profile.Key{Model: dev.Name, Driver: driver, ImageDigest: config.ImageDigest(image)}
	p, err := Combine(key, dev, ms)
	if err != nil {
		return p, ms, err
	}
	if c.MemAvailableMiB != nil {
		p.IdleHostAvailMiB, _ = c.MemAvailableMiB()
	}
	return p, ms, nil
}

// Smoke checks a 2 GiB share: limit honoured, OOM catchable, compute after
// OOM correct, and device usage back to idle afterwards.
func (c *Calibrator) Smoke(ctx context.Context, image, uuid string) error {
	if _, err := c.requireIdle(uuid); err != nil {
		return err
	}
	if err := c.ensureImage(ctx, image); err != nil {
		return err
	}
	const limit = 2048
	o, err := c.RunProbe(ctx, image, uuid, limit, "smoke")
	if err != nil {
		return err
	}
	var errs []error
	if o.TotalMiB != limit {
		errs = append(errs, fmt.Errorf("container saw %d MiB, want %d (injection broken?)", o.TotalMiB, limit))
	}
	if !o.LimitOK {
		errs = append(errs, fmt.Errorf("allocated %d MiB under a %d MiB limit", o.UsableMiB, limit))
	}
	if !o.ComputeAfterOOM {
		errs = append(errs, errors.New("compute after OOM gave a wrong result"))
	}
	if o.IdleAfterMiB > o.IdleBeforeMiB+2 {
		errs = append(errs, fmt.Errorf("device usage %d MiB after exit, %d MiB before", o.IdleAfterMiB, o.IdleBeforeMiB))
	}
	return errors.Join(errs...)
}
