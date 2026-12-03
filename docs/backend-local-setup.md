# 백엔드 로컬 실행 안내

백엔드를 처음 내려받아 내 PC에서 실행하고 API를 호출해 보기까지의 순서를 정리했다. 2~4장은 위에서부터 차례로 따라 하고, 5장부터는 필요할 때 찾아본다.

- 프런트엔드 개발자: 2~4장으로 백엔드를 실행하고, 5장과 [openapi.yaml](openapi.yaml)에서 API를 확인한다.
- Runner 개발자: 3.2의 `RUNNER_API_TOKEN`, 4.7, 5.9를 본다.
- 지금 구현된 범위만 알고 싶다면 1.2를 본다.

Docker와 Gradle에 익숙하다면 아래 명령만 실행해도 된다.

```bash
git switch feature/backend
cd CAPS-GPU-Server-Manage
cp .env.example .env          # DB_PASSWORD, REDIS_PASSWORD, JWT_SECRET 값을 입력한다(3.2)
docker compose up -d --wait   # DB와 Redis
sh gradlew bootRun            # 백엔드
curl http://localhost:8080/actuator/health
```

## 1. 개요

### 1.1 구성

- 이 프로젝트는 교내 GPU 서버를 여러 사람이 나눠 쓰는 플랫폼이다. `CAPS-GPU-Server-Manage` 폴더에 백엔드(Spring Boot)가 있다.
- 로컬에서는 세 가지를 실행한다.
  - PostgreSQL: Docker 컨테이너로 실행하므로 PC에 따로 설치할 필요가 없다. 내 PC에서만 접속할 수 있다.
  - Redis: 로그인 세션(리프레시 토큰)을 저장한다. PostgreSQL과 같은 방법으로 실행한다.
  - 백엔드: Gradle로 실행한다. 기본 주소는 `http://localhost:8080`이다.
- DB 테이블은 백엔드를 실행할 때 Flyway가 자동으로 만든다. SQL 파일을 직접 실행할 필요가 없다.
- GPU가 없는 노트북에서도 실행할 수 있다.

### 1.2 지금 되는 것과 안 되는 것

GPU 서버를 제어하는 프로그램(Runner)과 연동하는 API(5.9)는 구현되어 있다. 다만 로컬에는 GPU 서버가 없으므로, 장비와 그래픽카드는 Runner의 보고를 직접 보내 보거나(5.9) 실제 GPU 서버의 Runner를 이 백엔드에 연결해야 나타난다.

| 기능 | 지금 상태 |
|---|---|
| 가입 신청, 로그인, 내 정보, SSH 키 | 사용할 수 있다 |
| 사용자 승인과 관리, 연구실, 이미지, 티어, 크레딧 부여와 조정 | 사용할 수 있다 |
| 장비, 그래픽카드 | 장비는 GPU 서버의 연결 보고로만 추가된다. Runner가 연결하기 전에는 목록이 비어 있다 |
| 인스턴스 생성 | 빈 자리가 없어 `409 NO_CAPACITY`로 거절된다(이미지를 등록하지 않았으면 그보다 먼저 `400`으로 거절된다) |
| 크레딧 사용분 정산, 인스턴스 알림 | 인스턴스가 있어야 생기므로 확인할 수 없다 |

### 1.3 용어

| 용어 | 뜻 |
|---|---|
| 인스턴스 | 사용자가 GPU 서버에 만들어 쓰는 작업 환경(컨테이너) |
| 티어 | 인스턴스의 크기를 정한 상품. 가용 GPU 메모리, 디스크 할당량, 시간당 요율로 이루어진다 |
| 실습 티어 | `practice`가 `true`인 티어. 수강생(`STUDENT`)은 실습 티어만 선택할 수 있다 |
| 장비 | GPU 서버 한 대 |
| 카드 | 그래픽카드 한 장 |
| 풀 | 카드 한 장에서 인스턴스에 나눠 줄 수 있는 GPU 메모리의 총량 |
| 자리 | 인스턴스 하나가 들어가는 단위. 카드마다 티어별로 자리 수를 정해 두며, API에서는 `slots`로 표기한다 |
| 크레딧 | 인스턴스를 실행한 시간만큼 차감되는 포인트 |
| Runner | GPU 서버에서 인스턴스를 실행하고 결과를 백엔드에 보고하는 프로그램. 다른 팀원이 개발한다 |

## 2. 준비물

| 준비물 | 확인 명령 | 비고 |
|---|---|---|
| JDK 17 | `java -version` | 기본 `java`의 버전이 더 높아도(예: 21) JDK 17이 함께 설치되어 있으면 Gradle이 17을 찾아 사용한다 |
| Docker (Compose v2 포함) | `docker compose version` | Docker Desktop이 실행 중이어야 한다 |
| Git | `git --version` | |

Gradle, PostgreSQL, Redis는 따로 설치할 필요가 없다. Gradle은 저장소에 포함된 `gradlew`가 내려받고, PostgreSQL과 Redis는 Docker로 실행한다.

이 문서의 명령은 macOS에서 처음부터 끝까지 실행해 확인했다. Windows에서는 Git Bash에서 같은 명령을 사용한다.

## 3. 실행 방법

### 3.1 저장소 복제

```bash
git clone https://github.com/CAPS-DGU/gpu-server-management.git
cd gpu-server-management
git switch feature/backend
cd CAPS-GPU-Server-Manage
```

백엔드 코드는 아직 `main`에 병합되지 않았고 `feature/backend` 브랜치에 있다. `main`에서는 `.env.example`이 없어 3.2부터 실패한다.

3.2부터의 명령은 모두 **`CAPS-GPU-Server-Manage` 폴더에서** 실행한다. 4장과 7장의 `docker compose` 명령도 이 폴더에서만 동작한다.

### 3.2 환경 변수 파일 준비

비밀번호 같은 값은 저장소에 없으므로, 예시 파일을 복사해 내 PC에만 두는 `.env` 파일을 만든다.

```bash
cp .env.example .env
```

`.env`를 편집기로 열어 아래 세 값을 입력한다. 모두 백엔드를 실행하는 데 꼭 필요하다.

| 키 | 입력할 값 |
|---|---|
| `DB_PASSWORD` | 직접 정한 문자열. 영문과 숫자만 사용하고 따옴표 없이 입력한다. 다른 곳에서 쓰는 비밀번호는 사용하지 않는다 |
| `REDIS_PASSWORD` | 직접 정한 문자열. 조건은 `DB_PASSWORD`와 같다 |
| `JWT_SECRET` | 32자 이상의 무작위 문자열. 아래 명령의 출력을 그대로 붙여 넣는다 |

```bash
openssl rand -base64 48
```

- 나머지 값(`DB_NAME`, `DB_USERNAME`, `DB_PORT`, `REDIS_PORT`, `SERVER_PORT`, `ACCESS_HOST`)은 그대로 둔다. 포트가 충돌할 때만 변경한다(8장).
- `ACCESS_HOST`는 화면에 접속 주소로 표시되는 값이다. 로컬에는 접속할 GPU 서버가 없으므로 `localhost`로 둔다.
- `RUNNER_API_TOKEN`은 GPU 서버의 연결 보고(`/internal/runner/nodes/connect`)에 쓰는 공용 토큰이다. Runner를 연결해 볼 때만 입력한다. 값은 `JWT_SECRET`을 만들 때와 같은 명령으로 만들며 32자 이상이어야 한다. 비워 두어도 백엔드는 실행되며, 이때 연결 보고는 `401`을 반환한다.
- `.env`는 `.gitignore`에 등록되어 있어 git에 올라가지 않는다. 값은 내 PC에서만 사용하고 메신저, 이슈, 커밋에 붙여 넣지 않는다.

