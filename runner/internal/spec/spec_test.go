package spec

import (
	"fmt"
	"slices"
	"strings"
	"testing"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/api"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/config"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/profile"
)

const img = "ghcr.io/caps-dgu/tfx-workload@sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"

func testConfig() *config.Config {
	c := config.Default()
	c.NodeID = "gpu1"
	c.Central.URL = "https://central.example"
	c.Tunnel.Host, c.Tunnel.User = "ec2.example", "tfx-node"
	c.HAMi.SHA256 = config.PinnedHAMiSHA256
	c.Storage.Root = "/mnt/tfx-nas"
	return &c
}

func prof() profile.Profile {
	return profile.Profile{Key: profile.Key{Model: "RTX A6000", Driver: "580.178.04", ImageDigest: "sha256:01"}, MarginMiB: 64, LossWarmMiB: 352}
}

func interactive() api.CreateSpec {
	return api.CreateSpec{
		SessionID: "s-123", Kind: api.KindInteractive, Image: img,
		User:              api.User{ID: "u1", UID: 20001, GID: 20001},
		Devices:           []api.DeviceReq{{UUID: "GPU-b", LimitMiB: 4096}, {UUID: "GPU-a", LimitMiB: 8192}},
		SSHAuthorizedKeys: []string{"ssh-ed25519 AAAA user"},
		TunnelRemotePort:  50001,
		StorageSubdir:     "users/u1",
		Env:               map[string]string{"WANDB_MODE": "offline"},
		MaxDurationSec:    3600,
	}
}

func input(c api.CreateSpec) Input {
	sh := make([]DeviceShare, len(c.Devices))
	for i, d := range c.Devices {
		sh[i] = DeviceShare{UUID: d.UUID, LimitMiB: d.LimitMiB, Profile: prof()}
	}
	return Input{RequestID: "r-1", Create: c, Shares: sh, BootID: "boot-1", LocalPort: 42001,
		PreloadFile: "/var/lib/tfx-runner/ld.so.preload", HomeDir: "/var/lib/tfx-runner/homes/s-123",
		AuthKeysFile: "/var/lib/tfx-runner/sessions/s-123/authorized_keys", StorageDir: "/mnt/tfx-nas/users/u1",
		Now: time.Date(2026, 11, 17, 0, 0, 0, 0, time.UTC)}
}

func TestBuildHardening(t *testing.T) {
	cfg := testConfig()
	name, b, err := Build(cfg, input(interactive()))
	if err != nil {
		t.Fatal(err)
	}
	if name != "tfx-s-123" {
		t.Errorf("name %q", name)
	}
	h := b.HostConfig
	if !slices.Equal(h.CapDrop, []string{"ALL"}) || !slices.Contains(h.SecurityOpt, "no-new-privileges:true") || !h.ReadonlyRootfs {
		t.Errorf("privileges not dropped: %+v", h)
	}
	if b.User != "20001:20001" {
		t.Errorf("user %q", b.User)
	}
	if h.Memory != h.MemorySwap || h.Memory != 1536<<20 {
		t.Errorf("memory %d swap %d", h.Memory, h.MemorySwap)
	}
	if h.PidsLimit == nil || *h.PidsLimit != 4096 || h.ShmSize != 2048<<20 {
		t.Errorf("pids/shm")
	}
	if len(h.DeviceRequests) != 1 || !slices.Equal(h.DeviceRequests[0].DeviceIDs, []string{"GPU-b", "GPU-a"}) {
		t.Errorf("devices %+v", h.DeviceRequests)
	}
	for _, m := range h.Mounts {
		if m.Type != "bind" && m.Type != "tmpfs" {
			t.Errorf("unexpected mount type %q", m.Type)
		}
		if m.BindOptions != nil && m.BindOptions.CreateMountpoint {
			t.Errorf("CreateMountpoint on %s", m.Target)
		}
		switch m.Target {
		case VGPUTarget, PreloadTarget, AuthKeysTarget:
			if !m.ReadOnly {
				t.Errorf("%s must be read-only", m.Target)
			}
		case cfg.Session.HomeTarget:
			if m.Type != "bind" {
				t.Errorf("home must be an executable bind volume, got %s", m.Type)
			}
		}
	}
	pb := h.PortBindings["2222/tcp"]
	if len(pb) != 1 || pb[0].HostIP != "127.0.0.1" || pb[0].HostPort != "42001" {
		t.Errorf("port binding %+v", pb)
	}
	for _, e := range b.Env {
		if strings.HasPrefix(e, "LD_PRELOAD") {
			t.Errorf("LD_PRELOAD must not be used")
		}
	}
	for _, want := range []string{
		"CUDA_DEVICE_MEMORY_LIMIT=4096m",
		"CUDA_DEVICE_MEMORY_LIMIT_0=4096m",
		"CUDA_DEVICE_MEMORY_LIMIT_1=8192m",
		"CUDA_MODULE_LOADING=LAZY",
		"MASTER_ADDR=127.0.0.1",
		"WANDB_MODE=offline",
		"LIBCUDA_LOG_LEVEL=1",
		"CUDA_DEVICE_MEMORY_SHARED_CACHE=/tmp/cudevshr.cache",
	} {
		if !slices.Contains(b.Env, want) {
			t.Errorf("env missing %s: %v", want, b.Env)
		}
	}
	if b.Labels[LabelDeadline] != "2026-11-17T01:00:00Z" {
		t.Errorf("deadline %q", b.Labels[LabelDeadline])
	}
}

