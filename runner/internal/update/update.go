// Package update is the node's part of the automatic update: the system's
// pending updates, the runner's own program from the release an administrator
// approved, and the note left on disk so the job can be reported after the
// restart or reboot it causes. Deciding when to run and asking the backend for
// permission is the caller's part (internal/backend).
package update

import (
	"archive/tar"
	"compress/gzip"
	"context"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"time"
)

// Outcome says what has to happen after Run.
type Outcome int

const (
	// Done: nothing needs a restart.
	Done Outcome = iota
	// Restart: the runner program was replaced, so this process has to end
	// and systemd starts the new one.
	Restart
	// Reboot: the system asks for a reboot, the node allows it and the
	// kernel that boots next has the NVIDIA module.
	Reboot
)

// Plan is what one job does. System applies the system's pending updates
// (and reboots if they ask for it), on a node that allows it. An empty
// RunnerVersion leaves the runner's program as it is.
type Plan struct {
	System        bool
	RunnerVersion string
	BundleURL     string
	BundleSHA256  string
}

// State is what the checks compare before and after a job.
type State struct {
	GPUs   int
	Driver string
}

// Result is what Run did. Note is set when the job ended well but left
// something for a person to look at (a reboot that was held back).
type Result struct {
	Outcome Outcome
	Note    string
}

// Pending is what a job leaves behind before a restart or a reboot. The
// runner that starts afterwards checks the node against it and reports.
type Pending struct {
	StartedAt   time.Time `json:"started_at"`
	FromVersion string    `json:"from_version"`
	WantVersion string    `json:"want_version,omitempty"`
	GPUs        int       `json:"gpus"`
	Driver      string    `json:"driver"`
	Rebooted    bool      `json:"rebooted"`
	Note        string    `json:"note,omitempty"`
}

// Check compares the node after the restart or reboot with the note. A nil
// error means the node may take instances again.
func Check(p Pending, now State, version string) error {
	switch {
	case now.Driver == "":
		return errors.New("the NVIDIA driver does not answer after the update")
	case now.GPUs < p.GPUs:
		return fmt.Errorf("%d of %d GPUs are visible after the update", now.GPUs, p.GPUs)
	case p.Driver != "" && now.Driver != p.Driver:
		return fmt.Errorf("the NVIDIA driver changed from %s to %s", p.Driver, now.Driver)
	case p.WantVersion != "" && version != p.WantVersion:
		return fmt.Errorf("the runner is %s after the update, not %s", version, p.WantVersion)
	}
	return nil
}

// Job holds the node's settings and the few things tests replace.
type Job struct {
	// Version is the running runner's version.
	Version string
	// SystemUpdate also applies the system's pending updates; AllowReboot
	// lets the job reboot the machine when they ask for it.
	SystemUpdate bool
	AllowReboot  bool
	// BinaryPath is the installed runner, ConfigPath the node's config file.
	BinaryPath string
	ConfigPath string
	StateDir   string
	Log        *slog.Logger
	HTTP       *http.Client
	// Command runs a program and returns its combined output.
	Command func(ctx context.Context, name string, args ...string) ([]byte, error)
	// Look finds a program on the PATH ("" if there is none).
	Look func(name string) string
	// RebootRequired reports whether the system asks for a reboot.
	RebootRequired func() bool
	// NextKernel is the release of the kernel the machine boots next.
	NextKernel func() string
	// Exit ends this process (systemd starts the runner again).
	Exit func()
	Now  func() time.Time
	// Outdated reports whether this process still runs on files a package
	// run replaced (a library, for example).
	Outdated func() bool
	// NeedrestartDir is where needrestart reads extra settings, UpgradeLog
	// the log of unattended-upgrade, Pause the time between two looks at
	// another package run. Empty means Ubuntu's paths and ten seconds.
	NeedrestartDir string
	UpgradeLog     string
	Pause          time.Duration
}

// maxBundle bounds the download; maxFile the runner taken out of it.
const (
	maxBundle = 256 << 20
	maxFile   = 128 << 20
)

// The package step runs as two systemd units of its own, so it does not end
// with the runner. A runner that starts while one of them is still running
// waits for it, as it waits for Ubuntu's daily runs. maxWaits bounds that.
const (
	unitList     = "tfx-runner-update-list"
	unitPackages = "tfx-runner-update-packages"
	maxWaits     = 180
)

