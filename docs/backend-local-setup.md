# 백엔드 로컬 실행 안내

백엔드를 **처음 받은 사람이 자기 PC에서 띄우고 API를 불러 볼 때까지**의 순서다. 위에서부터 따라 하면 된다.

익숙한 사람을 위한 요약:

```bash
cd CAPS-GPU-Server-Manage
cp .env.example .env          # DB_PASSWORD, JWT_SECRET 두 값을 채운다 (3.2)
docker compose up -d --wait   # DB
sh gradlew bootRun            # 백엔드
curl http://localhost:8080/actuator/health
```

## 1. 무엇을 띄우는가

- 이 프로젝트는 교내 GPU 서버를 여러 사람이 나눠 쓰게 해 주는 플랫폼이고, `CAPS-GPU-Server-Manage` 폴더가 그 백엔드(API 서버, Spring Boot)다.
- 로컬에서는 두 가지가 뜬다.
  - **PostgreSQL**: Docker 컨테이너로 띄운다. PC에 따로 설치하지 않는다. 내 PC 안에서만 접속된다.
  - **백엔드**: Gradle로 실행한다. 기본 주소는 `http://localhost:8080`이다.
- DB의 표(테이블)는 백엔드가 뜰 때 자동으로 만들어진다(Flyway). SQL 파일을 직접 돌릴 필요가 없다.
- GPU가 없는 노트북에서도 그대로 된다. 계정, SSH 키, 연구실, 이미지, 티어, 크레딧, 알림은 모두 써 볼 수 있다.
- GPU 서버와 이어지는 부분(Runner 연동 API)은 **아직 구현 전**이다. 그래서 장비 목록은 비어 있고, 인스턴스는 만들면 접수까지만 된다(5.5, 5.6, 5.9).

## 2. 준비물

| 준비물 | 확인하는 명령 | 비고 |
|---|---|---|
| JDK 17 | `java -version` | 기본 `java`가 더 높은 버전(예: 21)이어도 17이 함께 설치되어 있으면 Gradle이 찾아서 쓴다 |
| Docker (Compose v2 포함) | `docker compose version` | Docker Desktop을 **켜 둔 상태**여야 한다 |
| Git | `git --version` | |

Gradle과 PostgreSQL은 설치하지 않는다. Gradle은 저장소에 든 `gradlew`가 내려받고, PostgreSQL은 Docker가 띄운다.

Windows에서는 Git Bash에서 같은 명령을 쓴다. 이 문서의 명령을 처음부터 따라 해 확인한 환경은 macOS다.

## 3. 실행하기

명령은 모두 **`CAPS-GPU-Server-Manage` 폴더 안에서** 실행한다.

### 3.1 저장소 받기

```bash
git clone https://github.com/CAPS-DGU/gpu-server-management.git
cd gpu-server-management/CAPS-GPU-Server-Manage
```

받은 뒤 이 문서가 들어 있는 브랜치로 바꾼다. 브랜치를 어떻게 쓰는지는 [dev-workflow.md](dev-workflow.md)에 있다.

### 3.2 환경 변수 파일 만들기

비밀번호 같은 값은 저장소에 들어 있지 않다. 예시 파일을 복사해 **내 PC에만 있는** `.env` 파일을 만든다.

```bash
cp .env.example .env
```

`.env`를 편집기로 열어 아래 두 값을 채운다. 백엔드를 띄우는 데 꼭 필요한 값이다.

| 키 | 넣을 값 |
|---|---|
| `DB_PASSWORD` | 직접 정한 문자열. **영문과 숫자만**, 따옴표 없이 적는다. 다른 곳에서 쓰는 비밀번호는 넣지 않는다 |
| `JWT_SECRET` | 32자 이상의 무작위 문자열. 아래 명령의 출력을 그대로 붙여 넣는다 |

```bash
openssl rand -base64 48
```

- 나머지 값(`DB_NAME`, `DB_USERNAME`, `DB_PORT`, `SERVER_PORT`, `ACCESS_HOST`)은 그대로 둔다. 포트가 겹칠 때만 바꾼다(8장).
- `ACCESS_HOST`는 화면에 접속 주소로 보일 값이다. 로컬에는 접속할 서버가 없어 `localhost`로 둔다.
- `RUNNER_API_TOKEN`은 Runner 연동 API(`/internal/runner/**`)를 불러 볼 때만 채운다. `JWT_SECRET`과 같은 명령으로 만든 32자 이상의 값이다. 비워 두면 백엔드는 뜨고 그 API만 모두 `401`로 거절된다.
- `.env`는 git에 올라가지 않게 막혀 있다. 안의 값을 메신저나 이슈, 커밋에 붙여 넣지 않는다.
- 이 값들은 내 PC에서만 쓰인다. 다른 사람과 맞출 필요가 없고, 배포 환경에는 다른 값을 쓴다.

### 3.3 DB 띄우기

```bash
docker compose up -d --wait
```

마지막 줄에 `Healthy`가 보이면 준비가 끝난 것이다. 상태는 `docker compose ps`로 다시 볼 수 있다.

### 3.4 백엔드 실행하기

```bash
sh gradlew bootRun
```

- 처음에는 Gradle과 라이브러리를 내려받느라 몇 분 걸린다.
- 로그에 `Started CapsGpuServerManageApplication`이 보이면 떠 있는 것이다.
- 진행 표시가 100%가 되지 않고 `:bootRun`에서 멈춰 보이는데, 서버가 떠 있는 동안에는 그것이 정상이다. 이 터미널은 그대로 두고 새 터미널을 연다.
- Windows의 명령 프롬프트나 PowerShell에서는 `gradlew.bat bootRun`을 쓴다.

