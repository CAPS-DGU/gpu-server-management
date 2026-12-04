# tfx-runner

각 GPU 노드에 상주하는 데몬입니다. 하나의 물리 GPU를 여러 사용자에게 VRAM 상한을 걸어 나눠 주는 플랫폼에서, 노드 쪽을 맡습니다. 중앙 서버(AWS EC2)는 사용자와 요청을 관리하고 어느 노드·장치에 넣을지 고르며, runner는 그 노드에서 받을지 최종 판단하고 컨테이너를 실행·감시·정리합니다.

GPU 분할 자체는 CUDA 호출을 사용자 공간에서 가로채는 HAMi-core(`libvgpu.so`)가 하고, Kubernetes 없이 Docker만으로 구성합니다.

```
EC2 (중앙)  ◀── HTTPS 폴링 ──  runner ──▶ docker (세션 컨테이너, HAMi 주입)
            ◀── ssh -N -R ──    │
                                 ├─ NVML 0.1초 감시 (호스트 기준)
                                 └─ NAS(SMB) 마운트를 세션에 bind
```

## 설계와 그 이유

### 노드가 먼저 연결을 연다

학교 망은 바깥에서 들어오는 연결을 막습니다. 그래서 중앙이 노드에 접속하는 것이 아니라, 노드가 중앙(EC2)으로 먼저 연결을 엽니다.

- **요청 전달:** runner가 HTTPS로 중앙에 주기적으로 접속해 생성·종료 요청을 가져오고 결과를 보고합니다. 같은 요청을 두 번 실행하지 않도록 요청 ID로 멱등 처리합니다.
- **사용자 접속:** 세션이 시작되면 runner가 그 컨테이너 전용 역방향 SSH 터널(`ssh -N -R`)을 EC2로 엽니다. 끊기면 다시 연결하고, 세션이 끝나면 재연결을 멈추고 터널을 닫습니다. 터널 하나를 여럿이 같이 쓰면 한 사용자의 대용량 전송이 다른 사용자의 터미널 응답을 늦추므로, 컨테이너마다 터널을 따로 둡니다.
- **학습 데이터:** EC2나 터널을 거치지 않고, 노드가 NAS를 SMB로 직접 마운트해 읽습니다.

노드 사이의 직접 통신은 전제하지 않습니다. 각 노드의 runner는 중앙으로만 연결합니다.

### 중앙은 배치, runner는 최종 수용

중앙이 어느 장치에 넣을지 고르고, runner가 자기 원장을 기준으로 마지막 판단을 합니다.

> 백엔드의 Runner 연동 API에서는 백엔드가 카드별 티어 자리를 관리하고, 장비마다 도는 runner가 자기 장비 카드의 빈 자리를 골라 선점합니다. runner가 마지막 판단을 한다는 점은 같습니다. 지금 구현은 중앙이 장치를 지정하는 임시 프로토콜(`docs/central-api.md`)을 쓰며, 백엔드 API로 바꾸는 계획은 `docs/backend-integration.md`에 있습니다.

| 구분 | 중앙 (EC2) | runner (각 노드) |
| --- | --- | --- |
| 담당 | 사용자, 요청, 노드·장치 선택, 과금 | 장치별 원장, 컨테이너 수명, 감시, 강제 |
| 수용 | 노드가 보고한 상태로 판단 | 원장에 안 들어가면 **거절할 권한**을 가짐 |
| 상태의 근거 | runner가 보낸 스냅샷 | docker 라벨, NVML, boot_id |

원장이 실제 GPU 가까이(노드)에 있어야, 네트워크가 끊겨 중앙의 상태가 낡아도 과할당이 생기지 않습니다.

### 풀의 단위는 UUID로 식별하는 장치

상한과 VRAM 차감이 GPU마다 독립적이므로, 노드가 아니라 장치마다 남은 용량을 계산합니다. 장치는 index가 아니라 **UUID**로 식별합니다. 재부팅 뒤 장치 순서가 바뀌어도 원장이 어긋나지 않게 하기 위해서입니다. 같은 모델의 카드는 보정값을 공유합니다.

몫 하나에 드는 고정 비용(컨텍스트 차감량, 워밍업 뒤 손실, 물리 초과분)은 카드마다 다르고 VRAM 용량과는 무관합니다. 그래서 노드를 등록할 때 보정이 필요합니다(아래 `calibrate`). 원장 계산 규칙은 이렇습니다.