func TestLabelsRoundTrip(t *testing.T) {
	_, b, err := Build(testConfig(), input(interactive()))
	if err != nil {
		t.Fatal(err)
	}
	p, err := ParseLabels(b.Labels)
	if err != nil {
		t.Fatal(err)
	}
	if p.SessionID != "s-123" || p.RequestID != "r-1" || p.BootID != "boot-1" ||
		!slices.Equal(p.Devices, []string{"GPU-b", "GPU-a"}) || !slices.Equal(p.Limits, []int64{4096, 8192}) ||
		p.LocalPort != 42001 || p.RemotePort != 50001 || p.Kind != api.KindInteractive {
		t.Errorf("parsed %+v", p)
	}
	if _, err := profile.ParseKey(p.Profiles[0]); err != nil {
		t.Error(err)
	}
}

func TestValidateRejects(t *testing.T) {
	cfg := testConfig()
	mut := []func(*api.CreateSpec){
		func(c *api.CreateSpec) { c.Image = "pytorch/pytorch:latest" },
		func(c *api.CreateSpec) { c.User.UID = 0 },
		func(c *api.CreateSpec) { c.Env = map[string]string{"LD_PRELOAD": ""} },
		func(c *api.CreateSpec) { c.Env = map[string]string{"CUDA_DEVICE_MEMORY_LIMIT_0": "48g"} },
		func(c *api.CreateSpec) {
			c.Env = map[string]string{"PYTORCH_CUDA_ALLOC_CONF": "backend:cudaMallocAsync"}
		},
		func(c *api.CreateSpec) { c.StorageSubdir = "../etc" },
		func(c *api.CreateSpec) { c.StorageSubdir = "/etc" },
		func(c *api.CreateSpec) { c.SessionID = "../x" },
		func(c *api.CreateSpec) { c.SSHAuthorizedKeys = []string{"a\nb"} },
		func(c *api.CreateSpec) { c.Devices = nil },
		func(c *api.CreateSpec) { c.Kind = "batch" },
		func(c *api.CreateSpec) { c.HostMemMiB = 1 << 30 },
	}
	for i, m := range mut {
		c := interactive()
		m(&c)
		if err := Validate(cfg, &c); err == nil {
			t.Errorf("case %d accepted", i)
		}
	}
	c := interactive()
	if err := Validate(cfg, &c); err != nil {
		t.Errorf("valid spec rejected: %v", err)
	}
}