IDE에서 `CapsGpuServerManageApplication`을 직접 실행해도 된다. 실행 설정의 작업 디렉터리가 저장소 최상위 폴더이거나 `CAPS-GPU-Server-Manage` 폴더이면 `.env`를 찾는다.

### 3.5 떴는지 확인하기

```bash
curl http://localhost:8080/actuator/health
```

```json
{"groups":["liveness","readiness"],"status":"UP"}
```

`"status":"UP"`이면 백엔드가 떠 있고 DB에도 연결된 상태다.

## 4. 써 보기

예시는 macOS·Linux 터미널과 Windows의 Git Bash 기준이다. Postman 같은 도구를 써도 주소·메서드·본문만 맞추면 같다. 브라우저에서 눌러 보려면 API 문서 화면(4.7)이 편하다.

`<비밀번호>` 자리에는 이 연습용으로 새로 정한 값을 넣는다. 8자 이상이고 영문과 숫자가 모두 들어가야 한다. 명령이 터미널 기록에 남으므로 **다른 곳에서 쓰는 비밀번호는 넣지 않는다.**

### 4.1 가입 신청

```bash
curl -X POST http://localhost:8080/api/v1/auth/signup \
  -H 'Content-Type: application/json' \
  -d '{"studentNo": "admin01", "name": "관리자", "password": "<비밀번호>"}'
```

```json
{"id":1,"studentNo":"admin01","name":"관리자","status":"PENDING"}
```

가입은 **신청**만 된다(`PENDING`). 관리자가 승인하기 전에 로그인하면 `403 ACCOUNT_PENDING`으로 거절된다.

### 4.2 첫 관리자 만들기

승인은 관리자만 할 수 있는데, 새로 만든 DB에는 관리자가 없다. 그래서 **첫 관리자 한 명만** DB에서 직접 바꾼다. 내 PC의 로컬 DB에서 쓰는 방법이다.

```bash
docker compose exec db psql -U gpu -d gpu_platform -c "UPDATE users SET role = 'ADMIN', status = 'ACTIVE' WHERE student_no = 'admin01'"
```

`UPDATE 1`이 나오면 된 것이다. `.env`에서 `DB_USERNAME`이나 `DB_NAME`을 바꿨다면 `-U`와 `-d` 뒤의 값도 맞춘다.

### 4.3 로그인

```bash
curl -X POST http://localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"studentNo": "admin01", "password": "<비밀번호>"}'
```

```json
{"accessToken":"eyJ...","expiresIn":1800,"user":{"id":1,"studentNo":"admin01","name":"관리자","role":"ADMIN","lab":null,"mustChangePassword":false}}
```

응답의 `accessToken` 값이 로그인 증표다. 로그인이 필요한 API에는 이 값을 `Authorization: Bearer <토큰>` 헤더로 보낸다. 30분이 지나면 만료되고, 다시 로그인하면 새로 받는다.

```bash
TOKEN='<accessToken 값>'
curl http://localhost:8080/api/v1/users/me -H "Authorization: Bearer $TOKEN"
```

### 4.4 다른 계정 승인하기

계정을 하나 더 신청한다(4.1과 같은 요청에서 `studentNo`만 다르게). 응답의 `id`를 주소에 넣어 관리자 토큰으로 승인한다.

```bash
curl -X POST http://localhost:8080/api/v1/admin/users/2/approve -H "Authorization: Bearer $TOKEN"
```

`"status":"ACTIVE"`가 돌아오면 그 계정도 로그인할 수 있다. 승인을 기다리는 계정과 그 `id`는 사용자 목록(4.6)에서도 볼 수 있다.

### 4.5 SSH 키 등록하기

인스턴스에 접속할 때 본인 확인에 쓸 **공개 키**를 계정에 등록한다. 키가 없으면 먼저 만든다. 이미 있으면 건너뛴다.

```bash
ssh-keygen -t ed25519
```

키는 두 파일로 생긴다. 등록하는 것은 `.pub`로 끝나는 **공개 키** 파일의 내용이다. `.pub`가 붙지 않은 개인 키는 어디에도 올리지 않는다.

```bash
curl -X POST http://localhost:8080/api/v1/users/me/ssh-keys \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d "{\"name\": \"노트북\", \"publicKey\": \"$(cat ~/.ssh/id_ed25519.pub)\"}"
```

```json
{"id":1,"name":"노트북","keyType":"ssh-ed25519","fingerprint":"SHA256:…","createdAt":"2026-11-20T01:23:45Z"}
```

응답의 `fingerprint`는 `ssh-keygen -lf ~/.ssh/id_ed25519.pub`가 보여 주는 값과 같다. 지금은 키를 등록하고 지우는 것까지만 된다. 이 키로 실제 접속하는 것은 GPU 서버 쪽이 붙은 뒤다.

### 4.6 사용자와 연구실 관리하기

관리자 토큰으로 부른다. 사용자 목록에서는 승인을 기다리는 계정이 맨 위에 온다. 승인 대기 계정만 보려면 이렇게 부른다.

```bash
curl "http://localhost:8080/api/v1/admin/users?status=PENDING" -H "Authorization: Bearer $TOKEN"
```

연구실을 만들고, 계정의 역할과 소속을 정한다. 아래에서 주소의 `2`는 사용자 `id`, `labId`의 `1`은 방금 만든 연구실의 `id`다.

```bash
curl -X POST http://localhost:8080/api/v1/admin/labs \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"name": "A 연구실"}'
```

```bash
curl -X PATCH http://localhost:8080/api/v1/admin/users/2 \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"role": "RESEARCHER", "labId": 1}'
```

### 4.7 API 문서(Swagger)로 보고 써 보기

