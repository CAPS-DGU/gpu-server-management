# 웹 이미지: 사용자 콘솔과 관리자 콘솔을 빌드해 Caddy에 담는다. 저장소 최상위에서 빌드한다.
#   docker build -f deploy/web/Dockerfile -t caps-gpu/web:<버전> .
# Caddyfile도 이미지에 들어간다. 운영 중에 바꾸려면 deploy/caddy/를 /etc/caddy에 묶으면 된다.
# 비밀 값은 넣지 않는다(GATEWAY_API_TOKEN 등은 실행할 때 환경 변수로 받는다).
FROM node:24.12.0-alpine3.22 AS build
WORKDIR /src
COPY frontend/package.json frontend/package-lock.json ./
COPY frontend/apps/console/package.json apps/console/
COPY frontend/apps/admin/package.json apps/admin/
COPY frontend/packages/shared/package.json packages/shared/
RUN npm ci --no-audit --no-fund
COPY frontend/ ./
RUN npm run build

FROM caddy:2.11.8-alpine
COPY deploy/caddy/Caddyfile /etc/caddy/Caddyfile
COPY --from=build /src/apps/console/dist /srv/console
COPY --from=build /src/apps/admin/dist /srv/admin
