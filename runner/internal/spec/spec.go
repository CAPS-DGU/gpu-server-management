// Package spec turns a create request into a Docker create body.
//
// The rules here come from validating HAMi-core on real cards and are
// deliberately not configurable: if a user (or a config file) could switch
// them off, the VRAM limit would stop meaning anything.
//
//   - only the assigned devices are exposed, by UUID: a visible device
//     without an explicit limit is unlimited
//   - CUDA_DEVICE_MEMORY_LIMIT common value + _<i> for every visible device,
//     <i> being the in-container ordinal, not the host index
//   - libvgpu.so and /etc/ld.so.preload bind-mounted read-only; LD_PRELOAD is
//     never used, because a user can simply unset it
//   - CUDA_MODULE_LOADING=LAZY: eager loading grows the context outside the
//     share
//   - non-root uid, cap-drop ALL, no-new-privileges, read-only root, so the
//     preload file cannot be replaced
//   - executable home directory, never a noexec tmpfs (Jupyter and
//     TensorBoard fail on noexec)
//   - memory == memory-swap, shm size, pids limit
//   - bind mounts only, never -v, which creates a missing source as an
//     empty root-owned directory
//   - multi-device: MASTER_ADDR=127.0.0.1 for the DDP rendezvous
//   - images by registry digest only, so every node runs the same bits
package spec

import (
	"errors"
	"fmt"
	"path"
	"regexp"
	"sort"
	"strconv"
	"strings"
	"time"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/api"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/config"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/dockerapi"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/homes"
	"github.com/CAPS-DGU/gpu-server-management/runner/internal/profile"
)

// Container-side paths.
const (
	VGPUTarget = "/usr/local/vgpu/libvgpu.so"
	// SudoVGPUTarget is where the HAMi library is mounted in an instance
	// whose user has sudo. Root cannot remove or rename a mount point, but
	// it can rename a directory above one, and then the path in
	// /etc/ld.so.preload no longer leads to the library (seen on gpu1 with
	// /usr/local/vgpu, which Docker creates in the writable layer). Under
	// /run every directory above the file is itself a mount point.
	SudoVGPUTarget   = "/run/libvgpu.so"
	PreloadTarget    = "/etc/ld.so.preload"
	AuthKeysTarget   = "/etc/tfx/authorized_keys"
	ProbeTarget      = "/opt/tfx/probe.py"
	ContainerPrefix  = "tfx-"
	DefaultNCCLPort  = 29500
	cudaOOMExitHint  = "CUDA out of memory"
	labelListSep     = ","
	profileLabelSep  = ";"
	maxEnvValueBytes = 4096
)

// Labels. State is rebuilt from these after a runner restart.
const (
	LabelJob        = "tfx.job"
	LabelRequest    = "tfx.request"
	LabelKind       = "tfx.kind"
	LabelUser       = "tfx.user"
	LabelDevices    = "tfx.devices"
	LabelLimits     = "tfx.limits"
	LabelMargins    = "tfx.margins"
	LabelLossWarm   = "tfx.loss_warm"
	LabelProfile    = "tfx.profile"
	LabelBootID     = "tfx.boot_id"
	LabelLocalPort  = "tfx.local_port"
	LabelRemotePort = "tfx.remote_port"
	// Notebook (JupyterLab) ports of an interactive session that has one.
	LabelNbLocalPort  = "tfx.nb_local_port"
	LabelNbRemotePort = "tfx.nb_remote_port"
	LabelCreated      = "tfx.created"
	LabelDeadline     = "tfx.deadline"
	LabelProbe        = "tfx.probe"
	// LabelSudo marks a container started in sudo mode and, on an image,
	// that its entry point supports that mode.
	LabelSudo = "tfx.sudo"
	// LabelHome and LabelHomeID name the NAS home of the session and the
	// identity of its disk image, for saving the system when it ends.
	LabelHome   = "tfx.home"
	LabelHomeID = "tfx.home_id"
)

var (
	sessionIDRe  = regexp.MustCompile(`^[A-Za-z0-9][A-Za-z0-9_.-]{0,62}$`)
	nbBasePathRe = regexp.MustCompile(`^/([A-Za-z0-9_.-]+/){1,4}$`)
	envKeyRe     = regexp.MustCompile(`^[A-Za-z_][A-Za-z0-9_]*$`)
)

