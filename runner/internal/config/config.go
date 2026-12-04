// Package config loads /etc/tfx-runner/config.json.
//
// Only operational knobs live here. The container hardening rules
// (device exposure, memory-limit env, preload injection, capabilities,
// read-only root, bind-only mounts) are fixed in internal/spec and cannot be
// switched off from this file.
package config

import (
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"syscall"
	"time"
)

// Duration accepts "100ms", "2s", ... in JSON.
type Duration struct{ time.Duration }

func (d Duration) MarshalJSON() ([]byte, error) { return json.Marshal(d.String()) }

func (d *Duration) UnmarshalJSON(b []byte) error {
	var s string
	if err := json.Unmarshal(b, &s); err != nil {
		return err
	}
	v, err := time.ParseDuration(s)
	if err != nil {
		return err
	}
	d.Duration = v
	return nil
}

type Config struct {
	NodeID   string `json:"node_id"`
	StateDir string `json:"state_dir"`

	Central Central `json:"central"`
	Tunnel  Tunnel  `json:"tunnel"`
	HAMi    HAMi    `json:"hami"`
	Docker  Docker  `json:"docker"`
	Session Session `json:"session"`
	Storage Storage `json:"storage"`
	Monitor Monitor `json:"monitor"`
	Enforce Enforce `json:"enforce"`
	Start   Start   `json:"start"`
	// Maintenance is the automatic update of this node. Off unless set.
	Maintenance Maintenance `json:"maintenance"`

	// Images, if set, is the allow-list of work image references
	// (repo@sha256:...). Requests for other images are rejected.
	Images []string `json:"images,omitempty"`

	// NetInterface is the uplink NIC whose link speed is reported
	// (GPU1 negotiated 100 Mbps). Empty = interface of the default route.
	NetInterface string `json:"net_interface,omitempty"`

	// HeadcountCap overrides the RAM-based node cap when > 0.
	HeadcountCap int `json:"headcount_cap,omitempty"`
}

type Central struct {
	URL string `json:"url"`
	// Protocol selects the wire format: "backend" (default) is the team
	// backend's Runner API (/internal/runner/**, internal/backend);
	// "legacy" is the single-endpoint command protocol of internal/api,
	// still served by cmd/tfx-fakecentral.
	Protocol string `json:"protocol,omitempty"`
	// TokenFile holds the token the runner presents first: with the backend
	// protocol it is the shared registration token, used only to connect.
	TokenFile string `json:"token_file"`
	// NodeTokenFile is where the per-node token issued by the backend's
	// connect is kept (mode 600). Empty = <state_dir>/node_token.
	NodeTokenFile string   `json:"node_token_file,omitempty"`
	CAFile        string   `json:"ca_file,omitempty"`
	PollInterval  Duration `json:"poll_interval"`
	Timeout       Duration `json:"timeout"`
	// OfflineAfter is how long without a successful sync before the runner
	// reports itself disconnected. Running sessions are never touched.
	OfflineAfter Duration `json:"offline_after"`
	// ControlForward, if set, opens `ssh -N -L` to reach the backend over
	// SSH (fallback if TCP 443 to EC2 turns out to be blocked). URL must
	// then point at http(s)://127.0.0.1:<local_port>.
	ControlForward *Forward `json:"control_forward,omitempty"`
}

type Forward struct {
	LocalPort  int    `json:"local_port"`
	RemoteHost string `json:"remote_host"`
	RemotePort int    `json:"remote_port"`
}

type Tunnel struct {
	Host           string   `json:"host"`
	Port           int      `json:"port"`
	User           string   `json:"user"`
	IdentityFile   string   `json:"identity_file"`
	KnownHostsFile string   `json:"known_hosts_file"`
	SSHPath        string   `json:"ssh_path"`
	AliveInterval  int      `json:"server_alive_interval"`
	ExtraOptions   []string `json:"extra_options,omitempty"`
	// RemoteBind is the address on EC2 the per-session -R listens on.
	RemoteBind string `json:"remote_bind"`
}

