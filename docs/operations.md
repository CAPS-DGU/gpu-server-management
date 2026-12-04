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
| `SUPPORT_CONTACT`(비밀 아님) | 같은 파일 | 화면에 보일 운영진 문의처(메일, 채널, 방 번호). 비우면 "관리자에게 보내 주세요"만 보임 |
| `CREDIT_ENFORCE`(비밀 아님) | 같은 파일 | `true`(기본)면 남은 크레딧이 없는 사용자는 인스턴스를 시작할 수 없고, 실행 중에 크레딧이 모두 소진되면 그 사용자의 인스턴스를 1분 안에 자동으로 중지함. `false`면 둘 다 하지 않음. 어느 쪽이든 잔액은 0 아래로 내려가지 않음 |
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

HAMi-core `libvgpu.so`는 릴리스 `hami-core-f01e9f23`에 따로 올라가 있고(Apache-2.0, LICENSE와 NOTICE 포함), 릴리스 워크플로가 받아서 runner 묶음에 넣습니다. runner와 `install.sh`는 검증한 빌드(HAMi-core `f01e9f23`, sha256 `d75afe70931948bebe59674260489425ef9a4bb01e9e12f0273dd4e36af8555f`)만 받아들입니다. 다른 빌드로 바꾸려면 다시 검증한 뒤 `runner/internal/config/config.go`의 `PinnedHAMiSHA256`, `runner/deploy/install.sh`의 `PINNED`, 릴리스 워크플로의 확인 값을 함께 바꿉니다.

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
2. 릴리스의 `tfx-runner-<버전>-linux-amd64.tar.gz`를 풀고(안에 `tfx-runner`, `libvgpu.so`, 설치 스크립트가 있음) 설정 파일을 `config.example.json`을 고쳐 만듭니다. 설정에는 중앙 서버 주소, 터널 주소, `RUNNER_API_TOKEN`을 넣습니다(`hami.sha256`은 예시에 이미 들어 있음).
3. 설치: `sudo ./install.sh --config config.json --nas //<NAS>/<공유>/<폴더> --nas-credentials nas.cred`. 설치 전 서버 상태를 `/var/lib/tfx-runner-install/<시각>/`에 남기고, `uninstall.sh`로 되돌릴 수 있습니다. sshd, 사용자, 패키지, 방화벽은 건드리지 않습니다. 끝에 `--pin-packages`를 붙이면 NVIDIA 드라이버와 Docker 패키지를 지금 버전에 고정합니다(6-1).
4. 터널 키의 공개 키를 EC2 `/opt/caps-gpu/tunnel/keys/tfx-node-<이름>.pub`에 넣습니다.
5. 작업 이미지를 서버에 받아 두고 설정의 `images`에 주소를 적습니다(9-3).
6. `sudo systemctl enable --now tfx-runner` → 관리자 콘솔 **GPU 서버**에 '등록 대기'로 나타납니다 → 이름과 소유 연구실을 정해 등록 → runner가 측정(1분 이내) → '운영 전'에서 카드에 인스턴스 티어가 있는지 확인하고(카드 모델 이름 규칙으로 정해짐, 9-2) **운영 시작**.

자세한 것은 `runner/README.md`와 `runner/docs/`.

## 6-1. GPU 서버 자동 업데이트

GPU 서버는 실행 중인 인스턴스가 없을 때 스스로 업데이트합니다. 업데이트하는 동안에는 그 서버에 인스턴스를 배치하지 않고, 실행 중인 인스턴스를 업데이트 때문에 끝내는 일은 없습니다. 그동안 그 서버만 받을 수 있는 GPU 메모리 선택지는 사용자 콘솔의 생성 화면에 "모두 사용 중"이 아니라 **서버 점검 중**으로 보이고, 그 선택지로 시작하려고 하면 서버가 점검 중이라는 안내가 나옵니다. 점검 모드로 전환한 서버와 보고가 끊긴 서버도 같습니다.