// hamiSharedCache is HAMi-core's default shared region file (MULTIPROCESS_SHARED_REGION_CACHE_DEFAULT),
// inside the container's own /tmp.
const hamiSharedCache = "/tmp/cudevshr.cache"

// forbiddenEnv are variables a user may not set because they control the
// limit, the injection or the allocator.
var forbiddenEnvPrefixes = []string{
	"CUDA_DEVICE_MEMORY_LIMIT",
	"CUDA_DEVICE_SM_LIMIT",
	"CUDA_DEVICE_MEMORY_SHARED_CACHE",
	"CUDA_MODULE_LOADING",
	"CUDA_VISIBLE_DEVICES",
	"CUDA_DEVICE_ORDER",
	"GPU_CORE_UTILIZATION_POLICY",
	"ACTIVE_OOM_KILLER",
	"LD_PRELOAD",
	"LD_AUDIT",
	"NVIDIA_",
	"PYTORCH_CUDA_ALLOC_CONF",
	"PYTORCH_ALLOC_CONF",
	"MASTER_ADDR",
	"MASTER_PORT",
}

// DeviceShare is one assigned device with its calibration.
type DeviceShare struct {
	UUID     string
	LimitMiB int64
	Profile  profile.Profile
}

// Input is everything Build needs besides the static config.
type Input struct {
	RequestID string
	Create    api.CreateSpec
	Shares    []DeviceShare
	BootID    string
	LocalPort int // interactive only
	// NotebookLocalPort is the node loopback port for JupyterLab; 0 = no notebook.
	NotebookLocalPort int
	// Host paths prepared by the runner.
	PreloadFile string // contains VGPUTarget
	// SudoPreloadFile contains SudoVGPUTarget; required with Sudo.
	SudoPreloadFile string
	HomeDir         string // chowned to the user's uid
	AuthKeysFile    string // interactive only
	PasswdFile      string // passwd/group with the session user, mounted read-only
	// Sudo starts the container as root with SudoCaps and a writable
	// system layer; the image's entry point adds the user to its own
	// account files and switches to it (config session.sudo and an image
	// labelled tfx.sudo=1).
	Sudo        bool
	GroupFile   string
	StorageDir  string // resolved NAS dir, "" if none
	DatasetsDir string // read-only datasets mount, "" if none
	Now         time.Time
	// HomeID identifies the disk image of the NAS home (homes.Manager.ID);
	// "" when unknown or when the session has no NAS home.
	HomeID string
}

func ContainerName(sessionID string) string { return ContainerPrefix + sessionID }

// ValidateSessionID rejects IDs that are unsafe in names and paths.
func ValidateSessionID(id string) error {
	if !sessionIDRe.MatchString(id) {
		return fmt.Errorf("session_id %q: want [A-Za-z0-9_.-], ≤63 chars", id)
	}
	return nil
}

// ValidateStorageSubdir rejects absolute paths and traversal.
func ValidateStorageSubdir(p string) error {
	if p == "" {
		return nil
	}
	if strings.HasPrefix(p, "/") || strings.Contains(p, "\x00") {
		return fmt.Errorf("storage_subdir %q must be relative", p)
	}
	c := path.Clean(p)
	if c == "." || c == ".." || strings.HasPrefix(c, "../") || c != p {
		return fmt.Errorf("storage_subdir %q is not a clean relative path", p)
	}
	return nil
}

