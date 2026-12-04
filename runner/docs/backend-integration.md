# 백엔드 Runner 연동 API와 runner

검토한 백엔드는 `feature/backend`의 `77416cb`입니다. 백엔드의 Runner 연동 API 5개(`/internal/runner/**`)는 경로, 인증, 본문 검증까지 만들어져 있고 처리는 아직 없습니다(`501`). 이 문서는 두 가지를 정리합니다.

- runner가 이 API를 언제, 어떤 값으로 호출하는지
- 장비마다 runner가 돌려면 백엔드에서 무엇이 바뀌어야 하는지

## runner의 위치

runner는 GPU 장비마다 하나씩 상주합니다. 그 장비의 GPU에 대한 HAMi 요청을 받아 실제로 배당하고, 호스트 NVML로 감시합니다. 장비마다 두는 이유는 세 가지입니다.

- 학교 망은 바깥에서 들어오는 연결을 막습니다. 그래서 장비가 먼저 EC2로 연결을 열어야 합니다.
- 장비들이 서로 다른 네트워크 영역에 있습니다. 한곳에서 모든 장비에 직접 닿을 수 없습니다.
- 카드별 원장과 물리 사용량 감시는 GPU 옆에 있어야 합니다. 그래야 중앙과 연결이 끊겨도 과할당이 생기지 않고, 정전, Xid, 소유 연구실의 GPU 사용 같은 장비 안의 사건을 바로 알 수 있습니다.

백엔드의 계산식은 runner와 같습니다. 메모리 제한값은 `가용 크기 + 손실`, 자리 하나의 필요량은 `가용 크기 + 손실 + 여유분`입니다. runner는 여기에 더해 물리 사용량, 외부 프로세스, Xid를 보고 카드마다 최종 판단을 합니다.

## runner가 지금 API를 쓰는 방법

### connect — runner가 시작할 때마다

| 필드 | 값 |
| --- | --- |
| `machineId` | `/etc/machine-id` |
| `hostname`, `address` | 호스트 이름, 기본 경로의 교내 주소 |
| `driverVersion`, `gpus[]` | NVML (번호, UUID, 모델, 전체 메모리) |
| `cpuCores`, `ramMib`, `diskGb` | `/proc`, `df` |

응답의 `nodeId`를 이후의 모든 보고에 씁니다. 같은 `machineId`는 같은 장비로 이어지므로 매번 보내도 됩니다.

### heartbeat — 5초마다

`nodes`에 자기 장비 항목 하나만 보냅니다.

### calibration — 장비가 `PENDING`일 때

sync에서 자기 장비가 `PENDING`이면 runner가 측정을 돌리고 결과를 보냅니다. 활성 인스턴스가 있는 장비는 백엔드가 재측정을 막으므로(`409 NODE_NOT_EMPTY`), `PENDING`이면 카드에 runner의 인스턴스가 없습니다. 소유 연구실의 프로세스처럼 다른 프로세스가 카드를 쓰고 있으면 `success: false`로 보고합니다.

| 필드 | runner 값 |
| --- | --- |
| `gpus[].poolMib` | 유휴 상태에서 잰 여유량 |
| `gpus[].contextMib` | HAMi가 몫에서 미리 빼는 컨텍스트 차감량 |
| `gpus[].lossMib` | cuBLAS·cuDNN 워밍업 뒤의 손실(설정값 − 사용 가능량) |
| `gpus[].overshootMib` | 물리 정점 − 설정값 |
| `recommendedMaxInstances` | `floor((유휴 MemAvailable − 0.5GB) ÷ 1.2GB)`. 작업 하나가 호스트 RAM을 1.0~1.2GB 썼고, 0.5GB는 호스트 몫으로 남김 |
| `driverVersion`, `cpuCores`, `ramMib`, `diskGb`, `durationSec` | NVML, `/proc`, `df`, 측정에 걸린 시간 |

### sync — 2초마다

