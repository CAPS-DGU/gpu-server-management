// Package shaper limits a container's transfer rate with tc. Nodes behind
// the same campus gateway share one ~93 Mbps exit; an unthrottled download
// raised interactive RTT on that path from 11.8 ms to 183.6 ms, while at
// 16 Mbps per connection SSH stayed responsive.
//
// Both directions are shaped with tbf:
//   - into the container (user uploads): root qdisc of the host-side veth
//   - out of the container (user downloads): root qdisc of eth0 inside the
//     container's network namespace, set from the host with nsenter. The
//     container has no CAP_NET_ADMIN, so the user cannot remove it.
//
// Ingress policing was tried first for downloads and reached only ~9.5 of
// 16 Mbit/s (drops make TCP back off); tbf reached 15.2.
package shaper

import (
	"context"
	"fmt"
	"os/exec"
	"strconv"
	"strings"

	"github.com/CAPS-DGU/gpu-server-management/runner/internal/node"
)

// Runner executes one command line (argv[0] is "tc" or "nsenter").
type Runner func(ctx context.Context, argv ...string) error

type Shaper struct {
	host node.Host
	run  Runner
}

func New(h node.Host) *Shaper {
	return &Shaper{host: h, run: func(ctx context.Context, argv ...string) error {
		out, err := exec.CommandContext(ctx, argv[0], argv[1:]...).CombinedOutput()
		if err != nil {
			return fmt.Errorf("%s: %v: %s", strings.Join(argv, " "), err, strings.TrimSpace(string(out)))
		}
		return nil
	}}
}

func NewWith(h node.Host, r Runner) *Shaper { return &Shaper{host: h, run: r} }

func tbf(mbps int) []string {
	// ~10 ms of data, at least 32 KiB.
	burst := mbps * 1000 * 1000 / 8 / 100
	if burst < 32*1024 {
		burst = 32 * 1024
	}
	return []string{"tbf", "rate", fmt.Sprintf("%dmbit", mbps), "burst", fmt.Sprintf("%db", burst), "latency", "50ms"}
}

// Commands returns the command lines for a container's veth and init pid.
func Commands(iface string, pid, mbps int) [][]string {
	return [][]string{
		append([]string{"tc", "qdisc", "replace", "dev", iface, "root"}, tbf(mbps)...),
		append([]string{"nsenter", "-t", strconv.Itoa(pid), "-n", "tc", "qdisc", "replace", "dev", "eth0", "root"}, tbf(mbps)...),
	}
}

// Apply limits the container whose init process is pid. mbps ≤ 0 is a no-op.
func (s *Shaper) Apply(ctx context.Context, pid, mbps int) (string, error) {
	if mbps <= 0 {
		return "", nil
	}
	idx, err := s.host.ContainerPeerIndex(pid)
	if err != nil {
		return "", fmt.Errorf("find veth of pid %d: %w", pid, err)
	}
	iface, err := s.host.IfaceByIndex(idx)
	if err != nil {
		return "", err
	}
	for _, c := range Commands(iface, pid, mbps) {
		if err := s.run(ctx, c...); err != nil {
			return iface, err
		}
	}
	return iface, nil
}