type HAMi struct {
	LibPath string `json:"lib_path"`
	SHA256  string `json:"sha256"`
}

type Docker struct {
	Socket  string `json:"socket"`
	Network string `json:"network"`
}

type Session struct {
	PortRangeStart   int `json:"port_range_start"`
	PortRangeEnd     int `json:"port_range_end"`
	ContainerSSHPort int `json:"container_ssh_port"`
	// ContainerNotebookPort is where the image's JupyterLab listens (sessions with a notebook).
	ContainerNotebookPort int    `json:"container_notebook_port"`
	HomeTarget            string `json:"home_target"`
	// LoginName is the account name inside the container (passwd entry
	// generated per session for the request's uid/gid).
	LoginName      string   `json:"login_name"`
	ShmMiB         int64    `json:"shm_mib"`
	TmpMiB         int64    `json:"tmp_mib"`
	PidsLimit      int64    `json:"pids_limit"`
	MaxHostMemMiB  int64    `json:"max_host_mem_mib"`
	DefaultHostMem int64    `json:"default_host_mem_mib"`
	StopTimeout    Duration `json:"stop_timeout"`
	ReadyTimeout   Duration `json:"ready_timeout"`
	RateLimitMbps  int      `json:"rate_limit_mbps"`
	MinUID         int      `json:"min_uid"`
	// Sudo lets the user of an instance use sudo, for images that support
	// it (label tfx.sudo=1): the container starts as root with the few
	// capabilities a package manager needs and a writable system layer,
	// and the image's entry point switches to the user. Without it (and
	// for older images) the container runs as the user on a read-only
	// system with no way to gain privileges, as before.
	Sudo bool `json:"sudo"`
	// SystemMiB is how much an instance with sudo may write to its system
	// layer, which lies on the node's disk. The runner measures it every
	// monitor.system_interval and stops an instance above it. 0 = no limit.
	SystemMiB int64 `json:"system_mib"`
	// KeepSystem keeps what the user of an instance with sudo changed in the
	// system (installed packages, files outside the home) for the next
	// instance of the same home: saved when the instance ends, copied to
	// the NAS, applied before the next one starts, on any node. It needs
	// sudo and NAS homes. Unset means on.
	KeepSystem *bool `json:"keep_system,omitempty"`
	// KeepSystemMiB is the largest system that is kept; a larger one is not
	// saved and the one saved before stays. 0 = system_mib plus 1024, or
	// 8192 when system_mib is 0.
	KeepSystemMiB int64 `json:"keep_system_mib,omitempty"`
}

// KeepsSystem: the system of instances with sudo is kept between runs.
func (s Session) KeepsSystem() bool {
	return s.Sudo && (s.KeepSystem == nil || *s.KeepSystem)
}

// KeepSystemBytes is the largest system that is kept, in bytes.
func (s Session) KeepSystemBytes() int64 {
	switch {
	case s.KeepSystemMiB > 0:
		return s.KeepSystemMiB << 20
	case s.SystemMiB > 0:
		return (s.SystemMiB + 1024) << 20
	}
	return 8192 << 20
}

type Storage struct {
	// Root is the host mount point of the NAS SMB share. Empty disables
	// storage; requests that ask for storage are then rejected.
	Root   string `json:"root,omitempty"`
	Target string `json:"target"`
	// RequireMount: Root must be a mount point. When the share is not
	// mounted (the NAS was away at boot) Root is an empty directory on the
	// node's own disk; without this check a start would create a new, empty
	// home there, and a home deletion would report a home deleted that is
	// still on the NAS. Unset means true; false is for a plain directory in
	// development.
	RequireMount *bool `json:"require_mount,omitempty"`
	// HomesDir (relative to Root) holds one ext4 image per home
	// (internal/homes). Sessions with a home get it mounted as their home.
	HomesDir string `json:"homes_dir,omitempty"`
	// SystemDir (relative to Root) holds the saved systems of instances
	// with sudo, one directory per home (internal/sysstate).
	SystemDir string `json:"system_dir,omitempty"`
	// SystemCacheFreeGiB: a saved system that is on the NAS also stays on
	// the node (the next start there needs no download) while the disk of
	// state_dir has at least this much free. 0 = 10.
	SystemCacheFreeGiB int64 `json:"system_cache_free_gib,omitempty"`
	// DatasetsRoot is the host mount point of the read-only datasets share;
	// it is bound read-only at DatasetsTarget in every session. Empty = none.
	DatasetsRoot   string `json:"datasets_root,omitempty"`
	DatasetsTarget string `json:"datasets_target,omitempty"`
}