| 쓰는 값 | 용도 |
| --- | --- |
| 자기 장비의 `status`, `maxInstances`, `gpus[].tiers` | 배치 가능 여부, 카드별 티어 자리 수 |
| `instances[]`의 `desired`, `stopReason` | 띄우거나 멈출 인스턴스, 멈출 때 보고할 사유 |
| `spec.image`, `spec.vramLimitMib`, `spec.computeLimitPct`, `spec.env` | 컨테이너를 만들거나 다시 만들 때의 값 |
| `spec.sshUsername`, `sshPublicKeys`, `tools` | 접속 계정, 키, 웹 도구 스위치. 실행 중 바뀌면 반영 |
| `gpuModels[]`, `smallerToleranceMib` | 손실, 여유분, 자리 계산의 허용치 |
| `images[]` | 장비마다 미리 받아 둘 이미지 |

### instances/{instanceId}/status — 상태가 바뀔 때

| 보고 | 보내는 때 | 내용 |
| --- | --- | --- |
| `PROVISIONING` | 자기 장비 카드에 그 티어의 빈 자리가 있고 원장이 받아들인 뒤, **컨테이너를 만들기 전** | `nodeId`, `gpuIndex`. 응답의 `computeLimitPct`가 1~99이면 컨테이너에 적용 |
| `RUNNING` | 컨테이너 sshd가 열리고 역방향 터널이 올라온 뒤 | `accessInfo`. `occurredAt`은 컨테이너 시작 시각(과금 시작) |
| `STOPPED` | desired가 `STOPPED`라 멈췄거나, 실행 중 비정상 종료 | `endReason`(아래 표), `exitCode` |
| `FAILED` | 시작 단계 실패 | `INIT_FAILED` |
| `LOST` | 재부팅이나 전원 차단으로 컨테이너가 없어짐(boot_id가 바뀜) | `NODE_LOST`. `occurredAt`은 재부팅 전 마지막 heartbeat 시각. 정전 뒤 Docker가 기록하는 종료 시각은 차단 시각이 아니라 Docker가 다시 뜬 시각이기 때문 |

`PROVISIONING`을 컨테이너보다 먼저 보내는 것은 선점이기 때문입니다. 응답으로 연산 상한을 받아야 컨테이너를 만들 수도 있습니다. runner는 `REJECTED`를 보내지 않습니다. 다른 장비가 받을 수도 있기 때문입니다.

| runner가 판단한 종료 | `endReason` |
| --- | --- |
| desired가 `STOPPED`라서 멈춤 | sync의 `stopReason`(`USER_STOP`, `ADMIN_STOP`) 그대로 |
| 컨테이너 RAM 상한 초과 | `HOST_OOM` |
| 물리 GPU 메모리가 몫 + 여유분을 넘어 runner가 종료 | `VRAM_OVERUSE` |
| sudo를 쓰는 인스턴스의 시스템 영역이 `session.system_mib`를 넘어 runner가 종료 | `DISK_OVERUSE` |
| runner가 멈추지 않았는데 컨테이너가 끝남(신호, sshd 종료, 밖에서 삭제) | `KILLED` |
| 장비 재부팅, 전원 차단 | `NODE_LOST` |
| 이미지 받기, 저장소 확인, 컨테이너 생성, sshd 시작 중 실패 | `INIT_FAILED` |

## 백엔드에 필요한 변경

중요한 것부터 적었습니다. 1~3은 장비마다 runner가 돌려면 꼭 필요합니다.

