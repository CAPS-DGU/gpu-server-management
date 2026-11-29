# 운영 문서

GPU 공동 사용 플랫폼을 운영하고, 쉬었다가 다시 시작하는 방법입니다. 이 저장소와 AWS 계정만 있으면 이 문서대로 빌드, 배포, 백업, 복원, 재개를 할 수 있도록 썼습니다. 비밀 값 자체는 여기에 없고, 어디에 있는지만 적었습니다.

## 1. 구성

```
사용자 ─ HTTPS ─▶ EC2(중앙 서버) ◀─ 역방향 SSH 터널 ─ GPU 서버(runner) ─ SMB ─ NAS(홈)
          SSH ─▶  gateway(22)  ─▶ 해당 인스턴스의 터널
```

| 위치 | 무엇 | 설정 |
|---|---|---|
| EC2 한 대(t3.small, 20 GB) | `/opt/caps-gpu`의 Docker Compose 프로젝트 `caps-gpu` | `deploy/compose.yaml`, `.env`, `secrets/` |
| ├ `db` | PostgreSQL 16. 데이터는 볼륨 `db-data` | 포트를 열지 않음 |
| ├ `redis` | Redis 7. 로그인 세션, 일회용 표 | 포트를 열지 않음 |
| ├ `backend` | Spring Boot 백엔드(`CAPS-GPU-Server-Manage`) | 호스트 `127.0.0.1:8080` |
| ├ `web` | Caddy. 사용자 콘솔, 관리자 콘솔, `/api`, 노트북 주소. 인증서는 Let's Encrypt에서 자동으로 받음 | 80, 443 |
| ├ `tunnel` | GPU 서버의 역방향 터널을 받는 sshd | 2223 |
| ├ `gateway` | 사용자의 `ssh 접속이름@주소`를 해당 인스턴스로 보내는 sshpiper | 22 |
| └ `gateway-sync` | 백엔드에서 접속 경로를 받아 gateway 설정을 만듦 | — |
| GPU 서버마다 | `tfx-runner`(systemd), 작업 이미지, HAMi-core `libvgpu.so` | `/etc/tfx-runner/` |
| NAS | 사용자 홈(사용자마다 크기가 정해진 디스크 이미지), 공유 데이터셋, 데이터베이스 백업 사본 | GPU 서버가 SMB로 연결 |

EC2 관리자 SSH는 22022번 포트입니다(22는 gateway가 씁니다). 도메인은 `dongguk-gpu.com`(Namecheap)이고, `@`, `admin`, `nb`가 EC2의 탄력적 IP를 가리킵니다.

## 2. 비밀 값이 있는 곳(이름만)

| 이름 | 어디에 | 무엇 |
|---|---|---|
| `DB_PASSWORD`, `REDIS_PASSWORD` | EC2 `/opt/caps-gpu/.env` | 데이터베이스, Redis |
| `JWT_SECRET` | 같은 파일 | 로그인 토큰 서명. 2단계 인증 비밀 키의 암호화 키도 여기서 만들어지므로, 바꾸면 모든 사용자의 2단계 인증 설정이 무효가 됨 |
| `RUNNER_API_TOKEN` | 같은 파일, 그리고 GPU 서버 설치 때 한 번 | runner의 첫 연결 보고 |
| `GATEWAY_API_TOKEN` | 같은 파일 | gateway-sync와 Caddy가 백엔드에 묻는 토큰 |
| `secrets/gateway_ed25519` | EC2 `/opt/caps-gpu/secrets/` | gateway가 GPU 서버의 터널에 접속하는 키 |
| 장비 토큰 | 데이터베이스(해시), GPU 서버 `/etc/tfx-runner/token` | 서버를 등록할 때 발급. 관리자 콘솔에서 재설정 |
| 장비 터널 키 | GPU 서버 `/etc/tfx-runner/tunnel_ed25519`, 공개 키는 EC2 `/opt/caps-gpu/tunnel/keys/tfx-node-<이름>.pub` | 역방향 터널 |
| NAS 계정 | GPU 서버 `/etc/tfx-runner/nas.cred`(root, 600) | SMB 마운트 |