### 3.3 DB와 Redis 실행

```bash
docker compose up -d --wait
```

두 컨테이너(`db`, `redis`)에 `Healthy`가 표시되면 준비된 것이다. 상태는 `docker compose ps`로 다시 확인할 수 있다.

### 3.4 백엔드 실행

```bash
sh gradlew bootRun
```

- 처음 실행할 때는 Gradle과 라이브러리를 내려받느라 몇 분이 걸린다.
- 로그에 `Started CapsGpuServerManageApplication`이 출력되면 백엔드가 실행된 것이다.
- 진행률이 100%가 되지 않고 `:bootRun`에서 멈춘 것처럼 보여도 정상이다. 백엔드가 실행되는 동안에는 계속 이렇게 표시된다. 이 터미널은 그대로 두고, 새 터미널을 열어 다시 `CAPS-GPU-Server-Manage` 폴더로 이동한다.
- Windows의 명령 프롬프트에서는 `gradlew.bat bootRun`, PowerShell에서는 `.\gradlew.bat bootRun`을 사용한다.

IDE에서 `CapsGpuServerManageApplication`을 직접 실행해도 된다. 실행 설정의 작업 디렉터리가 저장소 최상위 폴더이거나 `CAPS-GPU-Server-Manage` 폴더이면 `.env`를 읽는다.

### 3.5 실행 확인

```bash
curl http://localhost:8080/actuator/health
```

```json
{"groups":["liveness","readiness"],"status":"UP"}
```

`"status":"UP"`이면 백엔드가 실행 중이고 DB와 Redis에도 연결된 상태다.

## 4. 사용 예시

curl 대신 Postman 같은 도구를 사용해도 주소, 메서드, 본문이 같으면 결과도 같다. 브라우저에서 호출해 보려면 Swagger UI(4.7)가 편하다.

`<비밀번호>`에는 연습용으로 새로 정한 값을 입력한다. 8~72자이고 영문과 숫자를 모두 포함해야 한다. 영문, 숫자, 특수문자만 사용할 수 있고 공백과 한글은 사용할 수 없다. 명령이 셸 히스토리에 남으므로 **다른 곳에서 쓰는 비밀번호는 사용하지 않는다.**

### 4.1 가입 신청

```bash
curl -X POST http://localhost:8080/api/v1/auth/signup \
  -H 'Content-Type: application/json' \
  -d '{"studentNo": "admin01", "name": "관리자", "password": "<비밀번호>"}'
```

```json
{"id":1,"studentNo":"admin01","name":"관리자","status":"PENDING"}
```

가입을 신청하면 승인 대기(`PENDING`) 상태의 계정이 만들어진다. 관리자가 승인하기 전에 로그인하면 `403 ACCOUNT_PENDING` 응답이 온다.

### 4.2 첫 관리자 지정

승인은 관리자만 할 수 있는데 새로 만든 DB에는 관리자가 없으므로, 첫 관리자 한 명은 DB에서 직접 지정한다. 이 방법은 로컬 DB에서만 사용한다.

```bash
docker compose exec db psql -U gpu -d gpu_platform -c "UPDATE users SET role = 'ADMIN', status = 'ACTIVE' WHERE student_no = 'admin01'"
```

`UPDATE 1`이 출력되면 반영된 것이다. `.env`에서 `DB_USERNAME`이나 `DB_NAME`을 변경했다면 `-U`와 `-d` 뒤의 값도 같게 바꾼다.

### 4.3 로그인

```bash
curl -X POST http://localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"studentNo": "admin01", "password": "<비밀번호>"}'
```

```json
{"accessToken":"eyJ...","expiresIn":1800,"user":{"id":1,"studentNo":"admin01","name":"관리자","role":"ADMIN","lab":null,"mustChangePassword":false}}
```

로그인이 필요한 API를 호출할 때는 응답의 `accessToken` 값(액세스 토큰)을 `Authorization: Bearer <토큰>` 헤더에 넣어 보낸다.

```bash
TOKEN='<accessToken 값>'
curl http://localhost:8080/api/v1/users/me -H "Authorization: Bearer $TOKEN"
```

액세스 토큰은 30분 뒤에 만료되며, 만료된 토큰으로 호출하면 `401 TOKEN_EXPIRED` 응답이 온다. 화면에서는 이때 `POST /api/v1/auth/refresh`로 다시 발급받는다(5.2). curl로 연습할 때는 다시 로그인해도 된다.

### 4.4 다른 계정 승인

4.1의 요청에서 `studentNo`만 바꿔 가입을 한 번 더 신청한다. 응답의 `id`를 주소에 넣고, 4.3에서 받은 관리자 계정의 토큰(`$TOKEN`)으로 승인한다. 아래 예시의 `2`가 그 `id`다.

```bash
curl -X POST http://localhost:8080/api/v1/admin/users/2/approve -H "Authorization: Bearer $TOKEN"
```

응답의 `status`가 `ACTIVE`이면 승인된 계정으로 로그인할 수 있다. 승인 대기 중인 계정의 `id`는 사용자 목록(4.6)에서도 확인할 수 있다.

### 4.5 SSH 키 등록

인스턴스에 접속할 때 본인 확인에 사용할 공개 키를 계정에 등록한다. 키가 없으면 아래 명령으로 먼저 만든다. 이미 있으면 이 명령은 건너뛴다.

```bash
ssh-keygen -t ed25519
```

키는 파일 두 개로 만들어진다. 이 가운데 `.pub`으로 끝나는 공개 키 파일의 내용을 등록한다. `.pub`이 붙지 않은 개인 키는 **어디에도 올리지 않는다.**

```bash
curl -X POST http://localhost:8080/api/v1/users/me/ssh-keys \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d "{\"name\": \"노트북\", \"publicKey\": \"$(cat ~/.ssh/id_ed25519.pub)\"}"
```

```json
{"id":1,"name":"노트북","keyType":"ssh-ed25519","fingerprint":"SHA256:…","createdAt":"2026-11-20T01:23:45Z"}
```

응답의 `fingerprint`는 `ssh-keygen -lf ~/.ssh/id_ed25519.pub`의 출력에 있는 `SHA256:…` 값과 같다. 지금은 키를 등록하고 삭제하는 기능만 있다. 등록한 키로 인스턴스에 접속하는 기능은 Runner 연동을 구현한 뒤에 사용할 수 있다.

### 4.6 사용자와 연구실 관리

관리자 토큰으로 호출한다. 사용자 목록에서는 승인 대기 중인 계정이 맨 위에 나온다. 승인 대기 계정만 조회하려면 다음과 같이 호출한다.

```bash
curl "http://localhost:8080/api/v1/admin/users?status=PENDING" -H "Authorization: Bearer $TOKEN"
```

연구실을 만들고 계정의 역할과 소속을 지정한다. 아래 예시에서 주소의 `2`는 사용자 `id`이고, `labId`의 `1`은 방금 만든 연구실의 `id`다.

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

### 4.7 API 문서

API마다 요청과 응답의 형식, 반환하는 오류 코드를 OpenAPI 명세로 정리해 두었다. 보는 방법은 두 가지다.

