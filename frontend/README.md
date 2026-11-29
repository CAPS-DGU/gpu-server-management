# 프론트엔드

사용자 콘솔과 관리자 콘솔 두 웹 앱입니다. 클라우드 서비스처럼 앱, 빌드, 주소, 로그인을 따로 둡니다.

| 앱 | 폴더 | 주소 | 대상 |
| --- | --- | --- | --- |
| 사용자 콘솔 | `apps/console` | `https://dongguk-gpu.com` | 학생, 연구자: 인스턴스 생성과 접속, 홈, SSH 키, 크레딧 |
| 관리자 콘솔 | `apps/admin` | `https://admin.dongguk-gpu.com` | 관리자: GPU 서버, 카드의 자리, 인스턴스, 티어, 이미지, 사용자, 연구실, 크레딧, 홈, 이벤트 |
| 공용 패키지 | `packages/shared` | | API 클라이언트, 로그인 상태, 다국어, 표시 형식, 화면 부품, 디자인 토큰(CSS) |

React 19, TypeScript, Vite, React Router, TanStack Query를 씁니다. 화면 부품은 라이브러리 없이 `packages/shared/src/styles`의 CSS로 만들었습니다. 버전은 모두 고정했고 `package-lock.json`을 함께 올립니다.

## 실행

```sh
npm install
npm run dev:console        # http://localhost:5173, /api는 배포된 백엔드로 전달
npm run dev:admin          # http://localhost:5174
VITE_API_TARGET=http://localhost:8080 npm run dev:console   # 로컬 백엔드를 쓸 때
```

리프레시 쿠키에 `Secure`가 붙어 있어 `http://localhost`로 열어야 합니다(`127.0.0.1`에서는 브라우저가 쿠키를 저장하지 않습니다).

## 빌드와 배포

```sh
npm run typecheck
npm test          # 단위 테스트(vitest): 명단 파일 읽기, 입력 검사, 표시 형식
npm run i18n      # 번역할 영어 원문 문자열 목록, npm run i18n:check는 한국어 표에 빠진 문자열
npm run build              # apps/console/dist, apps/admin/dist
```

두 `dist`를 EC2의 `/opt/caps-gpu/www/console`, `/opt/caps-gpu/www/admin`에 복사하면 Caddy가 그대로 내보냅니다(`deploy/caddy/Caddyfile`). 컨테이너를 다시 시작할 필요는 없습니다.

## API 타입

`packages/shared/src/api/schema.ts`는 백엔드의 `docs/openapi.yaml`로 만든 파일입니다. API가 바뀌면 다시 만듭니다.

```sh
npm run gen:api
```

## 다국어

화면 문구는 영어 원문을 `t('Create instance')`처럼 그대로 씁니다. 한국어는 영어 화면을 다 만든 뒤 국내 클라우드 콘솔의 표현을 조사해 `원문 → 한국어` 표로 넣습니다(`registerLocale('ko', …)`). 문장을 하나씩 옮기지 않고 실제 콘솔에서 쓰는 말을 고르기 위해서입니다.

API의 오류 메시지는 한국어로 오므로, 화면은 오류 코드로 문구를 고릅니다(`packages/shared/src/labels.ts`).
