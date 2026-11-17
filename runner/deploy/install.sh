#!/bin/sh
# Install tfx-runner on a GPU node.
#
#   sudo ./install.sh --binary ./tfx-runner --libvgpu ./libvgpu.so --config ./config.json
#
# What it changes (and uninstall.sh reverts):
#   /usr/local/bin/tfx-runner
#   /usr/local/lib/tfx/libvgpu.so
#   /etc/tfx-runner/            (config, token, tunnel key, known_hosts)
#   /etc/systemd/system/tfx-runner.service
#   /var/lib/tfx-runner/        (state, profiles, session homes)
#   docker network tfx-net      (created by the runner on first start)
#
# It does not touch sshd, users, groups, packages or the firewall. Before
# changing anything it saves the node's prior state (packages, groups,
# services, network, firewall, tc) under /var/lib/tfx-runner-install/<time>/
# so an owner lab can compare after removal.
set -eu

BIN= LIB= CONF= START=0
while [ $# -gt 0 ]; do
	case "$1" in
	--binary) BIN=$2; shift 2 ;;
	--libvgpu) LIB=$2; shift 2 ;;
	--config) CONF=$2; shift 2 ;;
	--start) START=1; shift ;;
	*) echo "unknown option $1" >&2; exit 2 ;;
	esac
done
[ -n "$BIN" ] && [ -n "$LIB" ] && [ -n "$CONF" ] || {
	echo "usage: $0 --binary FILE --libvgpu FILE --config FILE [--start]" >&2; exit 2; }
[ "$(id -u)" -eq 0 ] || { echo "run as root" >&2; exit 1; }

PINNED=d75afe70
SUM=$(sha256sum "$LIB" | cut -d' ' -f1)
case "$SUM" in
$PINNED*) ;;
*) echo "libvgpu.so sha256 $SUM is not the validated HAMi-core f01e9f23 build ($PINNED…)" >&2; exit 1 ;;
esac
grep -q "\"$SUM\"" "$CONF" || { echo "config hami.sha256 does not match $LIB ($SUM)" >&2; exit 1; }

TS=$(date -u +%Y%m%dT%H%M%SZ)
SNAP=/var/lib/tfx-runner-install/$TS
mkdir -p "$SNAP"
snap() { name=$1; shift; "$@" >"$SNAP/$name" 2>&1 || true; }
if command -v dpkg-query >/dev/null; then
	snap packages.txt dpkg-query -W -f='${Package} ${Version} ${Status}\n'
	snap apt-holds.txt apt-mark showhold
elif command -v rpm >/dev/null; then
	snap packages.txt rpm -qa
fi
snap groups.txt getent group
snap units.txt systemctl list-unit-files --no-pager
snap active.txt systemctl list-units --no-pager --state=active
snap ip-addr.txt ip addr
snap ip-route.txt ip route
snap tc.txt tc qdisc show
command -v iptables-save >/dev/null && snap iptables.txt iptables-save
command -v nft >/dev/null && snap nft.txt nft list ruleset
command -v docker >/dev/null && snap docker-networks.txt docker network ls
snap kernel.txt uname -a
echo "saved prior state to $SNAP"

MAN=/var/lib/tfx-runner-install/manifest
: >"$MAN.new"
put() { # put SRC DST MODE
	if [ -e "$2" ]; then
		mkdir -p "$SNAP/orig$(dirname "$2")"
		cp -a "$2" "$SNAP/orig$2"
	fi
	install -D -m "$3" "$1" "$2"
	echo "$2" >>"$MAN.new"
}
put "$BIN" /usr/local/bin/tfx-runner 0755
put "$LIB" /usr/local/lib/tfx/libvgpu.so 0644
put "$CONF" /etc/tfx-runner/config.json 0600
put "$(dirname "$0")/tfx-runner.service" /etc/systemd/system/tfx-runner.service 0644
for f in token tunnel_ed25519 known_hosts; do
	if [ ! -e /etc/tfx-runner/$f ]; then
		echo "note: /etc/tfx-runner/$f is missing; create it before starting" >&2
	fi
done
mkdir -p /var/lib/tfx-runner
echo /var/lib/tfx-runner >>"$MAN.new"
# SELinux hosts (not the Ubuntu nodes): containers may only read bind
# sources labelled for containers. New files inherit the directory label.
if command -v selinuxenabled >/dev/null && selinuxenabled; then
	chcon -R -t container_file_t /var/lib/tfx-runner /usr/local/lib/tfx
	echo "SELinux: labelled /var/lib/tfx-runner and /usr/local/lib/tfx container_file_t"
fi
echo "$SNAP" >"$MAN.snapshot"
mv "$MAN.new" "$MAN"

systemctl daemon-reload
/usr/local/bin/tfx-runner check-config --config /etc/tfx-runner/config.json || \
	echo "config check failed; fix it before enabling the service" >&2
if [ "$START" -eq 1 ]; then
	systemctl enable --now tfx-runner
else
	echo "installed. next: tfx-runner calibrate --config /etc/tfx-runner/config.json, then systemctl enable --now tfx-runner"
fi