- **차감(debit):** `max(설정값 + 여유분, 실측 물리 사용량)`. 몫을 넘긴 컨테이너가 있는 장치에는 새 사용자를 넣지 않습니다.
- **여유분:** `max(64, 32단위로 올린 (초과분 + 32))`.
- **사용자에게 보여 주는 양:** 설정값이 아니라 `설정값 − 워밍업 뒤 손실`.
- **노드 수용 상한:** `min(VRAM 등급 인원, floor((유휴 RAM − 0.5GB) ÷ 1.2GB))`.

runner가 띄우지 않은 GPU 프로세스(소유 연구실의 작업 등)는 NVML로 보고 그만큼을 풀에서 뺍니다. 기본 정책은 "외부 프로세스가 보이면 그 장치에 신규 배정 중지"입니다(`external_policy`로 바꿀 수 있고, 데스크톱 컴포지터처럼 늘 떠 있는 프로세스는 `ignore_processes`로 뺍니다).

### 컨테이너 규격은 코드에 고정한다

상한이 의미를 가지려면 사용자가 바꿀 수 없어야 하는 항목들이 있습니다. 이들은 설정 파일로 끌 수 없게 `internal/spec`에 고정했습니다.

| 항목 | 규칙 |
| --- | --- |
| 장치 노출 | 배정한 장치만 `--gpus device=<UUID>`로 보이게. 보이는 모든 장치에 상한을 명시 |
| 메모리 상한 | 공통값 `CUDA_DEVICE_MEMORY_LIMIT` + 보이는 장치마다 `_<i>`. 공통값은 최솟값으로 둬, 순번 하나를 빠뜨려도 무제한이 되지 않게 |
| 라이브러리 주입 | `libvgpu.so`와 `/etc/ld.so.preload`를 읽기 전용 마운트. 시작 시 sha256 확인. `LD_PRELOAD`는 쓰지 않음(사용자가 지울 수 있으므로) |
| 권한 | 비루트 uid, `--cap-drop ALL`, `no-new-privileges`, 읽기 전용 루트 |
| 금지 환경변수 | 상한을 무력화할 수 있는 변수(`LD_PRELOAD`, `CUDA_DEVICE_*`, `CUDA_MODULE_LOADING`, `PYTORCH_CUDA_ALLOC_CONF` 등)는 요청 단계에서 거절 |
| 홈 | 사용자 uid로 소유권을 바꾼 호스트 디렉터리를 bind. 실행 가능해야 하므로 noexec tmpfs를 쓰지 않음 |
| 마운트 | `--mount type=bind`만 사용. `-v`는 없는 경로를 root 소유 빈 디렉터리로 만듦 |
| 두 장 작업 | 같은 노드, `MASTER_ADDR=127.0.0.1`. 두 장 세션은 그 장치들을 독점 |
| 이미지 | 레지스트리 digest(`repo@sha256:…`)로만 실행 |

### 상태는 거의 두지 않고 다시 만든다

runner는 로컬에 요청 ID, 미전달 결과·이벤트, 마지막 heartbeat, 세션 과금 적분만 남깁니다(원자적 쓰기 JSON 파일 하나). 나머지 상태는 재시작할 때 docker 라벨과 boot_id에서 다시 만듭니다.

| 상황 | runner의 동작 |
| --- | --- |
| runner 재시작·교체 | 컨테이너는 살려 둔 채 인수해 차감하고, 종료된 것은 분류·정리. 터널도 다시 연결 |
| 정전 뒤 부팅 | boot_id가 바뀌었으면 `node_reboot`로 분류. 종료 시각은 Docker 기록이 아니라 마지막 heartbeat |
| 중앙과 연결 끊김 | 실행 중인 세션은 그대로 두고 신규 수용만 중지. 다시 연결되면 전체 스냅샷을 보냄 |
| 사용자 터널 끊김 | 학습은 유지하고 터널만 다시 연결 |
| 드라이버·이미지 변경 감지 | 그 장치를 drain하고 재보정 대기 |

### 감시와 강제는 호스트에서

VRAM 상한은 HAMi-core가 각 프로세스의 환경변수와 공유 파일에서 읽습니다. 컨테이너 안에서 명령을 실행할 수 있는 사용자(SSH, Jupyter를 받은 interactive 세션)는 이 값을 바꿔 상한을 넘길 수 있고, 커널 코드 적재나 CUDA 스택 한도 확대처럼 할당 API를 거치지 않아 HAMi가 못 보는 경로로도 몫 바깥의 물리 메모리를 잡을 수 있습니다. 그래서 interactive 세션에서 실제 상한을 지키는 것은 호스트 쪽 감시입니다.

