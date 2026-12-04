# runner ↔ 중앙 서버 임시 프로토콜

> 이 문서는 현재 runner 구현과 개발용 `cmd/tfx-fakecentral`이 쓰는 임시 프로토콜입니다. 팀의 Runner 연동 API는 백엔드(`/internal/runner/**`)에 정의되어 있고, runner를 그 API에 맞추는 방법과 백엔드에 필요한 변경은 [backend-integration.md](backend-integration.md)에 있습니다.

형식은 `internal/api/api.go`가 기준입니다.

## 원칙

- **연결은 항상 노드가 엽니다.** runner가 HTTPS로 주기적으로 요청을 보내고(기본 2초), 응답으로 명령을 받습니다. 중앙이 노드로 먼저 연결할 일은 없습니다.
- **엔드포인트는 하나입니다.** 요청마다 노드 상태 전체(스냅샷)와 아직 확인받지 못한 결과·이벤트를 함께 보냅니다. 끊겼다가 다시 연결돼도 따로 맞출 절차가 필요 없습니다.
- **전달은 최소 한 번입니다.** 결과와 이벤트는 중앙이 `ack`할 때까지 다시 보냅니다. 중앙은 `id`로 중복을 걸러야 합니다.
- **명령은 `request_id`로 한 번만 실행됩니다.** 같은 `request_id`가 다시 오면 runner는 실행하지 않고 마지막 결과를 다시 보냅니다.
- **runner에게 거절할 권한이 있습니다.** 배치는 중앙이 정하지만, runner의 장치 원장에 들어가지 않으면 `rejected`로 답합니다.

## 엔드포인트

```
POST {central.url}/api/runner/v1/nodes/{node_id}/sync
Authorization: Bearer <노드 토큰>
Content-Type: application/json
```

토큰은 노드마다 따로 발급합니다(`/etc/tfx-runner/token`). 401 또는 403이면 runner는 재시도 간격을 늘리면서 계속 시도합니다. 운영 중인 세션은 건드리지 않습니다.

### 요청

```json
{
  "api_version": 1,
  "node_id": "gpu1",
  "runner_version": "v0.1.0",
  "sent_at": "2026-11-17T09:00:02Z",
  "snapshot": {
    "taken_at": "2026-11-17T09:00:02Z",
    "accepting": true,
    "host": {
      "boot_id": "…", "kernel": "6.8.0-88-generic", "driver": "580.178.04",
      "mem_available_mib": 13020, "headcount_cap": 10, "session_count": 1,
      "link_speed_mbps": 100, "storage_ok": true
    },
    "devices": [
      { "uuid": "GPU-aed1…", "index": 0, "model": "NVIDIA GeForce RTX 3060",
        "pool_mib": 11891, "free_mib": 9779, "external_mib": 0, "drains": {} }
    ],
    "sessions": [
      { "session_id": "s-123", "request_id": "r-1", "state": "ready",
        "started_at": "…",
        "devices": [ { "uuid": "GPU-aed1…", "limit_mib": 2048, "usable_mib": 1856,
                       "observed_mib": 1790, "peak_mib": 1902, "mib_seconds": 123456.7 } ],
        "tunnel": { "remote_port": 50001, "up": true, "restarts": 0 } }
    ],
    "profiles": [
      { "model": "NVIDIA GeForce RTX 3060", "driver": "580.178.04",
        "image_digest": "sha256:…", "loss_warm_mib": 192, "margin_mib": 64, "context_debit_mib": 104 }
    ]
  },
  "results": [ { "id": "r-1:ready", "request_id": "r-1", "session_id": "s-123", "phase": "ready", "at": "…",
                 "usable": [ { "uuid": "GPU-aed1…", "limit_mib": 2048, "usable_mib": 1856 } ] } ],
  "events":  [ { "id": "…-17", "at": "…", "kind": "share_warning", "session_id": "s-123",
                 "device": "GPU-aed1…", "message": "GPU memory at 91% of the 2048 MiB share" } ]
}
```

- `pool_mib`: 보정할 때 잰 유휴 여유량. `free_mib`: 풀에서 외부 사용량과 세션별 차감량을 뺀 값. 차감량은 `max(설정값 + 여유분, 실측 물리 사용량)`입니다.
- `drains`: 비어 있지 않은 장치에는 새 세션을 넣지 않습니다. 원인 키는 `needs_calibration`, `smoke_pending`, `external_process`, `overage`, `xid`, `operator`입니다.
- `profiles`: 중앙이 몫 크기를 고를 때 씁니다. 사용자에게 보여 줄 양은 `설정값 − loss_warm_mib`이고, 장치에서 빠지는 양은 `설정값 + margin_mib`입니다.
- `mib_seconds`: 호스트 NVML로 잰 물리 사용량을 시간으로 적분한 값입니다. 과금의 근거입니다.
- `accepting`: runner 자신의 판단입니다. 중앙은 이와 별개로 최근 동기화가 없는 노드에는 배치하지 않아야 합니다.