// Validate checks a create request against the config before any
// resources are touched.
func Validate(cfg *config.Config, c *api.CreateSpec) error {
	var errs []error
	if err := ValidateSessionID(c.SessionID); err != nil {
		errs = append(errs, err)
	}
	switch c.Kind {
	case api.KindInteractive:
		if len(c.SSHAuthorizedKeys) == 0 {
			errs = append(errs, errors.New("interactive session without ssh_authorized_keys"))
		}
		if c.TunnelRemotePort < 1024 || c.TunnelRemotePort > 65535 {
			errs = append(errs, fmt.Errorf("tunnel_remote_port %d out of range", c.TunnelRemotePort))
		}
		for _, k := range c.SSHAuthorizedKeys {
			if strings.ContainsAny(k, "\r\n") {
				errs = append(errs, errors.New("ssh key contains a newline"))
			}
		}
		if nb := c.Notebook; nb != nil {
			if !nbBasePathRe.MatchString(nb.BasePath) {
				errs = append(errs, fmt.Errorf("notebook base_path %q: want /seg/…/ of [A-Za-z0-9_.-]", nb.BasePath))
			}
			if nb.TunnelRemotePort < 1024 || nb.TunnelRemotePort > 65535 || nb.TunnelRemotePort == c.TunnelRemotePort {
				errs = append(errs, fmt.Errorf("notebook tunnel_remote_port %d out of range or equal to the ssh one", nb.TunnelRemotePort))
			}
			if c.Env["JUPYTER_TOKEN"] == "" {
				errs = append(errs, errors.New("notebook without JUPYTER_TOKEN"))
			}
		}
	case api.KindJob:
		if len(c.Command) == 0 {
			errs = append(errs, errors.New("job without command"))
		}
		if c.Notebook != nil {
			errs = append(errs, errors.New("notebook is for interactive sessions only"))
		}
	default:
		errs = append(errs, fmt.Errorf("unknown kind %q", c.Kind))
	}
	if !cfg.ImageAllowed(c.Image) {
		errs = append(errs, fmt.Errorf("image %q is not an allowed digest reference", c.Image))
	}
	if c.CalibrationImage != "" && !config.IsDigestRef(c.CalibrationImage) {
		errs = append(errs, fmt.Errorf("calibration image %q is not a digest reference", c.CalibrationImage))
	}
	if c.User.UID < cfg.Session.MinUID || c.User.GID < cfg.Session.MinUID {
		errs = append(errs, fmt.Errorf("uid/gid %d/%d below %d", c.User.UID, c.User.GID, cfg.Session.MinUID))
	}
	if len(c.Devices) == 0 {
		errs = append(errs, errors.New("no devices"))
	}
	for _, d := range c.Devices {
		if d.LimitMiB < 256 {
			errs = append(errs, fmt.Errorf("device %s: limit %d MiB too small", d.UUID, d.LimitMiB))
		}
		if !strings.HasPrefix(d.UUID, "GPU-") {
			errs = append(errs, fmt.Errorf("device %q: UUID expected", d.UUID))
		}
	}
	if c.HostMemMiB < 0 || c.HostMemMiB > cfg.Session.MaxHostMemMiB {
		errs = append(errs, fmt.Errorf("host_mem_mib %d outside 0..%d", c.HostMemMiB, cfg.Session.MaxHostMemMiB))
	}
	if c.SMLimitPercent < 0 || c.SMLimitPercent > 100 {
		errs = append(errs, fmt.Errorf("sm_limit_percent %d", c.SMLimitPercent))
	}
	if err := ValidateStorageSubdir(c.StorageSubdir); err != nil {
		errs = append(errs, err)
	}
	if c.StorageSubdir != "" && cfg.Storage.Root == "" {
		errs = append(errs, errors.New("storage requested but no NAS is configured on this node"))
	}
	if c.Home != nil {
		if err := homes.Validate(c.Home.Name, c.Home.SizeGB); err != nil {
			errs = append(errs, err)
		}
		if cfg.Storage.Root == "" {
			errs = append(errs, errors.New("a NAS home was requested but no NAS is configured on this node"))
		}
	}
	for k, v := range c.Env {
		if !envKeyRe.MatchString(k) {
			errs = append(errs, fmt.Errorf("env %q: invalid name", k))
			continue
		}
		for _, p := range forbiddenEnvPrefixes {
			if strings.HasPrefix(k, p) {
				errs = append(errs, fmt.Errorf("env %s may not be set", k))
			}
		}
		if len(v) > maxEnvValueBytes {
			errs = append(errs, fmt.Errorf("env %s too long", k))
		}
	}
	return errors.Join(errs...)
}

// limitEnv sets the common value and every per-device value. The common
// value is the smallest limit so that a missed index can never mean
// "unlimited".
func limitEnv(shares []DeviceShare) []string {
	minL := shares[0].LimitMiB
	for _, s := range shares {
		if s.LimitMiB < minL {
			minL = s.LimitMiB
		}
	}
	env := []string{fmt.Sprintf("CUDA_DEVICE_MEMORY_LIMIT=%dm", minL)}
	for i, s := range shares {
		env = append(env, fmt.Sprintf("CUDA_DEVICE_MEMORY_LIMIT_%d=%dm", i, s.LimitMiB))
	}
	return env
}