- **간격:** 관리자 콘솔 **GPU 서버 → 자동 업데이트**에서 시간으로 정합니다(기본 72). 서버가 마지막으로 시스템 업데이트를 한 뒤 이 시간이 지나고 비면 시스템 보안 업데이트를 적용합니다(runner만 바꾼 업데이트는 세지 않음). 0이면 자동 업데이트를 모두 끕니다.
- **Runner 릴리스 승인:** 같은 곳의 **릴리스 선택**에서 릴리스를 승인하면 서버마다 비는 대로 그 릴리스의 runner로 바뀝니다. 승인하지 않은 릴리스는 서버에 가지 않습니다. 목록은 백엔드가 GitHub에서 읽어 오고(5분 동안 기억), runner는 내려받은 파일의 SHA-256이 승인한 값과 같을 때만 설치합니다. 이전 릴리스를 승인하면 서버가 그 버전으로 돌아갑니다.
- **서버별 설정:** 서버가 무엇을 허용하는지는 runner 설정(`/etc/tfx-runner/config.json`)의 `maintenance`에 있습니다(`enabled`, `system_update`, `reboot`, 기본은 모두 끔). 고친 뒤 `sudo systemctl restart tfx-runner`. 다른 사람이 플랫폼 밖에서 쓰는 서버는 `enabled`만 켭니다. 그러면 runner만 바뀌고 패키지와 재부팅은 그대로입니다.
- **패키지 고정:** `system_update`를 켜기 전에 `sudo ./pin-packages.sh`로 NVIDIA 드라이버, NVIDIA Container Toolkit, Docker, containerd, runc를 고정합니다(설치할 때의 `install.sh --pin-packages`와 같음). Ubuntu가 스스로 설치하는 보안 업데이트(unattended-upgrades)도 고정한 패키지는 건드리지 않습니다. NVIDIA 커널 모듈을 Ubuntu 패키지(`linux-modules-nvidia-*`)로 받는 서버에서는 커널도 함께 고정됩니다. 이 모듈은 저장소의 최신 드라이버에 맞춰 나오므로, 드라이버만 고정하면 그 뒤에 오는 커널에는 맞는 모듈이 없고 그 커널로 부팅한 서버에서는 GPU가 보이지 않기 때문입니다. 커널 보안 업데이트는 아래 절차로 드라이버와 함께 옮깁니다.
- **상태 보기:** 같은 카드에 서버별 runner 버전, 마지막 업데이트, 지금 상태가 나옵니다.
  - '업데이트 중': 보통 몇 분 안에 끝납니다. 2시간이 넘으면 **운영 재개** 버튼이 생깁니다. 서버가 재부팅됐는지, `systemctl status tfx-runner`가 정상인지 본 뒤에 누릅니다.
  - '업데이트 실패': 업데이트 뒤의 점검(GPU 수, 드라이버, runner 버전)에 맞지 않은 것이고 사유가 함께 나옵니다. 서버를 고치고 **운영 재개**를 누르기 전에는 인스턴스를 받지 않습니다.
  - '확인 필요': 업데이트는 마쳤고 서버도 운영 중이지만 볼 일이 남은 것입니다. 대표적으로 새 커널에 지금 드라이버의 NVIDIA 모듈이 없어 재부팅을 미룬 경우이고, 아래 절차로 드라이버를 옮기면 풀립니다.
- **고정한 패키지 옮기기(드라이버, 커널, Docker):** 인스턴스가 없을 때 서버에서 손으로 합니다. 관리자 콘솔에서 서버를 **점검 모드로 전환** → `sudo ./pin-packages.sh --release` → `sudo apt-get update && sudo apt-get dist-upgrade` → 재부팅 → `nvidia-smi` 확인 → 드라이버가 바뀌었으면 `sudo systemctl stop tfx-runner`, `sudo tfx-runner calibrate --config /etc/tfx-runner/config.json`, `sudo systemctl start tfx-runner` 뒤 관리자 콘솔에서 **재보정** → `sudo ./pin-packages.sh` → **운영 재개**. 릴리스를 시험한 버전은 `pin-packages.sh` 머리말에 있습니다.
- **자동으로 하지 않는 것:** HAMi 라이브러리가 바뀌는 릴리스(runner가 설정 검사에서 거절하므로 `install.sh`로 다시 설치), 작업 이미지(9-3), 고정한 패키지.
- **기록:** 시작, 완료, 실패, 릴리스 승인이 **이벤트**에 남고, 업데이트로 보고가 끊긴 시간은 중단 기록에 원인 '자동 업데이트'로 남습니다.

## 7. 비밀 값 바꾸기

| 무엇 | 방법 | 영향 |
|---|---|---|
| 장비 토큰 | 관리자 콘솔 → GPU 서버 → 장비 토큰 재설정 | 실행 중인 인스턴스는 그대로, runner가 새 토큰으로 다시 연결 |
| `RUNNER_API_TOKEN` | `.env`를 고치고 `docker compose up -d backend` | 새로 설치하는 서버에만 영향 |
| `GATEWAY_API_TOKEN` | `.env`를 고치고 `docker compose up -d` | 몇 초 동안 SSH 새 접속, 노트북 열기 실패 |
| `JWT_SECRET` | `.env`를 고치고 `docker compose up -d backend` | 모두 로그아웃, **2단계 인증 설정이 모두 무효**(사용자가 다시 설정해야 함) |
| `DB_PASSWORD` | `docker compose exec db psql -U gpu -c "alter user gpu password '…'"` 후 `.env`를 고치고 `docker compose up -d backend` | 백엔드 재시작 동안 중단 |

## 7-1. 사람 확인(캡차)

가입할 때와 로그인을 여러 번 틀린 뒤에 사람인지 확인합니다. 방식은 `.env`의 `CAPTCHA_PROVIDER`로 정합니다.

| 값 | 동작 |
|---|---|
| `POW` (기본) | 브라우저가 1~2초 동안 작은 계산 문제를 스스로 풉니다. 사용자는 아무것도 입력하지 않고, 외부 서비스로 보내는 정보가 없습니다 |
| `OFF` | 확인하지 않습니다 |

바꾼 뒤 `docker compose up -d backend`.