`.env`와 `secrets/`는 root만 읽을 수 있게(600) 두고 저장소에 올리지 않습니다. 새로 만들 때는 `openssl rand -base64 48`을 씁니다.

## 3. 릴리스 만들기

GitHub Actions의 **release** 워크플로가 만듭니다. 자동으로 배포하지는 않습니다.

- 방법 1: GitHub → Actions → release → Run workflow → 버전 입력(예: `v0.2.0`)
- 방법 2: `git tag v0.2.0 && git push origin v0.2.0`

만드는 것:

| 무엇 | 어디 |
|---|---|
| 백엔드 이미지 | `ghcr.io/caps-dgu/gpu-server-management/backend:<버전>` |
| 웹 이미지(두 콘솔 + Caddyfile) | `ghcr.io/caps-dgu/gpu-server-management/web:<버전>` |
| 터널 이미지 | `ghcr.io/caps-dgu/gpu-server-management/tunnel:<버전>` |
| runner 실행 파일과 설치 묶음, 체크섬 | GitHub Release `<버전>`의 첨부 파일 |

릴리스 노트에 이미지 다이제스트가 적힙니다. **처음 한 번**: GitHub의 조직 패키지 화면에서 세 패키지의 공개 범위를 Public으로 바꿉니다(저장소가 공개이므로 이미지도 공개해도 되고, 그래야 EC2가 토큰 없이 받습니다). 바꿀 권한이 없으면 EC2에서 `docker login ghcr.io`(패키지 읽기 권한만 있는 토큰)를 한 번 합니다.

HAMi-core `libvgpu.so`는 릴리스에 넣지 않습니다. runner는 검증한 빌드(HAMi-core `f01e9f23`, sha256이 `d75afe70`으로 시작)만 받아들입니다(`runner/deploy/install.sh`). 검증한 사본은 TF가 따로 보관합니다.

## 4. 배포

EC2에서:

```sh
ssh -p 22022 ubuntu@<EC2>
# 그 버전의 deploy/ 폴더를 받아 덮어쓴다(.env, secrets/, backups/, tunnel/keys/는 저장소에 없으므로 그대로 남는다)
V=v0.2.0
curl -fsSL "https://github.com/CAPS-DGU/gpu-server-management/archive/refs/tags/$V.tar.gz" | tar -xz -C /tmp
sudo rsync -a "/tmp/gpu-server-management-${V#v}/deploy/" /opt/caps-gpu/
cd /opt/caps-gpu && sudo ./deploy.sh "$V"
```

`deploy.sh`가 하는 일: 데이터베이스 백업 → 이미지 받기 → `.env`의 `VERSION`을 바꾸고 띄우기(백엔드가 뜰 때 Flyway가 데이터베이스를 새 버전에 맞춤) → 백엔드 상태와 두 콘솔 주소 확인(최대 3분) → 실패하면 이전 버전으로 되돌림. 처음 실행하면 `.env`에 `COMPOSE_FILE=compose.yaml:compose.release.yaml`을 적어, 그 뒤로는 이 폴더의 모든 `docker compose` 명령이 릴리스 이미지를 씁니다.

데이터베이스 변경은 앞으로만 갑니다. 새 버전이 데이터베이스를 바꾼 뒤 이전 버전으로 되돌려도 백엔드가 뜨지 않으면, 배포 직전 백업으로 복원합니다(`deploy.sh`가 파일 이름을 알려 줌).

개발 중에는 릴리스 없이 EC2에서 직접 만든 이미지(`.env`의 `BACKEND_IMAGE`)와 `www/`에 복사한 콘솔 빌드를 쓸 수 있습니다(`COMPOSE_FILE`이 없을 때). 자세한 개발 흐름은 `docs/dev-workflow.md`.