### 응답

```json
{
  "commands": [ … ],
  "ack_results": ["r-1:ready"],
  "ack_events": ["…-17"],
  "poll_after_ms": 0
}
```

`poll_after_ms`가 0보다 크면 다음 요청까지 그만큼 기다립니다. 0이면 runner의 기본 간격을 씁니다.

## 명령

모든 명령에는 `request_id`가 있고, `not_after`는 선택입니다. `not_after`가 지난 명령은 `rejected/expired`로 답합니다. 연결이 끊긴 동안 쌓인 생성 요청이 몇 시간 뒤에 실행되는 일을 막기 위해서입니다.

### create_session

```json
{
  "request_id": "r-1",
  "type": "create_session",
  "not_after": "2026-11-17T09:01:00Z",
  "create": {
    "session_id": "s-123",
    "kind": "interactive",
    "user": { "id": "u1", "name": "홍길동", "uid": 20001, "gid": 20001 },
    "image": "ghcr.io/caps-dgu/tfx-workload@sha256:…",
    "devices": [ { "uuid": "GPU-aed1…", "limit_mib": 2048 } ],
    "host_mem_mib": 1536,
    "shm_mib": 2048,
    "ssh_authorized_keys": ["ssh-ed25519 AAAA… user@laptop"],
    "tunnel_remote_port": 50001,
    "storage_subdir": "users/u1",
    "max_duration_sec": 14400,
    "env": { "WANDB_MODE": "offline" }
  }
}
```

- `kind`: `interactive`는 컨테이너 sshd를 터널로 연결합니다. `job`은 `command`를 끝까지 실행합니다.
- `devices`: 같은 노드의 장치만 지정할 수 있습니다. 두 장 이상이면 그 장치들을 비워서 독점으로 배정합니다. HAMi가 초기화할 때 여러 장이 보이는 컨테이너의 0번 장치를 잠깐 건드리는데, 그 장치가 가득 찬 상태에서도 문제가 없는지 아직 확인하지 못했기 때문입니다. `limit_mib`은 설정값입니다.
- `uid`/`gid`: 사용자마다 고정이고 10000 이상입니다. NAS 파일 소유권과 맞아야 합니다.
- `tunnel_remote_port`: 중앙이 세션마다 고르는 EC2 루프백 포트입니다. EC2 sshd가 사용자를 이 포트로 보냅니다(아래 "EC2 쪽 준비").
- `storage_subdir`: NAS 공유 루트 기준 상대 경로입니다. 경로가 없거나 쓸 수 없으면 `failed/storage_unavailable`로 끝나고, `ready`가 되지 않습니다.
- `env`: `LD_PRELOAD`, `CUDA_DEVICE_*`, `CUDA_MODULE_LOADING`, `NVIDIA_*`, `PYTORCH_CUDA_ALLOC_CONF`, `MASTER_ADDR/PORT` 등 상한을 무력화할 수 있는 변수는 거절합니다.
- `sm_limit_percent`: 소유 연구실의 작업을 앞세울 때만 씁니다. 공정성 기본값으로 쓰면 안 됩니다. 이 제한은 제한된 작업만 늦출 뿐 이웃을 빠르게 하지 않고, 기다리는 작업이 없을 때는 남는 GPU 시간이 그냥 버려집니다. 또 긴 연산은 설정값을 크게 넘기므로(10 %로 설정해도 큰 행렬곱은 32 %), 성능 백분율로 안내하면 안 됩니다.

결과는 다음 순서로 옵니다.

| phase | 뜻 |
| --- | --- |
| `accepted` | 원장에 들어갔고 시작 대기열에 넣음 |
| `rejected` | 실행하지 않음. `reason`: `invalid`, `expired`, `not_calibrated`, `no_capacity`, `device_drained`, `device_over_share`, `device_busy`, `node_full`, `unknown_device`, `duplicate_session` |
| `ready` | interactive는 sshd가 열리고 터널을 시작함, job은 실행 중. `usable`에 사용자에게 보여 줄 양이 들어 있음 |
| `failed` | 시작 단계 실패. `reason`: `start_failed`, `storage_unavailable`, `image_pull_failed` |
| `ended` | 끝남. `reason`은 아래 표 |

