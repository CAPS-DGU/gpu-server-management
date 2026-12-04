package update

import (
	"archive/tar"
	"bytes"
	"compress/gzip"
	"context"
	"crypto/sha256"
	"encoding/hex"
	"errors"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

const driver = "580.178.04"

func bundle(t *testing.T, files map[string]string) ([]byte, string) {
	t.Helper()
	var buf bytes.Buffer
	gz := gzip.NewWriter(&buf)
	tw := tar.NewWriter(gz)
	for name, body := range files {
		if err := tw.WriteHeader(&tar.Header{Name: name, Mode: 0o755, Size: int64(len(body)), Typeflag: tar.TypeReg}); err != nil {
			t.Fatal(err)
		}
		if _, err := tw.Write([]byte(body)); err != nil {
			t.Fatal(err)
		}
	}
	tw.Close()
	gz.Close()
	sum := sha256.Sum256(buf.Bytes())
	return buf.Bytes(), hex.EncodeToString(sum[:])
}

type env struct {
	job   *Job
	calls []string
	// answers by the program's base name plus first argument ("tfx-runner version").
	fail   map[string]string
	reboot bool
	exited bool
	// outdated: the package run replaced a library the runner has loaded.
	outdated bool
	// busy answers "systemctl is-active" that many times with a run going.
	busy int
	// during is called while unattended-upgrade runs.
	during func()
}

func newEnv(t *testing.T, served []byte) (*env, string) {
	t.Helper()
	srv := httptest.NewTLSServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { w.Write(served) }))
	t.Cleanup(srv.Close)
	dir := t.TempDir()
	bin := filepath.Join(dir, "tfx-runner")
	if err := os.WriteFile(bin, []byte("OLD"), 0o755); err != nil {
		t.Fatal(err)
	}
	e := &env{fail: map[string]string{}}
	e.job = &Job{Version: "v1.0.0", BinaryPath: bin, ConfigPath: "/etc/tfx-runner/config.json", StateDir: dir,
		Log: slog.New(slog.NewTextHandler(io.Discard, nil)), HTTP: srv.Client(),
		Look:           func(name string) string { return "/usr/bin/" + name },
		RebootRequired: func() bool { return e.reboot },
		NextKernel:     func() string { return "6.8.0-200-generic" },
		Exit:           func() { e.exited = true },
		Now:            func() time.Time { return time.Unix(1700000000, 0) },
		Outdated:       func() bool { return e.outdated },
		NeedrestartDir: filepath.Join(dir, "needrestart"),
		UpgradeLog:     filepath.Join(dir, "unattended-upgrades.log"),
		Pause:          time.Millisecond,
		Command: func(ctx context.Context, name string, args ...string) ([]byte, error) {
			line := filepath.Base(name) + " " + strings.Join(args, " ")
			e.calls = append(e.calls, line)
			if strings.HasPrefix(line, "systemctl is-active ") {
				if e.busy > 0 {
					e.busy--
					return []byte("inactive\nactivating\ninactive\ninactive\n"), errors.New("exit status 3")
				}
				return []byte("inactive\ninactive\ninactive\ninactive\n"), errors.New("exit status 3")
			}
			if strings.HasSuffix(line, "unattended-upgrade") && e.during != nil {
				e.during()
			}
			for key, out := range e.fail {
				if strings.Contains(line, key) {
					return []byte(out), errors.New("exit status 1")
				}
			}
			switch {
			case strings.HasSuffix(line, "tfx-runner version"):
				return []byte("v1.1.0\n"), nil
			case strings.HasPrefix(line, "modinfo "):
				return []byte(driver + "\n"), nil
			}
			return nil, nil
		}}
	return e, srv.URL + "/tfx-runner-v1.1.0-linux-amd64.tar.gz"
}

func read(t *testing.T, path string) string {
	t.Helper()
	b, err := os.ReadFile(path)
	if err != nil {
		t.Fatal(err)
	}
	return string(b)
}