## 5. 백업과 복원

- **매일 백업**: EC2 root의 cron(`/etc/cron.d/caps-gpu-backup`)이 `backup.sh`를 실행해 `backups/caps-<UTC 시각>.dump`(pg_dump custom 형식)를 만들고 7일이 지난 것을 지웁니다.
- **NAS 사본**: EC2는 학교 NAS에 닿지 않으므로 GPU 서버 한 대가 가져갑니다(`deploy/node/caps-backup-pull.{sh,service,timer}`, 터널 컨테이너의 읽기 전용 `backup-pull` 계정). NAS의 TF 폴더 `backups/`에 쌓입니다.
- **복원**: `sudo ./restore.sh backups/caps-20261129T1800Z.dump`. 백엔드를 멈추고 데이터베이스를 비운 뒤 복원하고 다시 시작합니다. 지금 데이터는 지워지므로 먼저 `backup.sh`로 현재 상태를 남기세요.
- **복원 연습**(분기마다 권장): 같은 덤프를 임시 컨테이너에 복원해 봅니다.

  ```sh
  docker run -d --name restore-test -e POSTGRES_PASSWORD=test postgres:16.15-alpine
  docker cp backups/<파일>.dump restore-test:/tmp/d.dump
  docker exec restore-test sh -c 'sleep 5; createdb -U postgres t && pg_restore -U postgres -d t /tmp/d.dump && psql -U postgres -d t -c "select count(*) from users"'
  docker rm -f restore-test
  ```

사용자 홈은 NAS에 있으므로 데이터베이스 백업에는 들어가지 않습니다. NAS 자체의 백업은 NAS 관리자(연구실)의 몫입니다.

## 6. GPU 서버 등록

1. 서버에 Docker, NVIDIA 드라이버, NVIDIA Container Toolkit, `cifs-utils`가 있어야 합니다.
2. 릴리스의 `tfx-runner-<버전>-linux-amd64.tar.gz`를 풀고, 검증한 `libvgpu.so`와 설정 파일(`config.example.json`을 고쳐서)을 같은 폴더에 둡니다. 설정에는 중앙 서버 주소, 터널 주소, `RUNNER_API_TOKEN`, `hami.sha256`을 넣습니다.
3. 설치: `sudo ./install.sh --binary tfx-runner --libvgpu libvgpu.so --config config.json --nas //<NAS>/<공유>/<폴더> --nas-credentials nas.cred`. 설치 전 서버 상태를 `/var/lib/tfx-runner-install/<시각>/`에 남기고, `uninstall.sh`로 되돌릴 수 있습니다. sshd, 사용자, 패키지, 방화벽은 건드리지 않습니다.
4. 터널 키의 공개 키를 EC2 `/opt/caps-gpu/tunnel/keys/tfx-node-<이름>.pub`에 넣습니다.
5. `sudo systemctl enable --now tfx-runner` → 관리자 콘솔 **GPU 서버**에 '등록 대기'로 나타납니다 → 이름과 소유 연구실을 정해 등록 → runner가 측정(1분 이내) → '운영 전'에서 카드마다 자리(티어별 개수)를 정하고 **운영 시작**.

자세한 것은 `runner/README.md`와 `runner/docs/`.

## 7. 비밀 값 바꾸기

| 무엇 | 방법 | 영향 |
|---|---|---|
| 장비 토큰 | 관리자 콘솔 → GPU 서버 → 장비 토큰 재설정 | 실행 중인 인스턴스는 그대로, runner가 새 토큰으로 다시 연결 |
| `RUNNER_API_TOKEN` | `.env`를 고치고 `docker compose up -d backend` | 새로 설치하는 서버에만 영향 |
| `GATEWAY_API_TOKEN` | `.env`를 고치고 `docker compose up -d` | 몇 초 동안 SSH 새 접속, 노트북 열기 실패 |
| `JWT_SECRET` | `.env`를 고치고 `docker compose up -d backend` | 모두 로그아웃, **2단계 인증 설정이 모두 무효**(사용자가 다시 설정해야 함) |
| `DB_PASSWORD` | `docker compose exec db psql -U gpu -c "alter user gpu password '…'"` 후 `.env`를 고치고 `docker compose up -d backend` | 백엔드 재시작 동안 중단 |

