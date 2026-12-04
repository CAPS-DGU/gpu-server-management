#!/bin/sh
# Hold the packages the platform depends on at the version that is installed:
# the NVIDIA driver, the NVIDIA container toolkit, Docker, containerd and runc.
#
#   sudo ./pin-packages.sh             hold them (also: install.sh --pin-packages)
#   sudo ./pin-packages.sh --release   release the holds this script set
#   ./pin-packages.sh --list           show what it would hold, change nothing
#
# Why: Ubuntu's unattended-upgrades installs security updates by itself. A
# new NVIDIA driver under running instances leaves them without a GPU until
# the machine reboots ("Driver/library version mismatch"), an upgraded Docker
# restarts the daemon and ends every instance, and each card's constants
# were measured with one driver version. Held packages stay as they are for
# apt, unattended-upgrades and the runner's own system update; everything
# else keeps updating. Kernels are not held: the runner reboots into a new
# kernel only when that kernel has the NVIDIA module of the driver in use.
#
# Moving a held package to a newer version is done by hand while no instance
# runs (docs/operations.md): release, upgrade, reboot, calibrate, hold again.
#
# Versions this release was tested with (gpu1 and gpu2, Ubuntu 24.04). A node
# with other versions works after its own calibration; the list is what to
# compare against when something behaves differently.
TESTED_DRIVER=580.178.04
TESTED_TOOLKIT=1.20.0
TESTED_DOCKER=29.1.3
set -eu

MODE=hold
case "${1:-}" in
"") ;;
--release) MODE=release ;;
--list) MODE=list ;;
*) echo "usage: $0 [--release | --list]" >&2; exit 2 ;;
esac
command -v apt-mark >/dev/null 2>&1 && command -v dpkg-query >/dev/null 2>&1 || {
	echo "no apt on this system: nothing is held. Keep the NVIDIA driver and the container runtime from updating by the system's own means." >&2
	exit 0
}
RECORD=/var/lib/tfx-runner-install/held-packages
PATTERN='^(nvidia-|libnvidia-|xserver-xorg-video-nvidia|cuda-drivers|docker-ce|docker\.io$|docker-buildx-plugin$|docker-compose-plugin$|containerd$|containerd\.io$|runc$)'

if [ "$MODE" = release ]; then
	[ "$(id -u)" -eq 0 ] || { echo "run as root" >&2; exit 1; }
	[ -s "$RECORD" ] || { echo "this script holds nothing ($RECORD is empty)"; exit 0; }
	xargs apt-mark unhold <"$RECORD"
	rm -f "$RECORD"
	exit 0
fi

# Installed packages (dpkg status "ii" or "hi"), without the architecture.
INSTALLED=$(dpkg-query -W -f='${db:Status-Abbrev}${Package}\n' | sed -n 's/^[ih]i *//p' | sort -u | grep -E "$PATTERN" || true)
[ -n "$INSTALLED" ] || { echo "no NVIDIA driver, container toolkit or Docker package from apt on this system: nothing to hold"; exit 0; }
HELD=$(apt-mark showhold | sort -u)
NEW=$(printf '%s\n' "$INSTALLED" | grep -vxF "$HELD" || true)

if [ "$MODE" = list ]; then
	echo "already held:"; printf '%s\n' "$INSTALLED" | grep -xF "$HELD" | sed 's/^/  /' || true
	echo "would hold:"; printf '%s\n' "$NEW" | sed 's/^/  /'
	exit 0
fi
[ "$(id -u)" -eq 0 ] || { echo "run as root" >&2; exit 1; }
if [ -n "$NEW" ]; then
	mkdir -p "$(dirname "$RECORD")"
	printf '%s\n' "$NEW" | xargs apt-mark hold
	{ cat "$RECORD" 2>/dev/null || true; printf '%s\n' "$NEW"; } | sort -u >"$RECORD.new"
	mv "$RECORD.new" "$RECORD"
else
	echo "everything is held already"
fi

# What is installed against what the release was tested with.
ver() { dpkg-query -W -f='${Version}\n' "$1" 2>/dev/null | head -n 1; }
DRIVER=$(cat /sys/module/nvidia/version 2>/dev/null || true)
TOOLKIT=$(ver nvidia-container-toolkit)
DOCKER=$(ver docker.io); [ -n "$DOCKER" ] || DOCKER=$(ver docker-ce)
note() { # note NAME INSTALLED TESTED
	case "$2" in
	"") echo "  $1: not found" ;;
	*"$3"*) echo "  $1: $2 (as tested)" ;;
	*) echo "  $1: $2 (tested with $3)" ;;
	esac
}
echo "held at the installed version:"
note "NVIDIA driver" "$DRIVER" "$TESTED_DRIVER"
note "NVIDIA container toolkit" "$TOOLKIT" "$TESTED_TOOLKIT"
note "Docker" "$DOCKER" "$TESTED_DOCKER"