**백엔드를 실행하지 않고 보기.** 저장소의 [openapi.yaml](openapi.yaml)을 OpenAPI를 지원하는 도구로 연다. Swagger Editor(`https://editor.swagger.io`)에 파일 내용을 붙여 넣거나, Postman에서 Import하거나, IDE의 OpenAPI 미리 보기 기능을 사용한다.

**백엔드를 실행하고 보기.** 브라우저에서 API 목록을 확인하고 바로 호출해 볼 수 있다.

- Swagger UI: `http://localhost:8080/swagger-ui.html`
- OpenAPI 명세: `http://localhost:8080/v3/api-docs`(JSON), `http://localhost:8080/v3/api-docs.yaml`(YAML)

Swagger UI에서 자물쇠 아이콘이 있는 API는 로그인이 필요하다. 다음 순서로 호출한다.

1. `POST /api/v1/auth/login`을 펼치고 **Try it out**을 누른 뒤, 학번과 비밀번호를 입력하고 **Execute**를 누른다.
2. 응답의 `accessToken` 값을 복사한다.
3. 화면 위쪽의 **Authorize**를 누르고 `bearer-key` 입력란에 복사한 값을 붙여 넣는다. 앞에 `Bearer`는 붙이지 않는다.

재발급과 로그아웃의 `refresh_token` 입력란은 비워 둔다. 로그인하면 브라우저가 쿠키를 자동으로 보낸다. Runner 연동 API(`/internal/runner/**`)는 **Authorize** 창의 `runner-token` 입력란에 토큰을 입력한 뒤 호출한다. 연결 보고에는 공용 토큰을, 나머지에는 연결 보고로 받은 장비별 토큰을 넣는다.

`docs/openapi.yaml`은 코드에서 만든 파일이다. API를 변경했다면 아래 명령으로 파일을 다시 만들어 함께 커밋한다. 파일이 코드와 다르면 `sh gradlew test`가 `OpenApiDocsTest`에서 실패한다.

```bash
sh gradlew test --tests '*OpenApiDocsTest' -PupdateOpenApi
```

배포 환경(`prod`)에서는 Swagger UI와 OpenAPI 명세를 제공하지 않는다.

### 4.8 프런트엔드 연동

백엔드에는 다른 출처의 요청을 허용하는 설정(CORS)이 없다. 그래서 다른 포트에서 실행한 프런트엔드가 `localhost:8080`을 직접 호출하면 브라우저가 응답을 차단한다.

프런트엔드 개발 서버에 프록시를 설정해 `/api/v1`으로 시작하는 요청을 `http://localhost:8080`으로 전달한다. 그러면 브라우저가 같은 출처의 요청으로 처리하므로 리프레시 쿠키도 정상적으로 전달된다.

이름, 사유처럼 사용자가 입력한 값을 화면에 표시할 때는 HTML로 그대로 삽입하지 않고 이스케이프한다. 다른 사용자가 입력한 값이 관리자 화면에 표시되기 때문이다.

### 4.9 DB 직접 조회

```bash
docker compose exec db psql -U gpu -d gpu_platform
```

`\dt`로 테이블 목록을 확인하고, `SELECT id, student_no, role, status FROM users;` 같은 SQL로 데이터를 조회한다. 종료하려면 `\q`를 입력한다.

DB 도구(DBeaver, IntelliJ 등)로 접속할 때는 주소 `localhost`, 포트 `5432`(`DB_PORT`를 변경했다면 변경한 값), DB `gpu_platform`, 사용자 `gpu`를 입력한다. 비밀번호는 `.env`의 `DB_PASSWORD` 값이다.

## 5. API 개요

API 목록과 호출하기 전에 알아 둘 규칙을 정리했다. 요청과 응답의 필드, API별 오류 코드는 [openapi.yaml](openapi.yaml)이나 Swagger UI(4.7)에서 확인한다.

### 5.1 공통 사항

- 표의 "토큰"은 로그인할 때 발급된 액세스 토큰이며, `Authorization: Bearer <토큰>` 헤더에 넣어 보낸다. "관리자 토큰"은 관리자 계정의 액세스 토큰이다.
- 성공 응답은 표에 따로 적지 않으면 `200`이다.
- 오류 응답은 `{"code": "ACCOUNT_PENDING", "message": "…"}` 형식이다. 입력이 잘못되면 `400 VALIDATION_FAILED`를 반환한다. 요청 본문의 필드 검증에 실패한 경우에는 필드 이름과 이유가 `fieldErrors`에 추가된다.
- 인증과 권한 오류는 로그인이 필요한 모든 API에 공통이다.

  | 경우 | 응답 |
  |---|---|
  | 토큰이 없거나 올바르지 않다. 로그아웃한 로그인의 토큰이다 | `401 TOKEN_INVALID` |
  | 토큰이 만료됐다 | `401 TOKEN_EXPIRED` |
  | 관리자 API를 관리자가 아닌 계정으로 호출했다 | `403 FORBIDDEN` |
  | 관리자가 비활성화한 계정이다 | `403 ACCOUNT_DISABLED` |
  | 임시 비밀번호를 아직 변경하지 않았다(내 정보 조회와 비밀번호 변경은 제외) | `403 PASSWORD_CHANGE_REQUIRED` |

- 페이지 단위로 조회하는 목록의 응답은 `{"content": [...], "page": 0, "size": 20, "totalElements": 7, "totalPages": 1}` 형식이다. `page`는 0부터 시작하고, `size`의 기본값은 20, 최댓값은 100이다.
- 시각은 UTC 기준이며 `2026-11-20T01:23:45Z` 형식이다.
- 요청 본문은 JSON으로 보낸다. JSON이 아니면 `415 UNSUPPORTED_MEDIA_TYPE`을 반환한다. 본문은 1MB까지, 문자열 값 하나는 100,000자까지 허용하며 초과하면 `400 VALIDATION_FAILED`를 반환한다.
- 본문에 나오는 설정값(`app.*`)은 `src/main/resources/application.yaml`에 있다.

상태 값은 다음과 같다.

| 대상 | 상태 |
|---|---|
| 계정 | 승인 대기(`PENDING`), 사용 중(`ACTIVE`), 비활성(`DISABLED`) |
| 장비 | 등록 대기(`DISCOVERED`), 측정 중(`PENDING`), 운영 전(`READY`), 운영 중(`ACTIVE`), 비우는 중(`DRAINING`), 측정 실패(`CALIBRATION_FAILED`) |
| 인스턴스(활성) | 접수(`REQUESTED`), 준비 중(`PROVISIONING`), 실행 중(`RUNNING`), 종료 중(`STOPPING`) |
| 인스턴스(끝난 상태) | 종료됨(`STOPPED`), 거절됨(`REJECTED`), 시작 실패(`FAILED`), 상실됨(`LOST`) |

### 5.2 계정과 인증

| 메서드와 경로 | 설명 | 인증 |
|---|---|---|
| `POST /api/v1/auth/signup` | 가입 신청(`201`) | 없음 |
| `POST /api/v1/auth/login` | 로그인. 액세스 토큰은 응답 본문으로, 리프레시 토큰은 쿠키로 전달된다 | 없음 |
| `POST /api/v1/auth/refresh` | 액세스 토큰 재발급 | 리프레시 쿠키 |
| `POST /api/v1/auth/logout` | 로그아웃(`204`) | 리프레시 쿠키 |
| `GET /api/v1/users/me` | 내 정보 조회 | 토큰 |
| `PATCH /api/v1/users/me/password` | 비밀번호 변경(`204`) | 토큰 |
| `GET /api/v1/users/me/ssh-keys` | 내 SSH 키 목록 조회 | 토큰 |
| `POST /api/v1/users/me/ssh-keys` | SSH 키 등록(`201`) | 토큰 |
| `DELETE /api/v1/users/me/ssh-keys/{keyId}` | SSH 키 삭제(`204`) | 토큰 |