| # | 변경 | 이유 |
| --- | --- | --- |
| 1 | sync의 인스턴스에 배치(`nodeId`, `gpuIndex`, `gpuUuid`)와 `createdAt`을 넣기 | 각 runner가 자기 장비의 카드별 빈 자리를 계산하고(티어 자리 − 그 카드에 배치된 활성 인스턴스), 재시작 뒤 자기 인스턴스를 가려내야 합니다. `createdAt`은 먼저 온 요청부터 배치하는 데 씁니다 |
| 2 | 이미 **다른 카드**에 배치된 인스턴스의 `PROVISIONING`은 409로 거절하기. 같은 카드면 지금 계획대로 200 | 장비 여러 대의 runner가 같은 `REQUESTED`를 동시에 봅니다. 지금 계획(같은 상태면 200)이면 둘 다 성공으로 알고 컨테이너를 띄웁니다. 409를 받은 쪽은 컨테이너를 만들기 전이라 그냥 손을 떼면 됩니다 |
| 3 | 장비별 토큰. 등록할 때 장비마다 발급하고, 그 토큰으로는 자기 장비와 자기 장비에 배치된 인스턴스만 보고하게 하기. 공용 토큰은 `connect`에만 | 지금은 토큰 하나로 모든 장비와 인스턴스를 보고할 수 있습니다. 소유자가 따로 있는 장비나 여러 사람이 같은 계정을 쓰는 장비에서 토큰 하나가 새면 플랫폼 전체가 흔들립니다 |
| 4 | 카드를 `gpuIndex`와 함께 `uuid`로도 식별하기(`SyncGpu`, `PROVISIONING`) | 재부팅 뒤 카드 번호 순서가 바뀔 수 있습니다 |
| 5 | heartbeat에 카드 상태 받기: `available: false`와 이유(`XID`, `EXTERNAL_PROCESS`, `OVER_SHARE`, `NEEDS_CALIBRATION`). 그런 카드의 자리는 빈 자리에서 빼기 | runner는 Xid가 난 카드, 소유 연구실이 쓰고 있는 카드, 몫을 넘긴 컨테이너가 있는 카드, 드라이버가 바뀌어 재측정이 필요한 카드에는 배치하지 않습니다. 백엔드가 이를 모르면 그 자리로 요청을 받고, 120초 뒤 `RUNNER_TIMEOUT`(시작 실패)으로 끝나 사용자에게 잘못 안내됩니다 |
| 6 | heartbeat에 인스턴스 사용량 받기: `usedMib`, `peakMib`, `warnLevel`(0, 90, 97). `warnLevel`이 오르면 소유자 알림 | 화면에 인스턴스별 메모리 사용량과 90 %·97 % 경고, 휴대전화 알림이 있습니다. 값은 호스트 NVML 기준이어야 합니다(컨테이너 안의 NVML은 HAMi가 가상화한 값). runner는 0.1초마다 재므로 문턱을 넘는 순간을 놓치지 않습니다 |
| 7 | 여유분을 runner 측정값으로 받기(`gpus[].marginMib` 추가). 또는 백엔드도 `max(64, 32단위로 올린 (초과분 + 32))`로 계산 | 두 식이 다르면 백엔드가 들어간다고 본 자리를 runner가 거절합니다 |
| 8 | 카드 모델 상수를 모델 이름 하나가 아니라 최소한 `(모델, 드라이버)`로 저장하기 | 드라이버가 바뀌면 컨텍스트 차감량과 손실이 달라집니다. 지금은 마지막 측정이 같은 모델의 모든 장비 값을 덮어씁니다. 이미지가 여러 개면 runner가 이미지별 손실 중 가장 큰 값을 보고합니다 |
| 9 | `RUNNING` 중에 접속 정보를 바꾸는 보고 받기(같은 상태의 `RUNNING`에 새 `accessInfo`) | 실행 중에 Jupyter나 TensorBoard를 켜면 그 포트가 새로 생깁니다. 터널을 다시 열 때 포트가 바뀔 수도 있습니다 |
| 10 | 이미지 주소는 digest(`repo@sha256:…`)만 받기. 또는 등록할 때 digest로 바꿔 저장 | 지금은 태그도 등록됩니다. 태그는 시간이 지나면 다른 이미지를 가리킵니다. 장비마다 같은 이미지를 실행해야 측정값과 동작이 맞습니다 |
| 11 | sync의 사용자에 `uid` 넣기(예: `10000 + userId`) | 홈 디렉터리 파일의 소유자가 어느 장비에서 실행해도 같아야 합니다. 규칙을 한곳(백엔드)에 두려는 것입니다 |
| 12 | 상태 보고에서 `REQUESTED`, `STOPPING`을 거절하고, 성공한 측정 보고에는 `gpus`를 요구하기 | 지금은 둘 다 본문 검증을 통과합니다(서비스 구현 때 처리할 내용) |