// Mounted returns an error when Root has to be a mount point and is not.
func (s Storage) Mounted() error {
	if s.Root == "" || (s.RequireMount != nil && !*s.RequireMount) {
		return nil
	}
	var root, parent syscall.Stat_t
	if err := syscall.Stat(s.Root, &root); err != nil {
		return fmt.Errorf("storage root %s: %w", s.Root, err)
	}
	if err := syscall.Stat(filepath.Dir(filepath.Clean(s.Root)), &parent); err != nil {
		return fmt.Errorf("storage root %s: %w", s.Root, err)
	}
	if root.Dev == parent.Dev {
		return fmt.Errorf("the NAS share is not mounted on %s", s.Root)
	}
	return nil
}

// HomesPath is the directory of the home images, or "" without a NAS.
func (s Storage) HomesPath() string {
	if s.Root == "" {
		return ""
	}
	d := s.HomesDir
	if d == "" {
		d = "homes"
	}
	return filepath.Join(s.Root, d)
}

// SystemPath is the directory of the saved systems, or "" without a NAS.
func (s Storage) SystemPath() string {
	if s.Root == "" {
		return ""
	}
	d := s.SystemDir
	if d == "" {
		d = "system"
	}
	return filepath.Join(s.Root, d)
}

// SystemCacheFreeBytes: see SystemCacheFreeGiB.
func (s Storage) SystemCacheFreeBytes() int64 {
	if s.SystemCacheFreeGiB > 0 {
		return s.SystemCacheFreeGiB << 30
	}
	return 10 << 30
}

type Monitor struct {
	Interval  Duration `json:"interval"`
	Heartbeat Duration `json:"heartbeat"`
	// WarnPercents are share-usage levels that raise a warning event.
	WarnPercents []int `json:"warn_percents"`
	// ExternalPolicy for GPU processes not started by the runner:
	// "drain" stops new placements on the device (agreed with the A6000
	// owners), "subtract" only removes their usage from the pool.
	ExternalPolicy string `json:"external_policy"`
	// IgnoreProcesses are process names (/proc/<pid>/comm) whose usage is
	// subtracted but which never drain a device, e.g. a desktop compositor.
	IgnoreProcesses []string `json:"ignore_processes,omitempty"`
	// SystemInterval is how often the system layer of instances with sudo
	// is measured (session.system_mib). 0 turns the check off.
	SystemInterval Duration `json:"system_interval"`
}

const (
	ProtocolBackend = "backend"
	ProtocolLegacy  = "legacy"
)

// UsesBackend reports whether the runner talks to the team backend.
func (c Central) UsesBackend() bool { return c.Protocol == "" || c.Protocol == ProtocolBackend }

const (
	ExternalDrain    = "drain"
	ExternalSubtract = "subtract"
)

func (m Monitor) Ignored(comm string) bool {
	for _, n := range m.IgnoreProcesses {
		if n == comm {
			return true
		}
	}
	return false
}

type Enforce struct {
	// KillOnOverage stops a session whose physical usage exceeds
	// limit + margin + KillSlackMiB. On by default: a program started
	// without the HAMi library can take the whole card, and this is the
	// only thing that stops it. KillSlackMiB is the room left for honest
	// use, because every process that opens the GPU holds some memory
	// HAMi does not count (measured: up to 368 MiB over the limit with
	// eight processes on a full 4 GB share).
	KillOnOverage bool  `json:"kill_on_overage"`
	KillSlackMiB  int64 `json:"kill_slack_mib"`
}