// needrestartConf keeps needrestart, which Ubuntu runs after every package
// installation, from restarting the runner in the middle of the job.
const needrestartConf = `# Written by tfx-runner for the time of its own package run, then removed.
$nrconf{override_rc}{qr(^tfx-runner\.service$)} = 0;
`

func (j *Job) init() {
	if j.Log == nil {
		j.Log = slog.Default()
	}
	if j.HTTP == nil {
		j.HTTP = &http.Client{Timeout: 15 * time.Minute}
	}
	if j.Command == nil {
		j.Command = func(ctx context.Context, name string, args ...string) ([]byte, error) {
			return exec.CommandContext(ctx, name, args...).CombinedOutput()
		}
	}
	if j.Look == nil {
		j.Look = func(name string) string { p, _ := exec.LookPath(name); return p }
	}
	if j.RebootRequired == nil {
		j.RebootRequired = func() bool { _, err := os.Stat("/var/run/reboot-required"); return err == nil }
	}
	if j.NextKernel == nil {
		j.NextKernel = nextKernel
	}
	if j.Exit == nil {
		j.Exit = func() { os.Exit(0) }
	}
	if j.Now == nil {
		j.Now = time.Now
	}
	if j.Outdated == nil {
		j.Outdated = outdated
	}
	if j.NeedrestartDir == "" {
		j.NeedrestartDir = "/etc/needrestart/conf.d"
	}
	if j.UpgradeLog == "" {
		j.UpgradeLog = "/var/log/unattended-upgrades/unattended-upgrades.log"
	}
	if j.Pause <= 0 {
		j.Pause = 10 * time.Second
	}
}

// outdated looks for mapped files that no longer exist under their name:
// what is left of a library after a package run replaced it.
func outdated() bool {
	b, err := os.ReadFile("/proc/self/maps")
	if err != nil {
		return false
	}
	for _, line := range strings.Split(string(b), "\n") {
		if strings.HasSuffix(line, " (deleted)") && strings.Contains(line, ".so") {
			return true
		}
	}
	return false
}

// nextKernel reads /boot/vmlinuz, which on Ubuntu and Debian points to the
// newest installed kernel, the one GRUB boots by default.
func nextKernel() string {
	t, err := os.Readlink("/boot/vmlinuz")
	if err != nil {
		return ""
	}
	v, ok := strings.CutPrefix(filepath.Base(t), "vmlinuz-")
	if !ok {
		return ""
	}
	return v
}

func (j *Job) pendingPath() string { return filepath.Join(j.StateDir, "update.json") }
func (j *Job) stageDir() string    { return filepath.Join(j.StateDir, "update-stage") }
func (j *Job) stampPath() string   { return filepath.Join(j.StateDir, "system-updated") }

// SystemRunAt is when this node last applied the system's updates through
// the job (the zero time if it never did). The node keeps this itself: a
// job that only replaces the runner must not count as a system update.
func (j *Job) SystemRunAt() time.Time {
	b, err := os.ReadFile(j.stampPath())
	if err != nil {
		return time.Time{}
	}
	t, err := time.Parse(time.RFC3339, strings.TrimSpace(string(b)))
	if err != nil {
		return time.Time{}
	}
	return t
}

// Pending returns the note of a job that ended in a restart or reboot.
func (j *Job) Pending() (*Pending, bool) {
	b, err := os.ReadFile(j.pendingPath())
	if err != nil {
		return nil, false
	}
	var p Pending
	if json.Unmarshal(b, &p) != nil {
		return nil, false
	}
	return &p, true
}

// Clear removes the note once the job has been reported.
func (j *Job) Clear() { _ = os.Remove(j.pendingPath()) }

func (j *Job) savePending(p Pending) error {
	b, err := json.Marshal(p)
	if err != nil {
		return err
	}
	tmp := j.pendingPath() + ".tmp"
	if err := os.WriteFile(tmp, b, 0o600); err != nil {
		return err
	}
	return os.Rename(tmp, j.pendingPath())
}