가입할 때의 입력 규칙은 다음과 같다.

| 필드 | 규칙 |
|---|---|
| `studentNo` | 영문 소문자와 숫자 4~20자 |
| `password` | 8~72자. 영문과 숫자를 모두 포함해야 하고, 공백과 한글은 사용할 수 없다 |
| `name` | 50자 이하. 글자나 숫자로 시작해야 하고, 그 밖에는 공백과 기호 `. , ' · ( ) -`만 사용할 수 있다 |

- 같은 IP에서는 한 시간에 10번까지만 가입을 신청할 수 있다. 초과하면 `429 TOO_MANY_REQUESTS`를 반환한다.
- 같은 계정으로 15분 안에 비밀번호를 10번 틀리면 로그인과 비밀번호 변경 요청에 `429 TOO_MANY_REQUESTS`를 반환한다. 제한은 최대 15분 동안 이어지고, 그동안에는 올바른 비밀번호도 거절한다. 비밀번호를 변경할 때 현재 비밀번호를 틀린 횟수도 함께 센다. 같은 IP에서 15분 안에 100번 틀리면 계정과 관계없이 로그인을 같은 방식으로 제한한다(설정값 `app.auth.password-attempts`).
- 재발급과 로그아웃에는 로그인할 때 받은 `refresh_token` 쿠키를 사용한다. curl로 호출할 때는 로그인 요청에 `-c <쿠키 파일>`, 로그아웃 요청에 `-b <쿠키 파일>` 옵션을 추가한다. 재발급하면 쿠키가 새 값으로 바뀌므로 재발급 요청에는 `-b <쿠키 파일> -c <쿠키 파일>`을 함께 지정한다. 쿠키 파일은 저장소 밖에 둔다.
- 리프레시 토큰은 14일 동안 유효하고, 재발급할 때마다 유효 기간이 다시 14일로 늘어난다. 한 번 사용한 리프레시 토큰은 다시 사용할 수 없다.
- 로그아웃하면 그 로그인에서 발급한 액세스 토큰과 리프레시 토큰을 바로 사용할 수 없다(`401 TOKEN_INVALID`). 비밀번호를 변경하면 다른 기기에서는 모두 로그아웃되고, 관리자가 계정을 비활성화하거나 비밀번호를 초기화하면 모든 기기에서 로그아웃된다.
- Redis에 연결할 수 없으면 로그인과 로그인이 필요한 API가 `500 INTERNAL_ERROR`를 반환하고, `/actuator/health`가 `503`과 `DOWN`을 반환한다.
- 등록할 수 있는 SSH 키 종류는 `ssh-ed25519`, `ssh-rsa`(2048비트 이상), `ecdsa-sha2-nistp256`, `ecdsa-sha2-nistp384`, `ecdsa-sha2-nistp521`이다. 키는 계정마다 최대 10개다.

### 5.3 사용자와 연구실 관리

| 메서드와 경로 | 설명 | 인증 |
|---|---|---|
| `GET /api/v1/admin/users` | 사용자 목록 조회. 학번, 이름, 역할, 소속, 상태로 조회할 수 있다 | 관리자 토큰 |
| `POST /api/v1/admin/users/{userId}/approve` | 가입 승인. 승인과 동시에 역할과 소속을 지정할 수 있다 | 관리자 토큰 |
| `PATCH /api/v1/admin/users/{userId}` | 역할, 소속, 이름, 상태 변경. 본문에는 변경할 필드만 넣는다 | 관리자 토큰 |
| `DELETE /api/v1/admin/users/{userId}` | 가입 신청 거절, 잘못 만든 계정 삭제(`204`) | 관리자 토큰 |
| `POST /api/v1/admin/users/{userId}/reset-password` | 비밀번호 초기화 | 관리자 토큰 |
| `GET /api/v1/admin/labs` | 연구실 목록 조회. 구성원 수, 장비 수, 구성원의 크레딧 합계를 포함한다 | 관리자 토큰 |
| `POST /api/v1/admin/labs` | 연구실 추가(`201`) | 관리자 토큰 |
| `PATCH /api/v1/admin/labs/{labId}` | 연구실 이름 수정 | 관리자 토큰 |

- 역할은 `STUDENT`(수강생), `RESEARCHER`(연구자), `ADMIN`(관리자) 중 하나다. `labId`를 `null`로 보내면 소속이 해제된다.
- `PATCH`로 지정할 수 있는 상태는 `ACTIVE`와 `DISABLED`다. 승인 대기 계정에 `status`를 보내면 `400 VALIDATION_FAILED`를 반환하므로, 승인하거나 삭제한다.
- 역할을 변경하면 이미 발급된 토큰에도 즉시 적용된다. `DISABLED`로 변경한 계정으로는 로그인할 수 없다.
- 인스턴스 이력이나 크레딧 내역이 있는 계정, 크레딧을 부여하거나 조정한 적이 있는 관리자 계정은 삭제할 수 없다(`409 USER_IN_USE`). 이런 계정은 `DISABLED`로 변경한다.
- 비밀번호를 초기화하면 응답에 임시 비밀번호가 포함되며, 이 값은 다시 조회할 수 없다. 초기화한 계정으로 로그인하면 응답의 `mustChangePassword`가 `true`이고, 비밀번호를 변경하기 전에는 내 정보 조회와 비밀번호 변경을 제외한 모든 API가 `403 PASSWORD_CHANGE_REQUIRED`를 반환한다.
- 관리자는 자기 계정의 역할과 상태를 변경하거나 자기 계정을 삭제할 수 없다(`403 FORBIDDEN`). 관리자가 한 명도 남지 않는 상황을 막기 위해서다.

### 5.4 이미지와 화면 설정

| 메서드와 경로 | 설명 | 인증 |
|---|---|---|
| `GET /api/v1/images` | 인스턴스를 생성할 때 선택할 수 있는 이미지 목록. 활성화된 이미지만 포함하며 기본 이미지가 맨 앞에 나온다 | 토큰 |
| `GET /api/v1/config` | 화면에서 사용하는 설정값. 접속 주소, 접속 명령 템플릿, 내 역할의 동시 인스턴스 상한, 웹 푸시 공개 키(지금은 `null`) | 토큰 |
| `GET /api/v1/admin/images` | 이미지 목록 조회. 비활성화된 이미지도 포함한다 | 관리자 토큰 |
| `POST /api/v1/admin/images` | 이미지 추가(`201`) | 관리자 토큰 |
| `PATCH /api/v1/admin/images/{imageId}` | 이미지 수정. 본문에는 변경할 필드만 넣는다 | 관리자 토큰 |

- 기본 이미지는 하나만 지정할 수 있고 활성화된 상태여야 한다. 처음 만든 이미지가 기본 이미지로 지정되며, 다른 이미지를 `isDefault: true`로 수정하면 기본 이미지가 바뀐다. 기본 이미지를 비활성화하거나(`enabled: false`) 기본 지정을 해제하는(`isDefault: false`) 요청에는 `400 VALIDATION_FAILED`를 반환한다.
- 수정할 때 `libraries`와 `builtAt`을 `null`로 보내면 값이 삭제된다.