func joinInts(v []int64) string {
	s := make([]string, len(v))
	for i, x := range v {
		s[i] = strconv.FormatInt(x, 10)
	}
	return strings.Join(s, labelListSep)
}

func base(cfg *config.Config, image string, uid, gid int, shares []DeviceShare, preloadFile string, hostMemMiB, shmMiB int64) *dockerapi.CreateBody {
	uuids := make([]string, len(shares))
	for i, s := range shares {
		uuids[i] = s.UUID
	}
	// CUDA_DEVICE_ORDER fixes the in-container device enumeration to PCI bus
	// order so the per-device limit index _<i> is deterministic. A single
	// device is exposed with --gpus device=<uuid> (ordinal 0, _0). For a
	// multi-device session the devices are this user's exclusively, so even
	// if _<i> mapped to the other of the two it could not over-allocate
	// another user; it would only swap the two caps the user already owns.
	env := append(limitEnv(shares), "CUDA_MODULE_LOADING=LAZY", "CUDA_DEVICE_ORDER=PCI_BUS_ID")
	pids := cfg.Session.PidsLimit
	init := true
	mem := hostMemMiB << 20
	return &dockerapi.CreateBody{
		Image: image,
		User:  fmt.Sprintf("%d:%d", uid, gid),
		Env:   env,
		HostConfig: dockerapi.HostConfig{
			Mounts: []dockerapi.Mount{
				{Type: "bind", Source: cfg.HAMi.LibPath, Target: VGPUTarget, ReadOnly: true},
				{Type: "bind", Source: preloadFile, Target: PreloadTarget, ReadOnly: true},
				{Type: "tmpfs", Target: "/tmp", TmpfsOptions: &dockerapi.TmpfsOptions{SizeBytes: cfg.Session.TmpMiB << 20, Mode: 0o1777}},
				{Type: "tmpfs", Target: "/run", TmpfsOptions: &dockerapi.TmpfsOptions{SizeBytes: 64 << 20, Mode: 0o1777}},
			},
			DeviceRequests: []dockerapi.DeviceRequest{{
				DeviceIDs:    uuids,
				Capabilities: [][]string{{"gpu"}},
			}},
			CapDrop:        []string{"ALL"},
			SecurityOpt:    []string{"no-new-privileges:true"},
			ReadonlyRootfs: true,
			Memory:         mem,
			MemorySwap:     mem,
			ShmSize:        shmMiB << 20,
			PidsLimit:      &pids,
			Init:           &init,
			RestartPolicy:  dockerapi.RestartPolicy{Name: "no"},
			IpcMode:        "private",
		},
	}
}

// SudoCaps are the capabilities of an instance whose user may use sudo:
// what a package manager needs to unpack files, change their owner and
// switch to its own download user, and what services need to start. It is
// Docker's default set without MKNOD, NET_RAW, SETPCAP and SYS_CHROOT.
// SYS_ADMIN is not in it, so nothing can be mounted, unmounted or
// remounted: the read-only HAMi library and /etc/ld.so.preload stay where
// the runner put them even for root. Docker's default seccomp profile
// stays on (no user namespaces, no kernel modules).
var SudoCaps = []string{"CHOWN", "DAC_OVERRIDE", "FOWNER", "FSETID", "SETUID", "SETGID", "KILL", "NET_BIND_SERVICE", "AUDIT_WRITE", "SETFCAP"}

// PasswdLines returns /etc/passwd and /etc/group contents for a session.
func PasswdLines(login, home string, uid, gid int) (passwd, group string) {
	passwd = fmt.Sprintf("root:x:0:0:root:/root:/usr/sbin/nologin\nnobody:x:65534:65534:nobody:/nonexistent:/usr/sbin/nologin\n%s:x:%d:%d::%s:/bin/bash\n", login, uid, gid, home)
	group = fmt.Sprintf("root:x:0:\nnogroup:x:65534:\n%s:x:%d:\n", login, gid)
	return
}

