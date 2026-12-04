package config

import (
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func valid() Config {
	c := Default()
	c.NodeID = "gpu1"
	c.Central.URL = "https://central.example"
	c.Tunnel.Host, c.Tunnel.User = "ec2.example", "tfx-node-gpu1"
	c.HAMi.SHA256 = PinnedHAMiSHA256
	return c
}

func TestValidate(t *testing.T) {
	c := valid()
	if err := c.Validate(); err != nil {
		t.Fatal(err)
	}
	bad := []func(*Config){
		func(c *Config) { c.NodeID = "GPU 1" },
		func(c *Config) { c.Central.URL = "http://central.example" },
		func(c *Config) { c.HAMi.SHA256 = strings.Repeat("a", 64) },
		func(c *Config) { c.HAMi.SHA256 = "d75afe70" },
		func(c *Config) { c.Images = []string{"pytorch/pytorch:latest"} },
		func(c *Config) { c.Session.MinUID = 0 },
		func(c *Config) { c.Monitor.ExternalPolicy = "ignore" },
	}
	for i, f := range bad {
		c := valid()
		f(&c)
		if c.Validate() == nil {
			t.Errorf("case %d accepted", i)
		}
	}
	c = valid()
	c.Central.URL = "http://127.0.0.1:18443"
	c.Central.ControlForward = &Forward{LocalPort: 18443, RemoteHost: "127.0.0.1", RemotePort: 443}
	if err := c.Validate(); err != nil {
		t.Errorf("control forward over loopback http rejected: %v", err)
	}
}

func TestLoadRejectsUnknownFields(t *testing.T) {
	p := filepath.Join(t.TempDir(), "c.json")
	_ = os.WriteFile(p, []byte(`{"node_id":"gpu1","enforce":{"kill_on_overage":true},"spec":{"cap_drop":[]}}`), 0o600)
	if _, err := Load(p); err == nil || !strings.Contains(err.Error(), "unknown field") {
		t.Errorf("got %v", err)
	}
}

func TestImageHelpers(t *testing.T) {
	ref := "ghcr.io/x/y@sha256:" + strings.Repeat("0", 64)
	c := valid()
	if !c.ImageAllowed(ref) || ImageDigest(ref) != "sha256:"+strings.Repeat("0", 64) {
		t.Error("digest ref")
	}
	c.Images = []string{"ghcr.io/x/z@sha256:" + strings.Repeat("1", 64)}
	if c.ImageAllowed(ref) {
		t.Error("allow-list ignored")
	}
}

func TestStorageRootMustBeAMountPoint(t *testing.T) {
	dir := t.TempDir()
	s := Storage{Root: dir}
	if err := s.Mounted(); err == nil {
		t.Fatal("a plain directory passed for a mounted share")
	}
	plain := false
	s.RequireMount = &plain
	if err := s.Mounted(); err != nil {
		t.Fatalf("require_mount false: %v", err)
	}
	if err := (Storage{}).Mounted(); err != nil {
		t.Fatalf("no storage: %v", err)
	}
	// /proc is a mount point on every Linux node.
	if err := (Storage{Root: "/proc"}).Mounted(); err != nil {
		t.Fatalf("/proc: %v", err)
	}
}
