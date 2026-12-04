package dockerapi

import "time"

// CreateBody is the subset of POST /containers/create the runner uses.
type CreateBody struct {
	Image        string              `json:"Image"`
	User         string              `json:"User,omitempty"`
	Env          []string            `json:"Env,omitempty"`
	Cmd          []string            `json:"Cmd,omitempty"`
	Entrypoint   []string            `json:"Entrypoint,omitempty"`
	WorkingDir   string              `json:"WorkingDir,omitempty"`
	Labels       map[string]string   `json:"Labels,omitempty"`
	ExposedPorts map[string]struct{} `json:"ExposedPorts,omitempty"`
	HostConfig   HostConfig          `json:"HostConfig"`
}

type HostConfig struct {
	NetworkMode    string                   `json:"NetworkMode,omitempty"`
	PortBindings   map[string][]PortBinding `json:"PortBindings,omitempty"`
	Mounts         []Mount                  `json:"Mounts,omitempty"`
	DeviceRequests []DeviceRequest          `json:"DeviceRequests,omitempty"`
	CapDrop        []string                 `json:"CapDrop,omitempty"`
	CapAdd         []string                 `json:"CapAdd,omitempty"`
	SecurityOpt    []string                 `json:"SecurityOpt,omitempty"`
	ReadonlyRootfs bool                     `json:"ReadonlyRootfs"`
	Memory         int64                    `json:"Memory,omitempty"`
	MemorySwap     int64                    `json:"MemorySwap,omitempty"`
	ShmSize        int64                    `json:"ShmSize,omitempty"`
	PidsLimit      *int64                   `json:"PidsLimit,omitempty"`
	Init           *bool                    `json:"Init,omitempty"`
	RestartPolicy  RestartPolicy            `json:"RestartPolicy"`
	IpcMode        string                   `json:"IpcMode,omitempty"`
}

type RestartPolicy struct {
	Name string `json:"Name"`
}

type PortBinding struct {
	HostIP   string `json:"HostIp"`
	HostPort string `json:"HostPort"`
}

type Mount struct {
	Type          string         `json:"Type"`
	Source        string         `json:"Source,omitempty"`
	Target        string         `json:"Target"`
	ReadOnly      bool           `json:"ReadOnly,omitempty"`
	BindOptions   *BindOptions   `json:"BindOptions,omitempty"`
	VolumeOptions *VolumeOptions `json:"VolumeOptions,omitempty"`
	TmpfsOptions  *TmpfsOptions  `json:"TmpfsOptions,omitempty"`
}

type BindOptions struct {
	Propagation string `json:"Propagation,omitempty"`
	// CreateMountpoint must stay false: a missing source must fail, not be
	// created as an empty root-owned directory.
	CreateMountpoint bool `json:"CreateMountpoint,omitempty"`
}

type VolumeOptions struct {
	Labels map[string]string `json:"Labels,omitempty"`
}

type TmpfsOptions struct {
	SizeBytes int64      `json:"SizeBytes,omitempty"`
	Mode      uint32     `json:"Mode,omitempty"`
	Options   [][]string `json:"Options,omitempty"`
}

type DeviceRequest struct {
	Driver       string     `json:"Driver"`
	Count        int        `json:"Count"`
	DeviceIDs    []string   `json:"DeviceIDs"`
	Capabilities [][]string `json:"Capabilities"`
}

type ContainerSummary struct {
	ID     string            `json:"Id"`
	Names  []string          `json:"Names"`
	Image  string            `json:"Image"`
	State  string            `json:"State"`
	Labels map[string]string `json:"Labels"`
}

type ContainerJSON struct {
	ID    string         `json:"Id"`
	Name  string         `json:"Name"`
	State ContainerState `json:"State"`
	// Image is the ID of the image the container was created from.
	Image  string `json:"Image"`
	Config struct {
		// Image is the reference the container was created with.
		Image  string            `json:"Image"`
		Labels map[string]string `json:"Labels"`
	} `json:"Config"`
	// Mounts are the bind mounts, volumes and tmpfs of the container.
	Mounts []struct {
		Destination string `json:"Destination"`
	} `json:"Mounts"`
	NetworkSettings struct {
		Networks map[string]struct {
			IPAddress string `json:"IPAddress"`
		} `json:"Networks"`
	} `json:"NetworkSettings"`
}

type ContainerState struct {
	Status     string    `json:"Status"`
	Running    bool      `json:"Running"`
	OOMKilled  bool      `json:"OOMKilled"`
	Dead       bool      `json:"Dead"`
	Pid        int       `json:"Pid"`
	ExitCode   int       `json:"ExitCode"`
	Error      string    `json:"Error"`
	StartedAt  time.Time `json:"StartedAt"`
	FinishedAt time.Time `json:"FinishedAt"`
}

// Change is one entry of a container's file system changes (docker diff).
type Change struct {
	Path string `json:"Path"`
	// Kind is ChangeModified, ChangeAdded or ChangeDeleted.
	Kind int `json:"Kind"`
}

const (
	ChangeModified = 0
	ChangeAdded    = 1
	ChangeDeleted  = 2
)
