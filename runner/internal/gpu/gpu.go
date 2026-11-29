// Package gpu reads host-side device and process memory. Host NVML v2 is the
// only source of truth: in-container NVML is virtualised by HAMi.
package gpu

import (
	"context"
	"fmt"
	"os"
	"regexp"
	"strings"
	"sync"
)

type Device struct {
	Index       int
	UUID        string
	Name        string
	TotalMiB    int64
	ReservedMiB int64
	UsedMiB     int64
	FreeMiB     int64
}

type Process struct {
	PID     int
	UsedMiB int64
}

type XidEvent struct {
	UUID string
	Xid  uint64
}

type Reader interface {
	DriverVersion() (string, error)
	Devices() ([]Device, error)
	// Processes lists compute processes on a device with host PIDs.
	Processes(uuid string) ([]Process, error)
	// WatchXid blocks until ctx is done, calling fn for each critical Xid.
	WatchXid(ctx context.Context, fn func(XidEvent)) error
	Close() error
}

const mib = 1 << 20

func toMiB(b uint64) int64 { return int64(b / mib) }

// ContainerID maps a host PID to the Docker container ID owning it, by
// reading /proc/<pid>/cgroup. Both the systemd ("docker-<id>.scope") and
// cgroupfs ("/docker/<id>") layouts are recognised.
type ContainerID func(pid int) (string, bool)

var cgroupIDRe = regexp.MustCompile(`(?:docker-|/docker/)([0-9a-f]{64})`)

func ParseCgroup(content string) (string, bool) {
	m := cgroupIDRe.FindStringSubmatch(content)
	if m == nil {
		return "", false
	}
	return m[1], true
}

func ProcContainerID(procRoot string) ContainerID {
	return func(pid int) (string, bool) {
		b, err := os.ReadFile(fmt.Sprintf("%s/%d/cgroup", procRoot, pid))
		if err != nil {
			return "", false
		}
		return ParseCgroup(string(b))
	}
}

// ProcName returns /proc/<pid>/comm.
func ProcName(procRoot string) func(pid int) string {
	return func(pid int) string {
		b, err := os.ReadFile(fmt.Sprintf("%s/%d/comm", procRoot, pid))
		if err != nil {
			return ""
		}
		return strings.TrimSpace(string(b))
	}
}

// Fake is an in-memory Reader for tests.
type Fake struct {
	mu      sync.Mutex
	Driver  string
	Devs    []Device
	Procs   map[string][]Process
	XidCh   chan XidEvent
	ErrNext error
}

func NewFake(driver string, devs ...Device) *Fake {
	return &Fake{Driver: driver, Devs: devs, Procs: map[string][]Process{}, XidCh: make(chan XidEvent, 8)}
}

func (f *Fake) DriverVersion() (string, error) { return f.Driver, nil }

func (f *Fake) Devices() ([]Device, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	if err := f.ErrNext; err != nil {
		f.ErrNext = nil
		return nil, err
	}
	return append([]Device(nil), f.Devs...), nil
}

func (f *Fake) Processes(uuid string) ([]Process, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	return append([]Process(nil), f.Procs[uuid]...), nil
}

func (f *Fake) SetProcesses(uuid string, p ...Process) {
	f.mu.Lock()
	f.Procs[uuid] = p
	f.mu.Unlock()
}

func (f *Fake) WatchXid(ctx context.Context, fn func(XidEvent)) error {
	for {
		select {
		case <-ctx.Done():
			return nil
		case e := <-f.XidCh:
			fn(e)
		}
	}
}

func (f *Fake) Close() error { return nil }