type Start struct {
	Interval       Duration `json:"interval"`
	OOMRetryWindow Duration `json:"oom_retry_window"`
	OOMRetries     int      `json:"oom_retries"`
}

func Default() Config {
	return Config{
		StateDir: "/var/lib/tfx-runner",
		Central: Central{
			TokenFile:    "/etc/tfx-runner/token",
			PollInterval: Duration{2 * time.Second},
			Timeout:      Duration{10 * time.Second},
			OfflineAfter: Duration{30 * time.Second},
		},
		Tunnel: Tunnel{
			Port:           22,
			IdentityFile:   "/etc/tfx-runner/tunnel_ed25519",
			KnownHostsFile: "/etc/tfx-runner/known_hosts",
			SSHPath:        "ssh",
			AliveInterval:  15,
			RemoteBind:     "127.0.0.1",
		},
		HAMi:   HAMi{LibPath: "/usr/local/lib/tfx/libvgpu.so"},
		Docker: Docker{Socket: "/var/run/docker.sock", Network: "tfx-net"},
		Session: Session{
			PortRangeStart:        42000,
			PortRangeEnd:          42999,
			ContainerSSHPort:      2222,
			ContainerNotebookPort: 8888,
			HomeTarget:            "/home/tfx",
			LoginName:             "tfx",
			ShmMiB:                2048,
			TmpMiB:                1024,
			PidsLimit:             4096,
			MaxHostMemMiB:         16384,
			DefaultHostMem:        1536,
			SystemMiB:             20480,
			StopTimeout:           Duration{10 * time.Second},
			ReadyTimeout:          Duration{60 * time.Second},
			RateLimitMbps:         16,
			MinUID:                10000,
		},
		Storage: Storage{Target: "/data", HomesDir: "homes", DatasetsTarget: "/datasets"},
		Monitor: Monitor{
			Interval:       Duration{100 * time.Millisecond},
			Heartbeat:      Duration{5 * time.Second},
			WarnPercents:   []int{90, 97},
			ExternalPolicy: ExternalDrain,
			SystemInterval: Duration{30 * time.Second},
		},
		Enforce: Enforce{KillOnOverage: true, KillSlackMiB: 512},
		Start: Start{
			Interval:       Duration{1 * time.Second},
			OOMRetryWindow: Duration{30 * time.Second},
			OOMRetries:     1,
		},
	}
}

var (
	nodeIDRe  = regexp.MustCompile(`^[a-z0-9][a-z0-9-]{0,62}$`)
	sha256Re  = regexp.MustCompile(`^[0-9a-f]{64}$`)
	digestRef = regexp.MustCompile(`^[^@\s]+@sha256:[0-9a-f]{64}$`)
)

// Maintenance lets the runner update the node by itself while no instance is
// on it. The backend decides how often and which runner release; these
// switches decide what this machine allows.
type Maintenance struct {
	// Enabled: the runner replaces its own program with the release an
	// administrator approved in the admin console.
	Enabled bool `json:"enabled"`
	// SystemUpdate: it also applies the system's pending updates with
	// unattended-upgrade. Pin the NVIDIA driver and the container runtime
	// first (install.sh --pin-packages).
	SystemUpdate bool `json:"system_update"`
	// Reboot: it reboots the machine when those updates ask for it and the
	// kernel that boots next has the NVIDIA module. Leave off on a machine
	// other people use outside the platform.
	Reboot bool `json:"reboot"`
}

// PinnedHAMiSHA256 is the sha256 of the libvgpu.so built from HAMi-core
// f01e9f23 that every measurement used (release hami-core-f01e9f23). A
// different build has not been validated and is refused. The whole digest is
// compared, not a prefix, because the library is downloaded from a public
// release.
const PinnedHAMiSHA256 = "d75afe70931948bebe59674260489425ef9a4bb01e9e12f0273dd4e36af8555f"