- **측정:** 호스트 NVML을 0.1초 간격으로 읽고, cgroup 경로로 컨테이너에 대응합니다. 이 값이 과금의 근거입니다.
- **경고:** 몫의 90 %, 97 %에서 경고하고 증가 속도로 남은 시간을 추정합니다.
- **물리 초과:** 몫+여유분을 넘으면 초과로 표시하고 그 장치의 신규 배정을 멈춥니다. 여기에 `enforce.kill_slack_mib`(기본 512MiB)까지 넘으면 세션을 즉시 SIGKILL합니다(`enforce.kill_on_overage`, 기본 켬). HAMi 라이브러리 없이 시작한 프로그램은 카드 전체를 쓸 수 있고 이것을 막는 장치는 이 종료뿐입니다. 여유를 두는 까닭은 GPU를 여는 프로세스마다 HAMi가 세지 않는 메모리가 조금씩 잡히기 때문입니다(측정값은 `docs/operations.md`).
- **Xid:** 커널 Xid가 나오면 그 장치를 drain합니다.

연산 제한(`CUDA_DEVICE_SM_LIMIT`)은 기본으로 걸지 않고, 소유 연구실 작업을 앞세우는 경합 상황에만 씁니다.

## 왜 Go인가

노드 계층의 핵심은 NVML(GPU 상태·프로세스별 메모리), Docker, SSH 터널을 다루는 것입니다. Go를 고른 이유는:

- **단일 실행 파일.** 소유자가 따로 있는 장비에도 설치하고 되돌려야 하므로, 의존성 없이 파일 하나로 배포·제거되는 것이 유리합니다.
- **NVIDIA 공식 `go-nvml`.** 호스트 NVML을 직접 읽어 장치·프로세스별 물리 메모리와 Xid 이벤트를 얻습니다. 유일한 외부 의존성입니다.
- **Docker는 SDK 대신 Engine API를 유닉스 소켓으로 직접 호출**해(필요한 10여 개 엔드포인트만) 바이너리를 작게 유지합니다.

## 명령

```
tfx-runner run           노드 데몬 실행 (systemd가 띄움)
tfx-runner calibrate     카드 상수를 재서 프로필에 저장 (데몬 정지 상태에서)
tfx-runner smoke         커널만 바뀐 뒤의 짧은 확인 (데몬 정지 상태에서)
tfx-runner devices       NVML이 보는 장치와 프로세스를 출력
tfx-runner status        로컬 상태, 프로필, 미전달 보고를 출력
tfx-runner check-config  설정 파일 검증
```

- **`run`** — 상주 데몬입니다. 중앙에 폴링하고, 세션 컨테이너를 실행·감시·정리하며, 터널과 전송 제한을 관리합니다. 시작할 때 docker 라벨과 boot_id로 기존 세션을 인수합니다.
- **`calibrate`** — 노드를 풀에 넣기 전에 한 번 돌립니다. 작업 이미지로 상한을 건 프로브 컨테이너를 장치마다 띄우고, 호스트에서 물리 사용량을 재서 그 카드의 고정 비용(차감량, 손실, 초과분, 여유분, 등급)을 구해 프로필에 저장합니다. 결과는 `(카드 모델, 드라이버, 작업 이미지 digest)`를 키로 저장하고, 같은 모델 카드는 공유합니다. 카드 모델당 1~2분이면 끝납니다. 데몬과는 파일 잠금으로 동시에 돌지 않습니다(돌아가는 세션은 그대로 유지).
- **`smoke`** — 드라이버는 그대로이고 커널만 바뀐 경우, 전체 재보정 대신 2 GiB 몫으로 상한 적용·OOM 뒤 연산·유휴값만 짧게 확인합니다. runner는 커널이 바뀐 장치를 drain하고 이 확인을 통과하면 다시 엽니다.
- **`devices` / `status` / `check-config`** — 운영·점검용. 설치를 바꾸지 않습니다.

## 빌드

```sh
make test        # 단위·통합 테스트 (가짜 Docker/NVML/central)
make race        # 경합 검사
make build       # bin/tfx-runner, bin/tfx-fakecentral (빌드 PC용)
make dist        # dist/tfx-runner: 오래된 glibc 기준 노드 배포용 (Docker 필요)
```

