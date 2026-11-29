#!/bin/sh
# 백업 파일로 데이터베이스를 되돌린다. 지금 데이터는 모두 지워진다.
#   /opt/caps-gpu/restore.sh backups/caps-20261129T1800Z.dump
# 백엔드를 멈추고, 데이터베이스를 비운 뒤 복원하고, 백엔드를 다시 시작한다.
set -eu
cd "$(dirname "$0")"
FILE=${1:?usage: restore.sh <dump file>}
[ -f "$FILE" ] || { echo "no such file: $FILE" >&2; exit 1; }
# .env는 셸 문법이 아니라(값에 공백이 있다) 필요한 값만 읽는다
envval() { sed -n "s/^$1=//p" .env | head -n 1; }
DB_USERNAME=$(envval DB_USERNAME)
DB_NAME=$(envval DB_NAME)
printf 'restore %s into %s? this deletes the current data. type yes: ' "$FILE" "${DB_NAME:-gpu_platform}"
read -r ok
[ "$ok" = yes ] || exit 1
docker compose stop backend
docker compose exec -T db pg_restore -U "${DB_USERNAME:-gpu}" -d "${DB_NAME:-gpu_platform}" --clean --if-exists --no-owner < "$FILE"
docker compose start backend
echo "restored $FILE"