func TestRunnerReplacedAfterChecks(t *testing.T) {
	data, sum := bundle(t, map[string]string{"tfx-runner-v1.1.0/tfx-runner": "NEW", "tfx-runner-v1.1.0/libvgpu.so": "LIB", "tfx-runner-v1.1.0/install.sh": "#!/bin/sh"})
	e, url := newEnv(t, data)
	res, err := e.job.Run(context.Background(), Plan{RunnerVersion: "v1.1.0", BundleURL: url, BundleSHA256: sum}, State{GPUs: 1, Driver: driver})
	if err != nil || res.Outcome != Restart {
		t.Fatalf("got %+v, %v", res, err)
	}
	if got := read(t, e.job.BinaryPath); got != "NEW" {
		t.Fatalf("runner is %q", got)
	}
	if got := read(t, e.job.BinaryPath+".prev"); got != "OLD" {
		t.Fatalf("previous runner is %q", got)
	}
	if !strings.Contains(strings.Join(e.calls, "\n"), "tfx-runner check-config --config /etc/tfx-runner/config.json") {
		t.Fatalf("the new runner was not asked about the config: %v", e.calls)
	}
	p, ok := e.job.Pending()
	if !ok || p.WantVersion != "v1.1.0" || p.FromVersion != "v1.0.0" || p.GPUs != 1 || p.Rebooted {
		t.Fatalf("note: %+v %v", p, ok)
	}
	if err := Check(*p, State{GPUs: 1, Driver: driver}, "v1.1.0"); err != nil {
		t.Fatal(err)
	}
	if err := Check(*p, State{GPUs: 1, Driver: driver}, "v1.0.0"); err == nil {
		t.Fatal("the old runner after the update must fail the check")
	}
	if err := e.job.Apply(context.Background(), res.Outcome); err != nil || !e.exited {
		t.Fatalf("restart: %v, exited %v", err, e.exited)
	}
	e.job.Clear()
	if _, ok := e.job.Pending(); ok {
		t.Fatal("note not cleared")
	}
}

func TestNothingChangesWhenTheBundleIsRefused(t *testing.T) {
	data, sum := bundle(t, map[string]string{"x/tfx-runner": "NEW"})
	cases := map[string]func(e *env, p *Plan){
		"checksum":      func(e *env, p *Plan) { p.BundleSHA256 = strings.Repeat("0", 64) },
		"other version": func(e *env, p *Plan) { p.RunnerVersion = "v1.2.0" },
		"config":        func(e *env, p *Plan) { e.fail["check-config"] = "config: hami.sha256 is not the validated build" },
		"not https":     func(e *env, p *Plan) { p.BundleURL = "http://example.invalid/x.tar.gz" },
	}
	for name, change := range cases {
		t.Run(name, func(t *testing.T) {
			e, url := newEnv(t, data)
			e.job.SystemUpdate = true
			plan := Plan{System: true, RunnerVersion: "v1.1.0", BundleURL: url, BundleSHA256: sum}
			change(e, &plan)
			_, err := e.job.Run(context.Background(), plan, State{GPUs: 1, Driver: driver})
			if err == nil {
				t.Fatal("no error")
			}
			if got := read(t, e.job.BinaryPath); got != "OLD" {
				t.Fatalf("runner is %q", got)
			}
			if _, ok := e.job.Pending(); ok {
				t.Fatal("a note was left")
			}
			if strings.Contains(strings.Join(e.calls, "\n"), "unattended-upgrade") {
				t.Fatalf("packages were touched although the bundle was refused: %v", e.calls)
			}
		})
	}
	e, _ := newEnv(t, []byte("not a bundle"))
	sum2 := sha256.Sum256([]byte("not a bundle"))
	if _, err := e.job.Run(context.Background(), Plan{RunnerVersion: "v1.1.0", BundleURL: "https://127.0.0.1:1/x", BundleSHA256: hex.EncodeToString(sum2[:])}, State{}); err == nil {
		t.Fatal("unreachable address must fail")
	}
}