1, 5, 6을 반영한 형태의 예입니다.

```jsonc
// GET /internal/runner/sync 의 instances[]
{ "instanceId": 41, "status": "RUNNING", "desired": "RUNNING", "createdAt": "2026-11-26T04:50:00Z",
  "placement": { "nodeId": 3, "gpuIndex": 0, "gpuUuid": "GPU-…" },
  "spec": { "…": "지금과 같음, user에 uid 추가" } }

// POST /internal/runner/heartbeat
{ "sentAt": "2026-11-26T04:50:05Z",
  "nodes": [ { "nodeId": 3, "reachable": true,
               "cards": [ { "index": 1, "uuid": "GPU-…", "available": false, "reason": "EXTERNAL_PROCESS" } ],
               "instances": [ { "instanceId": 41, "usedMib": 1536, "peakMib": 1602, "warnLevel": 90 } ] } ] }
```

## 함께 정할 것

API 밖에서 runner 동작에 영향을 주는 결정입니다.

- **연산 상한의 기본값.** 지금은 `SHARE` 티어에 자리마다 연산 상한을 기본으로 걸고, 화면에 "연산 비율 12.5%"로 보여 줍니다. HAMi의 연산 상한은 공정성을 만들지 못합니다. 제한된 작업만 늦출 뿐 이웃을 빠르게 하지 않고, 기다리는 작업이 없으면 남는 GPU 시간이 그냥 버려집니다. 또 이미 실행된 긴 연산에는 개입하지 않아, 10 %로 설정해도 큰 행렬곱은 처리량의 32 %를 썼습니다. 기본값은 `UNLIMITED`로 두고, 소유 연구실의 작업을 앞세울 때만 쓰는 것을 권합니다. 성능 백분율로 안내하면 안 됩니다.
- **홈 디렉터리.** 이름을 재사용하면 홈을 이어받으므로, 홈은 장비와 상관없이 남아야 합니다. 그래서 NAS에 둬야 합니다. 보존 기간과 지우는 때를 정해야 합니다.
- **디스크 할당량.** 장비가 NAS를 SMB 계정 하나로 마운트하면 NAS 쪽에서는 모든 파일이 그 계정 소유입니다. 그래서 NAS의 사용자별 할당량으로는 인스턴스별 한도를 걸 수 없습니다. 장비 쪽에서 강제할 방법을 정해야 합니다(예: 인스턴스마다 크기가 정해진 디스크 이미지).
- **EC2의 접속 경로.** 접속 명령이 `ssh {sshUsername}@{host}`이므로, EC2가 사용자 이름을 보고 그 인스턴스의 터널 포트로 보내는 SSH 게이트웨이가 필요합니다. 그 게이트웨이가 쓸 조회(사용자 이름 → 장비 터널 포트, 공개 키)도 필요합니다. 웹 도구(`https://{sshUsername}.{host}/`)에는 와일드카드 도메인과 인증서, 리버스 프록시, 같은 종류의 조회가 필요합니다. 게이트웨이와 프록시는 Runner가 아니므로 Runner 토큰이 아닌 별도 자격 증명을 씁니다.
- **컨테이너 호스트 키 검증.** 컨테이너 sshd의 호스트 키는 인스턴스마다 새로 만들어집니다. 게이트웨이가 이 키를 어떻게 검증할지 정해야 합니다.

## 확인한 것 (`77416cb` 기준)

