#!/bin/sh
# 데이터베이스를 백업한다. EC2의 root cron이 매일 실행한다(/etc/cron.d/caps-gpu-backup).
#   /opt/caps-gpu/backup.sh
# backups/caps-<UTC 시각>.dump(pg_dump custom 형식, 압축됨)를 만들고 7일이 지난 파일을 지운다.
# NAS 사본은 GPU 서버가 가져간다(deploy/node/caps-backup-pull.sh). EC2는 학교 NAS에 닿지 않기 때문이다.
set -eu
cd "$(dirname "$0")"
umask 022
mkdir -p backups
# 터널 컨테이너의 backup-pull 계정(root가 아님)이 읽을 수 있어야 한다. EC2에는 관리자 계정만 있다
chmod 0755 backups
# .env는 셸 문법이 아니라(값에 공백이 있다) 필요한 값만 읽는다
envval() { sed -n "s/^$1=//p" .env | head -n 1; }
DB_USERNAME=$(envval DB_USERNAME)
DB_NAME=$(envval DB_NAME)
NAME="caps-$(date -u +%Y%m%dT%H%MZ).dump"
docker compose exec -T db pg_dump -U "${DB_USERNAME:-gpu}" -d "${DB_NAME:-gpu_platform}" -Fc > "backups/.$NAME.part"
mv "backups/.$NAME.part" "backups/$NAME"
chmod 0644 "backups/$NAME"
find backups -name 'caps-*.dump' -mtime +7 -delete
echo "backup: backups/$NAME ($(du -h "backups/$NAME" | cut -f1))"