`go-nvml`이 cgo라 빌드에 gcc가 필요합니다. 실행할 때는 `libnvidia-ml.so.1`을 동적으로 엽니다. `cmd/tfx-fakecentral`은 중앙 서버가 아직 없을 때 쓰는 개발용 대역 서버입니다(자체 서명 TLS, 같은 sync API).

## 노드 설치

준비물:

1. Docker와 NVIDIA Container Toolkit. nvidia 런타임은 등록하지 않고 훅만으로 `--gpus`를 씁니다.
2. HAMi-core로 빌드한 `libvgpu.so`(설정의 `hami.sha256`과 일치해야 함).
3. NAS를 쓰는 노드는 SMB 마운트. 사용자 uid로 쓸 수 있게 옵션을 맞춥니다.
4. EC2의 노드 전용 계정, 터널 키, EC2 호스트 키, 노드 토큰.

```sh
make dist
ssh node mkdir -p /tmp/tfx && scp dist/* libvgpu.so config.json node:/tmp/tfx/
ssh node 'cd /tmp/tfx && sudo ./install.sh --binary tfx-runner --libvgpu libvgpu.so --config config.json'
ssh node 'sudo tfx-runner calibrate --config /etc/tfx-runner/config.json'
ssh node 'sudo systemctl enable --now tfx-runner'
```

`install.sh`는 무엇이든 바꾸기 전에 패키지·그룹·서비스·네트워크·방화벽·tc 상태를 스냅샷으로 저장하고, 바꾼 파일을 매니페스트에 남깁니다. `uninstall.sh`는 매니페스트대로 되돌리고, 세션 컨테이너가 남아 있으면 `--purge` 없이는 멈춥니다. sshd, 사용자, 그룹, 패키지, 방화벽은 건드리지 않습니다. 소유자가 따로 있는 장비에 설치하고 되돌릴 수 있게 하기 위해서입니다.

### 패키지 고정

Ubuntu는 보안 업데이트를 스스로 설치합니다(unattended-upgrades). 인스턴스가 실행 중일 때 NVIDIA 드라이버가 바뀌면 그 인스턴스는 재부팅 전까지 GPU를 쓰지 못하고, Docker가 바뀌면 데몬이 다시 시작하면서 인스턴스가 모두 끝납니다. 카드 상수도 드라이버 버전 하나로 측정한 값입니다. 그래서 `install.sh --pin-packages`(설치한 뒤에는 `sudo ./pin-packages.sh`)는 NVIDIA 드라이버, NVIDIA Container Toolkit, Docker, containerd, runc를 설치된 버전에 고정합니다(`apt-mark hold`). 고정한 목록은 `/var/lib/tfx-runner-install/held-packages`에 남고 `uninstall.sh`나 `pin-packages.sh --release`가 풉니다.

NVIDIA 커널 모듈을 Ubuntu 패키지(`linux-modules-nvidia-*`)로 받는 장비에서는 커널의 메타 패키지(`linux-generic`, `linux-image-generic` 등)도 함께 고정합니다. 이 모듈은 저장소의 최신 드라이버에 맞춰 빌드되므로, 드라이버만 고정하면 그 뒤에 오는 커널에는 고정한 드라이버의 모듈이 없고, 그 커널로 부팅한 장비에서는 GPU가 보이지 않습니다. 모듈을 DKMS로 빌드하는 장비에서는 새 커널마다 모듈이 다시 빌드되므로 커널을 고정하지 않습니다.

고정은 선택 사항입니다. 소유자가 패키지를 직접 관리하는 장비에서는 소유자와 정한 뒤에 켭니다. 고정한 패키지를 새 버전으로 옮기는 절차는 `docs/operations.md` 6-1에 있습니다.

### 자동 업데이트

설정의 `maintenance`로 켭니다. 기본은 모두 꺼져 있습니다.

| 값 | 뜻 |
|---|---|
| `enabled` | 관리자가 승인한 릴리스의 runner로 스스로 바꿉니다 |
| `system_update` | 시스템의 보안 업데이트도 적용합니다(`unattended-upgrade`). 패키지를 고정한 뒤에 켭니다 |
| `reboot` | 업데이트가 재부팅을 요구하면 재부팅합니다. 플랫폼 밖에서 다른 사람이 쓰는 장비에서는 끕니다 |