### 5.5 장비, 그래픽카드, 티어

| 메서드와 경로 | 설명 | 인증 |
|---|---|---|
| `GET /api/v1/tiers` | 인스턴스를 생성할 때 선택할 수 있는 티어 목록과 현재 자리 수. 수강생에게는 실습 티어만 반환한다 | 토큰 |
| `GET /api/v1/admin/nodes` | 장비 목록 조회. 카드별 자리와 연산 상한, 장비의 티어별 자리를 포함한다 | 관리자 토큰 |
| `POST /api/v1/admin/nodes/{nodeId}/register` | 등록 대기 장비 등록. 등록하면 측정 중 상태가 된다 | 관리자 토큰 |
| `PATCH /api/v1/admin/nodes/{nodeId}` | 장비의 이름, 소유 연구실, 동시 인스턴스 상한 수정 | 관리자 토큰 |
| `POST /api/v1/admin/nodes/{nodeId}/calibrate` | 재측정 요청 접수(`202`). 측정 중 상태가 된다 | 관리자 토큰 |
| `POST /api/v1/admin/nodes/{nodeId}/open` | 운영 시작. 운영 전 장비가 운영 중 상태로 바뀌고 사용자에게 자리가 표시된다 | 관리자 토큰 |
| `POST /api/v1/admin/nodes/{nodeId}/drain`, `…/resume` | 비우기(새 인스턴스를 배치하지 않음)와 비우기 해제 | 관리자 토큰 |
| `DELETE /api/v1/admin/nodes/{nodeId}` | 장비 삭제(`204`) | 관리자 토큰 |
| `GET /api/v1/admin/gpus` | 그래픽카드 목록 조회. 카드별로 지정한 자리와 사용 중인 양을 포함한다 | 관리자 토큰 |
| `PUT /api/v1/admin/gpus/{gpuId}/tiers` | 카드 나누기. 카드에 티어별 자리 수를 지정한다. 보낸 내용으로 카드의 자리 전체를 덮어쓴다 | 관리자 토큰 |
| `GET /api/v1/admin/tiers` | 티어 목록 조회. 비활성화된 티어도 포함한다 | 관리자 토큰 |
| `POST /api/v1/admin/tiers` | 티어 추가(`201`). 티어를 만들면서 카드에 자리를 추가할 수도 있다 | 관리자 토큰 |
| `PATCH /api/v1/admin/tiers/{tierId}` | 티어 수정. 본문에는 변경할 필드만 넣는다 | 관리자 토큰 |

- GPU 서버가 백엔드에 처음 연결하면 장비가 등록 대기 상태로 목록에 나타난다. 이후 등록, 측정, 카드 나누기, 운영 시작을 차례로 거쳐야 사용자에게 자리가 표시된다. 지금은 연결 보고와 측정 보고를 처리하지 않으므로 장비 목록과 그래픽카드 목록이 비어 있다. 티어는 만들 수 있지만 자리 수는 0으로 표시된다.
- 자리 하나의 필요량은 `티어의 가용 크기 + 카드 모델의 손실 + 여유분`이다. 카드 나누기는 자리별 필요량의 합계가 카드의 풀 이내일 때만 저장된다. 다만 자리마다 1MiB까지는 초과를 허용한다(설정값 `app.tier.smaller-tolerance-mib`). 용량이 남는 것은 허용한다.
- 자리의 연산 상한(`computeLimitPct`)은 입력하는 값이 아니다. 카드를 나눈 결과로 계산해 응답에 포함한다.
- 장비의 `online`은 마지막 보고가 30초 이내에 있었는지를 나타낸다(설정값 `app.node.offline-seconds`).
- 등록 대기 장비는 언제든 삭제할 수 있고, 그 밖의 장비는 인스턴스 이력이 없을 때만 삭제할 수 있다.

요청이 거절되는 경우는 다음과 같다.

| 경우 | 응답 |
|---|---|
| 현재 상태에서 할 수 없는 작업이다. 예: 등록 대기가 아닌 장비의 등록, 운영 전이 아닌 장비의 운영 시작, 측정 중인 장비의 카드 나누기 | `409 INVALID_NODE_STATE` |
| 운영을 시작할 조건이 맞지 않는다. 자리를 지정한 카드가 있어야 하고, 필요량의 합계가 풀을 초과한 카드가 없어야 하며, 장비가 온라인이어야 한다. 이유는 `message`에 담긴다 | `409 NODE_NOT_READY` |
| 활성 인스턴스가 있는 장비를 재측정하려 했다 | `409 NODE_NOT_EMPTY` |
| 인스턴스 이력이 있는 장비를 삭제하려 했다 | `409 NODE_IN_USE` |
| 자리별 필요량의 합계가 카드의 풀을 초과한다 | `409 GPU_PLAN_TOO_LARGE` |
| 자리 수를 사용 중인 수보다 적게 줄이려 했다 | `409 GPU_TIER_IN_USE` |

### 5.6 인스턴스

| 메서드와 경로 | 설명 | 인증 |
|---|---|---|
| `GET /api/v1/instances` | 내 인스턴스 목록 조회. 최신순으로 정렬한다 | 토큰 |
| `POST /api/v1/instances` | 인스턴스 생성 요청 접수(`201`) | 토큰 |
| `GET /api/v1/instances/{instanceId}` | 인스턴스 상세 조회. 다른 사용자의 인스턴스에는 `404`를 반환한다. 관리자는 모든 인스턴스를 조회할 수 있다 | 토큰 |
| `DELETE /api/v1/instances/{instanceId}` | 인스턴스 종료 요청 접수(`202`). 종료 중 상태가 된다 | 토큰 |
| `GET /api/v1/admin/instances` | 전체 인스턴스 목록 조회. 사용자, 티어, 장비, 상태로 조회할 수 있다 | 관리자 토큰 |
| `POST /api/v1/admin/instances/{instanceId}/force-stop` | 강제 종료 요청 접수(`202`). 사유를 함께 보낸다 | 관리자 토큰 |

생성 요청은 아래 순서로 확인하며, 먼저 해당하는 응답을 반환한다.

| 경우 | 응답 |
|---|---|
| 없는 티어를 선택했다 | `400 VALIDATION_FAILED` |
| 비활성화된 티어를 선택했거나, 수강생이 실습 티어가 아닌 티어를 선택했다 | `403 TIER_NOT_ALLOWED` |
| 없거나 비활성화된 이미지를 선택했다. 또는 이미지를 생략했는데 기본 이미지가 없다(이미지를 하나도 등록하지 않은 경우) | `400 VALIDATION_FAILED` |
| 동시 인스턴스 상한을 넘었다. 상한은 수강생 1개, 그 밖의 역할 3개다(설정값 `app.instance.max-active`) | `409 INSTANCE_LIMIT_EXCEEDED` |
| 같은 이름의 인스턴스가 이미 활성 상태다. 이름 없는 기본 인스턴스도 하나만 만들 수 있다. 끝난 인스턴스의 이름은 다시 사용할 수 있다 | `409 INSTANCE_NAME_DUPLICATED` |
| 선택한 티어에 빈 자리가 없다. 지금은 운영 중인 장비가 없어, 위의 확인을 통과한 요청은 모두 여기서 거절된다 | `409 NO_CAPACITY` |
| 크레딧 강제가 켜져 있고 추정 잔액이 0 이하다(5.7) | `409 INSUFFICIENT_CREDIT` |