- 인증: 토큰이 없거나 틀리거나 관리자 로그인 토큰이면 401입니다. Runner 토큰만 통과하고, 다른 `/internal` 경로는 막혀 있습니다.
- GPU 서버의 NVML 값과 보정 결과로 만든 `connect`, `calibration` 본문이 검증을 통과합니다(지금은 501). runner가 가진 값만으로 필요한 필드를 모두 채울 수 있습니다.
- 필수 필드가 빠진 본문은 400과 필드별 이유로 거절됩니다. 모르는 `endReason`도 400입니다.
- 태그만 있는 이미지 주소도 등록됩니다(10번).
- 장비가 없으므로 인스턴스 생성은 `409 NO_CAPACITY`입니다.
- 실행 중인 백엔드의 OpenAPI와 `docs/openapi.yaml`의 경로가 같습니다.

## 연결 방식 (구현)

runner 본체는 그대로 두고, 중앙 서버와 통신하는 자리(`central.Syncer`)에 백엔드 어댑터(`internal/backend`)를 넣었습니다. runner는 지금처럼 2초마다 스냅샷과 결과를 넘기고 명령을 받습니다. 어댑터가 그 사이에서 백엔드 API를 호출합니다. 설정의 `central.protocol`이 `backend`(기본값)이면 어댑터를, `legacy`이면 예전 임시 프로토콜(`tfx-fakecentral`)을 씁니다.

한 번의 동기화에서 어댑터가 하는 일은 이 순서입니다.

1. 장비별 토큰이 없으면 공용 토큰(`central.token_file`)으로 `connect`를 보내고, 응답의 장비별 토큰을 `<state_dir>/node_token`(600)에 저장합니다. 백엔드가 401을 주면 토큰을 지우고 다시 연결합니다. 토큰을 잃으면 관리자 화면에서 장비 토큰을 초기화해야 새 토큰을 받습니다.
2. runner가 쌓아 둔 결과를 상태 보고로 보냅니다. `ready` → `RUNNING`(터널 포트를 `accessInfo`로), `failed`·`rejected` → `FAILED INIT_FAILED`, `ended` → 아래 표. 백엔드가 받았거나 다시 보내도 안 되는 4xx면 `ack`하고, 그 밖의 오류면 거기서 멈추고 다음 동기화에 다시 보냅니다.
3. 하트비트 주기(`monitor.heartbeat`, 5초)가 되면 카드 상태(drain이 있으면 `available: false`와 사유)와 인스턴스별 GPU 메모리 사용량을 보냅니다.
4. `sync`를 받습니다. 자기 장비가 `PENDING`이면 `tfx-runner calibrate`로 저장해 둔 프로필로 측정 결과를 보냅니다. 지금 드라이버의 프로필이 없는 카드가 있으면 무엇을 실행해야 하는지 담아 실패로 보냅니다(데몬이 스스로 다시 재지는 않습니다).
5. 기대 상태를 명령으로 바꿉니다.
   - 배치를 기다리는 인스턴스는 요청 순서대로, 그 티어의 빈 자리가 있고 runner 원장에서 drain되지 않았고 여유량이 있고 그 이미지의 프로필이 있는 카드에 `PROVISIONING`으로 선점합니다. 백엔드가 받아들인 경우에만 `create_session`을 만듭니다. 메모리 제한값, 터널 포트, 연산 상한은 선점 응답의 값을 씁니다.
   - `desired`가 `STOPPED`이고 세션이 살아 있으면 `stop_session`을 한 번 보냅니다. 장비에 세션이 없으면 종료를 바로 보고합니다.
   - 선점은 됐는데 runner가 받은 적이 없는 인스턴스(선점 직후 재시작 등)는 기록된 값으로 다시 만듭니다. `RUNNING`인데 세션도 기록도 없으면 `LOST`로 보고합니다.

세션 ID는 `inst-<인스턴스 id>`라서 재시작 뒤에도 docker 라벨만으로 인스턴스를 다시 찾습니다.

