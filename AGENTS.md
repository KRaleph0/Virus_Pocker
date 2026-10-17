# 작업 규칙 (AGENTS.md)

이 저장소에서 작업하는 모든 팀원과, 팀원이 사용하는 코딩 도구가 따르는 규칙입니다.
저장소는 **GitHub 공개 저장소**로 운영합니다.

## 1. 실명·개인정보 금지 (모든 작업에 적용)

### 1.1 팀원 지칭

팀원은 **GitHub 닉네임으로만** 부릅니다.

| GitHub 닉네임 | 주 담당 |
|---|---|
| KRaleph0 | 기획, 게임 규칙, 서버, 클라이언트 게임 화면 |
| semplicevita | AI 참가자·관전자 기능 |
| (세 번째 팀원 — 닉네임 추가 예정) | |

### 1.2 금지 사항

저장소에 들어가는 모든 것(코드, 주석, 문서, 커밋 메시지, 이슈·PR, 테스트 데이터, 이미지, 산출물)에 아래를 넣지 않습니다.

- 실명 (성·이름·이니셜·영문 표기 포함)
- 개인 이메일, 전화번호, 개인 SNS 계정 등 개인 식별 정보
- 실명이 보이는 스크린샷이나 문서 (예: 개인 작업 환경 화면, 실명이 적힌 원본 기획서)

### 1.3 자료를 다룰 때

- 외부 참고 자료(기획서, 공지, 회의록 등)에 실명이 있어도 결과물에는 **GitHub 닉네임으로 바꿔** 씁니다. 누가 누구인지 확실하지 않으면 지칭하지 말고 담당 역할로만 씁니다.
- 이메일 주소·파일 이름·커밋 기록 등에서 실명을 **추측해 적지 않습니다.**
- 코딩 도구에 자료를 넣어 문서를 만든 경우, 커밋 전에 실명이 들어갔는지 검색해 확인합니다.
- 개인 작업 문서와 개인별 세부 작업 지침은 `private_docs/`에 둡니다 (git에서 제외됨). 공개해도 되는 것만 `docs/`에 둡니다.

### 1.4 커밋 작성자 정보

- `git config user.name` = GitHub 닉네임
- `git config user.email` = GitHub noreply 주소 (`숫자+닉네임@users.noreply.github.com`, GitHub → Settings → Emails에서 확인)
- 같은 화면의 "Block command line pushes that expose my email"을 켭니다.

## 2. 저장소 구조

| 경로 | 내용 | 담당 |
|---|---|---|
| `# 바이러스 포커 — 확정 결정사항 (재논의 전 먼저 확인).md` | 게임 규칙·결정사항 (규칙 판단의 기준) | KRaleph0 |
| `server/app.py` | WebSocket 전송, ticker | KRaleph0 |
| `server/virus_poker/game.py`, `cards.py` | 게임 규칙 엔진 | KRaleph0 |
| `server/virus_poker/lobby.py` | 방·세션·대리 진행 | KRaleph0 |
| `server/virus_poker/bot.py` | 규칙 봇 | KRaleph0 |
| `server/PROTOCOL.md` | 통신 프로토콜 | KRaleph0 |
| `server/virus_poker/ai/` | AI 참가자·관전자 | semplicevita |
| `server/tests/test_ai_*.py` | AI 기능 테스트 | semplicevita |
| `client/` | Android 클라이언트 (Java) | KRaleph0 (AI 화면은 semplicevita) |
| `docs/` | 공유 문서, 요청서(`docs/requests/`) | 각 작성자 |

## 3. 공통 규칙

- 문서와 코드 주석은 한국어로 씁니다.
- 클라이언트는 Java만 사용합니다 (Kotlin 미사용 — 아키텍처 기술 스택 확정 사항).
- 서버 권위형 구조: 클라이언트는 행동 의도만 보내고, 규칙 판단과 상태 변경은 서버가 합니다.
- 다른 사람 담당 파일을 고쳐야 하면 먼저 `docs/requests/`에 요청서를 올리고 합의한 범위만 고칩니다.
- 비밀 값(API 키, 서비스 계정 JSON, 암호화 키, `.env`)은 커밋하지 않습니다. 테스트에는 가짜 값만 씁니다.
- 서버 테스트 (서버 폴더에서): `python -m unittest discover -s tests -v`
- 커밋 메시지는 `영역: 내용` 형식의 한국어 (예: `서버: …`, `클라이언트: …`, `AI: …`, `문서: …`).