- 인스턴스 이름(`name`)은 영문 소문자와 숫자 1~12자다. 생략하거나 빈 문자열로 보내면 이름 없는 기본 인스턴스가 된다.
- 생성 요청이 접수되면 인스턴스는 접수 상태가 된다. Runner가 2분 안에(설정값 `app.runner.request-timeout-seconds`) 요청을 가져가지 않으면 시작 실패(사유 `RUNNER_TIMEOUT`)로 처리된다. Runner가 가져가기 전에 종료를 요청한 인스턴스는 종료 중 상태로 있다가 생성한 지 2분이 지나면 종료됨으로 바뀐다. 30초마다 확인하므로 최대 30초 늦을 수 있다.
- 인스턴스의 크기, 요율, 디스크 할당량, 이미지는 생성 시점의 값으로 고정된다. 티어나 이미지를 나중에 수정해도 이미 생성한 인스턴스의 값은 바뀌지 않는다.
- 접속 방법(`sshCommand`, `connection`)은 실행 중인 인스턴스의 소유자에게만 반환한다. 관리자가 다른 사용자의 인스턴스를 조회하면 두 필드는 `null`이다.
- 접수, 준비 중, 실행 중 상태인 인스턴스만 종료할 수 있다. 이미 종료 중인 인스턴스에 다시 요청하면 `202`를, 끝난 인스턴스에 요청하면 `409 INVALID_INSTANCE_STATE`를 반환한다.
- 종료 사유의 상세(`endMessage`)는 관리자에게는 항상 반환한다. 소유자에게는 관리자가 입력한 강제 종료 사유와 시간 초과 안내만 반환하고, Runner가 보낸 메시지는 반환하지 않는다.
- 관리자가 강제 종료하면 사유(1~200자)가 기록된다. 이미 종료 중이거나 끝난 인스턴스는 강제 종료할 수 없다(`409 INVALID_INSTANCE_STATE`).

### 5.7 크레딧

| 메서드와 경로 | 설명 | 인증 |
|---|---|---|
| `GET /api/v1/users/me/credits` | 내 크레딧 조회. 추정 잔액, 정산된 잔액, 시간당 사용량, 남은 시간을 반환한다 | 토큰 |
| `GET /api/v1/users/me/credits/transactions` | 내 크레딧 내역(부여, 조정, 사용분) 조회. 최신순으로 정렬한다 | 토큰 |
| `POST /api/v1/admin/credits/grants` | 크레딧 부여와 조정(`201`). 한 번에 200명까지 지정할 수 있다 | 관리자 토큰 |
| `GET /api/v1/admin/credits/transactions` | 전체 사용자의 크레딧 내역 조회. 학번, 이름, 종류, 기간으로 조회할 수 있다 | 관리자 토큰 |

- 부여(`GRANT`)는 양수만, 조정(`ADJUST`)은 음수도 허용한다. 조정에는 사유(`memo`)가 필요하다. 금액은 소수 둘째 자리까지 입력하며 절댓값은 1,000,000 이하여야 한다. 금액이 0이거나, 음수 조정으로 잔액이 0보다 작아지면 `400 INVALID_AMOUNT`를 반환한다.
- 여러 명에게 한 번에 부여할 때 대상 중 한 명이라도 조건에 맞지 않으면 아무에게도 적용하지 않는다. 존재하지 않는 사용자가 있으면 `404`, 승인 대기 계정이 있으면 `400`을 반환한다. 사용자별 잔액은 사용자 목록의 `creditBalance`에서 확인한다.
- 사용분(`USAGE`)은 실행된 인스턴스가 끝날 때 `요율 × 실행 시간`으로 한 번에 정산한다. 실행 중에는 내역에 항목이 추가되지 않으며, 내 크레딧의 `balance`는 지금까지의 사용분을 뺀 추정 잔액이다.
- 크레딧 강제는 남은 크레딧이 없으면 인스턴스 생성을 거절하고, 실행 중에 크레딧이 모두 소진되면 그 사용자의 인스턴스를 중지하는 기능이며, 기본으로 꺼져 있다(설정값 `app.credit.enforce`, 환경 변수 `CREDIT_ENFORCE`). 배포 구성(`deploy/compose.yaml`)은 이 값을 `true`로 넘겨 켜 둔다. 켜면 남은 혜택과 추정 잔액의 합이 0일 때 생성 요청에 `409 INSUFFICIENT_CREDIT`을 반환하고, 1분마다 확인해 크레딧이 모두 소진된 사용자의 인스턴스를 종료 사유 `CREDIT_EXHAUSTED`로 중지하며 `CREDIT_STOPPED` 알림을 남긴다. 꺼져 있으면 잔액이 0이어도 인스턴스를 생성할 수 있고 중지하지도 않는다.
- 잔액은 0 아래로 내려가지 않는다. 정산은 남은 잔액까지만 차감하므로, 크레딧이 소진된 뒤 인스턴스가 실제로 종료될 때까지의 사용분과 크레딧 강제가 꺼진 환경에서 잔액을 넘은 사용분은 차감하지 않는다. DB에도 `credit_balance >= 0` 제약이 있다.
- 관리자의 내역 조회에서 `from`과 `to`는 ISO-8601 형식의 시각(예: `2026-11-13T00:00:00Z`)이며, `from` 이상 `to` 미만인 내역을 조회한다.

### 5.8 알림과 이벤트

| 메서드와 경로 | 설명 | 인증 |
|---|---|---|
| `GET /api/v1/notifications` | 내 알림 목록 조회. 읽지 않은 알림 수를 포함한다. 최신순으로 정렬한다 | 토큰 |
| `POST /api/v1/notifications/read` | 지금까지의 알림을 모두 읽음으로 처리한다(`204`) | 토큰 |
| `GET /api/v1/admin/events` | 이벤트 피드 조회. 종류, 심각도, 장비, 인스턴스로 조회할 수 있다. 최신순으로 정렬한다 | 관리자 토큰 |

- 알림이 생성되는 경우는 내 인스턴스의 시작 실패, 거절, 비정상 종료, 상실, 관리자의 강제 종료, 크레딧 부족(`CREDIT_LOW`)이다. 지금은 인스턴스를 생성할 수 없어 로컬에서 확인할 수 있는 알림이 없다.
- 읽음 여부는 알림마다 저장하지 않는다. `POST /api/v1/notifications/read`를 마지막으로 호출한 시각 이후에 생성된 알림을 읽지 않은 알림으로 본다.
- 크레딧 부족 알림은 실행 중인 인스턴스가 있고 남은 시간이 1시간 미만인 사용자에게 24시간에 한 번 생성된다.
- 관리자의 이벤트 피드에는 사용자 알림 외에 가입 신청(`USER_SIGNUP_REQUESTED`)과 장비의 보고 끊김, 재개(`NODE_OFFLINE`, `NODE_ONLINE`)도 기록된다. 지금은 가입 신청 이벤트를 확인할 수 있다.

### 5.9 Runner 연동 API(미구현)

GPU 서버마다 도는 Runner가 호출하는 API다. Runner는 시작할 때 연결 보고를 보내고, 2초마다 동기화, 5초마다 하트비트를 보내며, 인스턴스의 상태가 바뀔 때마다 상태를 보고한다.