**Google reCAPTCHA로 바꾸려면** (지금은 자리만 있고 만들지 않았습니다. MVP라서 정상원 결정으로 미룸, 2026-11-30)

1. Google 계정으로 reCAPTCHA 키를 만듭니다(유형: 체크박스 v2, 도메인: 콘솔과 관리자 콘솔 주소). 사이트 키와 비밀 키가 나옵니다.
2. 백엔드: `CaptchaProvider`에 `RECAPTCHA`를 더하고, `CaptchaService.verify`에서 화면이 보낸 토큰을 `https://www.google.com/recaptcha/api/siteverify`(비밀 키 + 토큰)로 확인합니다. 비밀 키는 `.env`에만 둡니다.
3. 화면: `frontend/packages/shared/src/captcha.ts`의 `solveCaptcha()` 자리에서 위젯을 띄우고 받은 토큰을 같은 `captcha` 필드로 보냅니다.
4. 웹 서버(Caddyfile)의 CSP에 `https://www.google.com/recaptcha/`와 `https://www.gstatic.com/recaptcha/`를 `script-src`와 `frame-src`에 더합니다.
5. 개인정보 동의문에 "사람 확인을 위해 브라우저 정보가 Google(국외)로 전송됨" 한 줄을 더합니다.

## 8. 비용

AWS(서울 리전): EC2 t3.small 약 19 USD, EBS gp3 20 GB 약 2 USD, 공인 IPv4(탄력적 IP) 약 4 USD, 스냅숏 약간 — 한 달 약 25 USD입니다. 관리 화면 Billing → Bills에서 확인합니다. RDS, ElastiCache, 로드 밸런서, NAT 게이트웨이처럼 비용이 큰 것은 쓰지 않습니다. 도메인은 Namecheap에서 1년마다 갱신합니다.

## 9. 장애 대응

| 증상 | 확인 | 조치 |
|---|---|---|
| GPU 서버가 '응답 없음' | 관리자 콘솔 **개요 맨 위의 끊김 알림**(언제부터, 추정 원인, 같은 때 끊긴 서버, 있던 인스턴스와 사용자, 과금 중지), 활동 기록의 '서버 오프라인' | 사용자에게는 자동 경고가 이미 보이고, 끊긴 동안은 과금하지 않으며, 10분이 지나면 인스턴스가 '연락 끊김'으로 보여 다른 서버에서 새로 시작할 수 있습니다. 알림의 **공지로 올리기**로 장애 공지를 내고, 연구실에 서버의 네트워크와 전원을 확인해 달라고 요청합니다. 서버에서 `systemctl status tfx-runner`, `journalctl -u tfx-runner`. 돌아오면 알림에 원인(네트워크, runner 재시작, 서버 재시작, 백엔드 재시작)이 채워집니다 |
| 콘솔이 열리지 않음 | `docker compose ps`, `docker compose logs web backend` | `docker compose up -d`. 인증서 문제면 Caddy 로그 |
| SSH 접속 실패 | `docker compose logs gateway gateway-sync tunnel` | 사용자의 SSH 키 등록 여부와 만료 여부(사용자 콘솔의 SSH 키 화면), 인스턴스 상태 |
| 인스턴스 시작이 "the NAS share is not mounted"로 실패 | GPU 서버에서 `findmnt /mnt/tfx-nas`, `systemctl status 'mnt-tfx\x2dnas.mount'` | NAS 공유가 마운트되지 않은 상태입니다(부팅할 때 NAS에 닿지 못한 경우). NAS를 확인한 뒤 `sudo systemctl start 'mnt-tfx\x2dnas.mount'`. Runner는 마운트가 없으면 홈을 쓰는 시작과 홈 삭제를 하지 않으므로, 마운트한 뒤 다시 시작하면 됩니다 |
| GPU 서버가 Runner 업데이트나 재시작 뒤 '응답 없음'이고 Runner 로그에 `nvml init: Driver/library version mismatch` | GPU 서버에서 `journalctl -u tfx-runner -n 20`, `nvidia-smi`(같은 오류가 나옴), `cat /proc/driver/nvidia/version`(올라와 있는 커널 모듈 버전), `/var/log/apt/history.log`(NVIDIA 패키지가 바뀐 시각) | Ubuntu의 자동 업데이트가 NVIDIA 라이브러리만 새 버전으로 바꾸고 커널 모듈은 예전 버전이 올라와 있는 상태입니다. 이미 실행 중이던 Runner는 계속 동작하다가 다음에 재시작할 때 GPU를 열지 못합니다. Runner를 이전 버전으로 되돌려도 같습니다. 서버를 재부팅하거나, GPU를 쓰는 프로그램이 없을 때 NVIDIA 커널 모듈을 내렸다가 다시 올리면 Runner가 스스로 돌아옵니다. 그 뒤 `sudo ./pin-packages.sh`로 패키지를 고정합니다(6-1의 패키지 고정) |
| 디스크 부족 | `df -h /`, `docker system df` | 오래된 이미지 정리(`docker image prune`), 오래된 백업은 7일 뒤 자동으로 지워짐 |