// Build returns the container name and create body for a session.
func Build(cfg *config.Config, in Input) (string, *dockerapi.CreateBody, error) {
	c := in.Create
	if err := Validate(cfg, &c); err != nil {
		return "", nil, err
	}
	if len(in.Shares) != len(c.Devices) {
		return "", nil, errors.New("shares do not match requested devices")
	}
	for i, s := range in.Shares {
		if s.UUID != c.Devices[i].UUID || s.LimitMiB != c.Devices[i].LimitMiB {
			return "", nil, fmt.Errorf("share %d does not match request", i)
		}
	}
	if in.PreloadFile == "" || in.HomeDir == "" {
		return "", nil, errors.New("preload file and home dir are required")
	}
	hostMem := c.HostMemMiB
	if hostMem == 0 {
		hostMem = cfg.Session.DefaultHostMem
	}
	shm := c.ShmMiB
	if shm == 0 {
		shm = cfg.Session.ShmMiB
	}
	b := base(cfg, c.Image, c.User.UID, c.User.GID, in.Shares, in.PreloadFile, hostMem, shm)
	b.Env = append(b.Env, "HOME="+cfg.Session.HomeTarget, "USER="+cfg.Session.LoginName, "TFX_SESSION_ID="+c.SessionID)
	// HAMi-core prints warn/msg lines (initializing, shared cache path, exit cleanup) into the
	// user's terminal for every CUDA program. Level 1 keeps only errors; HAMi prints errors such as
	// the OOM line at any level. A user may still raise it with their own env.
	// The shared cache path is HAMi's own default, set explicitly only so that NVML-only programs
	// (nvidia-smi), which never read LIBCUDA_LOG_LEVEL, do not warn that it is unset.
	b.Env = append(b.Env, "LIBCUDA_LOG_LEVEL=1", "CUDA_DEVICE_MEMORY_SHARED_CACHE="+hamiSharedCache)
	if c.SMLimitPercent > 0 && c.SMLimitPercent < 100 {
		b.Env = append(b.Env, fmt.Sprintf("CUDA_DEVICE_SM_LIMIT=%d", c.SMLimitPercent))
	}
	if len(in.Shares) > 1 {
		b.Env = append(b.Env, "MASTER_ADDR=127.0.0.1", fmt.Sprintf("MASTER_PORT=%d", DefaultNCCLPort))
	}
	userEnv := make([]string, 0, len(c.Env))
	for k, v := range c.Env {
		userEnv = append(userEnv, k+"="+v)
	}
	sort.Strings(userEnv)
	b.Env = append(b.Env, userEnv...)
	b.WorkingDir = cfg.Session.HomeTarget

	b.HostConfig.Mounts = append(b.HostConfig.Mounts,
		dockerapi.Mount{Type: "bind", Source: in.HomeDir, Target: cfg.Session.HomeTarget})
	if in.Sudo {
		if in.SudoPreloadFile == "" {
			return "", nil, errors.New("sudo mode needs its preload file")
		}
		for i, m := range b.HostConfig.Mounts {
			switch m.Target {
			case VGPUTarget:
				b.HostConfig.Mounts[i].Target = SudoVGPUTarget
			case PreloadTarget:
				b.HostConfig.Mounts[i].Source = in.SudoPreloadFile
			}
		}
		// The entry point adds the user to the image's own account files,
		// which must stay ordinary files: a package that adds a system user
		// replaces /etc/passwd, and that fails on a bind-mounted file.
		b.User = "0:0"
		b.Env = append(b.Env, fmt.Sprintf("TFX_UID=%d", c.User.UID), fmt.Sprintf("TFX_GID=%d", c.User.GID))
		b.HostConfig.CapAdd = SudoCaps
		b.HostConfig.SecurityOpt = nil
		b.HostConfig.ReadonlyRootfs = false
	} else if in.PasswdFile != "" && in.GroupFile != "" {
		b.HostConfig.Mounts = append(b.HostConfig.Mounts,
			dockerapi.Mount{Type: "bind", Source: in.PasswdFile, Target: "/etc/passwd", ReadOnly: true},
			dockerapi.Mount{Type: "bind", Source: in.GroupFile, Target: "/etc/group", ReadOnly: true})
	}
	if in.StorageDir != "" {
		b.HostConfig.Mounts = append(b.HostConfig.Mounts,
			dockerapi.Mount{Type: "bind", Source: in.StorageDir, Target: cfg.Storage.Target})
	}
	if in.DatasetsDir != "" && cfg.Storage.DatasetsTarget != "" {
		b.HostConfig.Mounts = append(b.HostConfig.Mounts,
			dockerapi.Mount{Type: "bind", Source: in.DatasetsDir, Target: cfg.Storage.DatasetsTarget, ReadOnly: true})
	}
	b.HostConfig.NetworkMode = cfg.Docker.Network

	switch c.Kind {
	case api.KindInteractive:
		if in.LocalPort == 0 || in.AuthKeysFile == "" {
			return "", nil, errors.New("interactive session needs a local port and authorized_keys file")
		}
		p := fmt.Sprintf("%d/tcp", cfg.Session.ContainerSSHPort)
		b.ExposedPorts = map[string]struct{}{p: {}}
		b.HostConfig.PortBindings = map[string][]dockerapi.PortBinding{
			p: {{HostIP: "127.0.0.1", HostPort: strconv.Itoa(in.LocalPort)}},
		}
		b.HostConfig.Mounts = append(b.HostConfig.Mounts,
			dockerapi.Mount{Type: "bind", Source: in.AuthKeysFile, Target: AuthKeysTarget, ReadOnly: true})
		b.Env = append(b.Env, fmt.Sprintf("TFX_SSH_PORT=%d", cfg.Session.ContainerSSHPort))
		if c.Notebook != nil && in.NotebookLocalPort > 0 {
			np := fmt.Sprintf("%d/tcp", cfg.Session.ContainerNotebookPort)
			b.ExposedPorts[np] = struct{}{}
			b.HostConfig.PortBindings[np] = []dockerapi.PortBinding{{HostIP: "127.0.0.1", HostPort: strconv.Itoa(in.NotebookLocalPort)}}
			b.Env = append(b.Env, fmt.Sprintf("TFX_NB_PORT=%d", cfg.Session.ContainerNotebookPort), "TFX_NB_BASE="+c.Notebook.BasePath)
		}
	case api.KindJob:
		b.Cmd = c.Command
	}

	limits := make([]int64, len(in.Shares))
	margins := make([]int64, len(in.Shares))
	loss := make([]int64, len(in.Shares))
	uuids := make([]string, len(in.Shares))
	keys := make([]string, len(in.Shares))
	for i, s := range in.Shares {
		limits[i], margins[i], loss[i] = s.LimitMiB, s.Profile.MarginMiB, s.Profile.LossWarmMiB
		uuids[i], keys[i] = s.UUID, s.Profile.Key.String()
	}
	now := in.Now
	if now.IsZero() {
		now = time.Now()
	}
	b.Labels = map[string]string{
		LabelJob:      c.SessionID,
		LabelRequest:  in.RequestID,
		LabelKind:     string(c.Kind),
		LabelUser:     c.User.ID,
		LabelDevices:  strings.Join(uuids, labelListSep),
		LabelLimits:   joinInts(limits),
		LabelMargins:  joinInts(margins),
		LabelLossWarm: joinInts(loss),
		LabelProfile:  strings.Join(keys, profileLabelSep),
		LabelBootID:   in.BootID,
		LabelCreated:  now.UTC().Format(time.RFC3339Nano),
	}
	if in.Sudo {
		b.Labels[LabelSudo] = "1"
	}
	if c.Home != nil {
		b.Labels[LabelHome] = c.Home.Name
		if in.HomeID != "" {
			b.Labels[LabelHomeID] = in.HomeID
		}
	}
	if c.Kind == api.KindInteractive {
		b.Labels[LabelLocalPort] = strconv.Itoa(in.LocalPort)
		b.Labels[LabelRemotePort] = strconv.Itoa(c.TunnelRemotePort)
		if c.Notebook != nil && in.NotebookLocalPort > 0 {
			b.Labels[LabelNbLocalPort] = strconv.Itoa(in.NotebookLocalPort)
			b.Labels[LabelNbRemotePort] = strconv.Itoa(c.Notebook.TunnelRemotePort)
		}
	}
	if c.MaxDurationSec > 0 {
		b.Labels[LabelDeadline] = now.Add(time.Duration(c.MaxDurationSec) * time.Second).UTC().Format(time.RFC3339)
	}
	return ContainerName(c.SessionID), b, nil
}