백엔드가 떠 있으면 브라우저에서 API 목록과 요청·응답 모양을 보고, 그 자리에서 호출해 볼 수 있다.

- 화면: `http://localhost:8080/swagger-ui.html`
- 문서 원본: `http://localhost:8080/v3/api-docs`(JSON), `http://localhost:8080/v3/api-docs.yaml`(YAML)

자물쇠가 붙은 API는 로그인이 필요하다. 이렇게 부른다.

1. `POST /api/v1/auth/login`을 펼치고 **Try it out**을 누른 뒤, 학번과 비밀번호를 넣고 **Execute**를 누른다.
2. 응답의 `accessToken` 값을 복사한다.
3. 화면 위쪽의 **Authorize**를 눌러 붙여 넣는다. 앞에 `Bearer`는 붙이지 않는다.

재발급과 로그아웃의 `refresh_token` 칸은 비워 둔다. 로그인하면 브라우저가 쿠키를 알아서 보낸다. Runner 연동 API(`/internal/runner/**`)는 **Authorize** 창의 `runner-token` 칸에 Runner 토큰을 넣어 부른다.

문서를 파일로 받으려면:

```bash
curl http://localhost:8080/v3/api-docs -o openapi.json
```

배포 환경(`prod`)에서는 이 화면과 문서가 꺼져 있다.

### 4.8 브라우저(프런트엔드)에서 부를 때

백엔드는 다른 출처에서 온 요청을 허용하는 설정(CORS)을 두지 않았다. 그래서 다른 포트에서 뜬 화면이 `localhost:8080`을 직접 부르면 브라우저가 응답을 막는다.

프런트엔드 개발 서버가 `/api/v1`로 시작하는 요청을 `http://localhost:8080`으로 넘겨 주게(proxy) 설정해, 브라우저에는 같은 주소로 보이게 한다. 이렇게 하면 로그인 쿠키도 그대로 오간다.

화면에 값을 그릴 때는 이름, 사유처럼 사람이 적은 글을 HTML로 그대로 넣지 않고 글자로 넣는다(이스케이프). 다른 사용자가 적은 값이 관리자 화면에 보이기 때문이다.

### 4.9 DB 내용 직접 보기

```bash
docker compose exec db psql -U gpu -d gpu_platform
```

`\dt`로 표 목록을, `SELECT id, student_no, role, status FROM users;` 같은 SQL로 내용을 본다. 나갈 때는 `\q`.

DB 도구(DBeaver, IntelliJ 등)로 붙을 때는 주소 `localhost`, 포트 `5432`(`DB_PORT`를 바꿨다면 그 값), DB `gpu_platform`, 사용자 `gpu`, 비밀번호는 `.env`의 `DB_PASSWORD`를 쓴다.

## 5. API 한눈에 보기

요청·응답의 정확한 모양은 API 문서 화면(4.7)에서 본다. 여기에는 무엇이 있는지와, 불러 보기 전에 알아 둘 동작만 적는다.

### 5.1 공통

- 표의 "토큰"은 로그인해서 받은 액세스 토큰이다. `Authorization: Bearer <토큰>` 헤더로 보낸다. "관리자 토큰"은 관리자 계정의 액세스 토큰이다.
- 오류는 `{"code": "ACCOUNT_PENDING", "message": "…"}` 모양으로 온다. 입력 형식이 틀리면(`400 VALIDATION_FAILED`) 어느 필드가 걸렸는지 `fieldErrors`가 함께 온다.
- 페이지가 있는 목록은 `{"content": [...], "page": 0, "size": 20, "totalElements": 7, "totalPages": 1}` 모양으로 온다. `page`는 0부터, `size`는 기본 20이고 100까지다.
- 시각은 UTC이고 `2026-11-20T01:23:45Z` 모양이다.
- 요청 본문(JSON)은 1MB까지 받는다. 넘으면 `400 VALIDATION_FAILED`다.

### 5.2 계정과 인증

| 메서드와 경로 | 하는 일 | 필요한 것 |
|---|---|---|
| `POST /api/v1/auth/signup` | 가입 신청. 본문은 `studentNo`, `name`, `password` | 없음 |
| `POST /api/v1/auth/login` | 로그인. 액세스 토큰은 본문, 리프레시 토큰은 쿠키로 온다 | 없음 |
| `POST /api/v1/auth/refresh` | 액세스 토큰 재발급 | 리프레시 쿠키 |
| `POST /api/v1/auth/logout` | 로그아웃 | 리프레시 쿠키 |
| `GET /api/v1/users/me` | 내 정보. 읽지 않은 알림 수(`unreadNotifications`)가 함께 온다 | 토큰 |
| `PATCH /api/v1/users/me/password` | 비밀번호 변경. 본문은 `currentPassword`, `newPassword` | 토큰 |
| `GET /api/v1/users/me/ssh-keys` | 내 SSH 키 목록 | 토큰 |
| `POST /api/v1/users/me/ssh-keys` | SSH 키 등록. 본문은 `name`, `publicKey` | 토큰 |
| `DELETE /api/v1/users/me/ssh-keys/{keyId}` | SSH 키 삭제 | 토큰 |

