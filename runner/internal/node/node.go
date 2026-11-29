// Package node reads host facts the runner reports or keys state on.
package node

import (
	"bufio"
	"fmt"
	"os"
	"path/filepath"
	"strconv"
	"strings"
)

// Host reads from a configurable root so tests can use a fake /proc and /sys.
type Host struct {
	Proc string
	Sys  string
}

func Default() Host { return Host{Proc: "/proc", Sys: "/sys"} }

func (h Host) read(p string) (string, error) {
	b, err := os.ReadFile(p)
	return strings.TrimSpace(string(b)), err
}

// BootID changes on every boot, including after a power loss.
func (h Host) BootID() (string, error) {
	return h.read(filepath.Join(h.Proc, "sys/kernel/random/boot_id"))
}

func (h Host) Kernel() (string, error) {
	return h.read(filepath.Join(h.Proc, "sys/kernel/osrelease"))
}

func (h Host) MemAvailableMiB() (int64, error) {
	f, err := os.Open(filepath.Join(h.Proc, "meminfo"))
	if err != nil {
		return 0, err
	}
	defer f.Close()
	sc := bufio.NewScanner(f)
	for sc.Scan() {
		fs := strings.Fields(sc.Text())
		if len(fs) >= 2 && fs[0] == "MemAvailable:" {
			kb, err := strconv.ParseInt(fs[1], 10, 64)
			if err != nil {
				return 0, err
			}
			return kb / 1024, nil
		}
	}
	return 0, fmt.Errorf("MemAvailable missing")
}

// DefaultRouteInterface returns the interface of the IPv4 default route.
func (h Host) DefaultRouteInterface() (string, error) {
	f, err := os.Open(filepath.Join(h.Proc, "net/route"))
	if err != nil {
		return "", err
	}
	defer f.Close()
	sc := bufio.NewScanner(f)
	sc.Scan() // header
	for sc.Scan() {
		fs := strings.Fields(sc.Text())
		if len(fs) >= 2 && fs[1] == "00000000" {
			return fs[0], nil
		}
	}
	return "", fmt.Errorf("no default route")
}

// LinkSpeedMbps reads the negotiated NIC speed (GPU1's cable problem shows
// up here as 100).
func (h Host) LinkSpeedMbps(iface string) (int, error) {
	s, err := h.read(filepath.Join(h.Sys, "class/net", iface, "speed"))
	if err != nil {
		return 0, err
	}
	return strconv.Atoi(s)
}

// IfaceByIndex finds the host interface with the given ifindex.
func (h Host) IfaceByIndex(idx int) (string, error) {
	ents, err := os.ReadDir(filepath.Join(h.Sys, "class/net"))
	if err != nil {
		return "", err
	}
	for _, e := range ents {
		s, err := h.read(filepath.Join(h.Sys, "class/net", e.Name(), "ifindex"))
		if err == nil && s == strconv.Itoa(idx) {
			return e.Name(), nil
		}
	}
	return "", fmt.Errorf("no interface with ifindex %d", idx)
}

// ContainerPeerIndex returns the host-side ifindex of a container's eth0
// peer, read through the container's own sysfs.
func (h Host) ContainerPeerIndex(pid int) (int, error) {
	s, err := h.read(filepath.Join(h.Proc, strconv.Itoa(pid), "root/sys/class/net/eth0/iflink"))
	if err != nil {
		return 0, err
	}
	return strconv.Atoi(s)
}