| 메서드와 경로 | 설명 | 인증 |
|---|---|---|
| `POST /internal/runner/nodes/connect` | GPU 서버 연결 보고. 처음이면 등록 대기 장비를 만들고 장비별 토큰을 한 번 발급한다 | 공용 토큰 |
| `GET /internal/runner/sync` | 자기 장비가 맞춰야 할 기대 상태 조회(장비와 카드의 자리, 자기 장비의 활성 인스턴스, 배치를 기다리는 인스턴스) | 장비별 토큰 |
| `POST /internal/runner/instances/{instanceId}/status` | 인스턴스 상태 보고. `PROVISIONING`은 선점이다 | 장비별 토큰 |
| `POST /internal/runner/heartbeat` | 하트비트 보고. 카드 상태와 인스턴스의 GPU 메모리 사용량을 함께 보낼 수 있다 | 장비별 토큰 |
| `POST /internal/runner/nodes/{nodeId}/calibration` | 장비 측정 결과 보고 | 장비별 토큰 |

- 연결 보고는 `.env`의 `RUNNER_API_TOKEN` 값(공용 토큰)을 `Authorization: Bearer <토큰>` 헤더에 넣어 보낸다(3.2). 응답의 `nodeToken`이 장비별 토큰이며, 장비에 토큰이 없을 때 한 번만 온다. 나머지 API는 장비별 토큰으로만 호출할 수 있다. 토큰이 없거나 일치하지 않으면 `401 TOKEN_INVALID`이고, 관리자 계정의 액세스 토큰으로도 호출할 수 없다.
- 장비별 토큰으로는 자기 장비와 자기 장비에 배치된 인스턴스만 보고할 수 있다. 다른 장비의 인스턴스를 가리키면 `404`다. 관리자가 장비 토큰을 초기화하면(`POST /api/v1/admin/nodes/{nodeId}/token/revoke`) 이전 토큰은 `401`이 되고, 다음 연결 보고가 새 토큰을 준다.
- 배치는 Runner가 선점한다. 배치를 기다리는 인스턴스는 그 티어의 자리가 있는 장비들의 동기화에 함께 보이고, 먼저 `PROVISIONING`을 보고한 장비가 가져간다. 늦은 쪽은 `409 ALREADY_PLACED`를 받는다.
- 요청과 응답의 필드는 [openapi.yaml](openapi.yaml)의 `Runner 연동` 그룹에 있다. 처리 규칙은 `runner/service/RunnerReportService.java`와 `RunnerSyncService.java`의 주석에 있다.
- 이 밖의 `/internal/**` 경로는 모두 차단되어 있다.

### 5.10 기타

| 메서드와 경로 | 설명 | 인증 |
|---|---|---|
| `GET /actuator/health` | 상태 확인 | 없음 |
| `GET /swagger-ui.html`, `GET /v3/api-docs` | Swagger UI와 OpenAPI 명세(4.7) | 없음 |

## 6. 테스트 실행

```bash
sh gradlew test
```

- **Docker가 실행 중이어야 한다.** 테스트는 Testcontainers로 일회용 PostgreSQL과 Redis 컨테이너를 실행하고, 끝나면 삭제한다.
- 따라서 `.env`나 3.3에서 실행한 DB와 Redis가 없어도 테스트를 실행할 수 있다. 로컬 DB의 데이터에도 영향을 주지 않는다.
- 결과 보고서는 `build/reports/tests/test/index.html`에 생성된다.
- API를 변경한 뒤 `OpenApiDocsTest`가 실패하면 `docs/openapi.yaml`을 다시 만든다(4.7).

## 7. 종료와 초기화

| 작업 | 방법 |
|---|---|
| 백엔드 종료 | 백엔드를 실행한 터미널에서 `Ctrl + C`를 누른다 |
| DB와 Redis 종료(데이터 유지) | `docker compose down` |
| DB와 Redis 다시 실행 | `docker compose up -d --wait` |
| DB와 Redis 초기화 | `docker compose down -v`를 실행한 뒤 다시 실행한다 |
| 로그인 세션만 삭제(DB 데이터 유지) | `docker compose exec redis redis-cli FLUSHDB` |

`-v`는 데이터까지 삭제하는 옵션이다. 가입한 계정과 로그인 세션이 모두 삭제된다.

## 8. 문제 해결

요청이 거절되면 백엔드를 실행한 터미널에 거절된 요청과 오류 코드가 한 줄씩 출력된다. 이 로그를 먼저 확인한다.

```text
DEBUG ... GlobalExceptionHandler : POST /api/v1/auth/login → 401 INVALID_CREDENTIALS
```

이 로그는 로컬 프로필에서만 출력된다. 로그에 비밀번호와 토큰은 기록되지 않는다.

### 8.1 `docker compose up`이 실패할 때

| 증상 | 원인과 해결 |
|---|---|
| `required variable DB_PASSWORD is missing a value` | `.env`가 없거나 `DB_PASSWORD`가 비어 있다. 3.2를 참고해 값을 입력한다 |
| `required variable REDIS_PASSWORD is missing a value` | `.env`에 `REDIS_PASSWORD`가 없거나 비어 있다. Redis를 추가하기 전에 만든 `.env`에는 이 값이 없다. 3.2를 참고해 값을 입력한다 |
| `Bind for 127.0.0.1:5432 failed: port is already allocated` | 다른 프로그램이 5432 포트를 사용 중이다. `.env`의 `DB_PORT`를 `5433` 등으로 변경하고 3.3을 다시 실행한다 |
| `Bind for 127.0.0.1:6379 failed: port is already allocated` | 다른 프로그램이 6379 포트를 사용 중이다. `.env`의 `REDIS_PORT`를 `6380` 등으로 변경하고 3.3을 다시 실행한다 |

### 8.2 백엔드가 시작되지 않을 때

| 증상 | 원인과 해결 |
|---|---|
| `Port 8080 was already in use`가 출력되거나, `localhost:8080`에서 다른 프로그램의 응답이 온다 | 다른 프로그램이 8080 포트를 사용 중이다. `.env`의 `SERVER_PORT`를 `18080` 등으로 변경하고 백엔드를 다시 실행한다. 주소도 `http://localhost:18080`으로 바뀐다 |
| `Property: app.jwt.secret` … `공백일 수 없습니다`(또는 `must not be blank`) | `JWT_SECRET`이 비어 있다. 3.2를 참고해 값을 입력한다 |
| `액세스 토큰 서명 키(JWT_SECRET)는 32바이트 이상이어야 합니다` | `JWT_SECRET`이 32자보다 짧다. 3.2의 명령으로 다시 만든다 |
| `Runner 토큰(RUNNER_API_TOKEN)은 32자 이상이어야 합니다` | `RUNNER_API_TOKEN`이 32자보다 짧다. 32자 이상의 값을 입력하거나 비워 둔다 |
| `FATAL: password authentication failed for user "gpu"` | DB를 처음 실행한 뒤에 `DB_PASSWORD`를 변경했다. 비밀번호는 DB를 처음 생성할 때만 적용된다. 원래 값으로 되돌리거나 `docker compose down -v`로 DB를 다시 생성한다. 값에 따옴표나 특수문자가 있거나 끝에 공백이 붙어 있어도 같은 오류가 발생한다 |
| `Connection to localhost:5432 refused` 또는 `localhost:5432 에 대한 연결이 거부되었습니다` | DB가 실행 중이 아니다. `docker compose up -d --wait`를 실행한다 |
| `Migration checksum mismatch` | 이미 적용된 `db/migration` 파일이 수정되었다. `docker compose down -v`로 로컬 DB를 다시 생성한다 |
| `Cannot find a Java installation … languageVersion=17` | JDK 17이 없다. 설치한 뒤 다시 실행한다 |
| `./gradlew: Permission denied` | 저장소의 `gradlew`에는 실행 권한이 없다. `sh gradlew …`로 실행한다 |