- 학번은 영소문자와 숫자 4~20자다. 비밀번호는 8~72자이고 영문과 숫자가 모두 들어가야 한다. 이름은 50자까지이고 글자와 숫자, 빈칸, 그리고 `. , ' · ( ) -`만 쓸 수 있다.
- 가입 신청은 같은 IP에서 한 시간에 10번까지다. 넘으면 `429 TOO_MANY_REQUESTS`다.
- 비밀번호를 15분 안에 10번 틀리면 그 계정의 로그인과 비밀번호 변경이 한동안(길어야 15분) `429 TOO_MANY_REQUESTS`로 거절된다. 그동안에는 맞는 비밀번호도 받지 않는다. 비밀번호 변경에서 현재 비밀번호를 틀린 것도 같은 횟수로 센다. 같은 IP에서는 계정을 가리지 않고 100번까지다(설정값 `app.auth.password-attempts`).
- 재발급과 로그아웃은 로그인 때 받은 `refresh_token` 쿠키로 동작한다. curl에서는 로그인에 `-c <쿠키 파일>`, 재발급·로그아웃에 `-b <쿠키 파일>`을 붙인다. 쿠키 파일은 저장소 밖에 둔다.
- 로그아웃하면 재발급이 막힌다. 이미 받은 액세스 토큰은 만료될 때까지(길어야 30분) 통한다.
- SSH 키로 받는 종류는 `ssh-ed25519`, `ssh-rsa`(2048비트 이상), `ecdsa-sha2-nistp256` · `384` · `521`이다. 한 계정에 10개까지 등록된다.

### 5.3 사용자와 연구실 관리

| 메서드와 경로 | 하는 일 | 필요한 것 |
|---|---|---|
| `GET /api/v1/admin/users` | 사용자 목록. 쿼리는 `q`(학번·이름), `role`, `labId`, `status`, `page`, `size` | 관리자 토큰 |
| `POST /api/v1/admin/users/{userId}/approve` | 가입 승인. 본문에 `role`, `labId`를 넣으면 승인하면서 함께 정한다 | 관리자 토큰 |
| `PATCH /api/v1/admin/users/{userId}` | 역할·소속·이름 변경, 비활성화. 본문은 `role`, `labId`, `name`, `status` 가운데 바꿀 것만 | 관리자 토큰 |
| `DELETE /api/v1/admin/users/{userId}` | 가입 신청 거절, 잘못 만든 계정 삭제 | 관리자 토큰 |
| `POST /api/v1/admin/users/{userId}/reset-password` | 비밀번호 초기화 | 관리자 토큰 |
| `GET /api/v1/admin/labs` | 연구실 목록. 구성원 수와 구성원 크레딧의 합이 함께 온다 | 관리자 토큰 |
| `POST /api/v1/admin/labs` | 연구실 추가. 본문은 `name` | 관리자 토큰 |
| `PATCH /api/v1/admin/labs/{labId}` | 연구실 이름 수정. 본문은 `name` | 관리자 토큰 |

- 역할은 `STUDENT` · `RESEARCHER` · `ADMIN`, 상태는 `ACTIVE` · `DISABLED`다. `labId`를 `null`로 보내면 소속이 없어진다.
- 역할을 바꾸면 그 계정이 이미 받아 둔 토큰에도 바로 적용된다. `DISABLED`로 끈 계정은 로그인할 수 없다.
- 인스턴스나 크레딧 이력이 있는 계정은 지워지지 않는다(`409 USER_IN_USE`). 그런 계정은 `DISABLED`로 끈다.
- 비밀번호를 초기화하면 응답에 임시 비밀번호가 온다. 다시 볼 수 없는 값이다. 그 계정은 로그인한 뒤 비밀번호부터 바꿔야 한다.
- 관리자는 자기 계정의 역할과 상태를 바꾸거나 자기 계정을 지울 수 없다(`403 FORBIDDEN`). 관리자가 한 명도 남지 않는 일을 막기 위해서다.

### 5.4 이미지와 화면 설정

| 메서드와 경로 | 하는 일 | 필요한 것 |
|---|---|---|
| `GET /api/v1/images` | 인스턴스를 만들 때 고를 수 있는 이미지. 켜진 것만, 기본 이미지가 먼저 온다 | 토큰 |
| `GET /api/v1/config` | 화면용 설정값. 접속 주소, 접속 명령의 틀, 내 역할의 동시 인스턴스 상한 | 토큰 |
| `GET /api/v1/admin/images` | 이미지 목록. 꺼진 이미지도 온다 | 관리자 토큰 |
| `POST /api/v1/admin/images` | 이미지 추가. 본문은 `name`, `kind`(`RUNTIME` · `DEV`), `reference`, `libraries`, `builtAt`, `isDefault`, `enabled` | 관리자 토큰 |
| `PATCH /api/v1/admin/images/{imageId}` | 이미지 수정. 위 칸 가운데 바꿀 것만 보낸다 | 관리자 토큰 |

- 기본 이미지는 하나이고 켜져 있어야 한다. 처음 만든 이미지가 기본 이미지가 되고, 다른 이미지를 `isDefault: true`로 올리면 바뀐다. 기본 이미지를 끄거나(`enabled: false`) 내리는(`isDefault: false`) 요청은 `400 VALIDATION_FAILED`다.
- 수정에서 `libraries`와 `builtAt`을 `null`로 보내면 그 칸이 비워진다.

### 5.5 장비, 그래픽카드, 티어

