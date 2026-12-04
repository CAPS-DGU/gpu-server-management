# brand

로고 파일은 모두 원본에서 화면에 쓰는 크기에 맞춰 다시 만든 것이다. 색과 모양은 바꾸지 않았다.

| 파일 | 쓰는 곳 | 원본 |
|---|---|---|
| `dongguk-symbol.svg` | 머리글(28px), 로그인 화면(44px), 탭 아이콘 | 동국대학교 누리집 「UI다운로드」(`https://www.dongguk.edu/page/103`)의 Communicative Logo AI 파일(`/resources/ui/Communicative_Logo.zip`, 2026-12-04에 받음)에서 심볼의 도형 12개만 꺼낸 벡터 |
| `favicon-32.png`, `favicon-16.png` | SVG 아이콘을 못 쓰는 브라우저의 탭 아이콘 | 위 벡터를 그 크기로 그린 것 |
| `apple-touch-icon.png` | 휴대폰 홈 화면 아이콘(180px, 흰 바탕) | 위 벡터 |
| `caps-logo.png`, `caps-logo@2x.png`, `caps-logo@3x.png` | 화면 아래의 "Powered by" 표기(높이 20px, 화면 밀도별) | TF장 정상원이 2026-12-04에 제공한 CAPS 로고(심볼과 글자, PNG)에서 여백을 잘라 내고 줄인 것. 어두운 화면에서는 CSS로 밝기를 뒤집어 보인다 |

운영체제 로고(Debian, Ubuntu, Red Hat)는 파일이 아니라 `packages/shared/src/ui/oslogo.tsx`의 벡터다.
대학 로고의 사용 규정은 같은 누리집의 「디자인가이드」(`https://www.dongguk.edu/page/261`)에 있다.