### 8.3 API 응답이 예상과 다를 때

| 증상 | 원인과 해결 |
|---|---|
| 로그인하면 `500 INTERNAL_ERROR` 응답이 오고 로그에 `Unable to connect to Redis`가 출력된다 | Redis가 실행 중이 아니다. `docker compose up -d --wait`를 실행한다 |
| 로그에 `WRONGPASS` 또는 `NOAUTH`가 출력된다 | Redis를 처음 실행한 뒤에 `REDIS_PASSWORD`를 변경했다. `docker compose up -d --wait`를 다시 실행하면 컨테이너가 새 값으로 다시 만들어진다 |
| 올바른 토큰으로 `/internal/runner/nodes/connect`를 호출해도 `401 TOKEN_INVALID` 응답이 온다 | `.env`에 `RUNNER_API_TOKEN`이 없거나 비어 있다. 이때는 백엔드를 실행할 때 로그에 `Runner 토큰(RUNNER_API_TOKEN)이 없습니다`가 출력된다. 값을 입력하고 백엔드를 다시 실행한다 |
| 연결 보고는 되는데 동기화와 보고가 `401 TOKEN_INVALID`다 | 공용 토큰으로 호출했다. 연결 보고의 응답으로 받은 장비별 토큰(`tfxn_`으로 시작)을 쓴다. 토큰을 잃었으면 관리자가 장비 토큰을 초기화한 뒤 연결 보고를 다시 보낸다 |
| SSH 키를 등록하면 `400 SSH_KEY_INVALID` 응답이 온다 | 공개 키(`.pub` 파일) 한 줄을 그대로 입력했는지 확인한다. 개인 키, 여러 줄로 된 값, 2048비트 미만의 RSA 키, 지원하지 않는 종류의 키는 등록할 수 없다. 응답의 `message`에서 이유를 확인할 수 있다 |
| 가입을 신청하면 `429 TOO_MANY_REQUESTS` 응답이 온다 | 같은 PC에서 한 시간에 10번 넘게 신청했다. 백엔드를 다시 실행하면 횟수가 초기화된다 |
| 로그인하거나 비밀번호를 변경하면 `429 TOO_MANY_REQUESTS` 응답이 온다 | 15분 안에 비밀번호를 10번 틀렸다. 15분 정도 기다리거나 백엔드를 다시 실행한다 |
| `.env`를 수정했는데 반영되지 않는다 | 백엔드를 다시 실행한다. 셸이나 IDE에 같은 이름의 환경 변수가 설정되어 있으면 환경 변수의 값이 `.env`보다 우선한다 |

### 8.4 테스트가 실패할 때

| 증상 | 원인과 해결 |
|---|---|
| `Could not find a valid Docker environment` | Docker가 실행 중이 아니다 |
| `OpenApiDocsTest`가 실패한다 | API를 변경했는데 `docs/openapi.yaml`을 다시 만들지 않았다. 4.7의 명령으로 다시 만든다 |

## 9. 환경별 설정

배포를 준비하는 사람을 위한 내용이다. 로컬에서 실행할 때는 읽지 않아도 된다.

| 환경 | 프로필 | 설정 위치 | DB | Redis |
|---|---|---|---|---|
| 로컬 | `local`(기본) | `.env` 파일 | Docker Compose의 PostgreSQL | Docker Compose의 Redis |
| 배포 | `prod` | 서버의 환경 변수 | Amazon RDS(예정) | 미정(`REDIS_HOST`, `REDIS_PORT`, `REDIS_PASSWORD`, `REDIS_SSL`로 설정) |

- 로컬 환경 변수 목록은 `.env.example`에, 배포 환경 변수 목록은 `.env.prod.example`에 있다. 두 파일에는 변수 이름과 설명만 있고 비밀 값은 없다.
- 배포 환경의 Redis는 인터넷에서 접근할 수 없는 곳에 두고 비밀번호를 설정한다. Redis의 데이터가 사라지면 모든 사용자가 다시 로그인해야 하므로, 재시작해도 데이터가 유지되게 설정한다(로컬의 `compose.yaml`은 AOF를 사용한다).
- 배포 프로필은 `.env` 파일을 읽지 않는다. `SPRING_PROFILES_ACTIVE=prod`와 필요한 환경 변수를 프로세스에 직접 설정한다.
- **비밀 값은 저장소에 커밋하지 않는다.** 예시 파일에도 값은 넣지 않는다. 새 설정이 필요하면 값은 `.env`에, 변수 이름과 설명은 `.env.example`에 추가한다.

## 10. 폴더 구조

```text
docs/
├── backend-local-setup.md    이 문서
└── openapi.yaml              OpenAPI 명세. 코드에서 만든 파일이다(4.7)
CAPS-GPU-Server-Manage/
├── compose.yaml              로컬 DB와 Redis
├── .env.example              로컬 환경 변수 예시 (복사해 .env로 사용)
├── .env.prod.example         배포 환경 변수 이름
├── build.gradle              의존성
└── src/
    ├── main/java/CAPS/CAPS_GPU_Server_Manage/
    │   ├── auth/             가입 신청, 로그인, 토큰 재발급, 로그인 세션(Redis), 가입 신청 횟수와 비밀번호 시도 횟수 제한
    │   ├── user/             내 정보, SSH 키, 관리자의 사용자 관리(승인, 수정, 삭제, 비밀번호 초기화)
    │   ├── lab/              연구실 목록, 추가, 이름 수정
    │   ├── image/            이미지 목록, 추가, 수정
    │   ├── node/             장비 등록, 수정, 재측정 접수, 운영 시작, 비우기, 삭제, 그래픽카드와 모델
    │   ├── tier/             티어 목록, 추가, 수정, 카드 나누기, 자리와 연산 상한 계산
    │   ├── instance/         인스턴스 생성, 목록, 상세, 종료 접수, 관리자의 목록 조회와 강제 종료, 상태 전이
    │   ├── credit/           내 크레딧과 내역, 관리자의 부여, 조정, 내역 조회, 인스턴스가 끝날 때의 사용분 정산
    │   ├── event/            이벤트 기록, 관리자의 이벤트 피드, 내 알림과 읽음 처리, 장비 보고 끊김 감시, 크레딧 점검
    │   ├── runner/           Runner 연동 API(동기화, 상태 보고, 하트비트, 측정 보고, 연결 보고)
    │   └── global/           공통 설정, 오류 응답, 보안(JWT, 공용 토큰과 장비별 토큰), API 문서 설정, 화면용 설정값
    ├── main/resources/
    │   ├── application.yaml          공통 설정
    │   ├── application-local.yaml    로컬용 (.env를 읽는다)
    │   ├── application-prod.yaml     배포용 (환경 변수를 읽는다)
    │   └── db/migration/             DB 스키마. Flyway가 번호 순서대로 적용한다
    └── test/                 테스트
```

도메인 폴더(`auth`, `user`, `lab`, `image`, `node`, `tier`, `instance`, `credit`, `event`)는 `controller`, `service`, `repository`, `domain`, `dto`로 구성된다. `auth`는 저장하는 엔티티가 없어 `repository`와 `domain`이 없다. `runner`는 다른 도메인의 기능을 조합하므로 `controller`, `service`, `dto`만 있다.