func TestSystemUpdateAndReboot(t *testing.T) {
	e, _ := newEnv(t, nil)
	e.job.SystemUpdate, e.job.AllowReboot, e.reboot = true, true, true
	res, err := e.job.Run(context.Background(), Plan{System: true}, State{GPUs: 2, Driver: driver})
	if err != nil || res.Outcome != Reboot || res.Note != "" {
		t.Fatalf("got %+v, %v", res, err)
	}
	all := strings.Join(e.calls, "\n")
	for _, want := range []string{"systemctl is-active apt-daily.service apt-daily-upgrade.service tfx-runner-update-list.service tfx-runner-update-packages.service",
		"systemd-run --unit=tfx-runner-update-list --wait --collect --quiet --pipe -p RuntimeMaxSec=3600 --setenv=DEBIAN_FRONTEND=noninteractive /usr/bin/apt-get -q -o DPkg::Lock::Timeout=300 update",
		"systemd-run --unit=tfx-runner-update-packages --wait --collect --quiet -p RuntimeMaxSec=3600 --setenv=DEBIAN_FRONTEND=noninteractive /usr/bin/unattended-upgrade",
		"modinfo -k 6.8.0-200-generic -F version nvidia"} {
		if !strings.Contains(all, want) {
			t.Fatalf("missing %q in\n%s", want, all)
		}
	}
	p, ok := e.job.Pending()
	if !ok || !p.Rebooted || p.WantVersion != "" || p.GPUs != 2 {
		t.Fatalf("note: %+v %v", p, ok)
	}
	if at := e.job.SystemRunAt(); !at.Equal(time.Unix(1700000000, 0)) {
		t.Fatalf("the node's record of its last system update: %v", at)
	}
	if err := Check(*p, State{GPUs: 1, Driver: driver}, "v1.0.0"); err == nil {
		t.Fatal("a missing GPU must fail the check")
	}
	if err := Check(*p, State{GPUs: 2}, "v1.0.0"); err == nil {
		t.Fatal("a silent driver must fail the check")
	}
	if err := e.job.Apply(context.Background(), Reboot); err != nil || e.calls[len(e.calls)-1] != "systemctl reboot" {
		t.Fatalf("reboot: %v, %v", err, e.calls)
	}
}

func TestRebootHeldBack(t *testing.T) {
	cases := map[string]func(e *env){
		"not allowed":    func(e *env) { e.job.AllowReboot = false },
		"no module":      func(e *env) { e.fail["modinfo"] = "modinfo: ERROR: Module nvidia not found." },
		"unknown kernel": func(e *env) { e.job.NextKernel = func() string { return "" } },
		"other driver": func(e *env) {
			e.job.Command = func(context.Context, string, ...string) ([]byte, error) { return []byte("590.1\n"), nil }
		},
	}
	for name, change := range cases {
		t.Run(name, func(t *testing.T) {
			e, _ := newEnv(t, nil)
			e.job.SystemUpdate, e.job.AllowReboot, e.reboot = true, true, true
			change(e)
			res, err := e.job.Run(context.Background(), Plan{System: true}, State{GPUs: 1, Driver: driver})
			if err != nil || res.Outcome != Done || res.Note == "" {
				t.Fatalf("got %+v, %v", res, err)
			}
			if _, ok := e.job.Pending(); ok {
				t.Fatal("a note was left although nothing restarts")
			}
		})
	}
}

func TestPackageRunFailureStopsTheJob(t *testing.T) {
	e, _ := newEnv(t, nil)
	e.job.SystemUpdate, e.job.AllowReboot, e.reboot = true, true, true
	e.fail["unattended-upgrade"] = "E: Could not get lock /var/lib/dpkg/lock-frontend"
	if _, err := e.job.Run(context.Background(), Plan{System: true}, State{GPUs: 1, Driver: driver}); err == nil || !strings.Contains(err.Error(), "lock") {
		t.Fatalf("got %v", err)
	}
	e2, _ := newEnv(t, nil)
	e2.job.SystemUpdate = true
	e2.job.Look = func(name string) string { return "" }
	if _, err := e2.job.Run(context.Background(), Plan{System: true}, State{}); err == nil {
		t.Fatal("a system without unattended-upgrade must say so")
	}
	// On a node without system_update, and in a job that is only about the
	// runner, the packages and the reboot flag are left alone.
	for _, c := range []struct{ node, plan bool }{{false, true}, {true, false}} {
		e3, _ := newEnv(t, nil)
		e3.job.SystemUpdate, e3.job.AllowReboot, e3.reboot, e3.outdated = c.node, true, true, true
		res, err := e3.job.Run(context.Background(), Plan{System: c.plan}, State{GPUs: 1, Driver: driver})
		if err != nil || res.Outcome != Done || res.Note != "" || len(e3.calls) != 0 || !e3.job.SystemRunAt().IsZero() {
			t.Fatalf("node %v plan %v: got %+v, %v, %v", c.node, c.plan, res, err, e3.calls)
		}
	}
	if !e.job.SystemRunAt().IsZero() {
		t.Fatal("a failed package run was recorded as a system update")
	}
}

