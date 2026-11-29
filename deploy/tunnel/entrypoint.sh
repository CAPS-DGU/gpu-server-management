#!/bin/sh
# keys/의 tfx-node-<이름>.pub마다 같은 이름의 잠긴 계정을 만들고 sshd를 실행한다.
# 계정에는 셸이 없고(nologin), sshd_config의 ForceCommand와 PermitTTY no 때문에 명령도 실행할 수 없다.
set -eu

KEYS=/etc/tfx-tunnel/keys
AUTH=/etc/tfx-tunnel/authorized
HOSTKEYS=/etc/tfx-tunnel/hostkeys

mkdir -p "$AUTH" "$HOSTKEYS"
[ -f "$HOSTKEYS/ssh_host_ed25519_key" ] || ssh-keygen -q -t ed25519 -N '' -f "$HOSTKEYS/ssh_host_ed25519_key"
addgroup -S tfx-node 2>/dev/null || true

for pub in "$KEYS"/tfx-node-*.pub; do
	[ -e "$pub" ] || continue
	user=$(basename "$pub" .pub)
	case "$user" in
	*[!a-z0-9-]*) echo "skip $user: name must be [a-z0-9-]" >&2; continue ;;
	esac
	if ! id "$user" >/dev/null 2>&1; then
		adduser -S -D -H -h /nonexistent -s /sbin/nologin -G tfx-node "$user"
	fi
	# 비밀번호 없는 계정을 잠긴 계정으로 보는 sshd가 있어, 잠금 표시(!)를 로그인 불가 표시(*)로 바꾼다
	sed -i "s/^$user:!/$user:*/" /etc/shadow
	install -m 0644 "$pub" "$AUTH/$user"
	echo "node account $user"
done

# 백업을 가져가는 계정(keys/backup-pull.pub가 있을 때만)
if [ -f "$KEYS/backup-pull.pub" ]; then
	addgroup -S tfx-backup 2>/dev/null || true
	id backup-pull >/dev/null 2>&1 || adduser -S -D -H -h /nonexistent -s /bin/sh -G tfx-backup backup-pull
	sed -i "s/^backup-pull:!/backup-pull:*/" /etc/shadow
	install -m 0644 "$KEYS/backup-pull.pub" "$AUTH/backup-pull"
	echo "backup account backup-pull"
fi

echo "host key: $(ssh-keygen -l -f "$HOSTKEYS/ssh_host_ed25519_key.pub")"
exec /usr/sbin/sshd -D -e