점검할 때는 관리자 콘솔 **공지 → 공지 작성**에서 '점검'을 고르고 시작·종료 시각을 정합니다. 사용자에게 일주일 전부터 보입니다.

공개 상태 페이지는 `https://<콘솔 주소>/status`입니다(로그인 없이 열림, 로그인 화면 아래에 링크). 최근 90일 동안 웹사이트(백엔드가 멈춘 시간)와 GPU 서버(보고 끊김)의 날마다 막대와 가동률, 지난 장애·점검 공지가 보입니다. 서버 이름은 로그인한 사용자에게만 보입니다. 배포할 때 백엔드가 다시 시작하는 30초 남짓도 웹사이트 막대에 남습니다.

### 공지 쓰는 법

| 종류 | 보이는 기간 | 언제 |
|---|---|---|
| 장애 | '해결로 표시'할 때까지, 해결 뒤 12시간은 '해결됨' | 서버 응답 없음, 접속 불가 등 지금 일어난 문제 |
| 점검 | 시작 7일 전부터 끝날 때까지(종료 시각 필수) | 계획된 작업 |
| 안내 | 시작부터 종료 시각까지(없으면 삭제할 때까지) | 학기 일정, 새 기능 |

- 공지가 없어도 GPU 서버가 응답하지 않으면 사용자에게 자동 경고("응답하는 GPU 서버가 없습니다… 홈의 파일은 보관됩니다")가 보입니다. 공지는 **무엇을 하고 있는지와 언제 다시 알릴지**를 더하는 것입니다.
- 개요의 '확인 필요'에 '응답 없는 서버 공지하기'가 나오면 누르세요. 장애 문구가 채워지고, 시작 시각은 서버가 응답을 멈춘 시각입니다.
- '영어 내용(선택)'에 영어를 넣으면 영어 화면 사용자에게 영어로 보입니다. 자주 쓰는 문구는 영어가 미리 채워져 있습니다.
- 내용에는 사용자가 할 수 있는 것과 없는 것, 파일이 안전한지, 언제 다시 알릴지를 적습니다. 해결되면 지우지 말고 **해결로 표시**하세요(기록이 남습니다).

## 9-1. 학기 운영(명단 일괄 처리와 혜택)

계정은 날짜로 끝나지 않습니다. 사람의 상태는 학과 사무실의 엑셀 명단으로 바꿉니다. 상황(졸업, 휴학, 수업)은 기능이 아니라 명단의 **이름**입니다.

| 할 일 | 어디서 |
|---|---|
| 신입생 계정 만들기 | 관리자 콘솔 → 명단 일괄 처리 → 계정 만들기. 초기 비밀번호는 줄마다(예: Google 설문지로 받은 값) 또는 모두 같게(1학년 조교가 정함). 가입 크레딧은 파일의 가입 크레딧 열(선택)에 줄마다 적으며, 빈칸인 계정에는 지급하지 않습니다. 14일 안에 첫 로그인해야 하고, 첫 로그인에서 비밀번호를 바꾸고 개인정보 수집·이용에 동의합니다. 설문 응답 시트는 올린 뒤 지웁니다 |
| 졸업, 휴학, 졸업유예·수료 | 명단 일괄 처리 → 휴면 전환. 로그인이 막히고 실행 중인 인스턴스는 중지, 파일은 남습니다 |
| 복학 | 명단 일괄 처리 → 휴면 해제 |
| 필요 없는 계정 삭제 | 관리자 콘솔 → 사용자 → 계정 선택 → 계정 삭제. 확인 창에 학번을 입력해야 삭제됩니다. 인스턴스 기록, 크레딧 내역, SSH 키, 홈의 파일이 함께 삭제되며 복구할 수 없습니다. 실행 중인 인스턴스가 있으면 먼저 중지합니다. 졸업, 휴학은 삭제하지 않고 휴면으로 전환합니다 |
| 수업, 연구과제의 크레딧 | 관리자 콘솔 → 혜택 → 새 혜택(이름, 주간 크레딧, 마지막 날) → 명단 일괄 처리 → 혜택 주기. 매주 월요일 0시(서울)에 다시 채워지고 남은 양은 넘어가지 않으며, 여럿이면 가장 큰 것 하나만 적용됩니다. 사용분은 혜택에서 먼저 나갑니다 |
| 크레딧이 없는 사용자 | 남은 크레딧(남은 주간 크레딧과 잔액의 합)이 0이면 인스턴스를 시작할 수 없고, 화면에는 관리자에게 크레딧을 요청하라는 안내와 문의처가 보입니다. 관리자 콘솔 → 크레딧 → 크레딧 지급에서 지급하면 바로 시작할 수 있습니다. 명단 일괄 처리로 계정을 만들 때 가입 크레딧 열을 빈칸으로 둔 계정은 크레딧 없이 만들어지므로, 혜택을 주거나 크레딧을 지급해야 인스턴스를 시작할 수 있습니다. 실행 중에 크레딧이 모두 소진되면 플랫폼이 그 사용자의 인스턴스를 1분 안에 자동으로 중지하며(종료 사유 “크레딧 소진”), 1시간 전에 알림으로 미리 알립니다. 홈의 파일은 남으므로 크레딧을 지급받은 뒤 같은 이름으로 다시 시작하면 이어서 쓸 수 있습니다. 잔액은 0 아래로 내려가지 않고, 사용자별 잔액은 관리자 콘솔 사용자 화면의 크레딧 열에서 확인합니다 |
| SSH 키 사용 기간 | 관리자 콘솔 → 사용자 → 아래의 **SSH 키 사용 기간**(일, 기본 60, 0이면 만료 없음). 키는 등록한 뒤 이 기간 동안만 접속에 쓰이고, 만료 7일 전과 만료일에 사용자에게 알림이 갑니다. 만료된 키는 다시 등록할 수 없으므로 사용자가 새 키를 만들어 등록합니다. 기간을 줄이면 이미 등록된 키도 새 기간에 맞춰지고, 늘려도 등록된 키는 늘어나지 않습니다. 이 기능을 배포한 날에 이미 있던 키는 그날부터 60일입니다 |
| 명단 양식 | 명단 일괄 처리의 각 탭에서 '양식 내려받기(.xlsx)' |
| 언제 무엇을 했는지 | 명단 일괄 처리 아래의 기록(줄마다의 결과, CSV) |
| 학기 사용 현황(학과 회의, 연구실 보고) | 모니터링 → 사용 현황 → '이번 학기', 연구실·혜택·사용자별, CSV, 인쇄 |
| 수업 담당자에게 받을 것 | 과목 이름과 학기, 수강 인원, 실습 일시, 수강생 명단(학번과 이름이 든 엑셀 파일), 실습 한 번에 필요한 GPU 메모리와 한 달 예상 사용 시간, 크레딧이 필요한 마지막 날. 동시에 실행할 수 있는 인스턴스 수에는 한도가 있으므로(관리자 콘솔 인스턴스 티어 화면에서 확인), 수강 인원이 그보다 많으면 조를 나누거나 차례를 정하도록 미리 알립니다 |