// What the first real run on a node showed: Ubuntu's needrestart restarted
// the runner in the middle of the package run, and the runner that came up
// started a second run against the first one's lock.
func TestPackageRunIsNotCutShort(t *testing.T) {
	e, _ := newEnv(t, nil)
	e.job.SystemUpdate, e.outdated, e.busy = true, true, 2
	if err := os.Mkdir(e.job.NeedrestartDir, 0o755); err != nil {
		t.Fatal(err)
	}
	conf := filepath.Join(e.job.NeedrestartDir, "tfx-runner.conf")
	seen := ""
	e.during = func() { seen = read(t, conf) }
	res, err := e.job.Run(context.Background(), Plan{System: true}, State{GPUs: 1, Driver: driver})
	// No reboot is asked for, but a library the runner has loaded was
	// replaced: the runner restarts itself now that the job is over.
	if err != nil || res.Outcome != Restart {
		t.Fatalf("got %+v, %v", res, err)
	}
	if !strings.Contains(seen, `qr(^tfx-runner\.service$)} = 0;`) {
		t.Fatalf("needrestart was not told to leave the runner alone during the run: %q", seen)
	}
	if _, err := os.Stat(conf); err == nil {
		t.Fatal("the needrestart setting stayed after the run")
	}
	waits := 0
	for _, c := range e.calls {
		if strings.HasPrefix(c, "systemctl is-active ") {
			waits++
		}
	}
	if waits != 3 || !strings.HasPrefix(e.calls[3], "systemd-run --unit=tfx-runner-update-list") {
		t.Fatalf("the job did not wait for the other package run: %v", e.calls)
	}
	if p, ok := e.job.Pending(); !ok || p.Rebooted || p.WantVersion != "" {
		t.Fatalf("note: %+v %v", p, ok)
	}

	// A run that never ends stops the job with its name.
	e2, _ := newEnv(t, nil)
	e2.job.SystemUpdate, e2.busy = true, maxWaits+2
	if _, err := e2.job.Run(context.Background(), Plan{System: true}, State{}); err == nil || !strings.Contains(err.Error(), "apt-daily-upgrade.service") {
		t.Fatalf("got %v", err)
	}

	// unattended-upgrade prints nothing when it fails: the reason is the
	// last error in its own log.
	e3, _ := newEnv(t, nil)
	e3.job.SystemUpdate = true
	e3.fail["unattended-upgrade"] = ""
	if _, err := e3.job.Run(context.Background(), Plan{System: true}, State{}); err == nil || !strings.Contains(err.Error(), "exit status 1; see "+e3.job.UpgradeLog) {
		t.Fatalf("got %v", err)
	}
	e3.during = func() {
		log := "2026-12-04 03:33:52,100 INFO Packages that will be upgraded: openssl\n2026-12-04 03:34:06,741 ERROR Lock file is already taken, exiting\n2026-12-04 03:34:07,000 INFO bye\n"
		if err := os.WriteFile(e3.job.UpgradeLog, []byte(log), 0o644); err != nil {
			t.Fatal(err)
		}
	}
	if _, err := e3.job.Run(context.Background(), Plan{System: true}, State{}); err == nil || err.Error() != "unattended-upgrade: Lock file is already taken, exiting" {
		t.Fatalf("got %v", err)
	}
}
