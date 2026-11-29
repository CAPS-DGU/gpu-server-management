#!/bin/sh
# 중앙 서버를 릴리스 버전으로 바꾼다. EC2의 /opt/caps-gpu에서 root로 실행한다.
#   sudo ./deploy.sh v0.2.0
#
#  1. 지금 데이터베이스를 백업한다(backup.sh). 문제가 생기면 이 파일로 되돌린다
#  2. 새 이미지를 받는다(ghcr.io/caps-dgu/gpu-server-management/…:<버전>)
#  3. .env의 VERSION을 바꾸고 띄운다. 백엔드가 뜰 때 Flyway가 데이터베이스를 새 버전에 맞춘다
#  4. 백엔드 상태(/actuator/health)와 두 콘솔 주소를 확인한다(최대 3분)
#  5. 실패하면 이전 버전으로 되돌린다. 새 버전이 데이터베이스를 이미 바꿨다면 1의 백업으로
#     restore.sh를 실행하라고 알려 준다(데이터베이스 변경은 앞으로만 간다)
set -eu
cd "$(dirname "$0")"
NEW=${1:?usage: deploy.sh <version, e.g. v0.2.0>}
printf '%s' "$NEW" | grep -Eq '^v[0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z.]+)?$' || { echo "버전 형식은 v1.2.3 입니다: $NEW" >&2; exit 1; }
[ -f .env ] || { echo ".env가 없습니다(.env.example 참고)" >&2; exit 1; }

# .env는 셸 문법이 아니라(값에 공백이 있다) 필요한 값만 읽고 쓴다
envval() { sed -n "s/^$1=//p" .env | head -n 1; }
setenv() {
  if grep -q "^$1=" .env; then sed -i "s#^$1=.*#$1=$2#" .env; else printf '%s=%s\n' "$1" "$2" >> .env; fi
}
unsetenv() { sed -i "/^$1=/d" .env; }

PREV=$(envval VERSION)
PREV_FILES=$(envval COMPOSE_FILE)
SITE=$(envval SITE_HOST)
ADMIN=$(envval ADMIN_HOST)
echo "== ${PREV:-개발 배포(로컬 이미지)} → $NEW"

echo "== 1. 백업"
./backup.sh

echo "== 2. 이미지 받기"
# .env는 받기가 끝난 뒤에 바꾼다. 받다가 실패해도(예: 패키지가 비공개) 지금 배포와 매일 백업은 그대로 돈다
VERSION=$NEW docker compose -f compose.yaml -f compose.release.yaml pull backend web tunnel
setenv COMPOSE_FILE compose.yaml:compose.release.yaml

healthy() {
  i=0
  while [ $i -lt 60 ]; do
    if curl -fsS http://127.0.0.1:8080/actuator/health 2>/dev/null | grep -q '"status":"UP"' \
      && curl -fsS -o /dev/null "https://$SITE/" && curl -fsS -o /dev/null "https://$ADMIN/"; then
      return 0
    fi
    i=$((i + 1)); sleep 3
  done
  return 1
}

echo "== 3. 띄우기"
setenv VERSION "$NEW"
docker compose up -d --remove-orphans

echo "== 4. 확인"
if healthy; then
  echo "== 완료: $NEW"
  docker compose ps --format '{{.Service}}\t{{.Image}}\t{{.Status}}'
  exit 0
fi

echo "!! $NEW 이(가) 정상으로 뜨지 않았습니다. 백엔드 로그:" >&2
docker compose logs --tail 40 backend >&2 || true
LAST=$(ls -t backups/caps-*.dump | head -n 1)
if [ -n "$PREV" ]; then
  echo "== 5. $PREV 로 되돌립니다" >&2
  setenv VERSION "$PREV"
else
  echo "== 5. 개발 배포(로컬 이미지)로 되돌립니다" >&2
  unsetenv VERSION
  if [ -n "$PREV_FILES" ]; then setenv COMPOSE_FILE "$PREV_FILES"; else unsetenv COMPOSE_FILE; fi
fi
docker compose up -d --remove-orphans
if healthy; then
  echo "되돌렸습니다. 새 버전이 데이터베이스를 바꿨다면 백엔드가 이전 버전과 맞지 않을 수 있습니다." >&2
else
  echo "되돌린 버전도 뜨지 않습니다. 데이터베이스를 배포 전으로 되돌리세요: sudo ./restore.sh $LAST" >&2
fi
exit 1