// Run does the job on an idle node. An error means the job stopped and the
// node is as usable as before: the new runner is downloaded and checked
// before anything is touched, a package run that fails leaves what Ubuntu's
// own tool leaves, and the runner program is replaced by a rename.
func (j *Job) Run(ctx context.Context, plan Plan, before State) (Result, error) {
	j.init()
	staged := false
	if plan.RunnerVersion != "" && plan.RunnerVersion != j.Version {
		if err := j.stage(ctx, plan); err != nil {
			return Result{}, err
		}
		staged = true
	}
	system := plan.System && j.SystemUpdate
	if system {
		if err := j.system(ctx); err != nil {
			return Result{}, err
		}
	}
	if staged {
		if err := replace(filepath.Join(j.stageDir(), "tfx-runner"), j.BinaryPath, 0o755); err != nil {
			return Result{}, fmt.Errorf("installing runner %s: %w", plan.RunnerVersion, err)
		}
		_ = os.RemoveAll(j.stageDir())
		j.Log.Info("update: runner program replaced", "from", j.Version, "to", plan.RunnerVersion)
	}
	p := Pending{StartedAt: j.Now().UTC(), FromVersion: j.Version, GPUs: before.GPUs, Driver: before.Driver}
	if staged {
		p.WantVersion = plan.RunnerVersion
	}
	res := Result{Outcome: Done}
	if system && j.RebootRequired() {
		switch held := j.rebootHeld(ctx, before.Driver); {
		case !j.AllowReboot:
			res.Note = "the system asks for a reboot; this node's settings do not allow the runner to reboot it (maintenance.reboot)"
		case held != "":
			res.Note = "reboot held back: " + held
		default:
			res.Outcome, p.Rebooted = Reboot, true
		}
	}
	// The runner also restarts when the package run replaced a library it
	// has loaded: needrestart was told to leave that to the job.
	if res.Outcome == Done && (staged || (system && j.Outdated())) {
		res.Outcome = Restart
	}
	if res.Note != "" {
		j.Log.Warn("update: " + res.Note)
	}
	if res.Outcome != Done {
		p.Note = res.Note
		if err := j.savePending(p); err != nil {
			return Result{}, err
		}
	}
	return res, nil
}

// Apply carries out a Restart or a Reboot. After a Restart, and after a
// Reboot that started, the process ends soon; an error means the reboot did
// not start.
func (j *Job) Apply(ctx context.Context, o Outcome) error {
	j.init()
	switch o {
	case Reboot:
		j.Log.Info("update: rebooting the machine")
		if out, err := j.Command(ctx, "systemctl", "reboot"); err != nil {
			return fmt.Errorf("systemctl reboot: %s", firstLine(out))
		}
	case Restart:
		j.Log.Info("update: ending this process so the new runner starts")
		j.Exit()
	}
	return nil
}

// system applies the system's pending updates with Ubuntu's own tool, which
// takes the origins set on the machine (security by default) and leaves
// packages on hold as they are: the NVIDIA driver and the container runtime
// the installer pins. It runs as its own systemd unit with its output in the
// journal, so a runner that stops in the middle does not stop dpkg half way.
func (j *Job) system(ctx context.Context) error {
	uu := j.Look("unattended-upgrade")
	if uu == "" {
		return errors.New("this system has no unattended-upgrade (package unattended-upgrades); system updates need it")
	}
	if err := j.waitForPackageRuns(ctx); err != nil {
		return err
	}
	release, err := j.keepRunning()
	if err != nil {
		return err
	}
	defer release()
	run := func(unit string, pipe bool, name string, args ...string) ([]byte, error) {
		if sr := j.Look("systemd-run"); sr != "" {
			pre := []string{"--unit=" + unit, "--wait", "--collect", "--quiet"}
			if pipe {
				pre = append(pre, "--pipe")
			}
			pre = append(pre, "-p", "RuntimeMaxSec=3600", "--setenv=DEBIAN_FRONTEND=noninteractive", name)
			return j.Command(ctx, sr, append(pre, args...)...)
		}
		return j.Command(ctx, name, args...)
	}
	if apt := j.Look("apt-get"); apt != "" {
		if out, err := run(unitList, true, apt, "-q", "-o", "DPkg::Lock::Timeout=300", "update"); err != nil {
			return fmt.Errorf("apt-get update: %s", reason(out, err))
		}
	}
	started := time.Now().Add(-time.Second)
	if out, err := run(unitPackages, false, uu); err != nil {
		return fmt.Errorf("unattended-upgrade: %s", j.upgradeFailure(out, err, started))
	}
	if err := os.WriteFile(j.stampPath(), []byte(j.Now().UTC().Format(time.RFC3339)+"\n"), 0o600); err != nil {
		return err
	}
	j.Log.Info("update: system updates applied")
	return nil
}

