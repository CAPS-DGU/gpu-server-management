package backend

import (
	"bufio"
	"net"
	"os"
	"runtime"
	"strconv"
	"strings"
	"syscall"
)

// LocalHost reads the connect report's host fields from this machine:
// /etc/machine-id, the hostname, the IPv4 address of the default-route
// interface, CPU count, MemTotal and the size of the file system holding
// stateDir.
func LocalHost(defaultIface func() (string, error), stateDir string) func() HostInfo {
	return func() HostInfo {
		h := HostInfo{CPUCores: runtime.NumCPU()}
		if b, err := os.ReadFile("/etc/machine-id"); err == nil {
			h.MachineID = strings.TrimSpace(string(b))
		}
		h.Hostname, _ = os.Hostname()
		if iface, err := defaultIface(); err == nil && iface != "" {
			h.Address = ifaceIPv4(iface)
		}
		if h.Address == "" {
			h.Address = h.Hostname
		}
		h.RAMMiB = memTotalMiB()
		var st syscall.Statfs_t
		if syscall.Statfs(stateDir, &st) == nil {
			h.DiskGB = int64(st.Blocks) * int64(st.Bsize) / 1e9
		}
		return h
	}
}

func ifaceIPv4(name string) string {
	ifc, err := net.InterfaceByName(name)
	if err != nil {
		return ""
	}
	addrs, err := ifc.Addrs()
	if err != nil {
		return ""
	}
	for _, a := range addrs {
		if n, ok := a.(*net.IPNet); ok && n.IP.To4() != nil {
			return n.IP.String()
		}
	}
	return ""
}

func memTotalMiB() int64 {
	f, err := os.Open("/proc/meminfo")
	if err != nil {
		return 0
	}
	defer f.Close()
	sc := bufio.NewScanner(f)
	for sc.Scan() {
		fields := strings.Fields(sc.Text())
		if len(fields) >= 2 && fields[0] == "MemTotal:" {
			kb, _ := strconv.ParseInt(fields[1], 10, 64)
			return kb / 1024
		}
	}
	return 0
}
