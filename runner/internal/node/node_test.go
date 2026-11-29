package node

import (
	"os"
	"path/filepath"
	"testing"
)

func fakeHost(t *testing.T) Host {
	t.Helper()
	root := t.TempDir()
	h := Host{Proc: filepath.Join(root, "proc"), Sys: filepath.Join(root, "sys")}
	w := func(p, s string) {
		if err := os.MkdirAll(filepath.Dir(p), 0o755); err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(p, []byte(s), 0o644); err != nil {
			t.Fatal(err)
		}
	}
	w(filepath.Join(h.Proc, "sys/kernel/random/boot_id"), "066b1f9e-84f2-4b83-be66-6ce9217935e7\n")
	w(filepath.Join(h.Proc, "sys/kernel/osrelease"), "6.8.0-88-generic\n")
	w(filepath.Join(h.Proc, "meminfo"), "MemTotal:       16000000 kB\nMemFree:  1000 kB\nMemAvailable:   14420000 kB\n")
	w(filepath.Join(h.Proc, "net/route"), "Iface\tDestination\tGateway\nenp4s0\t0000A8C0\t00000000\nenp4s0\t00000000\t0100A8C0\n")
	w(filepath.Join(h.Sys, "class/net/enp4s0/speed"), "100\n")
	w(filepath.Join(h.Sys, "class/net/enp4s0/ifindex"), "2\n")
	w(filepath.Join(h.Sys, "class/net/veth1/ifindex"), "17\n")
	w(filepath.Join(h.Proc, "4242/root/sys/class/net/eth0/iflink"), "17\n")
	return h
}

func TestHostFacts(t *testing.T) {
	h := fakeHost(t)
	if b, err := h.BootID(); err != nil || b != "066b1f9e-84f2-4b83-be66-6ce9217935e7" {
		t.Errorf("boot_id %q %v", b, err)
	}
	if k, err := h.Kernel(); err != nil || k != "6.8.0-88-generic" {
		t.Errorf("kernel %q %v", k, err)
	}
	if m, err := h.MemAvailableMiB(); err != nil || m != 14420000/1024 {
		t.Errorf("mem %d %v", m, err)
	}
	if i, err := h.DefaultRouteInterface(); err != nil || i != "enp4s0" {
		t.Errorf("default route %q %v", i, err)
	}
	if s, err := h.LinkSpeedMbps("enp4s0"); err != nil || s != 100 {
		t.Errorf("speed %d %v", s, err)
	}
	idx, err := h.ContainerPeerIndex(4242)
	if err != nil || idx != 17 {
		t.Fatalf("peer index %d %v", idx, err)
	}
	if n, err := h.IfaceByIndex(idx); err != nil || n != "veth1" {
		t.Errorf("iface %q %v", n, err)
	}
	if _, err := h.IfaceByIndex(99); err == nil {
		t.Error("unknown ifindex accepted")
	}
}
