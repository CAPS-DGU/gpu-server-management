#!/bin/sh
# GPU 서버에서 EC2의 가장 최근 데이터베이스 백업을 NAS(<storage.root>/backups)로 가져온다.
# caps-backup-pull.timer가 매일 실행한다. 이미 가져온 백업이면 아무것도 하지 않는다. 30일이 지난 사본은 지운다.
set -eu
HOST=${CAPS_HOST:-dongguk-gpu.com}
KEY=/etc/tfx-runner/backup_ed25519
KH=/etc/tfx-runner/known_hosts
DEST=${CAPS_BACKUP_DIR:-/mnt/tfx-nas/backups}
SSH="ssh -i $KEY -o UserKnownHostsFile=$KH -o BatchMode=yes -o ConnectTimeout=20 -p 2223 backup-pull@$HOST"
mkdir -p "$DEST"
NAME=$($SSH name)
case "$NAME" in caps-*.dump) ;; *) echo "unexpected name: $NAME" >&2; exit 1 ;; esac
if [ -s "$DEST/$NAME" ]; then
	echo "already have $NAME"
	exit 0
fi
$SSH get > "$DEST/.$NAME.part"
mv "$DEST/.$NAME.part" "$DEST/$NAME"
find "$DEST" -name 'caps-*.dump' -mtime +30 -delete
echo "copied $NAME ($(du -h "$DEST/$NAME" | cut -f1))"
