#!/bin/sh
# Install tfx-runner on a GPU node.
#
#   sudo ./install.sh --binary ./tfx-runner --libvgpu ./libvgpu.so --config ./config.json \
#        [--nas //server/share/folder --nas-credentials ./nas.cred [--datasets datasets]]
#        [--pin-packages]
#
# The release bundle (tfx-runner-<version>-linux-amd64.tar.gz) contains the
# binary and the validated libvgpu.so, so inside the unpacked bundle
# --binary and --libvgpu may be left out.
#
# With --nas it also mounts the NAS folder for homes at storage.root
# (default /mnt/tfx-nas; root only: users never see the raw share, only the
# home image mounted for their session), and with --datasets the folder's
# <datasets> subfolder read-only at storage.datasets_root (default
# /mnt/tfx-datasets). Both are systemd mount units, so they come back after
# a reboot. The credentials file (username=… / password=…) is installed as
# /etc/tfx-runner/nas.cred, mode 600, and never passed on a command line.
#
# What it changes (and uninstall.sh reverts):
#   /usr/local/bin/tfx-runner
#   /usr/local/lib/tfx/libvgpu.so
#   /etc/tfx-runner/            (config, token, tunnel key, known_hosts)
#   /etc/systemd/system/tfx-runner.service
#   /var/lib/tfx-runner/        (state, profiles, session homes)
#   /etc/systemd/system/*.mount (NAS mounts, only with --nas)
#   docker network tfx-net      (created by the runner on first start)
#
# With --pin-packages it holds the NVIDIA driver, the NVIDIA container
# toolkit, Docker, containerd and runc at their installed versions
# (pin-packages.sh, which says why), so that neither the system's automatic
# updates nor the runner's own (config: maintenance) change them under
# running instances. uninstall.sh releases the holds it set.
#
# It does not touch sshd, users, groups or the firewall, and no package
# beyond those holds. Before
# changing anything it saves the node's prior state (packages, groups,
# services, network, firewall, tc) under /var/lib/tfx-runner-install/<time>/
# so an owner lab can compare after removal.
set -eu

BIN= LIB= CONF= START=0 NAS= NASCRED= DATASETS= PIN=0
while [ $# -gt 0 ]; do
	case "$1" in
	--binary) BIN=$2; shift 2 ;;
	--libvgpu) LIB=$2; shift 2 ;;
	--config) CONF=$2; shift 2 ;;
	--start) START=1; shift ;;
	--nas) NAS=$2; shift 2 ;;
	--nas-credentials) NASCRED=$2; shift 2 ;;
	--datasets) DATASETS=$2; shift 2 ;;
	--pin-packages) PIN=1; shift ;;
	*) echo "unknown option $1" >&2; exit 2 ;;
	esac
done
HERE=$(cd "$(dirname "$0")" && pwd)
[ -n "$BIN" ] || { [ -f "$HERE/tfx-runner" ] && BIN=$HERE/tfx-runner; } || true
[ -n "$LIB" ] || { [ -f "$HERE/libvgpu.so" ] && LIB=$HERE/libvgpu.so; } || true
[ -n "$BIN" ] && [ -n "$LIB" ] && [ -n "$CONF" ] || {
	echo "usage: $0 --binary FILE --libvgpu FILE --config FILE [--start]" >&2; exit 2; }
[ "$(id -u)" -eq 0 ] || { echo "run as root" >&2; exit 1; }
if [ -n "$NAS" ]; then
	[ -n "$NASCRED" ] || { echo "--nas needs --nas-credentials" >&2; exit 2; }
	command -v mount.cifs >/dev/null || { echo "mount.cifs missing (package cifs-utils)" >&2; exit 1; }
fi

# The whole digest, not a prefix: the library is downloaded from a public release
PINNED=d75afe70931948bebe59674260489425ef9a4bb01e9e12f0273dd4e36af8555f
SUM=$(sha256sum "$LIB" | cut -d' ' -f1)
[ "$SUM" = "$PINNED" ] || { echo "libvgpu.so sha256 $SUM is not the validated HAMi-core f01e9f23 build ($PINNED)" >&2; exit 1; }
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

# NAS: one mount for homes (root only) and, optionally, one read-only mount
# for shared datasets. Paths come from the config so they match the runner.
confval() { # confval KEY DEFAULT: storage.<KEY> from the config (no jq on the nodes)
	v=$(sed -n "s/.*\"$1\"[[:space:]]*:[[:space:]]*\"\([^\"]*\)\".*/\1/p" "$CONF" | head -n1)
	echo "${v:-$2}"
}
mountunit() { # mountunit WHAT WHERE OPTIONS
	unit=$(systemd-escape -p --suffix=mount "$2")
	tmp=$(mktemp)
	cat >"$tmp" <<UNIT
[Unit]
Description=TFX NAS mount $2
After=network-online.target
Wants=network-online.target

[Mount]
What=$1
Where=$2
Type=cifs
Options=$3
TimeoutSec=30

[Install]
WantedBy=remote-fs.target
UNIT
	put "$tmp" "/etc/systemd/system/$unit" 0644
	rm -f "$tmp"
	mkdir -p "$2"
	echo "$unit"
}
if [ -n "$NAS" ]; then
	put "$NASCRED" /etc/tfx-runner/nas.cred 0600
	ROOT=$(confval root /mnt/tfx-nas)
	COMMON="credentials=/etc/tfx-runner/nas.cred,uid=0,gid=0,iocharset=utf8,vers=3.0,nosuid,nodev,noexec,_netdev"
	UNITS=$(mountunit "$NAS" "$ROOT" "$COMMON,file_mode=0600,dir_mode=0700")
	if [ -n "$DATASETS" ]; then
		DROOT=$(confval datasets_root /mnt/tfx-datasets)
		UNITS="$UNITS $(mountunit "$NAS/$DATASETS" "$DROOT" "ro,$COMMON,file_mode=0444,dir_mode=0555")"
	fi
	systemctl daemon-reload
	for u in $UNITS; do
		systemctl enable --now "$u"
	done
	echo "NAS mounted: $UNITS"
fi
# SELinux hosts (not the Ubuntu nodes): containers may only read bind
# sources labelled for containers. New files inherit the directory label.
if command -v selinuxenabled >/dev/null && selinuxenabled; then
	chcon -R -t container_file_t /var/lib/tfx-runner /usr/local/lib/tfx
	echo "SELinux: labelled /var/lib/tfx-runner and /usr/local/lib/tfx container_file_t"
fi
echo "$SNAP" >"$MAN.snapshot"
mv "$MAN.new" "$MAN"
if [ "$PIN" -eq 1 ]; then
	sh "$HERE/pin-packages.sh"
fi

systemctl daemon-reload
/usr/local/bin/tfx-runner check-config --config /etc/tfx-runner/config.json || \
	echo "config check failed; fix it before enabling the service" >&2
if [ "$START" -eq 1 ]; then
	systemctl enable --now tfx-runner
else
	echo "installed. next: tfx-runner calibrate --config /etc/tfx-runner/config.json, then systemctl enable --now tfx-runner"
fi