// ProbeInput describes a calibration/smoke container.
type ProbeInput struct {
	Image       string
	UID, GID    int
	Share       DeviceShare
	PreloadFile string
	ProbeFile   string
	Args        []string
	Name        string
}

// BuildProbe returns a hardened, network-less container running probe.py
// under the same injection as user sessions.
func BuildProbe(cfg *config.Config, in ProbeInput) *dockerapi.CreateBody {
	b := base(cfg, in.Image, in.UID, in.GID, []DeviceShare{in.Share}, in.PreloadFile, 4096, 1024)
	b.Env = append(b.Env, "HOME=/tmp")
	b.HostConfig.NetworkMode = "none"
	b.HostConfig.Mounts = append(b.HostConfig.Mounts,
		dockerapi.Mount{Type: "bind", Source: in.ProbeFile, Target: ProbeTarget, ReadOnly: true})
	b.Entrypoint = []string{"python3", ProbeTarget}
	b.Cmd = in.Args
	b.Labels = map[string]string{LabelProbe: in.Name, LabelDevices: in.Share.UUID}
	return b
}

// Labels parsed back from a container.
type Parsed struct {
	SessionID  string
	RequestID  string
	Kind       api.SessionKind
	User       string
	Devices    []string
	Limits     []int64
	Margins    []int64
	LossWarm   []int64
	Profiles   []string
	BootID     string
	LocalPort  int
	RemotePort int
	// Notebook ports; 0 when the session has no notebook.
	NbLocalPort  int
	NbRemotePort int
	Created      time.Time
	Deadline     time.Time
	// Home and HomeID: the NAS home, "" for a session without one.
	Home   string
	HomeID string
}