| runner의 `ended` 사유 | 보고 |
| --- | --- |
| `cancelled` | `STOPPED`(백엔드가 종료 요청 때 기록한 사유를 유지) |
| `host_oom` | `STOPPED HOST_OOM` |
| `gpu_overage` | `STOPPED VRAM_OVERUSE` |
| `system_full` | `STOPPED DISK_OVERUSE` |
| `node_reboot`, `lost` | `LOST NODE_LOST` |
| 그 밖(`completed`, `gpu_oom`, `killed_external`, `failed`, `timeout`) | `STOPPED KILLED` |

`RUNNING`이 되기 전에 끝난 세션은 `STOPPED`가 허용되지 않으므로(409) `FAILED INIT_FAILED`로 다시 보냅니다.

## sudo 인스턴스의 시스템 변경 내용 보존

sudo를 쓰는 인스턴스에서 사용자가 홈 밖에 설치하거나 바꾼 것(패키지, `/etc`·`/usr`·`/opt`의 파일)은 컨테이너의 시스템 영역에 있어서 컨테이너를 지우면 없어집니다. runner는 인스턴스가 끝날 때 이 변경 내용만 모아 NAS에 저장하고, 같은 홈의 다음 인스턴스를 시작하기 전에 컨테이너에 넣습니다. 홈과 같이 어느 장비에서 시작해도 이어집니다. 조건은 `session.sudo`가 켜져 있고, 이미지에 `tfx.sudo=1` 라벨이 있고, NAS 홈이 있는 인스턴스입니다(`session.keep_system`으로 끌 수 있음, 기본 켬).

- **저장**: 컨테이너가 멈춘 뒤 Docker API만으로 합니다. 바뀐 경로 목록(`/containers/{id}/changes`)을 받아, 추가·수정된 경로는 하나씩 받아(`/containers/{id}/archive`) gzip tar로 묶고 삭제된 경로는 목록으로 남깁니다. 바뀐 경로가 300개(`PathLimit`)를 넘으면 컨테이너 전체를 한 번 내보내(`/export`) 그중 바뀐 것만 고릅니다. 마운트 지점과 `/tmp`, `/run`, `/var/log`, apt 목록·캐시 같은 경로는 뺍니다. 묶는 동안 NAS에도 같이 기록하므로 큰 변경도 한 번에 끝납니다.
- **위치**: 장비의 `<state_dir>/system/<홈 이름>/`과 NAS의 `<storage.root>/system/<홈 이름>/`(`meta.json`, `system.tar.gz`, `deleted`)입니다. 홈마다 하나만 두고, 더 새로운 것(인스턴스 id가 큰 것)이 이깁니다. NAS에 올라간 사본은 장비 디스크의 여유가 `storage.system_cache_free_gib`(기본 10GB) 이상일 때만 장비에도 남깁니다.
- **복원**: 컨테이너를 만든 뒤 시작하기 전에 묶음을 넣고(`PUT /containers/{id}/archive`), 시작한 뒤 삭제 목록을 지웁니다. 저장할 때와 이미지가 다르면 넣지 않고 이미지 그대로 시작합니다. 넣는 데 실패하면 시작을 실패로 처리합니다. 그대로 시작하면 끝날 때 저장된 것을 빈 상태로 덮어쓰기 때문입니다.
- **종료 보고 시점**: 이런 인스턴스의 `STOPPED`는 저장과 NAS 기록이 끝난 뒤에 보냅니다. 그동안 백엔드에서는 `STOPPING`으로 보이고 같은 홈의 인스턴스를 새로 시작할 수 없으므로, 다른 장비에서 바로 시작해도 저장된 것을 놓치거나 예전 것으로 덮어쓰지 않습니다. GPU 몫과 포트는 컨테이너가 끝난 즉시 반납합니다. 저장 중에 runner가 다시 시작되면 컨테이너가 남아 있으므로 다음 runner가 저장하고 보고합니다.
- **크기**: `session.keep_system_mib`(기본 `system_mib`+1024)를 넘는 변경은 저장하지 않고 이전에 저장한 것을 그대로 둡니다. 시스템 영역 상한으로 종료된 인스턴스(`DISK_OVERUSE`)도 저장하지 않습니다.
- **홈과의 관계**: 저장한 것에는 홈 디스크 이미지의 식별자(ext4 UUID)를 함께 적습니다. 홈을 지우고 같은 이름으로 다시 만들면 식별자가 달라지므로 예전 것은 쓰지 않고 지웁니다. 홈을 지울 때(`deletedHomes`) 저장한 것도 함께 지웁니다.
- **NAS 마운트 확인**: `storage.root`가 마운트 지점이 아니면(NAS 공유가 마운트되지 않은 상태) 홈을 쓰는 시작, 저장, 홈 삭제를 모두 실패로 처리합니다(`storage.require_mount`, 기본 켬. 개발용으로 일반 폴더를 쓸 때만 `false`). 마운트가 빠진 채로 시작하면 장비 디스크에 빈 홈이 새로 생기고, 홈 삭제는 NAS에 홈이 남아 있는데도 지웠다고 보고하기 때문입니다.

