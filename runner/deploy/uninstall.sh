#!/bin/sh
# Remove tfx-runner and restore what install.sh replaced.
#
#   sudo ./uninstall.sh            refuses while session containers exist
#   sudo ./uninstall.sh --purge    also stops and removes session containers
#                                  and deletes /var/lib/tfx-runner
set -eu
PURGE=0
[ "${1:-}" = "--purge" ] && PURGE=1
[ "$(id -u)" -eq 0 ] || { echo "run as root" >&2; exit 1; }

MAN=/var/lib/tfx-runner-install/manifest
[ -f "$MAN" ] || { echo "no install manifest at $MAN" >&2; exit 1; }
SNAP=$(cat "$MAN.snapshot")

if command -v docker >/dev/null; then
	IDS=$(docker ps -aq --filter label=tfx.job; docker ps -aq --filter label=tfx.probe)
	if [ -n "$IDS" ]; then
		if [ "$PURGE" -eq 0 ]; then
			echo "session containers still exist:" >&2
			docker ps -a --filter label=tfx.job --format '  {{.Names}} {{.Status}}' >&2
			echo "stop them through central, or rerun with --purge" >&2
			exit 1
		fi
		echo "$IDS" | xargs docker rm -f >/dev/null
	fi
fi

systemctl disable --now tfx-runner 2>/dev/null || true

# NAS homes still mounted under the state directory (a session that ended
# while the runner was down) are unmounted first; rm -rf below must never
# reach into a mounted home.
for m in $(awk '$2 ~ "^/var/lib/tfx-runner/" {print $2}' /proc/self/mounts | sort -r); do
	dev=$(awk -v m="$m" '$2 == m {print $1}' /proc/self/mounts)
	umount "$m" && case "$dev" in /dev/loop*) losetup -d "$dev" ;; esac
done
if awk '$2 ~ "^/var/lib/tfx-runner/" {found=1} END {exit !found}' /proc/self/mounts; then
	echo "a home is still mounted under /var/lib/tfx-runner; not removing anything" >&2
	exit 1
fi
# NAS mount units installed with --nas.
grep '\.mount$' "$MAN" | while read -r unit; do
	systemctl disable --now "$(basename "$unit")" 2>/dev/null || true
done

while read -r f; do
	case "$f" in
	/var/lib/tfx-runner)
		[ "$PURGE" -eq 1 ] && rm -rf /var/lib/tfx-runner ;;
	*)
		if [ -e "$SNAP/orig$f" ]; then
			cp -a "$SNAP/orig$f" "$f"
		else
			rm -f "$f"
		fi ;;
	esac
done <"$MAN"
rmdir /usr/local/lib/tfx 2>/dev/null || true
# What the runner's own package run leaves when it is stopped in the middle.
rm -f /etc/needrestart/conf.d/tfx-runner.conf
# Package holds set by install.sh --pin-packages (pin-packages.sh).
HOLDS=/var/lib/tfx-runner-install/held-packages
if [ -s "$HOLDS" ] && command -v apt-mark >/dev/null 2>&1; then
	xargs apt-mark unhold <"$HOLDS" && rm -f "$HOLDS"
fi
if [ "$PURGE" -eq 1 ]; then
	rm -rf /etc/tfx-runner
else
	rmdir /etc/tfx-runner 2>/dev/null || echo "kept /etc/tfx-runner (token, tunnel key); --purge removes it" >&2
fi
systemctl daemon-reload

if command -v docker >/dev/null && docker network inspect tfx-net >/dev/null 2>&1; then
	docker network rm tfx-net >/dev/null || echo "tfx-net still in use; left in place" >&2
fi
rm -f "$MAN" "$MAN.snapshot"
echo "removed. the pre-install snapshot remains in $SNAP for comparison"