func splitInts(s string) ([]int64, error) {
	if s == "" {
		return nil, nil
	}
	parts := strings.Split(s, labelListSep)
	out := make([]int64, len(parts))
	for i, p := range parts {
		v, err := strconv.ParseInt(p, 10, 64)
		if err != nil {
			return nil, err
		}
		out[i] = v
	}
	return out, nil
}

func ParseLabels(l map[string]string) (Parsed, error) {
	var p Parsed
	p.SessionID = l[LabelJob]
	if p.SessionID == "" {
		return p, errors.New("missing " + LabelJob)
	}
	p.RequestID = l[LabelRequest]
	p.Kind = api.SessionKind(l[LabelKind])
	p.User = l[LabelUser]
	if v := l[LabelDevices]; v != "" {
		p.Devices = strings.Split(v, labelListSep)
	}
	var err error
	if p.Limits, err = splitInts(l[LabelLimits]); err != nil {
		return p, fmt.Errorf("%s: %w", LabelLimits, err)
	}
	if p.Margins, err = splitInts(l[LabelMargins]); err != nil {
		return p, fmt.Errorf("%s: %w", LabelMargins, err)
	}
	if p.LossWarm, err = splitInts(l[LabelLossWarm]); err != nil {
		return p, fmt.Errorf("%s: %w", LabelLossWarm, err)
	}
	if len(p.Devices) == 0 || len(p.Limits) != len(p.Devices) || len(p.Margins) != len(p.Devices) {
		return p, errors.New("device labels inconsistent")
	}
	if len(p.LossWarm) != len(p.Devices) {
		p.LossWarm = make([]int64, len(p.Devices))
	}
	if v := l[LabelProfile]; v != "" {
		p.Profiles = strings.Split(v, profileLabelSep)
	}
	p.BootID = l[LabelBootID]
	p.LocalPort, _ = strconv.Atoi(l[LabelLocalPort])
	p.RemotePort, _ = strconv.Atoi(l[LabelRemotePort])
	p.NbLocalPort, _ = strconv.Atoi(l[LabelNbLocalPort])
	p.NbRemotePort, _ = strconv.Atoi(l[LabelNbRemotePort])
	p.Created, _ = time.Parse(time.RFC3339Nano, l[LabelCreated])
	p.Deadline, _ = time.Parse(time.RFC3339, l[LabelDeadline])
	p.Home, p.HomeID = l[LabelHome], l[LabelHomeID]
	return p, nil
}

// CUDAOOMHint is the log substring used to classify a share-exhaustion exit.
func CUDAOOMHint() string { return cudaOOMExitHint }