func TestSingleDeviceJob(t *testing.T) {
	c := interactive()
	c.Kind = api.KindJob
	c.Command = []string{"python", "train.py"}
	c.Devices = c.Devices[:1]
	c.StorageSubdir = ""
	in := input(c)
	in.StorageDir = ""
	_, b, err := Build(testConfig(), in)
	if err != nil {
		t.Fatal(err)
	}
	if len(b.HostConfig.PortBindings) != 0 || b.Labels[LabelLocalPort] != "" {
		t.Errorf("job must not publish ports")
	}
	if slices.Contains(b.Env, "MASTER_ADDR=127.0.0.1") {
		t.Errorf("single device should not set MASTER_ADDR")
	}
	if !slices.Equal(b.Cmd, []string{"python", "train.py"}) {
		t.Errorf("cmd %v", b.Cmd)
	}
}

func TestPasswdMountedReadOnly(t *testing.T) {
	passwd, group := PasswdLines("tfx", "/home/tfx", 20001, 20002)
	if !strings.Contains(passwd, "tfx:x:20001:20002::/home/tfx:/bin/bash\n") || !strings.Contains(group, "tfx:x:20002:\n") {
		t.Fatalf("passwd %q group %q", passwd, group)
	}
	if strings.Contains(passwd, ":0:0:") && !strings.HasPrefix(passwd, "root:x:0:0:root:/root:/usr/sbin/nologin") {
		t.Errorf("root must not get a login shell: %q", passwd)
	}
	in := input(interactive())
	in.PasswdFile, in.GroupFile = "/var/lib/tfx-runner/sessions/s-123/passwd", "/var/lib/tfx-runner/sessions/s-123/group"
	_, b, err := Build(testConfig(), in)
	if err != nil {
		t.Fatal(err)
	}
	found := map[string]bool{}
	for _, m := range b.HostConfig.Mounts {
		if m.Target == "/etc/passwd" || m.Target == "/etc/group" {
			if !m.ReadOnly || m.Type != "bind" {
				t.Errorf("%s must be a read-only bind", m.Target)
			}
			found[m.Target] = true
		}
	}
	if !found["/etc/passwd"] || !found["/etc/group"] {
		t.Errorf("passwd/group not mounted: %v", found)
	}
}

func TestNotebookBuildAndValidate(t *testing.T) {
	cfg := testConfig()
	c := interactive()
	c.Env = map[string]string{"JUPYTER_TOKEN": "tok"}
	c.Notebook = &api.NotebookSpec{BasePath: "/i/42/", TunnelRemotePort: 50101}
	if err := Validate(cfg, &c); err != nil {
		t.Fatalf("valid notebook rejected: %v", err)
	}
	in := input(c)
	in.NotebookLocalPort = 42002
	_, b, err := Build(cfg, in)
	if err != nil {
		t.Fatal(err)
	}
	pb := b.HostConfig.PortBindings["8888/tcp"]
	if len(pb) != 1 || pb[0].HostIP != "127.0.0.1" || pb[0].HostPort != "42002" {
		t.Errorf("notebook binding %+v", pb)
	}
	for _, want := range []string{"TFX_NB_PORT=8888", "TFX_NB_BASE=/i/42/", "JUPYTER_TOKEN=tok"} {
		if !slices.Contains(b.Env, want) {
			t.Errorf("env missing %s", want)
		}
	}
	p, err := ParseLabels(b.Labels)
	if err != nil || p.NbLocalPort != 42002 || p.NbRemotePort != 50101 {
		t.Errorf("labels %+v %v", p, err)
	}

	// Without a notebook nothing of it appears.
	plain := interactive()
	_, b2, _ := Build(cfg, input(plain))
	if _, ok := b2.HostConfig.PortBindings["8888/tcp"]; ok || slices.ContainsFunc(b2.Env, func(e string) bool { return strings.HasPrefix(e, "TFX_NB_") }) {
		t.Errorf("notebook settings without a notebook: %v", b2.Env)
	}

	for name, mut := range map[string]func(*api.CreateSpec){
		"bad path":  func(c *api.CreateSpec) { c.Notebook.BasePath = "/i/../x/" + "?" },
		"no slash":  func(c *api.CreateSpec) { c.Notebook.BasePath = "i/42" },
		"same port": func(c *api.CreateSpec) { c.Notebook.TunnelRemotePort = c.TunnelRemotePort },
		"no token":  func(c *api.CreateSpec) { c.Env = nil },
		"job":       func(c *api.CreateSpec) { c.Kind, c.Command = api.KindJob, []string{"true"} },
		"low port":  func(c *api.CreateSpec) { c.Notebook.TunnelRemotePort = 80 },
	} {
		bad := interactive()
		bad.Env = map[string]string{"JUPYTER_TOKEN": "tok"}
		bad.Notebook = &api.NotebookSpec{BasePath: "/i/42/", TunnelRemotePort: 50101}
		mut(&bad)
		if Validate(cfg, &bad) == nil {
			t.Errorf("%s: accepted", name)
		}
	}
}