백엔드와 주고받는 값은 두 가지이고, 둘 다 없어도 동작합니다.

| 방향 | 필드 | 내용 |
| --- | --- | --- |
| runner → 백엔드 | 상태 보고의 `system` (`RUNNING`, `STOPPED`) | `outcome`, `bytes`(압축 전 크기), `archiveBytes`(NAS에서 차지하는 크기), `onNas`. `RUNNING`의 `outcome`은 `APPLIED`(저장된 것을 넣음), `NONE`(저장된 것이 없음), `IMAGE_CHANGED`(이미지가 달라 넣지 않음)이고, `STOPPED`는 `SAVED`, `TOO_LARGE`, `SYSTEM_FULL`, `FAILED`입니다. 시스템을 보존하지 않는 인스턴스의 보고에는 이 필드가 없습니다. |
| 백엔드 → runner | sync의 `spec.home.resetSystem` | `true`이면 시작하기 전에 그 홈의 저장된 것을 지워서 이미지 그대로 시작합니다. |

백엔드는 `system`의 `outcome`을 인스턴스(`system_start`, `system_end`)에, 저장된 크기와 시각을 홈(`home_volume.system_bytes`, `system_saved_at`)에 기록해 사용자 콘솔에 보여 줍니다. 사용자가 인스턴스 설정에서 시스템 디스크 초기화를 요청하면 그 홈의 다음 인스턴스 sync에 `resetSystem: true`를 넣고, 그 인스턴스가 `RUNNING`이 되면 요청을 지웁니다.

gpu1, gpu2에서 확인한 시간(2026-12-04): 패키지 두세 개를 설치한 정도(2MB)는 저장에 gpu1 1초, gpu2 18초가 걸렸습니다. 압축되지 않는 1GiB는 중지에 약 100초, 다른 장비에서 시작할 때 받는 데 약 95초가 걸렸고, 이 시간은 NAS 속도(약 11MB/s)가 정합니다.

## runner 쪽 할 일

백엔드와 위 변경을 맞춘 뒤 진행합니다.

1. 지금의 명령 방식(`docs/central-api.md`)을 기대 상태 방식으로 바꿉니다. 2초마다 sync를 받아 자기 장비의 인스턴스와 실제 컨테이너를 비교해 맞춥니다. 요청 ID, `not_after`, job 종류, 최대 실행 시간은 백엔드 모델에 없으므로 뺍니다.
2. 시작할 때 `connect`, 5초마다 `heartbeat`, 장비가 `PENDING`이면 측정 뒤 `calibration`을 보냅니다.
3. 배치: 카드별 빈 자리와 원장을 확인하고, `PROVISIONING`으로 선점한 뒤 컨테이너를 만들고, `RUNNING`을 보고합니다.
4. 새로 만들 것: Jupyter·TensorBoard 켜고 끄기, 이름별 홈 보존, 디스크 할당량, 실행 중 SSH 키 갱신, `sshUsername`으로 로그인, 사용량과 카드 상태 보고.