| 메서드와 경로 | 하는 일 | 필요한 것 |
|---|---|---|
| `GET /api/v1/tiers` | 인스턴스를 만들 때 고를 수 있는 티어와 지금의 자리(`totalSlots`, `availableSlots`). 수강생에게는 실습 티어만 온다 | 토큰 |
| `GET /api/v1/admin/nodes` | 장비 목록. 카드별 자리와 연산 상한, 장비의 티어별 자리가 함께 온다. 등록 대기 장비가 맨 위다 | 관리자 토큰 |
| `POST /api/v1/admin/nodes/{nodeId}/register` | 등록 대기 장비의 등록. 본문은 `name`, `labId`(선택). 측정 중(`PENDING`)이 된다 | 관리자 토큰 |
| `PATCH /api/v1/admin/nodes/{nodeId}` | 장비 수정. 본문은 `name`, `labId`, `maxInstances` 가운데 바꿀 것만 | 관리자 토큰 |
| `POST /api/v1/admin/nodes/{nodeId}/calibrate` | 재측정 접수(`202`). 측정 중(`PENDING`)이 된다 | 관리자 토큰 |
| `POST /api/v1/admin/nodes/{nodeId}/open` | 운영 시작. 운영 전(`READY`) 장비가 정상(`ACTIVE`)이 되고 사용자에게 자리가 보인다 | 관리자 토큰 |
| `POST /api/v1/admin/nodes/{nodeId}/drain`, `…/resume` | 비우기(새 인스턴스를 받지 않는다)와 비우기 해제 | 관리자 토큰 |
| `DELETE /api/v1/admin/nodes/{nodeId}` | 장비 삭제. 등록 대기 장비는 언제나, 그 밖에는 인스턴스 이력이 없을 때 | 관리자 토큰 |
| `GET /api/v1/admin/gpus` | 그래픽카드 목록. 카드마다 정해 둔 자리와 남는 양이 온다. 쿼리는 `nodeId` | 관리자 토큰 |
| `PUT /api/v1/admin/gpus/{gpuId}/tiers` | 카드를 티어별 개수로 나눈다. 본문은 `{"tiers": [{"tierId": 1, "slots": 2}]}`이고 그 카드의 자리 전부가 된다 | 관리자 토큰 |
| `GET /api/v1/admin/tiers` | 티어 목록. 꺼진 티어도 온다. 쿼리 `gpuId`를 주면 그 카드에서의 필요량과 들어가는 수(`match`)가 함께 온다 | 관리자 토큰 |
| `POST /api/v1/admin/tiers` | 티어 추가. 본문은 `name`, `color`, `usableMib`, `computeMode`(`SHARE` · `UNLIMITED`), `diskQuotaGb`, `creditPerHour`, `practice`, `enabled`. `gpuId`와 `slots`를 주면 만들면서 그 카드에 자리를 더한다 | 관리자 토큰 |
| `PATCH /api/v1/admin/tiers/{tierId}` | 티어 수정. 위 칸 가운데 바꿀 것만 보낸다(`gpuId`, `slots`는 받지 않는다) | 관리자 토큰 |

- 장비는 GPU 서버가 먼저 연결해 "등록 대기"로 나타나고, 등록 → 측정 → 카드 나누기 → 운영 시작을 거쳐야 사용자에게 자리가 보인다. 서버의 연결과 측정을 받는 쪽이 아직 구현 전이라, 지금은 장비 목록과 그래픽카드 목록이 비어 있다. 티어는 만들 수 있지만 자리는 0으로 보인다.
- 카드 나누기는 자리의 합이 그 카드에 들어가야 저장된다. 자리 하나의 필요량은 `티어의 가용 크기 + 그 카드 모델의 손실 + 여유분`이고, 넘치면 `409 GPU_PLAN_TOO_LARGE`다(자리마다 1MiB까지는 봐준다. 설정값 `app.tier.smaller-tolerance-mib`). 공간이 남는 것은 막지 않는다.
- 자리의 연산 상한(`computeLimitPct`)은 적는 값이 아니다. 나눈 결과에서 계산되어 응답에 담긴다.
- 장비의 `online`은 마지막 보고가 30초 안에 있었는지다(설정값 `app.node.offline-seconds`). 운영 시작은 자리를 정한 카드가 있고, 자리가 넘치는 카드가 없고, 장비가 온라인이어야 된다. 아니면 `409 NODE_NOT_READY`이고 `message`에 이유가 적힌다.

### 5.6 인스턴스

| 메서드와 경로 | 하는 일 | 필요한 것 |
|---|---|---|
| `GET /api/v1/instances` | 내 인스턴스 목록. 쿼리는 `scope`(`active` 기본 · `latest` · `all`), `page`, `size`. 최신순이다 | 토큰 |
| `POST /api/v1/instances` | 인스턴스 생성 접수(`201`). 본문은 `tierId`, `imageId`(비우면 기본 이미지), `name`(비우면 기본 인스턴스. 영소문자와 숫자 1~12자) | 토큰 |
| `GET /api/v1/instances/{instanceId}` | 인스턴스 상세. 남의 인스턴스는 `404`이고, 관리자는 모든 인스턴스를 볼 수 있다 | 토큰 |
| `DELETE /api/v1/instances/{instanceId}` | 인스턴스 종료 접수(`202`). 종료 중(`STOPPING`)이 된다 | 토큰 |
| `GET /api/v1/admin/instances` | 인스턴스 목록. 쿼리는 `userId`, `tierId`, `nodeId`, `status`(여러 개 가능), `page`, `size`. 최신순이다 | 관리자 토큰 |
| `POST /api/v1/admin/instances/{instanceId}/force-stop` | 강제 종료 접수(`202`). 본문은 `reason`(1~200자) | 관리자 토큰 |