명단에 이름이 있으면 계정의 이름과도 맞아야 적용됩니다(다르면 건너뛰고 미리 보기에 보입니다). 관리자 계정은 일괄 처리로 바꾸지 않습니다. 한 사람만 바꿀 때는 사용자 화면에서 상태(휴면)와 사유를 고릅니다.

## 9-2. 인스턴스 티어, GPU 메모리 선택지, 실행 시간 제한

관리자 콘솔 **인스턴스 티어** 화면에서 합니다(정상원 결정, 2026-11-30).

- **인스턴스 티어**: 카드의 성능 등급입니다. 처음에는 미니(GTX 16·RTX 20), 엔트리(RTX 30), 스탠다드(RTX 40), 플러스(RTX 50), 프로(RTX A5000·A6000·6000 Ada), 헤비(A100·H100·H200)가 있습니다. 티어마다 이름, 순위, 설명, GB·시간당 요율(시연용 값), 제공 여부, **카드 모델 이름 규칙**(쉼표로 나눈 이름 일부, 예: `RTX 30`)을 고칠 수 있습니다. 받을 서버가 없는 티어는 사용자에게 흐리게 보입니다.
- **카드 모델의 티어**: 새 카드가 처음 연결되면 모델 이름이 맞는 첫 티어(순위순)에 들어갑니다. **카드 모델** 표에서 직접 정하거나 '티어 없음'(인스턴스를 놓지 않음)으로 바꿀 수 있고, '이름 규칙대로'로 되돌릴 수 있습니다.
- **GPU 메모리 선택지**: 티어마다 메뉴입니다. **공유 카드**는 정확히 그만큼의 메모리를 카드에서 나눠 받고, **카드 전체**는 메모리가 그 이상인 카드를 n장 통째로 씁니다(한 서버의 같은 모델). 카드 전체 선택지는 같은 티어의 바로 위 카드 전체 선택지보다 작은 카드에만 놓입니다(예: 엔트리 12 GB는 RTX 3060 12GB, 24 GB는 RTX 3090). 요금 = 티어 요율 × GB × 카드 수. 선택지의 메모리·종류·카드 수는 바꿀 수 없어, 다른 양은 새 선택지를 만들고 이전 것을 끕니다. 쓴 적이 없는 선택지만 지울 수 있습니다.
- **배치**: 카드마다 자리를 미리 나누지 않습니다. 같은 티어의 카드에 빈 메모리가 있으면 놓습니다. 공유 선택지는 빈 메모리가 가장 적은 카드부터 채워 카드 전체로 쓸 카드를 남깁니다. 카드 그림은 카드마다 실행 중인 인스턴스, 남은 메모리, 어떤 공유 선택지도 들어가지 않는 나머지(빗금)를 보여 줍니다.
- **실행 시간 제한**: GPU 메모리 선택지마다 정합니다. 선택지를 추가하거나 수정할 때 **제한 없음** 또는 **제한 설정**(1~720시간)을 고릅니다. 추가할 때의 기본값은 공유 카드 4시간, 카드 전체 제한 없음입니다. 제한이 있는 선택지의 인스턴스는 그 시간 동안 실행되면 자동으로 중지되고, 미리(기본 30분 전, 화면 아래 **자동 중지 전 알림**에서 변경) 사용자에게 알립니다. 홈은 그대로입니다. 제한을 바꾸면 실행 중인 인스턴스에도 1분 안에 적용됩니다. 서버의 보고가 끊긴 시간은 세지 않습니다.
- **인스턴스 설정(사용자)**: 사용자는 인스턴스 화면의 **설정**에서 메모, 자동 중지, SSH 키, 삭제 방지, JupyterLab을 바꿉니다. 설정은 인스턴스 이름마다 하나라서 다시 시작해도 이어지고, 홈을 지우면 함께 지워집니다. **자동 중지**는 사용자가 정한 실행 시간이며 선택지의 실행 시간 제한 이하로만 정할 수 있고, 둘 중 먼저 닿는 쪽에서 중지됩니다(중지 사유는 각각 `AUTO_STOP`, `TIME_LIMIT`). **삭제 방지**는 사용자가 실수로 지우는 일을 막는 설정입니다. 관리자 콘솔의 홈 삭제, 계정 삭제, 보존 기간(90일)에 따른 삭제는 막지 않습니다. 홈을 지운 인스턴스는 사용자의 인스턴스 목록에서 빠지고, 사용 기록은 남습니다. **SSH 키**는 그 인스턴스에 접속할 수 있는 키를 정하는 설정입니다. 기본은 등록한 모든 키이고, 고른 키만 허용하도록 바꾸면 실행 중에도 몇 초 안에 적용됩니다(이미 연결된 SSH 세션은 끊지 않습니다). 키 목록은 백엔드가 SSH 게이트웨이와 runner에 주므로 서버에서 따로 할 일은 없습니다. **JupyterLab**을 끄면 그 이름의 인스턴스를 다음에 시작할 때 JupyterLab을 실행하지 않습니다. 웹 브라우저의 TensorBoard는 JupyterLab을 거쳐 열리므로 함께 쓸 수 없게 됩니다(SSH 포트 포워딩으로는 쓸 수 있습니다). 실행 중에는 바꿀 수 없습니다.
- **알려진 한계(HAMi)**: 공유 카드 안에서 `nvidia-smi`와 CUDA 프로그램은 자기 몫의 메모리만 봅니다. 카드 이름, 온도, 사용률(%)은 실제 카드의 값이 보입니다. 메모리 제한은 모든 프로그램에 미리 붙는 HAMi-core 라이브러리가 하므로, 정적 링크로 드라이버를 직접 쓰는 프로그램은 피해 갈 수 있습니다(고치지 않고 알려 둠).
- **GPU 메모리 초과 종료**: HAMi의 제한은 프로그램에 미리 붙는 라이브러리가 하므로, 그 라이브러리를 읽지 않게 시작한 프로그램은 카드 전체를 쓸 수 있습니다(2026-12-04 gpu1에서 확인: 4GB 몫의 인스턴스가 6,000MiB를 잡음). 그래서 Runner가 0.1초(`monitor.interval`)마다 실제 사용량을 재고, 몫+여유분+`enforce.kill_slack_mib`(기본 512MiB)를 넘으면 인스턴스를 종료합니다(`enforce.kill_on_overage`, 기본 켬). 같은 시험에서 초과를 잡은 뒤 0.6초 안에 컨테이너가 종료됐고, 사용자에게는 종료 사유 'GPU 메모리 한도 초과'와 알림이 표시됩니다. 여유 512MiB는 정상 사용을 종료하지 않기 위한 값입니다. GPU를 여는 프로세스마다 HAMi가 세지 않는 메모리가 60~110MiB쯤 잡혀서, 몫을 다 채운 상태에서 프로세스 3개면 136MiB, 8개면 368MiB를 넘었습니다(RTX 3060, 4GB 몫). 이전 버전에서 설치한 서버의 설정 파일에는 `false`가 적혀 있으므로 `true`와 `512`로 고친 뒤 Runner를 다시 시작합니다.
- **sudo**: Runner 설정의 `session.sudo`가 `true`이고 이미지에 `tfx.sudo=1` 라벨이 있으면 사용자가 인스턴스 안에서 `sudo`를 사용할 수 있습니다(예: `sudo apt install <패키지>`). 컨테이너는 root로 시작해 진입점이 사용자로 전환하며, root에는 패키지 설치에 필요한 권한만 있습니다. 마운트, 커널 모듈, 네트워크 설정, 장치 파일 생성은 할 수 없습니다. HAMi 라이브러리와 `/etc/ld.so.preload`는 읽기 전용 마운트이므로 root도 삭제하거나 덮어쓰거나 이름을 바꿀 수 없습니다. 라벨이 없는 이전 이미지와 `session.sudo`가 꺼진 서버에서는 이전과 같이 사용자 권한으로만 실행합니다.
- **시스템 변경 내용 보존**: sudo로 설치한 패키지와 홈 밖에서 바꾼 파일은 인스턴스를 중지해도 남습니다. Runner가 중지할 때 바뀐 것만 모아 NAS(`<NAS 폴더>/system/<인스턴스 SSH 이름>/`)에 저장하고, 같은 이름의 인스턴스를 다시 시작할 때 넣습니다. 다른 GPU 서버에서 시작해도 같습니다. 저장이 끝난 뒤에 중지로 처리하므로 설치한 것이 많으면 '중지 중' 상태가 길어집니다(패키지 몇 개는 수 초에서 20초, 1GB는 2분 안팎이고 NAS 속도에 따라 다름). 이미지를 바꿔 시작하면 저장한 것을 넣지 않고 이미지 그대로 시작합니다. 홈을 삭제하면 함께 삭제됩니다. `/tmp`, `/run`, `/var/log`와 apt 목록·캐시는 저장하지 않으므로 다시 시작한 뒤 `apt install` 전에 `sudo apt update`가 필요합니다. 서버 설정은 `session.keep_system`(기본 켬), `session.keep_system_mib`, `storage.system_cache_free_gib`입니다. 사용자는 인스턴스 화면의 설정 '시스템 디스크'에서 저장된 크기와 시각을 확인합니다. 여기서 '초기화'를 누르면 다음에 시작할 때 저장한 것을 지우고 이미지 그대로 시작하며, 시작하기 전까지는 취소할 수 있습니다. 한도를 넘었거나 GPU 서버에서 저장하지 못한 경우에는 인스턴스 화면에 안내가 표시되고, 다음에 시작할 때 그 전에 저장한 것이 쓰입니다.
- **시스템 영역 상한**: sudo로 설치하거나 홈 밖에 기록한 파일은 GPU 서버의 디스크에 저장됩니다. Runner가 30초(`monitor.system_interval`)마다 크기를 확인하고 `session.system_mib`(기본 20GB)를 넘으면 인스턴스를 중지하며, 사용자에게는 종료 사유 '시스템 디스크 한도 초과'로 표시됩니다. 이렇게 중지된 인스턴스의 변경 내용은 저장하지 않고, 다음에 시작하면 그 전에 저장한 상태로 시작합니다. 상한은 저장한 것을 포함한 전체 크기에 적용됩니다.