// waitForPackageRuns waits while another package run is going: Ubuntu's
// daily ones, or this job's own unit left by a runner that was stopped in
// the middle. Two runs at once would fail on each other's lock.
func (j *Job) waitForPackageRuns(ctx context.Context) error {
	sc := j.Look("systemctl")
	if sc == "" {
		return nil
	}
	units := []string{"apt-daily.service", "apt-daily-upgrade.service", unitList + ".service", unitPackages + ".service"}
	for i := 0; ; i++ {
		out, _ := j.Command(ctx, sc, append([]string{"is-active"}, units...)...)
		busy := ""
		for n, state := range strings.Fields(string(out)) {
			if n < len(units) && (state == "active" || state == "activating" || state == "deactivating" || state == "reloading") {
				busy = units[n]
				break
			}
		}
		if busy == "" {
			return nil
		}
		if i == 0 {
			j.Log.Info("update: waiting for another package run to end", "unit", busy)
		}
		if i >= maxWaits {
			return fmt.Errorf("another package run (%s) was still going after %s", busy, time.Duration(maxWaits)*j.Pause)
		}
		select {
		case <-ctx.Done():
			return ctx.Err()
		case <-time.After(j.Pause):
		}
	}
}

// keepRunning tells needrestart to leave the runner's service alone until
// the returned function is called. needrestart restarts the services that
// use a replaced library, and a restart of the runner in the middle would
// end this job; the job restarts the runner itself when it is over.
func (j *Job) keepRunning() (func(), error) {
	if st, err := os.Stat(j.NeedrestartDir); err != nil || !st.IsDir() {
		return func() {}, nil
	}
	path := filepath.Join(j.NeedrestartDir, "tfx-runner.conf")
	if err := os.WriteFile(path, []byte(needrestartConf), 0o644); err != nil {
		return nil, fmt.Errorf("needrestart would restart the runner during the package run, and its settings cannot be written: %w", err)
	}
	return func() { _ = os.Remove(path) }, nil
}

// upgradeFailure is the reason of a failed unattended-upgrade: the last
// error in its own log if this run wrote one, else what it printed.
func (j *Job) upgradeFailure(out []byte, err error, since time.Time) string {
	if st, serr := os.Stat(j.UpgradeLog); serr == nil && st.ModTime().After(since) {
		if b, rerr := os.ReadFile(j.UpgradeLog); rerr == nil {
			if len(b) > 16<<10 {
				b = b[len(b)-(16<<10):]
			}
			lines := strings.Split(strings.TrimSpace(string(b)), "\n")
			for i := len(lines) - 1; i >= 0; i-- {
				if _, msg, ok := strings.Cut(lines[i], " ERROR "); ok {
					return clip(strings.TrimSpace(msg))
				}
			}
		}
	}
	return reason(out, err) + "; see " + j.UpgradeLog
}

// reason is the last line a failed program printed, or how it ended.
func reason(out []byte, err error) string {
	if s := lastLine(out); s != "" {
		return s
	}
	return err.Error()
}

// rebootHeld returns why the machine must not be rebooted, or "". A new
// kernel without the NVIDIA module of the running driver would come up with
// no GPU, so the machine stays on the kernel it runs.
func (j *Job) rebootHeld(ctx context.Context, driver string) string {
	k := j.NextKernel()
	if k == "" {
		return "the kernel that boots next could not be determined (/boot/vmlinuz)"
	}
	out, err := j.Command(ctx, "modinfo", "-k", k, "-F", "version", "nvidia")
	if err != nil {
		return fmt.Sprintf("kernel %s has no NVIDIA module", k)
	}
	if got := firstLine(out); driver != "" && got != driver {
		return fmt.Sprintf("the NVIDIA module of kernel %s is %s, the driver in use is %s", k, got, driver)
	}
	return ""
}