- 생성은 빈 자리가 있는 티어에만 된다. 운영 중인 장비가 없는 지금은 모든 티어의 자리가 0이라 `409 NO_CAPACITY`로 거절된다.
- 그 밖의 거절은 `403 TIER_NOT_ALLOWED`(꺼진 티어, 수강생이 고른 실습용이 아닌 티어), `409 INSTANCE_LIMIT_EXCEEDED`(동시에 수강생 1개, 그 밖 3개. 설정값 `app.instance.max-active`), `409 INSTANCE_NAME_DUPLICATED`(같은 이름의 인스턴스가 떠 있음)다. 끝난 인스턴스의 이름은 다시 쓸 수 있다.
- 만든 인스턴스는 접수(`REQUESTED`)에 머문다. 실제로 띄우는 쪽이 2분 안에(설정값 `app.runner.request-timeout-seconds`) 가져가지 않으면 시작 실패(`FAILED`, 사유 `RUNNER_TIMEOUT`)가 된다. 그 전에 종료를 누른 인스턴스는 종료 중(`STOPPING`)을 거쳐 같은 때에 종료됨(`STOPPED`)이 된다.
- 인스턴스의 크기, 요율, 디스크 할당량, 이미지는 만든 때의 값이다. 티어나 이미지를 나중에 고쳐도 이미 만든 인스턴스의 값은 바뀌지 않는다.
- 접속 방법(`sshCommand`, `connection`)은 실행 중인 인스턴스의 주인에게만 온다. 관리자가 남의 인스턴스를 볼 때는 `null`이다.
- 종료는 접수·준비·실행 중인 인스턴스에 된다. 이미 종료 중이면 그대로 `202`이고 끝난 것이면 `409 INVALID_INSTANCE_STATE`다. 관리자의 강제 종료는 사유를 남기며, 이미 종료 중이거나 끝난 인스턴스에는 `409 INVALID_INSTANCE_STATE`다.

### 5.7 크레딧

| 메서드와 경로 | 하는 일 | 필요한 것 |
|---|---|---|
| `GET /api/v1/users/me/credits` | 내 크레딧. 추정 잔액(`balance`), 정산된 잔액(`settledBalance`), 시간당 사용량(`burnRatePerHour`), 남은 시간(`hoursLeft`), 크레딧 강제 여부(`enforced`) | 토큰 |
| `GET /api/v1/users/me/credits/transactions` | 내 크레딧 내역(부여·조정·사용). 쿼리는 `page`, `size`. 최신순이다 | 토큰 |
| `POST /api/v1/admin/credits/grants` | 크레딧 부여·조정(`201`). 본문은 `userIds`(한 번에 200명까지), `type`(`GRANT` · `ADJUST`), `amount`(한 명에게 적용할 금액), `memo`(사유. `ADJUST`는 필수) | 관리자 토큰 |
| `GET /api/v1/admin/credits/transactions` | 크레딧 이력(부여·조정·사용). 쿼리는 `q`(학번·이름), `userId`, `type`, `from`, `to`, `page`, `size`. 최신순이다 | 관리자 토큰 |

- 부여(`GRANT`)는 양수만, 조정(`ADJUST`)은 음수도 된다. 금액은 소수 둘째 자리까지, 절댓값 1,000,000까지다. 금액이 0이거나 음수 조정으로 잔액이 0 아래로 내려가면 `400 INVALID_AMOUNT`다.
- 여러 명에게 한꺼번에 줄 때 한 명이라도 걸리면(없는 사용자 `404`, 승인 대기 계정 `400`) 아무에게도 적용되지 않는다. 사용자별 잔액은 사용자 목록의 `creditBalance`로 본다.
- 사용분(`USAGE`)은 실행된 인스턴스가 끝날 때 `요율 × 실행한 시간`으로 한 번에 정산된다. 실행 중에는 내역에 줄이 생기지 않고, 내 크레딧의 `balance`가 지금까지의 사용분을 뺀 추정 잔액을 보여 준다. 인스턴스를 실행 상태로 바꾸는 쪽이 아직 구현 전이라, 지금은 부여와 조정만 내역에 보인다.
- 크레딧 강제는 꺼져 있다(설정값 `app.credit.enforce`, 기본 `false`). 꺼져 있으면 잔액이 0이어도 인스턴스를 만들 수 있고 잔액이 0 아래로 내려갈 수 있다. 켜면 추정 잔액이 0 이하일 때 생성이 `409 INSUFFICIENT_CREDIT`로 거절된다.
- 이력의 `from`과 `to`는 ISO-8601 시각(예: `2026-11-13T00:00:00Z`)이고, `from`부터 `to` 전까지를 본다.

### 5.8 알림과 이벤트

| 메서드와 경로 | 하는 일 | 필요한 것 |
|---|---|---|
| `GET /api/v1/notifications` | 내 알림 목록. 읽지 않은 수(`unreadCount`)가 함께 온다. 쿼리는 `unreadOnly`, `page`, `size`. 최신순이다 | 토큰 |
| `POST /api/v1/notifications/read` | 지금까지의 알림을 모두 읽음으로 바꾼다(`204`) | 토큰 |
| `GET /api/v1/admin/events` | 이벤트 피드. 쿼리는 `type`(여러 개 가능), `severity`(`INFO` · `WARNING` · `CRITICAL`), `nodeId`, `instanceId`, `page`, `size`. 최신순이다 | 관리자 토큰 |

- 알림으로 오는 것은 내 인스턴스의 시작 실패·거절·비정상 종료·상실, 관리자의 강제 종료, 크레딧 부족(`CREDIT_LOW`)이다. 지금 볼 수 있는 것은 인스턴스를 만들고 2분을 기다리면 생기는 시작 실패와 관리자의 강제 종료다.
- 읽음은 알림마다 두지 않는다. `POST /api/v1/notifications/read`를 부른 시각보다 뒤에 생긴 알림이 읽지 않은 알림이다.
- 크레딧 부족 알림은 실행 중인 인스턴스가 있고 남은 시간이 1시간 아래인 사용자에게 24시간에 한 번 남는다.
- 관리자의 이벤트 피드에는 사용자 알림에 더해 가입 신청(`USER_SIGNUP_REQUESTED`)과 장비의 보고 끊김·재개(`NODE_OFFLINE`, `NODE_ONLINE`)가 남는다.