## 9-3. 소프트웨어 이미지

사용자는 인스턴스 생성 화면에서 운영 체제와 기본 패키지 포함 여부를 선택합니다. 아무것도 바꾸지 않으면 기본 이미지(Ubuntu 24.04, 기본 패키지 포함)로 시작하므로 처음 쓰는 사람은 선택하지 않아도 됩니다.

| 종류 | 들어 있는 것 | 접속 방법 |
|---|---|---|
| 기본 패키지 포함 | Python, PyTorch(CUDA), JupyterLab, TensorBoard, NumPy, CUDA 컴파일러(`nvcc`) | SSH, VS Code, 웹 브라우저(JupyterLab) |
| 운영 체제만 | Python | SSH, VS Code |

두 종류 모두 `git`, `git-lfs`, `tmux`, `vim`, `htop`, `nvtop`, `curl`, `wget`, `rsync`, `zip`, `jq`, `tree`, `ncdu`, 컴파일러(`gcc`, `g++`, `make`, `cmake`)와 OpenCV 같은 패키지가 요구하는 `libGL`을 포함합니다. 목록은 `runner/deploy/image/tfx-tools.sh` 한 곳에 있고 두 Dockerfile이 이 스크립트를 실행합니다. 기본 패키지 포함 이미지에는 NVIDIA 저장소의 `cuda-minimal-build`(컴파일러와 헤더)를 추가했으므로 CUDA 확장 모듈을 빌드할 수 있습니다. CUDA 도구 전체가 들어 있는 PyTorch `devel` 이미지는 20GB가 넘어 사용하지 않습니다.