func Load(path string) (Config, error) {
	c := Default()
	b, err := os.ReadFile(path)
	if err != nil {
		return c, err
	}
	dec := json.NewDecoder(strings.NewReader(string(b)))
	dec.DisallowUnknownFields()
	if err := dec.Decode(&c); err != nil {
		return c, fmt.Errorf("%s: %w", path, err)
	}
	return c, c.Validate()
}

func (c *Config) Validate() error {
	var errs []error
	if !nodeIDRe.MatchString(c.NodeID) {
		errs = append(errs, fmt.Errorf("node_id %q: want [a-z0-9-], ≤63 chars", c.NodeID))
	}
	if c.StateDir == "" {
		errs = append(errs, errors.New("state_dir is empty"))
	}
	if c.Maintenance.Reboot && !c.Maintenance.SystemUpdate {
		errs = append(errs, errors.New("maintenance.reboot needs maintenance.system_update"))
	}
	if p := c.Central.Protocol; p != "" && p != ProtocolBackend && p != ProtocolLegacy {
		errs = append(errs, fmt.Errorf("central.protocol %q: want %s or %s", p, ProtocolBackend, ProtocolLegacy))
	}
	if !strings.HasPrefix(c.Central.URL, "https://") &&
		!(c.Central.ControlForward != nil && strings.HasPrefix(c.Central.URL, "http://127.0.0.1:")) {
		errs = append(errs, errors.New("central.url must be https:// (http://127.0.0.1 only with control_forward)"))
	}
	if c.Tunnel.Host == "" || c.Tunnel.User == "" {
		errs = append(errs, errors.New("tunnel.host and tunnel.user are required"))
	}
	if !sha256Re.MatchString(c.HAMi.SHA256) {
		errs = append(errs, errors.New("hami.sha256 must be the full lowercase hex digest"))
	} else if c.HAMi.SHA256 != PinnedHAMiSHA256 {
		errs = append(errs, fmt.Errorf("hami.sha256 is not the validated build (%s)", PinnedHAMiSHA256))
	}
	s := c.Session
	if s.PortRangeStart < 1024 || s.PortRangeEnd > 65535 || s.PortRangeEnd < s.PortRangeStart {
		errs = append(errs, errors.New("session port range invalid"))
	}
	if s.MinUID < 1000 {
		errs = append(errs, errors.New("session.min_uid must be ≥ 1000"))
	}
	if s.RateLimitMbps < 0 {
		errs = append(errs, errors.New("session.rate_limit_mbps must be ≥ 0"))
	}
	for _, img := range c.Images {
		if !digestRef.MatchString(img) {
			errs = append(errs, fmt.Errorf("images: %q is not a repo@sha256 digest reference", img))
		}
	}
	if p := c.Monitor.ExternalPolicy; p != ExternalDrain && p != ExternalSubtract {
		errs = append(errs, fmt.Errorf("monitor.external_policy %q: want drain or subtract", p))
	}
	if c.Monitor.Interval.Duration <= 0 || c.Monitor.Heartbeat.Duration <= 0 {
		errs = append(errs, errors.New("monitor intervals must be > 0"))
	}
	return errors.Join(errs...)
}

// IsDigestRef reports whether ref pins an image by registry digest.
func IsDigestRef(ref string) bool { return digestRef.MatchString(ref) }

// ImageAllowed applies the allow-list.
func (c *Config) ImageAllowed(ref string) bool {
	if !IsDigestRef(ref) {
		return false
	}
	if len(c.Images) == 0 {
		return true
	}
	for _, i := range c.Images {
		if i == ref {
			return true
		}
	}
	return false
}

// ImageDigest returns the sha256:... part of a digest reference.
func ImageDigest(ref string) string {
	if i := strings.LastIndex(ref, "@"); i >= 0 {
		return ref[i+1:]
	}
	return ""
}