### 5.9 Runner 연동 API (구현 전)

GPU 서버 쪽 프로그램(Runner)이 부르는 API다. 주소와 인증, 요청·응답의 모양까지만 있고, 불러도 아무것도 바꾸지 않는다.

| 메서드와 경로 | 하는 일 | 필요한 것 |
|---|---|---|
| `GET /internal/runner/sync` | Runner가 가져갈 기대 상태(장비와 카드의 자리, 활성 인스턴스) | Runner 토큰 |
| `POST /internal/runner/instances/{instanceId}/status` | 인스턴스의 상태 보고. 본문은 `status`, `occurredAt`과 상태에 따라 `nodeId` · `gpuIndex`, `accessInfo`, `endReason`, `message`, `exitCode` | Runner 토큰 |
| `POST /internal/runner/heartbeat` | 장비의 생존 보고. 본문은 `sentAt`, `nodes`(`nodeId`, `reachable`) | Runner 토큰 |
| `POST /internal/runner/nodes/{nodeId}/calibration` | 장비의 측정 결과 보고. 본문은 `success`, `gpus`(카드마다 `index`, `model`, `totalMib`, `poolMib`, `lossMib`, `overshootMib`) 등 | Runner 토큰 |
| `POST /internal/runner/nodes/connect` | GPU 서버의 연결 보고. 본문은 `machineId`, `hostname`, `address`, `gpus`(카드마다 `model`) 등 | Runner 토큰 |

- 로그인 토큰이 아니라 **Runner 토큰**으로 부른다. `.env`의 `RUNNER_API_TOKEN`에 넣은 값을 `Authorization: Bearer <Runner 토큰>` 헤더로 보낸다(3.2). 토큰이 없거나 다르면, 또는 서버에 토큰을 넣지 않았으면 `401 TOKEN_INVALID`다. 로그인해서 받은 액세스 토큰으로는 관리자여도 부를 수 없다.
- 토큰이 맞고 본문의 형식이 맞으면 `501 NOT_IMPLEMENTED`로 답한다. 본문의 형식이 틀리면 다른 API처럼 `400 VALIDATION_FAILED`다.
- 그 밖의 `/internal/**` 경로는 모두 막혀 있다.

### 5.10 그 밖

| 메서드와 경로 | 하는 일 | 필요한 것 |
|---|---|---|
| `GET /actuator/health` | 상태 확인 | 없음 |
| `GET /swagger-ui.html`, `GET /v3/api-docs` | API 문서 화면과 원본(4.7). 배포 환경에서는 꺼져 있다 | 없음 |

## 6. 테스트 돌리기

```bash
sh gradlew test
```

- **Docker가 켜져 있어야 한다.** 테스트가 일회용 PostgreSQL 컨테이너를 따로 띄우고, 끝나면 지운다(Testcontainers).
- 그래서 `.env`나 3.3에서 띄운 DB가 없어도 돈다. 로컬 DB에 넣어 둔 데이터도 건드리지 않는다.
- 결과 보고서는 `build/reports/tests/test/index.html`에 생긴다.

## 7. 끄기와 초기화

| 하고 싶은 일 | 방법 |
|---|---|
| 백엔드 끄기 | 실행 중인 터미널에서 `Ctrl + C` |
| DB 끄기(데이터는 남는다) | `docker compose down` |
| DB 다시 켜기 | `docker compose up -d --wait` |
| DB를 비우고 처음부터 | `docker compose down -v` 뒤에 다시 켠다 |

`-v`는 데이터를 지우는 옵션이다. 가입해 둔 계정도 함께 사라진다.

## 8. 막힐 때

요청이 거절되면 백엔드를 띄운 터미널에 어떤 요청이 왜 거절됐는지 한 줄씩 찍힌다. 먼저 그 줄을 본다.

```text
DEBUG ... GlobalExceptionHandler : POST /api/v1/auth/login → 401 INVALID_CREDENTIALS
```

이 줄은 로컬에서만 보인다. 로그에는 사용자 id만 남고 비밀번호와 토큰은 남지 않는다.