운영 체제는 Ubuntu 24.04, Ubuntu 22.04, Debian 12, Red Hat UBI 9를 제공합니다. Red Hat Enterprise Linux는 구독이 있어야 쓸 수 있으므로, 재배포가 허용된 UBI(Universal Base Image)에 UBI 저장소의 패키지만 추가해 만듭니다. 다른 저장소의 RHEL 패키지를 넣으면 재배포 조건에서 벗어납니다. 그래서 Red Hat UBI 9 이미지에는 UBI 저장소에 없는 `tmux`, `htop`, `nvtop`, `tree`, `ncdu`가 없습니다.

이미지를 추가하는 순서는 다음과 같습니다.

1. 이미지를 만듭니다. 기본 이미지는 `runner/deploy/image/Dockerfile`로 만들고, 나머지는 `runner/deploy/image/os/Dockerfile`에 `--build-arg BASE=<배포판 이미지>`와 `--build-arg PACKAGES=none`(운영 체제만) 또는 `PACKAGES=ml`(기본 패키지 포함)을 주어 만듭니다.
2. 인스턴스를 실행할 GPU 서버마다 이미지를 옮깁니다. 레지스트리가 없어도 `docker save <이미지> | gzip -1 | ssh <서버> 'gunzip | docker load'`로 옮길 수 있습니다. 기본 패키지 포함 이미지는 한 개에 약 7GB이므로 서버의 디스크 여유를 먼저 확인합니다.
3. GPU 서버에서 `docker image inspect --format '{{index .RepoDigests 0}}' <이미지>`로 주소(`<이름>@sha256:<다이제스트>`)를 확인해 `/etc/tfx-runner/config.json`의 `images`에 추가하고, `sudo systemctl restart tfx-runner`로 runner를 다시 시작합니다.
4. 관리자 콘솔 **이미지** → 이미지 추가에서 같은 주소를 넣고 운영 체제 계열, 표시 이름, 기본 패키지 포함 여부, 보정에 쓸 이미지를 정합니다.