## 8. 비용

AWS(서울 리전): EC2 t3.small 약 19 USD, EBS gp3 20 GB 약 2 USD, 공인 IPv4(탄력적 IP) 약 4 USD, 스냅숏 약간 — 한 달 약 25 USD입니다. 관리 화면 Billing → Bills에서 확인합니다. RDS, ElastiCache, 로드 밸런서, NAT 게이트웨이처럼 비용이 큰 것은 쓰지 않습니다. 도메인은 Namecheap에서 1년마다 갱신합니다.

## 9. 장애 대응

| 증상 | 확인 | 조치 |
|---|---|---|
| GPU 서버가 '응답 없음' | 관리자 콘솔 개요, 활동 기록의 '서버 오프라인' | 사용자에게는 자동 경고가 이미 보입니다. **공지 → 장애 공지**로 상황을 알리고, 연구실에 서버의 네트워크와 전원을 확인해 달라고 요청합니다. 서버에서 `systemctl status tfx-runner`, `journalctl -u tfx-runner` |
| 콘솔이 열리지 않음 | `docker compose ps`, `docker compose logs web backend` | `docker compose up -d`. 인증서 문제면 Caddy 로그 |
| SSH 접속 실패 | `docker compose logs gateway gateway-sync tunnel` | 사용자의 SSH 키 등록 여부, 인스턴스 상태 |
| 디스크 부족 | `df -h /`, `docker system df` | 오래된 이미지 정리(`docker image prune`), 오래된 백업은 7일 뒤 자동으로 지워짐 |

점검할 때는 관리자 콘솔 **공지 → 공지 작성**에서 '점검'을 고르고 시작·종료 시각을 정합니다. 사용자에게 일주일 전부터 보입니다.

## 10. 쉬었다가 다시 시작하기

쉬기 전에(오래 쉴 때):

1. 마지막 릴리스를 만들고 그 버전으로 배포합니다(3, 4).
2. `sudo ./backup.sh`로 마지막 덤프를 만들고 NAS 사본이 생겼는지 확인합니다.
3. AWS 콘솔에서 EC2 루트 볼륨의 스냅숏을 만듭니다(이름에 날짜).
4. 사용자 콘솔에 공지를 올립니다(안내, 언제까지 쉬는지).
5. EC2를 **중지**하거나(디스크와 탄력적 IP 비용만, 한 달 몇 달러) **종료**합니다(스냅숏과 덤프만 남김). 어느 쪽인지는 TF장이 정합니다.

다시 시작할 때:

- **중지했던 경우**: EC2를 시작하면 Compose 서비스가 `restart: unless-stopped`로 함께 뜹니다. `docker compose ps`로 확인하고, 필요하면 새 릴리스로 `deploy.sh`.
- **종료했던 경우**: 스냅숏으로 볼륨을 만들어 새 EC2(t3.small, Ubuntu)에 붙이거나, 새 EC2에 Docker와 Compose 플러그인을 설치하고 저장소의 `deploy/`를 `/opt/caps-gpu`에 복사한 뒤 `.env`와 `secrets/`를 새로 만들고(2), `docker compose up -d db` → `restore.sh`로 마지막 덤프 복원 → `deploy.sh <버전>`. 탄력적 IP를 붙이고 Namecheap의 DNS가 그 IP를 가리키는지 확인합니다.
- GPU 서버는 runner가 다시 연결합니다. 서버가 바뀌었으면 6을 다시 합니다. 오래 쉬면 작업 이미지와 드라이버가 바뀌었을 수 있으므로 관리자 콘솔에서 **재보정**을 합니다.
