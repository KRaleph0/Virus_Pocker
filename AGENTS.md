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
- 개인 작업 문서는 `private_docs/`에 둡니다 (git에서 제외됨). 공개해도 되는 것만 `docs/`에 둡니다.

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
| `server/virus_poker/ai/` | AI 참가자·관전자 (예정) | semplicevita |
| `server/tests/test_ai_*.py` | AI 기능 테스트 (예정) | semplicevita |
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

## 4. AI 기능 작업 규칙 (`server/virus_poker/ai/` 및 관련 화면)

명세는 `docs/AI_FEATURE_SPEC.md`, 단계별 계획은 `docs/AI_IMPLEMENTATION_PLAN.md`입니다.

- 구현 계획의 **한 단계씩** 진행하고, 단계의 완료 조건과 전체 테스트 통과를 확인한 뒤 다음 단계로 갑니다.
- 1단계(독립 모듈)에서는 기존 파일을 수정하지 않습니다. `lobby.py`, `app.py` 수정은 요청서 001에서 합의한 지점만 고칩니다. `game.py`, `bot.py`, `cards.py`는 고치지 않습니다.
- 기존 테스트 파일은 고치지 않습니다. 기존 테스트가 깨지면 구현을 고칩니다.
- LLM에는 그 좌석의 `Game.view(seat)`와 그 좌석이 받은 이벤트만 줍니다. `Game` 객체나 다른 좌석의 정보를 프롬프트에 넣지 않습니다.
- 우회는 반드시 2단계(`peek` 호출 → 카드가 보이는 상태로 다시 호출 → `pass`)로 처리합니다.
- 외부 API 호출은 async로 하고, 동기 작업은 `asyncio.to_thread`로 돌립니다. 로비 상태는 이벤트 루프 스레드에서만 건드립니다.
- 비밀 값은 응답·로그·예외 메시지·`repr`에 나오지 않게 합니다. 이를 검사하는 테스트를 유지합니다.
- 자동 테스트에서 실제 외부 API를 호출하지 않습니다 (`providers/fake.py` 사용).
- AI 관련 패키지는 `server/requirements-ai.txt`에 두고, 설치되지 않아도 서버가 기존처럼 동작해야 합니다.