func TestSudoMode(t *testing.T) {
	in := input(interactive())
	in.PasswdFile, in.GroupFile = "/var/lib/tfx-runner/sessions/s-123/passwd", "/var/lib/tfx-runner/sessions/s-123/group"
	in.Sudo = true
	if _, _, err := Build(testConfig(), in); err == nil {
		t.Fatal("sudo mode without its preload file must be refused")
	}
	in.SudoPreloadFile = "/var/lib/tfx-runner/ld.so.preload.sudo"
	_, b, err := Build(testConfig(), in)
	if err != nil {
		t.Fatal(err)
	}
	h := b.HostConfig
	if b.User != "0:0" || h.ReadonlyRootfs || len(h.SecurityOpt) != 0 {
		t.Errorf("sudo mode: user %q, read-only %v, security opt %v", b.User, h.ReadonlyRootfs, h.SecurityOpt)
	}
	if len(h.CapDrop) != 1 || h.CapDrop[0] != "ALL" {
		t.Errorf("capabilities must start from none: %v", h.CapDrop)
	}
	for _, c := range h.CapAdd {
		switch c {
		case "SYS_ADMIN", "SYS_MODULE", "SYS_PTRACE", "SYS_RAWIO", "NET_ADMIN", "NET_RAW", "MKNOD", "SYS_CHROOT", "DAC_READ_SEARCH", "SETPCAP":
			t.Errorf("capability %s must not be given", c)
		}
	}
	if strings.Join(h.CapAdd, ",") != strings.Join(SudoCaps, ",") {
		t.Errorf("cap add %v", h.CapAdd)
	}
	env := strings.Join(b.Env, "\n")
	c := interactive()
	if !strings.Contains(env, fmt.Sprintf("TFX_UID=%d", c.User.UID)) || !strings.Contains(env, fmt.Sprintf("TFX_GID=%d", c.User.GID)) {
		t.Errorf("the entry point needs the user's uid and gid: %s", env)
	}
	if b.Labels[LabelSudo] != "1" {
		t.Errorf("label %s missing", LabelSudo)
	}
	hami := 0
	for _, m := range h.Mounts {
		switch m.Target {
		case "/etc/passwd", "/etc/group":
			t.Errorf("%s must stay the image's own file in sudo mode", m.Target)
		case VGPUTarget:
			t.Errorf("the library must not be under a directory root can rename: %s", m.Target)
		case SudoVGPUTarget, PreloadTarget:
			if !m.ReadOnly || m.Type != "bind" {
				t.Errorf("%s must stay a read-only bind", m.Target)
			}
			if m.Target == PreloadTarget && m.Source != in.SudoPreloadFile {
				t.Errorf("preload list of sudo mode: %s", m.Source)
			}
			hami++
		}
	}
	if hami != 2 {
		t.Errorf("HAMi mounts: %d", hami)
	}

	// Without the flag nothing changes.
	in.Sudo = false
	_, b, err = Build(testConfig(), in)
	if err != nil {
		t.Fatal(err)
	}
	if b.User == "0:0" || !b.HostConfig.ReadonlyRootfs || len(b.HostConfig.CapAdd) != 0 || len(b.HostConfig.SecurityOpt) != 1 || b.Labels[LabelSudo] != "" {
		t.Errorf("default mode changed: user %q, %+v", b.User, b.HostConfig)
	}
}