| ended reason | 뜻 |
| --- | --- |
| `completed` | 정상 종료(exit 0) |
| `gpu_oom` | 몫 안에서 CUDA OOM. 사용자에게는 "배정받은 GPU 메모리가 부족합니다"로 안내합니다. job은 시작 30초 안이면 한 번 다시 시도한 뒤에 보고합니다 |
| `host_oom` | 컨테이너 RAM 상한 초과 |
| `timeout` | `max_duration_sec` 경과 |
| `cancelled` | `stop_session` |
| `gpu_overage` | 물리 사용량이 몫과 여유분에 `enforce.kill_slack_mib`를 더한 값을 넘어 종료함(`enforce.kill_on_overage`, 기본 켬) |
| `system_full` | sudo를 쓰는 인스턴스가 시스템 영역에 기록한 크기가 `session.system_mib`를 넘어 종료함 |
| `node_reboot` | 노드가 재부팅됨. `ended_at`은 Docker 기록이 아니라 마지막 heartbeat 시각 |
| `killed_external` | runner가 보내지 않은 신호로 종료됨 |
| `lost` | 컨테이너가 runner 밖에서 사라짐 |
| `failed` | 그 밖의 비정상 종료 |

`ended` 결과에는 `exit_code`, `started_at`, `ended_at`과 장치별 `usage`(`peak_mib`, `mib_seconds`)가 들어 있습니다.

### stop_session

```json
{ "request_id": "r-2", "type": "stop_session", "stop": { "session_id": "s-123" } }
```

`done`으로 바로 답하고, 세션이 실제로 끝나면 원래 생성 요청의 `ended`(`cancelled`)가 따로 옵니다. 없는 세션이면 `done`에 "session not running on this node"가 붙습니다.

### drain_device / resume_device

```json
{ "request_id": "r-3", "type": "drain_device", "device": { "uuid": "GPU-…", "reason": "maintenance" } }
```

운영자 drain은 runner를 재시작해도 유지됩니다. `resume_device`는 운영자 drain과 Xid drain을 풉니다. 보정 필요, 외부 프로세스, 몫 초과로 생긴 drain은 원인이 사라져야 풀립니다.

## 이벤트

| kind | 뜻 |
| --- | --- |
| `share_warning` | 몫의 90 %, 97 % 도달. 증가 속도로 추정한 남은 시간(`eta_sec`)이 붙을 수 있음 |
| `overage` / `overage_cleared` | 물리 사용량이 몫과 여유분을 넘음 / 다시 들어옴 |
| `external_process` / `external_cleared` | runner가 띄우지 않은 GPU 프로세스가 나타남 / 사라짐 |
| `xid` | 커널 Xid. 장치를 drain함 |
| `storage_error` | NAS 확인 실패 |
| `rate_limit_failed` | 세션 전송 제한을 걸지 못함(세션은 계속 실행) |
| `device_drained` | 그 밖의 drain(커널 변경 뒤 smoke 실패 등) |
| `runner_started` | runner 시작 |

## EC2 쪽 준비

runner는 노드마다 EC2의 전용 계정으로 `ssh -N -R 127.0.0.1:<tunnel_remote_port>:127.0.0.1:<로컬 포트>`를 엽니다. EC2 sshd에는 다음이 필요합니다.

```
Match User tfx-node-*
    AllowTcpForwarding remote
    PermitListen any
    GatewayPorts no
    PermitOpen none
    PermitTTY no
    X11Forwarding no
    ForceCommand /bin/false
    ClientAliveInterval 15
    ClientAliveCountMax 3
```

- `PermitListen`은 포트 범위를 받지 않습니다. 그래서 `any`로 두고 `GatewayPorts no`로 루프백에만 묶습니다. 노드 계정끼리 포트가 겹치지 않게 하는 일은 중앙의 포트 배정이 맡습니다.
- `ClientAliveInterval`이 있어야 끊긴 터널이 잡고 있던 포트가 빨리 풀립니다. 그 전에는 다시 연결하는 runner가 `remote port forwarding failed`로 재시도합니다.
- 사용자는 `ProxyJump`로 EC2에 들어오고, `AuthorizedKeysCommand`가 키 주인을 확인해 그 사람 세션의 `tunnel_remote_port`로만 `permitopen="127.0.0.1:<port>"`를 붙여 줍니다.
- 컨테이너 sshd의 호스트 키는 세션마다 새로 만들어집니다. 사용자 쪽 호스트 키 검증 방식은 개발팀과 따로 정해야 합니다.