보정은 이미지 안에서 PyTorch로 측정하므로 기본 패키지 포함 이미지 하나에서만 합니다. 보정 결과는 이미지의 주소(다이제스트)별로 저장되며, 지금은 '숨김' 상태로 등록된 `PyTorch 2.13 + JupyterLab (build 4, calibrated)`에 있습니다. 기본 이미지를 포함한 나머지 이미지는 이미지 화면의 **보정**에서 이 이미지를 선택해 그 결과를 함께 씁니다. 같은 그래픽카드와 같은 드라이버에서는 PyTorch와 CUDA 라이브러리가 같으면 배포판이 달라도 측정값이 같기 때문입니다. `images`에 없는 이미지나 보정 결과가 없는 이미지의 인스턴스는 그 서버에 배치되지 않으므로, 이미지를 추가한 뒤에는 서버마다 인스턴스를 한 번 시작해 확인합니다. 기본 패키지 포함 이미지는 SSH 접속과 PyTorch가 정상이어도 JupyterLab이 열리지 않을 수 있으므로, 인스턴스 화면의 **JupyterLab 열기**까지 눌러 확인합니다.

기본 이미지를 새로 만든 이미지로 교체하면 주소가 달라져 새 이미지에는 보정 결과가 없습니다. PyTorch와 CUDA 라이브러리가 달라지지 않았다면 다시 측정하지 않고, 이미지 화면에서 기본 이미지의 주소를 새 주소로 바꾼 다음 이전 주소를 '숨김' 상태의 이미지로 따로 등록하여 기본 이미지와 나머지 이미지의 **보정**을 그 이미지로 지정합니다. 2026-12-03에 JupyterLab이 열리지 않던 기본 이미지를 이 방법으로 교체했으며, 위의 숨김 이미지가 그때 교체된 이전 이미지입니다. PyTorch나 CUDA 버전이 달라졌다면 이전 측정값을 쓸 수 없으므로 새 이미지로 다시 측정해야 합니다.

## 10. 쉬었다가 다시 시작하기

쉬기 전에(오래 쉴 때):

1. 마지막 릴리스를 만들고 그 버전으로 배포합니다(3, 4).
2. `sudo ./backup.sh`로 마지막 덤프를 만들고 NAS 사본이 생겼는지 확인합니다.
3. AWS 콘솔에서 EC2 루트 볼륨의 스냅숏을 만듭니다(이름에 날짜).
4. 사용자 콘솔에 공지를 올립니다(안내, 언제까지 쉬는지).
4-1. 관리자의 2단계 로그인을 필수로 켭니다: `.env`의 `REQUIRE_2FA_FOR_ADMINS=true` 후 `docker compose up -d backend`(정상원 결정, 2026-11-30. 시험하는 동안은 꺼 둠). 그다음 관리자 로그인에서 인증 앱을 설정해야 관리자 콘솔을 쓸 수 있습니다. 자동 시험용 관리자 계정(`tfadmin`)은 인증 앱을 설정하거나 비활성화합니다.
5. EC2를 **중지**하거나(디스크와 탄력적 IP 비용만, 한 달 몇 달러) **종료**합니다(스냅숏과 덤프만 남김). 어느 쪽인지는 TF장이 정합니다.

다시 시작할 때:

- **중지했던 경우**: EC2를 시작하면 Compose 서비스가 `restart: unless-stopped`로 함께 뜹니다. `docker compose ps`로 확인하고, 필요하면 새 릴리스로 `deploy.sh`.
- **종료했던 경우**: 스냅숏으로 볼륨을 만들어 새 EC2(t3.small, Ubuntu)에 붙이거나, 새 EC2에 Docker와 Compose 플러그인을 설치하고 저장소의 `deploy/`를 `/opt/caps-gpu`에 복사한 뒤 `.env`와 `secrets/`를 새로 만들고(2), `docker compose up -d db` → `restore.sh`로 마지막 덤프 복원 → `deploy.sh <버전>`. 탄력적 IP를 붙이고 Namecheap의 DNS가 그 IP를 가리키는지 확인합니다.
- GPU 서버는 runner가 다시 연결합니다. 서버가 바뀌었으면 6을 다시 합니다. 오래 쉬면 작업 이미지와 드라이버가 바뀌었을 수 있으므로 관리자 콘솔에서 **재보정**을 합니다.