runner는 장비에 인스턴스가 없고(시스템 업데이트는 플랫폼 밖의 GPU 프로세스도 없어야 함), 마지막 시스템 업데이트 뒤 백엔드가 알려 준 간격이 지났거나 승인한 릴리스가 지금 버전과 다르면 백엔드에 허락을 구합니다. 마지막 시스템 업데이트 시각은 장비가 상태 디렉터리의 `system-updated`에 기억하고, runner만 바꾼 작업은 세지 않습니다. 허락한 뒤로 백엔드는 그 장비에 인스턴스를 배치하지 않습니다. 순서는 다음과 같습니다.

1. 승인한 릴리스의 설치 묶음을 내려받아 SHA-256을 승인한 값과 비교하고, 그 안의 runner가 승인한 버전인지와 이 장비의 설정 파일을 받아들이는지(`check-config`) 확인합니다. 하나라도 틀리면 아무것도 바꾸지 않고 그만둡니다.
2. 시스템 업데이트를 할 차례이면 `apt-get update`와 `unattended-upgrade`를 별도의 systemd 단위(`tfx-runner-update-list`, `tfx-runner-update-packages`)로 실행합니다. runner를 멈춰도 dpkg가 도중에 끊기지 않게 하기 위해서입니다. Ubuntu의 매일 실행(`apt-daily`, `apt-daily-upgrade`)이나 앞선 실행이 돌고 있으면 끝날 때까지 기다립니다. 고정한 패키지는 그대로입니다.
   - Ubuntu는 패키지를 설치한 뒤 바뀐 라이브러리를 쓰는 서비스를 다시 시작합니다(needrestart). 작업 도중에 runner가 다시 시작되면 작업이 끊기므로, 실행하는 동안만 `/etc/needrestart/conf.d/tfx-runner.conf`로 runner를 그 대상에서 빼고, 바뀐 라이브러리를 runner가 쓰고 있으면 작업 끝에 runner가 스스로 다시 시작합니다.
3. runner 파일을 바꿉니다(이전 파일은 `tfx-runner.prev`).
4. 재부팅이 필요하고 허용되어 있으면, 다음에 부팅할 커널에 지금 드라이버와 같은 버전의 NVIDIA 모듈이 있는지 확인한 뒤 재부팅합니다. 없으면 재부팅하지 않고 그 사실을 보고합니다(관리자 콘솔의 '확인 필요').
5. 다시 시작한 runner가 GPU 수, 드라이버, 자기 버전을 업데이트 전과 비교해 보고합니다. 맞지 않으면 관리자가 운영을 재개할 때까지 그 장비는 인스턴스를 받지 않습니다.

HAMi 라이브러리가 바뀌는 릴리스는 1의 `check-config`에서 걸리므로 자동으로 넘어가지 않습니다. `install.sh`로 다시 설치합니다. 작업 이미지는 자동 업데이트의 대상이 아닙니다.

## 작업 이미지 규약

- 레지스트리 digest로만 실행합니다. 설정의 `images`가 허용 목록입니다.
- interactive 세션: 비루트 uid로 sshd를 `$TFX_SSH_PORT`에서 띄우고 `AuthorizedKeysFile /etc/tfx/authorized_keys`를 씁니다. 루트 파일 시스템이 읽기 전용이므로 호스트 키와 pid 파일은 `/run`(tmpfs)이나 `$HOME`에 둡니다. 예시 이미지는 `deploy/image/`에 있습니다.
- PyTorch 할당자는 기본값으로 고정합니다(비동기 할당자를 켜면 HAMi가 스트림 캡처에서 장치 번호를 잘못 계산해 CUDA 그래프 캡처가 실패).
- `python3`와 `torch`가 있어야 `calibrate`/`smoke` 프로브가 돕니다.
- CPU 전용 작업에는 별도 이미지가 필요합니다. `/etc/ld.so.preload`가 있는 컨테이너는 GPU 라이브러리 없이 시작하지 못합니다.

## 개발팀과 맞출 것

- 백엔드 Runner 연동 API에 맞추기: `docs/backend-integration.md`(runner가 API를 쓰는 방법, 백엔드에 필요한 변경, 연산 상한·홈 디렉터리·접속 경로처럼 함께 정할 것).
- NAS 쓰기 권한과 SMB 마운트 옵션(uid 대응).
- 노드에서 EC2로 TCP 443이 되는지(실제 EC2 주소로 확인). 막혀 있으면 `central.control_forward`로 요청 경로를 SSH 터널 안에 넣을 수 있습니다.