// stage downloads the bundle, checks it against the approved checksum, takes
// the runner out of it and asks that runner whether it is the approved
// version and accepts this node's config file.
func (j *Job) stage(ctx context.Context, plan Plan) error {
	if !strings.HasPrefix(plan.BundleURL, "https://") {
		return errors.New("the bundle address is not https")
	}
	dir := j.stageDir()
	if err := os.RemoveAll(dir); err != nil {
		return err
	}
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return err
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, plan.BundleURL, nil)
	if err != nil {
		return err
	}
	resp, err := j.HTTP.Do(req)
	if err != nil {
		return fmt.Errorf("downloading the bundle: %w", err)
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return fmt.Errorf("downloading the bundle: HTTP %d", resp.StatusCode)
	}
	bundle := filepath.Join(dir, "bundle.tar.gz")
	f, err := os.OpenFile(bundle, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, 0o600)
	if err != nil {
		return err
	}
	h := sha256.New()
	n, err := io.Copy(io.MultiWriter(f, h), io.LimitReader(resp.Body, maxBundle+1))
	if cerr := f.Close(); err == nil {
		err = cerr
	}
	if err != nil {
		return fmt.Errorf("downloading the bundle: %w", err)
	}
	if n > maxBundle {
		return errors.New("the bundle is larger than 256 MiB")
	}
	if got := hex.EncodeToString(h.Sum(nil)); got != strings.ToLower(plan.BundleSHA256) {
		return fmt.Errorf("sha256 of the downloaded bundle is %s, the approved release says %s", got, plan.BundleSHA256)
	}
	bin := filepath.Join(dir, "tfx-runner")
	if err := extract(bundle, bin); err != nil {
		return err
	}
	out, err := j.Command(ctx, bin, "version")
	if err != nil {
		return fmt.Errorf("the downloaded runner does not start: %s", firstLine(out))
	}
	if got := firstLine(out); got != plan.RunnerVersion {
		return fmt.Errorf("the downloaded runner says it is %s, the approved release is %s", got, plan.RunnerVersion)
	}
	if out, err := j.Command(ctx, bin, "check-config", "--config", j.ConfigPath); err != nil {
		return fmt.Errorf("runner %s does not accept this node's config, so it needs a reinstall with install.sh: %s", plan.RunnerVersion, lastLine(out))
	}
	return nil
}

// extract writes the bundle's tfx-runner to dst; nothing else is taken out.
func extract(bundle, dst string) error {
	f, err := os.Open(bundle)
	if err != nil {
		return err
	}
	defer f.Close()
	gz, err := gzip.NewReader(f)
	if err != nil {
		return fmt.Errorf("the bundle is not a gzip file: %w", err)
	}
	tr := tar.NewReader(gz)
	for {
		hd, err := tr.Next()
		if errors.Is(err, io.EOF) {
			return errors.New("the bundle has no tfx-runner")
		}
		if err != nil {
			return fmt.Errorf("reading the bundle: %w", err)
		}
		if hd.Typeflag != tar.TypeReg || filepath.Base(hd.Name) != "tfx-runner" {
			continue
		}
		out, err := os.OpenFile(dst, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, 0o755)
		if err != nil {
			return err
		}
		n, err := io.Copy(out, io.LimitReader(tr, maxFile+1))
		if cerr := out.Close(); err == nil {
			err = cerr
		}
		if err != nil {
			return err
		}
		if n > maxFile {
			return errors.New("tfx-runner in the bundle is larger than 128 MiB")
		}
		return nil
	}
}

// replace copies src over dst through a temporary file and a rename, so dst
// is never half written; the old dst stays as dst.prev.
func replace(src, dst string, mode os.FileMode) error {
	if _, err := os.Stat(dst); err == nil {
		if err := copyFile(dst, dst+".prev", mode); err != nil {
			return err
		}
	}
	if err := copyFile(src, dst+".new", mode); err != nil {
		return err
	}
	return os.Rename(dst+".new", dst)
}

func copyFile(src, dst string, mode os.FileMode) error {
	in, err := os.Open(src)
	if err != nil {
		return err
	}
	defer in.Close()
	out, err := os.OpenFile(dst, os.O_CREATE|os.O_WRONLY|os.O_TRUNC, mode)
	if err != nil {
		return err
	}
	if _, err := io.Copy(out, in); err != nil {
		out.Close()
		return err
	}
	if err := out.Chmod(mode); err != nil {
		out.Close()
		return err
	}
	return out.Close()
}

func firstLine(b []byte) string {
	s := strings.TrimSpace(string(b))
	if i := strings.IndexByte(s, '\n'); i >= 0 {
		s = s[:i]
	}
	return clip(strings.TrimSpace(s))
}

func lastLine(b []byte) string {
	s := strings.TrimSpace(string(b))
	if i := strings.LastIndexByte(s, '\n'); i >= 0 {
		s = s[i+1:]
	}
	return clip(strings.TrimSpace(s))
}

func clip(s string) string {
	if len(s) > 200 {
		return s[:200]
	}
	return s
}