| 증상 | 원인과 해결 |
|---|---|
| `required variable DB_PASSWORD is missing a value` | `.env`가 없거나 `DB_PASSWORD`가 비어 있다. 3.2를 다시 한다 |
| `Bind for 127.0.0.1:5432 failed: port is already allocated` | 5432를 다른 프로그램이 쓰고 있다. `.env`의 `DB_PORT`를 `5433`처럼 바꾸고 3.3을 다시 한다 |
| `Port 8080 was already in use`, 또는 `localhost:8080`에서 엉뚱한 응답이 온다 | 8080을 다른 프로그램이 쓰고 있다. `.env`의 `SERVER_PORT`를 `18080`처럼 바꾸고 백엔드를 다시 실행한다. 주소도 `http://localhost:18080`이 된다 |
| `Property: app.jwt.secret` … `공백일 수 없습니다`(또는 `must not be blank`) | `JWT_SECRET`이 비어 있다. 3.2를 다시 한다 |
| `로그인 토큰 서명 키(JWT_SECRET)는 32바이트 이상이어야 합니다` | `JWT_SECRET`이 32자보다 짧다 |
| `Runner 토큰(RUNNER_API_TOKEN)은 32자 이상이어야 합니다` | `RUNNER_API_TOKEN`이 32자보다 짧다. 더 긴 값을 넣거나 비워 둔다 |
| `/internal/runner/**`가 맞는 토큰을 보내도 `401 TOKEN_INVALID` | `.env`에 `RUNNER_API_TOKEN`이 없거나 비어 있다. 백엔드가 뜰 때 로그에 `Runner 토큰(RUNNER_API_TOKEN)이 없습니다`가 찍힌다. 값을 넣고 백엔드를 다시 실행한다 |
| `FATAL: password authentication failed for user "gpu"` | DB를 처음 띄운 뒤에 `DB_PASSWORD`를 바꿨다. 비밀번호는 DB를 처음 만들 때만 적용된다. 원래 값으로 되돌리거나 `docker compose down -v`로 DB를 새로 만든다. 값에 따옴표·특수문자·끝 공백이 있어도 같은 증상이 난다 |
| `Connection to localhost:5432 refused` 또는 `localhost:5432 에 대한 연결이 거부되었습니다` | DB가 꺼져 있다. `docker compose up -d --wait` |
| `Migration checksum mismatch` | 이미 적용된 `db/migration` 파일이 바뀌었다. `docker compose down -v`로 로컬 DB를 새로 만든다 |
| 테스트가 `Could not find a valid Docker environment`로 실패 | Docker가 꺼져 있다 |
| `Cannot find a Java installation … languageVersion=17` | JDK 17이 없다. 설치한 뒤 다시 실행한다 |
| `./gradlew: Permission denied` | `sh gradlew …`로 실행한다 |
| SSH 키 등록이 `400 SSH_KEY_INVALID` | 공개 키(`.pub` 파일) 한 줄을 그대로 넣었는지 본다. 개인 키, 여러 줄, 2048비트보다 짧은 RSA 키, 받지 않는 종류는 거절된다. 응답의 `message`에 이유가 적혀 있다 |
| 가입 신청이 `429 TOO_MANY_REQUESTS` | 같은 PC에서 한 시간에 10번을 넘겼다. 백엔드를 껐다 켜면 초기화된다 |
| 로그인이나 비밀번호 변경이 `429 TOO_MANY_REQUESTS` | 비밀번호를 15분 안에 10번 틀렸다. 15분쯤 기다리거나 백엔드를 껐다 켠다 |
| `.env`를 고쳤는데 그대로다 | 백엔드를 다시 실행한다. 셸이나 IDE에 같은 이름의 환경 변수가 잡혀 있으면 그 값이 `.env`보다 우선한다 |

## 9. 설정 값이 들어오는 길

| 환경 | 프로필 | 값을 넣는 곳 | DB |
|---|---|---|---|
| 내 PC | `local`(기본) | `.env` 파일 | Docker Compose의 PostgreSQL |
| 배포 | `prod` | 서버의 환경 변수 | Amazon RDS(예정) |

- 로컬 변수 목록은 `.env.example`, 배포 변수 목록은 `.env.prod.example`에 있다. 두 파일에는 이름과 설명만 있고 비밀 값은 없다.
- 배포 프로필은 `.env` 파일을 읽지 않는다. `SPRING_PROFILES_ACTIVE=prod`와 함께 변수들을 프로세스에 직접 넣는다.
- **비밀 값은 어떤 파일로도 커밋하지 않는다.** 설정이 새로 필요하면 값은 `.env`에, 이름과 설명은 `.env.example`에 더한다.

## 10. 폴더 한눈에 보기

```text
CAPS-GPU-Server-Manage/
├── compose.yaml              로컬 DB
├── .env.example              로컬 환경 변수 예시 (복사해서 .env로)
├── .env.prod.example         배포 환경 변수 이름
├── build.gradle              의존성
└── src/
    ├── main/java/CAPS/CAPS_GPU_Server_Manage/
    │   ├── auth/             가입 신청 · 로그인 · 토큰 재발급, 가입 요청 수와 비밀번호 시도 횟수의 제한
    │   ├── user/             내 정보 · SSH 키 · 관리자의 사용자 관리(승인 · 수정 · 삭제 · 비밀번호 초기화)
    │   ├── lab/              연구실 목록 · 추가 · 이름 수정
    │   ├── image/            이미지 목록 · 추가 · 수정
    │   ├── node/             장비 등록 · 수정 · 재측정 접수 · 운영 시작 · 비우기 · 삭제, 그래픽카드와 모델
    │   ├── tier/             티어 목록 · 추가 · 수정, 카드 나누기, 자리와 연산 상한 계산
    │   ├── instance/         인스턴스 생성 · 목록 · 상세 · 종료 접수, 관리자의 목록 · 강제 종료, 상태 전이
    │   ├── credit/           내 크레딧과 내역, 관리자의 부여 · 조정 · 이력, 인스턴스가 끝날 때의 사용분 정산, 크레딧 계산
    │   ├── event/            이벤트 기록, 관리자의 이벤트 피드, 내 알림과 모두 읽음, 장비 보고 끊김 감시 · 크레딧 점검
    │   ├── runner/           Runner 연동 API(동기화 · 상태 보고 · 생존 보고 · 측정 보고 · 연결 보고). 아직 구현 전
    │   └── global/           공통 설정 · 오류 응답 · 보안(JWT, Runner 토큰) · 화면용 설정값
    ├── main/resources/
    │   ├── application.yaml          공통 설정
    │   ├── application-local.yaml    내 PC용 (.env를 읽는다)
    │   ├── application-prod.yaml     배포용 (환경 변수를 읽는다)
    │   └── db/migration/             DB 스키마. Flyway가 번호 순서대로 적용한다
    └── test/                 테스트
```

도메인 폴더(`auth`, `user`, `lab`, `image`, `node`, `tier`, `instance`, `credit`, `event`) 안은 `controller` · `service` · `repository` · `domain` · `dto`로 나뉜다. `runner`는 다른 도메인을 조합하는 곳이라 `controller` · `service` · `dto`만 있다.
