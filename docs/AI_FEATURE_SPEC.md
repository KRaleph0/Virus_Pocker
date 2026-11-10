# 바이러스 포커 — AI 참가자 · 관전자 기능 명세 (v0.6 NPC 전환 반영)

> [!IMPORTANT]
> **v0.6 (고정 6인 NPC 대전 상대 체제 전환) 최우선 적용 안내**
> - 본 문서(`v0.1 ~ v0.5`)에 기술된 **이중 키 암호화 계정 지갑, 4대 공급자 어댑터 및 Vertex 라우팅, `Game.view(seat)` 공정성 경계, 2단계 우회(`peek` → `pass`), 관전자 모드(`reveal_to_spectators`)** 인프라는 그대로 유지합니다.
> - 단, 사용자 대면 UX와 캐릭터/행동/제한 정책 중 아래 항목은 **`docs/NPC_OPPONENT_DESIGN.md`** 및 **`docs/requests/012-npc-system-and-room-ui.md`** 명세로 대체되어 **새 명세가 최우선 적용**됩니다:
>   1. **4종 페르소나(`balanced`/`bluffer`/`detective`/`trickster`) 및 랜덤 AI 닉네임 폐기** → **6인 고정 NPC(`cipher`, `raven`, `luke`, `byte`, `jet`, `mocha`) 및 고정 이름·초상·전용 대사**로 전환.
>   2. **좌석별 모델·추론 단계 선택 폐기** → 지갑 **`기본 연결(credential_id + model_key)` + 대기실 상단 인라인 연결 선택 칩 + 6인 순환형 캐릭터 선택 캐러셀**로 전환.
>   3. **애플리케이션 자체 호출 횟수 제한(`RPM`, `RPD`, `per_game`) 및 `LIMIT` 영구 전환 완전 제거** (단일 요청 타임아웃 및 공급자 자체 429 처리만 유지).
>   4. **일반 규칙 봇(`bot.decide`) 단순 대체 폐기** → LLM 실패·소유자 이탈·익스플로잇 선택 시에도 NPC 성향과 대국 타깃 상태, 대사를 유지하는 **`npc_bot.decide`**로 단일화.
>   5. **`AI 도감` 모델 전적/페르소나 탭 비노출** → **`AI 연결 현황`** 화면으로 간소화.

- 작성: semplicevita
- 기준 코드: `main` 브랜치 `780925b` (2026-11-08 갱신)
- 범위: NPC 참가자(LLM + NPC 규칙 봇), 관전자 모드, AI API 인증 정보 및 기본 연결 관리, AI 오류 처리
- 표기
  - **[확정]** 합의된 요구사항
  - **[협의]** KRaleph0님과 정해야 하는 것 (13장)
- 게임 규칙은 `# 바이러스 포커 — 확정 결정사항 (재논의 전 먼저 확인).md`를 따른다. 이 기능은 규칙을 바꾸지 않는다.
- **NPC 시스템 상세 설계 및 블록별 로드맵: `docs/NPC_OPPONENT_DESIGN.md`**
- 구현 순서와 단계별 완료 조건: `docs/AI_IMPLEMENTATION_PLAN.md`
- 게임·로비 쪽에 먼저 필요한 작업 요청: `docs/requests/`

### 개정 이력

| 버전 | 주요 변경 내용 |
|---|---|
| v0.1 | 초기 아키텍처, 가상 세션(`ai:<id>`), 이중 키 암호화, 로비 Hook 인터페이스 정의 |
| v0.2 | 좌석 프로필 카드 UI 일관화, 하스스톤식 대사 프리셋(Emote), 익스플로잇 단계적 지원, 하이브리드 모델 탐색 도입 |
| v0.3 | 4대 공급자 실제 API 스펙 대조 검증 반영 (공식 `display_name` 우선 채택, OpenAI 변종 필터, Vertex AI 및 신규 모델 단건 Direct Probe 검증, 400 Fallback 상태 캐싱, Android Keystore Envelope Wrapping, 로비 비동기 재진입 방어 및 세션 수명주기 정합성 보완) |
| v0.4 | 인게임 연출·관전 정보·인증 편의 기능 5종 반영 (AI 페르소나/플레이스타일 4종, 턴 대기 중 단계별 상태 힌트, 전체 공개 관전 전용 진실/블러핑 판정 배지, 판 종료 AI 하이라이트 칭호 배지, 키 패턴 기반 공급자 자동 감지 및 원탭 빠른 설정) |
| v0.5 | 추론 조건 단일 최적화 및 클라이언트·서버 정합성 통합 (사용자 UI에서 복잡한 추론 단계 선택을 제거하고 단일 최적 추론 `medium`·타임아웃 최대 40초 이내로 통일, 모델 선택 + 4종 페르소나[`정석파`/`승부사`/`탐정`/`교란꾼`] 중심 설계, Claude 5.5 라인업 직접 API·Vertex 통합, 익스플로잇 6종 프롬프트 규칙 명시, AI 파이터 도감 및 전적 화면·관전 턴 전환 최소 템포 버퍼·결과창 AI 속마음 1줄 공개 추가) |


### 설계 방향

- 공개 서비스로 운영할 수 있는 수준을 목표로 한다. 특히 **API 키 보안**과 **사용 한도 안내**는 비전문가도 안심하고 쓸 수 있을 정도로 갖춘다.
- 지원 범위는 많이 쓰는 4가지로 한정한다: **OpenAI(GPT), Anthropic(Claude), Google AI Studio(Gemini API), Vertex AI**.
- 예외 처리는 "게임이 멈추지 않는다"와 "키가 새지 않는다"를 보장하는 수준까지만 한다. 모든 드문 경우를 개별 처리하지 않고, 실패하면 규칙 봇으로 넘기는 한 가지 경로로 모은다.

---

## 1. 용어

| 용어 | 뜻 | 담당 | 코드 위치 |
|---|---|---|---|
| **AI 참가자** (LLM 좌석) | 방에 있는 사람이 빈자리에 추가하는 좌석. 외부 LLM이 행동을 고른다 | semplicevita (신규) | `server/virus_poker/ai/` |
| **AI 소유자** | 그 AI 참가자를 추가한 사람. 자기 인증 정보로 호출 비용을 부담한다 | — | — |
| **규칙 봇** | 기존 규칙 기반 자동 플레이 `bot.decide(view, rng)` | KRaleph0 (기존) | `server/virus_poker/bot.py` |
| **대리 진행** | 사람 좌석의 시간 초과(기본 30초 + 예비 90초)·연결 끊김(8초)·이탈(1.5초) 시 규칙 봇이 대신 두는 기존 시스템 | KRaleph0 (기존) | `lobby.py`의 `_ai_due`, `_auto_play` |

| **대체 행동** (fallback) | AI 참가자의 LLM 호출이 실패했을 때 규칙 봇이 그 행동 1번을 대신 두는 것 | semplicevita (신규) | `ai/runner.py` |
| **관전자** | 좌석 없이 방에 머무르며 게임을 보는 사람 | semplicevita (신규) | `ai/spectate.py` |
| **전체 공개 관전** | 관전자에게 모든 손패와 전달 중인 카드까지 보여 주는 모드. AI끼리만 하는 판에서만 허용 | 〃 | 〃 |
| **AI 지갑** | 한 사용자의 AI 인증 정보 묶음. 로그인 서버에서는 계정에 연결된다 (6.5절) | 〃 | `ai/credentials.py` |

> 기존 프로토콜의 `seats[].bot: true`는 "방을 나가서 판 끝까지 규칙 봇이 맡는 자리"라는 뜻이다. AI 참가자는 이 플래그를 쓰지 않고 별도 필드 `ai`로 표시한다 (9장).

---

## 2. 현재 저장소 현황 (2026-10-15)

### 2.1 있는 것

| 영역 | 내용 |
|---|---|
| 게임 엔진 | `server/virus_poker/game.py` — 일반 모드 상태 머신. `view(pid)`가 그 좌석이 봐도 되는 정보만 돌려준다. 우회는 `peek` → `pass_card` 2단계. 익스플로잇 6종 |
| 로비 | `server/virus_poker/lobby.py` — 세션·방·대리 진행. 네트워크와 분리된 동기 로직, `Outbox` 반환, `tick()` 주기 호출 |
| 전송 | `server/app.py` — FastAPI WebSocket, 0.5초 ticker, 세션별 송신 큐 |
| 규칙 봇 | `server/virus_poker/bot.py` — view만 보고 결정, 익스플로잇 미사용 |
| 테스트 | `server/tests/` — `unittest`, `FakeClock` |
| 클라이언트 | Android(Java). `GameActivity` 인게임 화면, `LocalGameClient`(서버 없이 로컬 엔진 + 봇) |

### 2.2 아직 없는 것

| 항목 | 현황 | 영향 |
|---|---|---|
| 계정·로그인 | Google 로그인과 게스트 지원. 로그인 유지 토큰은30일 유효 | 계정 사용 서버는 지갑 열기에 로그인을 요구하며 같은 계정의 여러 기기에서 목록을 공유 (6.5절) |
| DB | 없음 | 인증 정보는 암호문만 파일에 저장, 저장소 인터페이스로 분리해 나중에 DB로 교체 |
| 클라이언트 네트워크 | WebSocket 클라이언트 없음 (`GameClient` 인터페이스만 있음), `INTERNET` 권한 없음 | 클라이언트 AI 화면은 서버 연동 클라이언트가 생긴 뒤 붙인다 |
| 클라이언트 로비·대기실 화면 | 없음 | "AI 추가" UI 자리가 아직 없다 |
| 관전 개념 | 없음. 방 멤버 = 참가자 | 로비에 역할 구분이 필요 (요청 001) |

---

## 3. 요구사항 [확정]

**R1. AI 참가자**
- R1-1. 대기실에서 **방에 있는 누구나**(플레이어·관전자, 방장 포함) 빈자리에 AI 참가자를 추가할 수 있다. 추가한 사람이 그 AI의 소유자이며 **자기 인증 정보로 호출 비용을 부담**한다.
- R1-2. AI 좌석마다 모델·인증 정보·추론 수준을 따로 정한다. 같은 인증 정보·같은 모델로 여러 명을 추가해도 된다.
- R1-3. 소유자는 자기 AI를 수정·삭제할 수 있다. 방장은 방 관리 차원에서 누구의 AI든 삭제할 수 있지만, 다른 사람의 인증 정보나 설정을 바꿀 수는 없다.
- R1-4. 사람 0명 + AI 2~6명으로도 게임을 시작할 수 있다 (방장은 관전자로 남는다).
- R1-5. LLM은 그 좌석이 볼 수 있는 정보(`Game.view(seat)`)만 받고 JSON으로 행동을 고른다. 서버가 검증한 뒤 상태를 바꾼다.
- R1-6. 우회는 2단계: LLM이 `peek`을 고르면 서버가 확인 처리 → 카드가 보이는 새 상태로 LLM을 **다시 호출**해 넘길 대상과 새 주장을 고른다.

**R2. AI 이름과 표시**
- R2-1. 모델 이름은 사용자가 임의로 입력하지 않는다. 서버의 **모델 카탈로그(검증 추천 목록)**와 **스마트 동적 감지·단건 검증(Direct Probe)**을 통해 확인된 공식 모델 중에서 고르고, 표시 이름(예: `Gemini 3.8 Flash`, `Claude Opus 5.5`)은 시스템이 공증한다. 사용자가 무료 Flash 키를 등록하고 상위 모델이라고 속여 표시할 수 없다.
- R2-2. 게임이 시작되면 AI마다 무작위 닉네임(예: `Riki`)을 붙인다. 방 안에서 겹치지 않고, 사람 닉네임과도 겹치지 않는다.
- R2-3. 인게임 표시: 닉네임 + 보조 설명 `모델 표시 이름 · 페르소나` (예: `Riki` / `Gemini 3.8 Flash · 정석파`) + 모델 아이콘.
- R2-4. 대기실에서는 AI 좌석마다 모델·페르소나·**추가한 사람**을 보여 준다 (예: `Claude Opus 5.5 · 승부사 — semplicevita 추가`).

**R3. 관전자**
- R3-1. 사람은 대기실에서 "플레이어" 또는 "관전자"를 고른다. 관전자는 좌석을 차지하지 않는다.
- R3-2. 관전자는 공개 정보만 본다 (손패 수, 격리소, 전달 중인 카드의 주장, 공개 이벤트).
- R3-3. 사람 플레이어가 한 명도 없는 판에서만 "전체 공개 관전"을 켤 수 있다. 이때 관전자는 모든 손패와 전달 중인 카드를 본다.
- R3-4. 사람이 참여한 판에서는 관전자에게 비공개 정보가 절대 가지 않는다.

**R4. 인증 정보 관리**
- R4-1. 지원: OpenAI API 키, Anthropic API 키, Google AI Studio(Gemini API) 키, Vertex AI 서비스 계정.
- R4-2. 인증 정보마다 사용자가 **별칭**을 붙일 수 있다 (카드 별칭처럼, 예: "개인 키", "GCP 크레딧"). 별칭은 본인에게만 보이며 게임 화면에 공개되지 않는다. 인게임 표시 이름은 R2를 따른다.
- R4-3. 등록 시 서버가 키를 확인하고, 공급자 API에서 사용 가능한 모델을 조회한다. 카탈로그에 등록된 검증 모델은 '추천 모델'로 우선 표시하고, 카탈로그에 없는 신규 텍스트/추론 모델은 스마트 필터링을 통해 '동적 감지 모델'로 추가 선택할 수 있게 한다 (6.2절).
- R4-4. 비밀 값은 서버에서 **AES-256-GCM**으로 암호화해 저장한다. DB와 별도로 관리하는 서버 마스터 키가 필요하며 로그인 계정별 접근을 검증한다 (6.4절).
- R4-5. 등록 이후 비밀 값은 어떤 응답·로그·이벤트로도 클라이언트에 돌아가지 않는다. 목록에는 별칭, 공급자, 마스킹된 힌트(`…a1B2`)만 보낸다.
- R4-6. 계정·DB는 KRaleph0님 담당이므로 독자 계정 시스템을 만들지 않는다. 소유자 식별과 저장소를 인터페이스로 분리해 나중에 연결한다.

**R5. 추론 설정 및 4종 페르소나**
- R5-1. 게임 장르 특성(불완전 정보 블러핑 파티 게임)에 맞춰, 클라이언트 UI에서는 복잡한 추론 단계 선택을 제거하고 모든 모델이 빠르고 쾌적하게 응답하는 **단일 최적 추론 조건(기본 `medium`)**으로 통일한다 (프로토콜 및 서버 엔진은 하위 호환성을 위해 `low` / `medium` / `high` 스키마를 모두 수용하되, 생략 시 `medium`을 기본 적용한다).
- R5-2. 사용자는 AI 좌석을 추가하거나 수정할 때 **AI 모델 종류**와 **4종 플레이스타일 페르소나(`balanced`: `정석파`, `bluffer`: `승부사`, `detective`: `탐정`, `trickster`: `교란꾼`)**를 선택하여 각 AI의 성격·블러핑 빈도·전용 대사 말투를 직관적으로 조합한다.
- R5-3. 소유자는 게임 도중에도 자기 AI의 페르소나(및 설정)를 바꿀 수 있다. **진행 중인 호출에는 적용하지 않고 다음 호출부터** 적용한다. 바뀌면 인게임 보조 설명도 바뀐다.

**R6. 사용 한도 (비용 보호)**
- R6-1. 인증 정보마다 사용 한도를 정한다: 분당 최대 호출, 하루 최대 호출, 한 판 최대 호출.
- R6-2. 공급자별 **프리셋**을 제공하고, 비전문가도 이해할 수 있는 문장으로 안내한다 (7장). AI Studio 무료 티어 프리셋이 기본이다. Vertex AI는 직접 설정을 기본으로 한다.
- R6-3. 분당 한도에 걸리면 오류로 끝내지 않고 **기다렸다가** 호출한다. 기다리는 시간이 AI 차례 제한을 넘으면 규칙 봇이 대신 둔다.
- R6-4. 하루 한도나 한 판 한도에 도달하면 그 AI는 판 끝까지 규칙 봇이 맡고, 소유자에게 이유와 초기화 시각을 알려 준다.
- R6-5. 판이 끝나면 AI별 호출 수와 토큰 사용량을 소유자에게 보여 준다.

**R7. 오류 처리**
- R7-1. 인증 실패, 한도 초과, 모델 오류, 일시 오류(타임아웃·네트워크·서버), 잘못된 응답을 구분해 알린다 (8장).
- R7-2. LLM 호출이 실패하면 규칙 봇이 그 행동 1번을 대신 두어 게임이 멈추지 않는다.
- R7-3. 기존 대리 진행 시스템(이탈·끊김·시간 초과)의 동작은 바꾸지 않는다.

**비기능**
- N1. 외부 API 호출이 서버 이벤트 루프를 막지 않는다 (async 클라이언트, 동기 작업은 `asyncio.to_thread`).
- N2. 늦게 도착한 LLM 응답이 이미 바뀐 상태에 적용되지 않는다 (행동 순번 검사, 5.3절).
- N3. 기존 테스트(`server/tests/`)가 수정 없이 통과한다.
- N4. AI 관련 패키지가 없는 환경에서도 서버는 기존처럼 동작한다 (AI 기능만 꺼짐).
- N5. 자동 테스트는 실제 외부 API를 호출하지 않는다. 실제 호출 확인은 별도 수동 스크립트로 한다.

---

## 4. 전체 구조

### 4.1 구성도

```mermaid
flowchart LR
    subgraph Client["Android 클라이언트"]
        UI["대기실 / 인게임 / 관전 / AI 연결 설정"]
        DK["로그인 토큰 / 구형 기기 키 (Keystore 보관)"]
    end
    subgraph Server["FastAPI 서버 (단일 asyncio 이벤트 루프)"]
        APP["app.py - WebSocket, ticker, dispatch"]
        LOBBY["lobby.py (기존) - 방, 좌석, 대리 진행"]
        HOOKS["ai/hooks.py (신규) - AI 좌석, 관전자"]
        GAME["game.py (기존) - 규칙, view"]
        RUNNER["ai/runner.py (신규) - LLM 호출 관리"]
        LIMIT["ai/limits.py (신규) - 사용 한도"]
        PROV["ai/providers (신규)"]
        CRED["ai/account_credentials.py - 계정별 암호화 저장"]
        BOT["bot.py (기존) - 규칙 봇"]
    end
    EXT["외부 LLM API"]

    UI <-->|"JSON over wss"| APP
    DK -.->|"로그인 인증 / 명시적 기기 지갑 이전"| APP
    APP --> LOBBY
    LOBBY --> GAME
    LOBBY -.->|"hook"| HOOKS
    APP -->|"ai: 주소 메시지"| RUNNER
    RUNNER -->|"행동 제출"| LOBBY
    RUNNER --> LIMIT
    RUNNER --> PROV
    RUNNER --> BOT
    PROV --> CRED
    PROV <--> EXT
```

### 4.2 핵심 아이디어

1. **AI 좌석도 사람과 같은 창구로 정보를 받는다.** 게임 시작 시 AI 좌석 주소를 `ai:<id>` 형태의 가상 세션 id로 둔다. 로비가 사람에게 보내는 것과 똑같이 `game_event`(그 좌석에 보이는 것만)와 `game_state`(그 좌석의 `view`)를 `ai:<id>`로 내보내면, `app.py`의 dispatch가 WebSocket 대신 `AiRunner`로 넘긴다. AI가 받는 정보가 같은 좌석의 사람과 **구조적으로 동일**하므로 비공개 정보가 샐 수 없다.
2. **로비는 동기·순수 로직 그대로 둔다.** LLM 호출은 `AiRunner`가 asyncio 태스크로 처리하고 결과만 로비에 제출한다. 로비 상태는 이벤트 루프 스레드에서만 건드린다.
3. **로비 수정은 hook 지점 몇 군데로 최소화한다.** AI·관전 판단은 `ai/hooks.py`가 하고, `lobby.py`에는 "hook에 물어본다"는 호출만 추가한다. hook이 없으면(`NullHooks`) 지금과 똑같이 동작한다. 목록은 `docs/requests/001-lobby-ai-hooks.md`.
4. **안전망은 기존 대리 진행을 재사용한다.** AI 차례가 `AI_DEADLINE_S`(기본 45초) 넘게 끝나지 않으면 기존 `_auto_play`가 규칙 봇으로 1수 둔다.


### 4.3 신규 모듈 배치 (서버)

```
server/
  requirements-ai.txt          # AI 기능용 추가 패키지 (선택 설치)
  virus_poker/ai/
    __init__.py                # AI 기능 사용 가능 여부 (N4)
    levels.py                  # 추론 수준 low/medium/high
    catalog.py, models.json    # 모델 카탈로그
    limits.py, presets.json    # 사용 한도 · 프리셋 · 사용량 집계
    legal.py                   # view → 지금 가능한 행동 목록
    prompt.py                  # view + 공개 기록 → LLM 입력
    parse.py                   # LLM 출력 → 행동 메시지
    errors.py                  # 오류 분류
    nicknames.py               # AI 닉네임 목록 · 배정
    seat.py                    # AI 좌석 설정
    credentials.py             # 암호화 공통 · 구형 기기 지갑 · 저장소 인터페이스
    account_credentials.py     # 계정 지갑 SQLite · 기존 키 이전
    spectate.py                # 관전자 view
    runner.py                  # AiRunner
    hooks.py                   # 로비 hook 구현 + AI 메시지 핸들러
    providers/
      base.py, fake.py
      gemini_provider.py       # AI Studio + Vertex(Gemini)
      anthropic_provider.py    # Anthropic API + Vertex(Claude)
      openai_provider.py
      vertex_auth.py           # 서비스 계정 → OAuth 토큰
  scripts/ai_probe.py          # 실제 키로 카탈로그 점검 (수동)
  tests/test_ai_*.py
```

---

## 5. 게임 진행과 AI 호출

### 5.1 AI 좌석 데이터

```text
AiSeat
  ai_id          : str    # 방 안에서 유일 → 좌석 주소 "ai:<ai_id>"
  owner_sid      : str    # 추가한 사람의 세션 id
  owner_wallet   : str    # 추가한 사람의 AI 지갑 id
  model_key      : str    # 카탈로그 키
  credential_id  : str    # 소유자 지갑 안의 인증 정보 id
  reasoning      : str    # low / medium / high
  persona        : str    # balanced / bluffer / detective / trickster (플레이스타일 페르소나)
  nickname       : str    # 게임 시작 시 배정 (대기실에서는 빈 값)
  status         : enum   # READY / THINKING / WAITING_LIMIT / FALLBACK
```

### 5.2 호출 흐름

```mermaid
sequenceDiagram
    participant L as Lobby
    participant A as app.dispatch
    participant R as AiRunner
    participant M as 사용 한도
    participant P as Provider
    participant B as 규칙 봇

    L->>A: ("ai:a3f9", game_state with seq)
    A->>R: feed(ai_sid, msg)
    R->>R: 내 차례? 진행 중 호출 없음?
    R->>R: 좌석 설정 복사 (추론 수준 고정)
    R->>M: 호출 허용 대기 (분당 한도)
    alt 대기 시간이 마감 이내
        M-->>R: 허용
        R->>P: complete(prompt, reasoning)
        alt 정상 응답 + 형식 맞음
            R->>L: submit_ai_action(ai_sid, seq, 행동)
            Note over L: seq가 다르면 무시, 규칙상 불가면 실패 처리
        else 오류 또는 잘못된 응답
            R->>B: decide(view)
            R->>L: submit (AI_FALLBACK)
        end
    else 하루/판 한도 도달 또는 대기 초과
        R->>B: decide(view)
        R->>L: submit (AI_FALLBACK: LIMIT)
    end
```

### 5.3 규칙

- **방당 동시 호출 1개.** 행동할 좌석은 항상 1명뿐이다.
- **순번 검사 및 중복 상태 무시.** 로비의 방에 `_start_game`과 `_act`가 일어날 때마다 1씩 단조 증가하는 `action_seq`를 두고 `game_state.seq`로 전달한다. `AiRunner.feed()`는 이미 진행 중이거나 제출을 마친 `(ai_sid, seq)`와 동일한 `seq`의 `game_state`(타 플레이어의 재접속·연결 끊김·이탈로 인해 `_states`가 재전송된 경우)는 무시한다. 더 큰 `seq`가 도착하면 진행 중인 이전 호출 태스크를 즉시 취소(`cancel`)한다.
- **호출 타임아웃 및 마감 안전 마진.** 카탈로그 타임아웃은 로비 AI 턴 마감(`AI_DEADLINE_S = 45.0`초, 안전 마진 제외 시 최대 42.0초)을 넘지 않도록 기본 35초(최대 40초 이내)로 제한한다. 일시 오류는 남은 시간 안에서 1번만 재시도. `AiRunner`의 전체 작업 마감(`deadline`)은 로비 `tick()`의 `_auto_play`와 동시 제출 경합이 일어나지 않도록 `game_state.timer.seconds_left`를 기준으로 **`now + min(timer.seconds_left, AI_DEADLINE_S) - 3.0초(안전 마진)`**로 계산한다 (`room.acted_at + AI_DEADLINE_S - 3.0초`와 동치).
- **로비 안전망.** AI 차례가 `AI_DEADLINE_S`(45초) 동안 끝나지 않으면 기존 `_auto_play`가 규칙 봇으로 1수 둔다. 사유 `AI_TIMEOUT`. (`peek` 성공 시 `_act`에서 `room.acted_at`과 `action_seq`가 갱신되므로 2단계 `pass`에도 새로 45초가 부여된다.)

- **비동기 동시성 안전성 및 최소 표시 간격.** `AiRunner.feed()`는 정상 LLM 호출뿐 아니라 `FALLBACK` 상태의 규칙 봇 응답, `CHOOSE_EXPLOIT` 처리까지 모든 경우에 비동기 태스크(`asyncio.create_task`)로 호출 스택을 분리하고, 시작 시점으로부터 최소 1.5초(`BOT_DELAY_S`)가 지난 뒤에 `submit_ai_action`을 호출한다. 이 비동기 태스크 분리(동기 재진입 방지)는 **`action_seq` 일치 검증, 동일 `(ai_sid, seq)` 중복 실행 방지, 구버전/방 종료 시 태스크 취소(`cancel`)와 함께 동작하여** 메시지 순서 역전과 중복 행동 적용을 막는다.
- **익스플로잇.** 기본 모드에서는 카드 심리전에 집중하며, 방 설정이 `exploits: true`인 게임에서는 인간 플레이어와의 완전한 동등성을 위해 LLM이 보유 익스플로잇을 인지하고 `use_exploit`을 호출할 수 있도록 프롬프트와 파서를 확장 지원한다. (`CHOOSE_EXPLOIT` 보유 한도 초과는 우선 규칙 봇 로직으로 안전 처리)
- **연속 실패.** 같은 AI가 3번 연속 실패하거나 인증 실패·한도 도달이면 판 끝까지 규칙 봇이 맡는다 (상태 `FALLBACK`). 헛된 호출과 비용을 막기 위함.
- **소유자 이탈 및 방 종료.** 게임 중 소유자가 방을 나가면 그 AI는 판 끝까지 규칙 봇이 맡는다. 대기실에서 나가면 그 사람이 추가한 AI 좌석은 삭제된다. 방에 남은 사람이 모두 나가 방이 닫히면 진행 중인 AI 태스크를 즉시 취소한다.

### 5.4 LLM 입력과 출력

**입력**
- 시스템 지시: 게임 규칙 요약, 자기 좌석 번호, 출력 형식.
- 상태: 그 좌석의 `view` + 보조 정보 (종류별로 확인 가능한 장수, 각 플레이어 격리소 위험도).
- 최근 공개 기록: 그 좌석이 받은 `game_event` 최근 30개를 짧은 문장으로.
- 지금 가능한 행동 목록 (카드 id, 좌석 번호, 주장 후보, 익스플로잇 모드 시 사용 가능 익스플로잇, 선택 가능한 대사 프리셋 `preset_id` 목록).

**출력** — 공급자가 JSON 구조화 출력을 지원하면 사용하고, 아니면 프롬프트로 강제한다. 선택 필드로 하스스톤식 대사 프리셋 키(`preset_id`)와 1문장 판단 근거 요약(`reason`, 전체 공개 관전 표시용)을 함께 출력할 수 있다.

```json
{"action": "play", "card_id": 12, "target": 2, "claim": "MEMZ", "preset_id": "CLAIM_TRUTH", "reason": "2번 격리소에 MEMZ가 2장이라 압박"}
{"action": "declare", "says_true": false, "preset_id": "DOUBT", "reason": "이미 공개된 WANNACRY가 6장이라 거짓일 확률이 높음"}
{"action": "peek", "reason": "남은 우회 대상이 1명뿐이라 먼저 카드 확인"}
{"action": "pass", "target": 3, "claim": "WANNACRY", "preset_id": "TAUNT"}
{"action": "use_exploit", "target": 1, "card_id": 5}
```

- `parse.py`는 코드 블록·잡문을 걷어 내고 JSON 객체 1개만 받는다. 행동 형식이 틀리거나 `legal` 목록에 없는 값이면 실패로 처리한다 (`preset_id`나 `reason`만 잘못된 경우에는 행동은 살리고 해당 부가 필드만 무시한다).
- 대사 프리셋(`preset_id` 8종: `CLAIM_TRUTH`, `CLAIM_LIE`, `TAUNT`, `DOUBT`, `TRUST`, `PASS_THREAT`, `GREETING`, `OOPS`)은 사람용 기본 대사(`EMOTE_PRESETS`)와 AI 페르소나별 전용 대사(`PERSONA_EMOTE_PRESETS` — `balanced`, `bluffer`, `detective`, `trickster` 4종)로 구분하여 치환한다.
- `reason` 필드는 AI의 실제 손패나 블러핑 의도를 담을 수 있으므로 일반 플레이어나 일반 관전자에게는 절대 전송하지 않으며, **오직 사람 플레이어가 0명인 전체 공개 관전(`reveal == True`)에서만** 관전자에게 전달한다.
- 최종 합법성 판단은 `Game`이 한다.

---

## 6. 인증 정보 관리

### 6.1 지원 방식

| 공급자 | 사용자가 입력하는 것 | 서버 사용 방식 |
|---|---|---|
| OpenAI | API 키 | `AsyncOpenAI` (Responses API) |
| Anthropic | API 키 | `AsyncAnthropic` |
| Google AI Studio | Gemini API 키 | google-genai `Client(api_key=…)` |
| Vertex AI | 서비스 계정 JSON 파일 + 리전(기본 `global`) | google-auth로 OAuth 액세스 토큰 발급(서버가 캐시·갱신). Gemini는 google-genai `Client(vertexai=True, …)`, Claude는 `AsyncAnthropicVertex` |

- OpenAI 직접 API와 Vertex AI의 파트너 모델 경로는 구분한다. 같은 브랜드라도 인증 정보·모델 ID·호출 방식을 공유한다고 가정하지 않는다.
- Vertex AI 서비스 계정 안내 문구: 이 용도 전용 서비스 계정을 만들고 `Vertex AI User` 역할만 줄 것, GCP 예산 알림을 켤 것.

### 6.2 등록 시 확인과 모델 조회 (하이브리드 디스커버리)

> [!IMPORTANT]
> **설계 근거 (공급자별 모델 목록 API의 실제 스키마 차이)**
> 1. **Google AI Studio (`models.list`)** 및 **Anthropic (`GET /v1/models`)**은 응답에 공식 표시 이름(`display_name`)을 직접 포함하므로 정규식 이름 합성보다 공식 `display_name`을 1순위로 채택한다.
> 2. **OpenAI (`GET /v1/models`)**는 응답에 `id`, `created`, `owned_by` 3개 필드만 반환하며 **채팅 생성 가능 여부(capability) 필드가 전혀 없다.** 또한 `realtime`, `audio`, `search`, 날짜별 스냅샷 등 수십 개의 변종이 섞여 나오므로 단순 블랙리스트가 아닌 엄격한 정규식 화이트리스트+변종 차단 필터가 필수다.
> 3. **Vertex AI**는 일반 `Vertex AI User` 서비스 계정으로 활성화된 전체 모델이나 파트너 모델(Anthropic Claude — GCP 콘솔에서 모델별 개별 약관 동의·활성화 필요) 목록을 조회하는 단일 API가 없고 모델마다 지원 리전이 다르다. 따라서 Vertex AI는 **정적 카탈로그 선택 + 모델 ID 단건 직접 검증(Direct Probe)** 방식으로 해결한다.

1. 형식 확인 (빈 값, 길이, Vertex JSON 필수 필드).
2. 공급자 연결 확인 및 **3-Track 하이브리드 모델 탐색**:
   - **(A) 사전 검증 카탈로그 모델 (`models.json`, 추천 목록):** 서버 카탈로그에 등록되어 3단계 추론 파라미터와 동작이 사전 검증된 모델.
   - **(B) 공급자 목록 API 스마트 필터링 (AI Studio · Anthropic · OpenAI):**
     - **AI Studio:** `supported_actions`에 `"generateContent"`가 있는 모델 중 비텍스트 변종(`tts`, `image`, `vision`, `embedding`, `-001` 등)을 제외하고 공식 `display_name`을 사용한다.
     - **Anthropic:** `/v1/models` 응답의 공식 `id`와 `display_name`을 사용하며, 동일 라인업의 구버전 날짜 스냅샷은 최신 1개로 병합한다.
     - **OpenAI:** 허용 접두사(`^gpt-[4-9]`, `^o[1-9]`) 화이트리스트 통과 후, 비호환 변종(`realtime`, `audio`, `transcribe`, `tts`, `search`, `instruct`, `moderation`, `computer-use`) 및 날짜 스냅샷(`-\d{4}-\d{2}-\d{2}$`)을 제외한다.
   - **(C) 모델 ID 단건 직접 검증 등록 (Direct Probe — Vertex AI 기본 및 전 공급자 고급 옵션):**
     - 카탈로그나 목록 API에 아직 잡히지 않는 모델(또는 Vertex AI의 파트너 모델)은 사용자가 모델 ID 문자열(예: `claude-opus-5-5@20261101`, `gemini-4.0-argon`)과 리전을 입력하면, 서버가 단답 프롬프트로 **단건 검증 호출(`probe_ai_model`)**을 수행하여 정상 텍스트 응답이 확인된 경우에만 해당 지갑의 사용 가능 모델로 등록한다.
     - 이때 공급자별 최소 출력 토큰 제약(예: OpenAI Responses API `max_output_tokens >= 16`)과 내부 추론 토큰이 출력 한도에 합산되는 특성(Gemini `thoughtsTokenCount`, Claude 적응형 추론 등)을 고려하여 여유 있는 검증 상한을 두며, 응답이 토큰 상한(`MAX_TOKENS` / `incomplete`)으로 잘리지 않고 정상 종료되는지 확인하고 필요 시 모델별 출력 상한을 조정한다.
3. **동적 감지 모델의 표시명 및 아이콘 매핑:**
   - API가 공식 `display_name`을 제공하면 이를 우선 사용하고, 없을 때만 정규식 파서로 모델 ID를 정제해 표시 라벨을 만든다 (구형·경량 모델도 동적 감지될 수 있으므로 일괄적인 `(최신)` 접미사는 붙이지 않으며, UI에서 카탈로그 추천 모델과 동적/직접 추가 모델 그룹으로 구분한다). 아이콘 키(`gemini`, `claude`, `gpt`, `generic`)는 공급자 및 모델 접두사로 자동 매핑한다.
4. **동적 감지 모델의 추론 파라미터 안전 처리 및 상태 캐싱:**
   - 공급자별 추론 파라미터 제약 조건(예: Anthropic `thinking` 활성화 시 `temperature` 커스텀 금지 및 `max_tokens > budget_tokens` 보장)을 엄격히 지킨다.
   - 만약 추론 파라미터가 포함된 호출에서 **추론·사고 파라미터 비호환을 가리키는 400 Bad Request**(`thinking`, `reasoning`, `effort`, `budget_tokens`, `unsupported_parameter`, `unknown name` 등)가 발생하면, 즉시 **추론 파라미터를 제거한 일반 요청으로 1회 자동 재시도**한다 (크레딧 부족, 컨텍스트 초과 등 추론 파라미터와 무관한 400 오류는 재시도하지 않는다).
   - **폴백 상태 캐싱:** 추론 파라미터를 제거한 재시도가 `200 OK`로 성공한 경우에만 런타임에 해당 동적 모델의 `supports_reasoning = False`를 캐싱하여, **다음 턴부터는 400 에러를 반복하지 않고 즉시 일반 호출**을 수행하며 인게임 추론 수준 표기를 `기본`(변경 불가)으로 동기화한다.

### 6.3 저장 형식

```text
StoredCredential
  id              : str    # 무작위
  wallet_id       : str    # 소유 지갑
  alias           : str    # 사용자가 붙인 별칭 (최대 20자, 본인에게만 표시)
  provider        : str    # openai / anthropic / gemini / vertex
  key_fingerprint : str    # HMAC-SHA256(master_key, b"vp-key-fp-v1", secret) — 동일 키 중복 식별용
  public_meta     : dict   # 비밀 아닌 정보: Vertex project_id·리전·서비스 계정 이메일, 키 힌트(뒤 4자리)
  models          : list   # 6.2에서 확인된 모델 키 목록 (정적 카탈로그 키 및 검증된 동적 모델 스펙)
  limits          : dict   # 7장
  ciphertext, nonce, key_version
  created_at, last_used_at, last_status
```

저장 위치: 로그인 서버는 `server/data/ai_wallets.db`(SQLite), 계정 기능을 사용하지 않는 서버는 기존 `server/data/ai_wallets.json`이다. 둘 다 암호문만 저장하며 Git에서 제외한다.

### 6.4 계정 지갑 암호화 및 Android 보관

- 서버가 인증한 `Session.account_id`로 계정 지갑을 선택한다. 클라이언트가 전송한 계정/지갑 ID는 소유권 근거로 사용하지 않는다.
- 서버 마스터 키(`VP_CREDENTIAL_KEY`, 32바이트)는 DB와 별도로 보관한다. HKDF-SHA256의 salt는 지갑 ID, info는 `vp-account-wallet-v1` + NUL + 계정 ID다. 파생한 32바이트 키로 AES-256-GCM을 적용한다.
- AAD에는 도메인·계정·지갑·인증 정보 ID·키 버전·공급자·연결 메타데이터를 포함한다. 암호문이나 전송 대상을 다른 레코드에 옮기는 변조를 거부한다. DB의 지갑 확인값으로 잘못된 마스터 키도 거부한다.
- DB만으로는 비밀 값을 복호화할 수 없다. 서버 코드와 마스터 키까지 통제하는 운영자로부터 비밀을 숨기는 구조는 아니다. 비밀 원문은 공급자 호출 등 필요한 처리에서만 복호화하며 일반 응답에 반환하지 않는다.
- Android는 로그인 유지 토큰을 별도 Keystore 키로 암호화하고 백업에서 제외한다. 계정 지갑 ID는 메모리에만 유지하며, 기기 키 유실·앱 재설치 후에도 같은 서버에 다시 로그인하면 목록을 복원한다.
- 구형 기기 지갑은 기존 HKDF(master + device_key), AES-GCM(AAD=wallet_id + credential_id) 형식을 유지한다. 기기 키는 Android Keystore로 래핑하며 백업에서 제외한다. 이 키는 명시적 이전 또는 계정 기능이 없는 서버에서만 사용한다.
- 마스터 키 변경은 기존 DB와 함께 별도 재암호화 절차가 필요하다. 단순 교체하면 기존 지갑은 열리지 않는다. 마스터 키와 DB의 백업·접근 권한은 분리해서 관리한다.

### 6.5 AI 지갑과 세션 수명주기 연결

- 로그인 서버는 계정당 한 지갑을 연다. 같은 계정의 여러 세션에서 등록·수정·삭제 시 열린 목록을 동기화한다. 다른 계정에는 전달하지 않는다.
- 기존 기기 지갑은 사용자가 가져오기를 확인한 경우에만 원래 기기 키로 증명하여 현재 계정으로 이전한다. DB 트랜잭션으로 전부 반영하거나 취소하며, 동일 계정의 재시도는 중복 등록하지 않는다. 동일 키가 이미 등록되어 있으면 건너뛴다. 한 기기 지갑을 다른 계정으로 중복 귀속하지 않는다.
- 앱은 이전 완료 응답을 받은 뒤에만 기존 기기 지갑 정보를 지운다. 이전된 원본 JSON 암호문은 복구용으로 유지하지만 로그인 서버의 일반 지갑 열기 경로에서는 사용할 수 없다.
- 다른 기기의 판에서 사용 중인 키도 삭제할 수 없다. 대기 중인 방에서 쓰던 키를 삭제하면 해당 키의 AI 좌석을 함께 정리한다.
- **`OpenWallet`의 세션 수명 귀속 및 재연결 핸드셰이크**:
  - 열린 지갑(`OpenWallet`)은 개별 WebSocket 연결(`app.py`의 `Connection`)이 아니라 **`Lobby`의 `Session` 수명주기**에 귀속된다.
  - 따라서 게임 진행 중 소유자의 모바일 네트워크가 잠깐 끊겼다가 재접속(`hello` with `token`)하는 유예 시간 동안에도 메모리의 `OpenWallet`이 유지되어 그 사람의 AI 좌석이 규칙 봇으로 강등되지 않고 정상적으로 LLM을 호출한다.
  - 클라이언트는 WebSocket 연결 후 `welcome`을 받을 때 지갑 사용 권한을 확인하고 `ai_wallet_open`을 전송한다. `ai_requires_account: true`인 서버의 게스트는 공개 모델 목록만 조회한다.
  - 세션이 최종 만료(`_expire`)되거나 로그아웃·계정 인증 만료 시 지갑 키 참조와 인증 캐시를 정리하고 진행 중 요청을 취소한다. 계정 권한 해제 시 방을 나가며, 다른 참가자가 남은 판은 기존 규칙 봇 이탈 정책으로 진행한다.
- 서버 코드는 아래 인터페이스만 보고 동작한다.

```python
class CredentialStore(Protocol):
    def add(self, wallet: OpenWallet, alias: str, provider: str, secret: str,
            public_meta: dict, models: list[str], limits: dict) -> CredentialSummary: ...
    def list(self, wallet: OpenWallet) -> list[CredentialSummary]: ...
    def update(self, wallet: OpenWallet, credential_id: str, alias: str | None, limits: dict | None) -> CredentialSummary: ...
    def remove(self, wallet: OpenWallet, credential_id: str) -> None: ...
    def open_secret(self, wallet: OpenWallet, credential_id: str) -> str: ...   # 호출 직전에만
```

### 6.6 노출 방지 규칙

- 비밀 값은 어떤 서버→클라이언트 메시지에도 넣지 않는다.
- 인증 정보 객체의 `repr`/`str`은 비밀 값을 가린다. 로그·예외 메시지는 마스킹 함수를 거친다.
- 공급자 SDK 예외 문자열을 클라이언트에 그대로 보내지 않고, 오류 종류와 정해진 한국어 문장으로 바꾼다.
- 다른 사람의 인증 정보는 별칭조차 보이지 않는다. 대기실에는 모델·추론 수준·추가한 사람 닉네임만 보인다.
- 전송은 Cloudflare Tunnel의 `wss://`(TLS)를 쓴다. 개발용 `ws://`에서는 실제 키를 등록하지 않는다.
- Android: 입력 칸은 비밀번호 형식, 전송 후 즉시 비우고 저장하지 않는다. 서비스 계정 JSON은 파일 선택기(Storage Access Framework)로 읽는다. 인증 정보 화면은 `FLAG_SECURE`로 화면 캡처를 막는다.

---

## 7. 사용 한도와 프리셋

### 7.1 항목, 차감 기준 및 영속화

| 항목 | 뜻 | 한도에 걸리면 |
|---|---|---|
| 분당 최대 호출 | 1분에 보낼 수 있는 요청 수 | 차례가 올 때까지 기다림 ("호출 한도 대기 중" 표시). 마감을 넘기면 규칙 봇 |
| 하루 최대 호출 | 하루 요청 수 | 판 끝까지 규칙 봇 + 초기화 시각 안내 |
| 한 판 최대 호출 | 이 키로 한 판에 쓸 요청 수 | 판 끝까지 규칙 봇 |

- **집계 단위와 중복 키 식별**:
  - 기본 한도는 인증 정보(`credential_id`) 단위로 비동기 Lock을 걸어 직렬화하며, 같은 지갑 내에서 동일한 비밀 값(`key_fingerprint` 일치)의 중복 등록은 거부한다.
  - 단, 실제 공급자의 할당량(Rate Limit / Quota)은 API 키 개별이 아니라 **프로젝트·조직·모델·리전 단위**로 공유되는 경우가 많다(예: 같은 GCP 프로젝트에 속한 여러 Gemini API 키, OpenAI 조직/모델별 Tier 한도). 따라서 UI 안내 문구에 "같은 프로젝트·계정의 키들은 공급자 한도를 함께 공유한다"는 점을 명시하고, 호출 도중 공급자가 `429 Too Many Requests`를 반환하면 로컬 카운터가 남아 있어도 즉시 `LIMIT` 정책(분당 대기 또는 일일/크레딧 한도 시 규칙 봇 전환)을 따른다.
  - 또한 서버의 호출 횟수 제한은 과도한 반복 호출을 막는 보조 안전장치이며, 토큰 단가·추론 길이에 따른 **실제 청구 금액(과금) 제한은 각 공급자 콘솔의 월 예산·결제 상한으로 설정해야 함**을 사용자에게 명확히 안내한다.
- **호출 전 선차감(Pre-increment) 및 즉시 영속화**:
  - 서버 비정상 종료나 재시작으로 일일 사용량이 초기화되어 한도가 우회되는 것을 막기 위해, `UsageLimiter.acquire()`가 호출을 승인하는 **즉시(외부 API 요청 전)** 호출 수를 `+1` 차감하고 디스크(`server/data/ai_usage.json`)에 기록한다. 호출이 끝나면 입출력 토큰 수를 추가로 누적 기록한다.
- **세부 호출 산정 범위**:
  - 우회 행동(`peek` 후 `pass`)의 두 번째 LLM 호출과 일시 오류/400 폴백 재시도 호출도 실제 외부 API를 호출하므로 분당·하루·한 판 호출 수에 각각 `+1`회로 반영한다.
  - 설정 화면의 연결 확인(`add_credential`, `check_credential`) 및 단건 모델 검증(`probe_ai_model`)은 게임 밖 호출이므로 한 판 한도에는 넣지 않되, 분당 한도(RPM)와 하루 한도(RPD)에는 `+1`회로 반영한다.
- 하루 집계 초기화 시각은 프리셋에 정한다 (AI Studio는 태평양 시간 자정 = 한국 시간 오후 4시(서머타임) 또는 5시).

### 7.2 프리셋

숫자는 `server/virus_poker/ai/presets.json`에서 관리한다. 아래는 초기값이며, **구현 시 각 공급자 콘솔의 실제 한도를 확인해 고친다** (공급자가 수시로 바꾼다).

| 공급자 | 프리셋 | 내용 | 안내 문구 (예) |
|---|---|---|---|
| AI Studio | **무료 티어** (기본) | Gemini 3.8 Flash만 선택 가능 | "무료 키는 분당·하루 호출 수가 정해져 있어요. 같은 Google 프로젝트의 키는 한도를 함께 씁니다. 무료 티어에서는 입력 내용이 Google 서비스 개선에 쓰일 수 있어요 (게임 상태만 보내며 개인정보는 보내지 않습니다)." |
| AI Studio | 유료 (결제 연결) | 넉넉한 값 | "결제를 연결한 프로젝트용이에요. 호출 횟수 제한은 금액 제한과 다르므로 콘솔에서 예산 알림도 함께 설정하세요." |
| OpenAI | 기본 | 신규 계정 등급 기준 보수적 값 | "OpenAI는 사용량에 따라 비용이 청구돼요. 콘솔에서 월 결제 한도도 함께 설정하세요." |
| Anthropic | 기본 | 신규 계정 등급 기준 보수적 값 | 〃 |
| Vertex AI | **직접 설정** (기본) | 모든 항목 직접 입력 + 리전 | "GCP 프로젝트·리전·모델별 할당량과 크레딧에 맞춰 직접 정하세요. 콘솔 예산 알림 설정을 권장해요." |
| 모두 | 직접 설정 | 모든 항목 직접 입력 | — |

- AI Studio 무료·유료 프리셋은 사용자가 프로젝트의 이용 조건에 맞춰 선택하는 앱 설정이다. 실제 결제 등급을 자동 조회하거나 변경하지 않으며, 호출 횟수 제한은 금액 제한이 아니다.
- 무료 프리셋은 등록·연결 확인·모델 직접 검증·좌석 추가에 일관되게 적용한다. 유료 프리셋에서는 Argon도 선택할 수 있으나 실제 호출 성공은 공급자 권한·할당량에 따른다.
- 별칭이나 호출 횟수만 수정해도 기존 무료·유료 선택을 유지한다. 해당 모델을 사용하는 좌석이 있으면 그 모델을 제외하는 프리셋 변경을 거부하고 좌석 정리를 안내한다.
- 도감의 `유료 플랜 필요`는 AI Studio 무료 프리셋의 Argon에만 표시한다. 다른 공급자의 미확인 모델은 `모델 확인 필요`로 안내한다. 동적 탐색 여부만으로 `검증됨`을 표시하지 않는다.
- 도감에는 정적 지원 카탈로그의 모델만 표시한다. 키 등록·연결 확인·직접 검증으로 추가된 동적 모델은 도감에 자동 전시하지 않는다. 프리셋이나 키 보유 여부 때문에 지원 모델 자체를 숨기지는 않는다.

### 7.3 대기실 안내

- 같은 키를 쓰는 AI 수와 분당 한도로 예상 대기 시간을 계산해 보여 준다.
  예: "무료 키 1개를 AI 4명이 함께 쓰면 한 수마다 최대 약 8초 기다릴 수 있어요."
- 하루 한도가 얼마 남지 않았으면 게임 시작 전에 알려 준다.
- 판이 끝나면 소유자에게 "이번 판: 호출 42회, 토큰 약 9만" 같은 요약과 AI별 게임 통계(블러핑·의심·평균 응답 시간)를 보여 준다.

---

## 8. 오류 처리

| 종류 | 예 | 처리 | 알림 |
|---|---|---|---|
| `AUTH` | 키 무효, 권한 없음, 모델 미활성화 | 판 끝까지 규칙 봇 | 소유자: "'별칭' 인증 정보가 거부되었어요. 키를 확인해 주세요" |
| `LIMIT` | 429 호출 제한, 크레딧·결제 한도, 7장 하루/판 한도 | 분당 한도는 대기, 나머지는 판 끝까지 규칙 봇 | 소유자: 한도 종류와 초기화 시각 |
| `MODEL` | 모델 없음, 리전 미지원, 파라미터 비호환 | 판 끝까지 규칙 봇 | 소유자: 모델·리전 확인 안내 |
| `TEMPORARY` | 타임아웃, 네트워크, 5xx·과부하 | 이번 행동만 규칙 봇 (남은 시간 안에서 1회 재시도) | 전원: 대체 행동 표시 |
| `OUTPUT` | JSON 아님, 형식 오류, 규칙상 불가능한 행동 | 이번 행동만 규칙 봇 | 전원: 대체 행동 표시 |

- 3번 연속 실패하면 종류와 상관없이 판 끝까지 규칙 봇.
- 공개 이벤트 `AI_FALLBACK {player, reason}`에는 종류 코드만 들어간다.
- 자세한 안내 `ai_notice`는 소유자에게만 간다.

---

## 9. 프로토콜 추가 (초안)

모두 **기존 메시지에 필드를 더하거나 새 메시지를 추가**하는 방식이라 기존 클라이언트와 호환된다. `server/PROTOCOL.md` 반영은 요청 001에서 협의한다.

### 9.1 클라이언트 → 서버

| type | 필드 | 설명 |
|---|---|---|
| `ai_wallet_open` | 계정 방식: 추가 필드 없음. 구형 방식: `wallet_id?`, `device_key` | `welcome.ai_wallet_scope`에 따라 로그인 계정 또는 기기 지갑 열기 |
| `ai_wallet_migrate` | 기존 `wallet_id`, `device_key` | 로그인 계정 지갑으로 명시적 이전 |
| `list_ai_models` | — | 카탈로그 (모델 표시 이름, 공급자, 아이콘 키) |
| `add_credential` | `provider`, `alias`, `secret`, `location?`, `limits` | 인증 정보 등록 → 확인·모델 조회 후 결과 |
| `probe_ai_model` | `credential_id`, `model_id`, `location?` | 카탈로그·목록 외 모델(또는 Vertex 파트너 모델) 단건 검증 호출 후 사용 가능 모델에 추가 |
| `update_credential` | `id`, `alias?`, `limits?` | 별칭·한도 변경 (비밀 값은 바꾸지 않음 — 바꾸려면 삭제 후 재등록) |
| `remove_credential` | `id` | 삭제 |
| `check_credential` | `id` | 연결 다시 확인 |
| `add_ai_seat` | `model_key`, `credential_id`, `reasoning` | 대기실, 누구나, 빈자리가 있을 때 |
| `update_ai_seat` | `ai_id`, `reasoning?`, `model_key?`, `credential_id?` | 소유자만. 게임 중에는 `reasoning`만 |
| `remove_ai_seat` | `ai_id` | 대기실, 소유자 또는 방장 |
| `set_role` | `role` (`player` / `spectator`) | 대기실, 본인 |
| `update_room` | (기존 필드) + `reveal_to_spectators?` | 방장 |
| `talk` | `preset_id` | 인게임 하스스톤식 대사 프리셋 발신 (사람 플레이어용, 행동 메시지에 `preset_id`를 함께 실어 보내도 됨) |

### 9.2 서버 → 클라이언트

| type / 필드 | 내용 |
|---|---|
| `ai_wallet` | `scope`, `wallet_id`, `credentials: [{id, alias, provider, hint, models, limits, usage_today, status}]` — 같은 지갑을 연 세션에만 |
| `ai_models` | `models: [{key, label, provider, icon_key, supports_reasoning, is_dynamic}]` |
| `room.members[].role` | `player` / `spectator` |
| `room.ai_seats` | `[{ai_id, model_key, model_label, icon_key, reasoning, owner, owner_nickname}]` |
| `room.reveal_to_spectators` | bool |
| `room.last_result.ai_stats` | 판 종료 시 좌석별 AI 통계: `[{seat, nickname, model_label, reasoning, avg_latency_ms, bluff_attempts, bluff_successes, challenge_attempts, challenge_hits}]` |
| `game_state.seq` | `int` — 방의 단조 증가 행동 순번 (`action_seq`) |
| `game_state.seats[i].ai` | AI 좌석이면 `{nickname, model_label, icon_key, reasoning, owner_nickname, status}`, 사람이면 `null`. 좌석의 `nickname`에는 AI 닉네임이 들어간다 |
| `spectator_state` | 관전자용 `seq`, `seats`, `view`(10장), `timer`, `reveal`, 그리고 `reveal == True`일 때만 `ai_reasons: {seat: str}` (최근 행동 판단 근거 요약) |
| `game_event` `AI_FALLBACK` | `player`, `reason` — 규칙 봇이 대신 둠 |
| `game_event` `AI_REASONING_CHANGED` | `player`, `reasoning` — 표시 갱신용 |
| `game_event` `TALK` | `player`, `preset_id`, `text` — 사람·AI 좌석 프로필 카드 상단 말풍선 표시용 (맥락 템플릿 치환 완료 문자열 포함) |
| `ai_notice` | `ai_id`, `kind`, `message` — 소유자에게만 |
| `ai_usage` | 판 종료 시 소유자에게: AI별 `{ai_id, nickname, calls, input_tokens, output_tokens, avg_latency_ms, bluff_attempts, bluff_successes, challenge_attempts, challenge_hits}` |

---

## 10. 관전자

### 10.1 관전자 view

| 필드 | 일반 관전 | 전체 공개 관전 |
|---|---|---|
| `phase`, `turn`, `active`, `loser`, `loss_reason` | O | O |
| `players[].hand_count`, `quarantine`, `has_exploit`, `firewall` | O | O |
| `transfer`의 `sender`, `receiver`, `claim`, `can_pass`, `seen_by` | O | O |
| `transfer.card` | X | O |
| `players[].hand` | X | O |
| `players[].exploit` | X | O |
| 비공개 이벤트 (`CARD_PEEKED`, `EXPLOIT_RECEIVED`) | X | O |
| AI 최근 판단 근거 요약 (`ai_reasons`) | X | O |

`spectate.py`가 `Game` 객체와 AI 판단 요약 기록을 읽어 만든다 (`game.py`는 수정하지 않음).

### 10.2 규칙

- 전체 공개는 방 설정 `reveal_to_spectators = true` **그리고** 게임 시작 시 모든 좌석이 AI 참가자일 때만 켜진다. 판 도중에는 바뀌지 않는다.
- 역할 변경은 대기실에서만. 관전자는 정원 계산에서 빠진다 (정원 = 사람 플레이어 + AI 좌석).
- 관전자가 게임 행동을 보내면 `error`. 관전자가 나가도 대리 진행 좌석은 생기지 않는다.

---

## 11. 화면 (클라이언트)

클라이언트 로비·대기실·WebSocket 연결이 먼저 있어야 붙일 수 있다.

메인 화면은 기존 글자 메뉴 형식으로 `게임하기`·`튜토리얼`·`AI 등록 · 도감`을 배치한다. `게임하기`에서 혼자 하기·온라인 대전을 선택하며, `AI 등록 · 도감`을 누르면 중앙 패널에서 `내 AI 지갑`과 `AI 도감`으로 이동한다. 톱니바퀴 설정의 AI 진입은 이 메뉴로 옮기며, 대기실의 연결 설정 바로가기는 유지한다. 게임 선택은 파란 프레임·하늘색 제목과 보라/파랑 버튼을, AI 선택은 금색 프레임과 금색 지갑/청록 도감 버튼을 사용한다. 공용 안내창의 기본 테마는 유지한다. 버튼은 기존 검정 바탕과 픽셀 윤곽을 공유하며 테두리 색으로만 구분하고, 게임 선택 프레임의 채도·밝기는 낮춰 버튼의 대비를 유지한다.

| 화면 | 내용 |
|---|---|
| 메인 > AI 등록 · 도감 > 내 AI 지갑 | 인증 정보 목록 (별칭, 공급자 아이콘, 힌트, 쓸 수 있는 모델 수, 오늘 사용량, 상태). 추가: 키 붙여넣기 시 공급자 자동 감지 + 대표 모델(예: `Gemini 3.8 Flash`, `Claude Sonnet 5.5`, `Gemini 4 Argon`, `GPT-4o`) 원탭 연결 또는 JSON 파일 선택 → 별칭 → 사용 한도 프리셋(설명 포함) → 확인 결과. 고급 옵션: 모델 ID 직접 검증 추가(`probe_ai_model`). 수정(별칭·한도), 삭제, 연결 확인 |
| AI 도감 & 전적 (`AiCodexActivity`) | • **상단 — AI 파이터 도감**: 게임 자체 카탈로그가 지원하는 전체 대표 AI 모델 카드를 모두 전시하되, 현재 사용자의 지갑(`AiWalletManager`) 기준으로 **`[🟢 사용 가능]`(해금)** 배지와 **`[🔒 키 등록 필요]`(미해금 — 터치 시 AI 연결 화면으로 이동)** 배지를 구분 표시. 아래에는 4종 페르소나(`정석파`/`승부사`/`탐정`/`교란꾼`)별 전략 및 대표 대사 도감 제공<br>• **하단 — 내 기기 AI 매치 통계**: 이 기기에서 플레이·관전한 판들의 누적 AI 통계(총 대국 수, 최고 블러핑 성공 모델, 최고 거짓말 탐지기 모델, 하이라이트 칭호 획득 기록) 표시 |
| 대기실 | "AI 추가" (누구나) → 내 인증 정보 → 그 키로 쓸 수 있는 모델(추천 모델 / 동적 추가 모델 구분, 아이콘) → 페르소나(`정석파`/`승부사`/`탐정`/`교란꾼`) 선택 (추론 조건은 단일 최적값 자동 적용). AI 좌석 카드: 아이콘, 모델, 페르소나, 추가한 사람. 내 AI는 수정·삭제, 방장은 모든 AI 삭제. 내 역할 플레이어/관전자. 방 설정 "전체 공개 관전". 예상 대기 시간 안내 |
| 인게임 (좌석 프로필) | **일관된 좌석 프로필 카드 UI**: 모든 좌석(사람/AI)이 동일한 규격의 프로필 카드 컴포넌트로 렌더링됨.<br>• **사람**: 아바타 아이콘 + 닉네임 + 보조 라벨 `플레이어`<br>• **AI**: 공급자 공식 로고 아이콘 + AI 닉네임 + 보조 라벨 `모델명 · 페르소나` (예: `Gemini 3.8 Flash · 정석파`, `Claude Opus 5.5 · 승부사`) + 실시간 상태(단계별 생각 중 마이크로 상태 힌트 / 한도 대기 / 봇 대체)<br>• **테이블 토크 (하스스톤식 대사 프리셋)**: 자유 텍스트 직접 입력을 배제하고 모바일 최적화된 하스스톤 스타일 대사 휠/프리셋 버튼 제공. 동일한 8종 `preset_id` 규격 아래 인간 플레이어는 기본 대사(`EMOTE_PRESETS`)를, AI 참가자는 4종 페르소나별 전용 대사(`PERSONA_EMOTE_PRESETS`)를 맥락 변수(`{claim}`, `{target}`)로 자동 치환하여 프로필 카드 위에 말풍선(Speech Bubble)으로 렌더링<br>• 내 AI 좌석 터치 시 페르소나 변경 팝업 제공 |
| 관전 | 입력 없는 읽기 전용 게임 화면. 전체 공개 시 모든 손패 앞면, 전달 카드의 `[🟢 진실 / 🔴 블러핑!]` 배지 및 AI 좌석의 최근 판단 근거 요약(`ai_reason`) 말풍선 표시. **관전 리딩 템포 버퍼**: AI 전용 판에서 대사와 속마음 말풍선을 관전자가 충분히 읽을 수 있도록 턴 전환 시 최소 2.5초의 표시 시간을 보장. **관전 따라가기**: 관전자가 특정 좌석 카드를 터치하면 해당 플레이어 1인칭 시점으로 뷰포트 전환 |
| 판 종료 | 내 AI별 사용량 요약 (호출 수, 토큰), AI별 게임 통계 (블러핑 성공률, 의심 적중률, 평균 응답 시간), **하이라이트 칭호 배지(`오늘의 사기꾼`, `인간 거짓말 탐지기` 등)** 및 **AI의 결정적 속마음 1줄 공개(`"그 아슬아슬한 순간, AI는 사실 이런 생각을 하고 있었습니다!"`)** |

**좌석 아이콘**: 앱에 공식 브랜드 로고 및 기본 아바타 리소스를 내장하고, 서버는 `icon_key`(`gemini`, `claude`, `gpt`, `grok`, `deepseek`, `glm`, `llama`, `generic`)만 전송한다. 미등록 키는 `generic` 기본 아이콘으로 폴백된다.

**추론 조건 단일화**: 클라이언트 UI에서는 사용자 혼선을 줄이기 위해 추론 단계 선택을 노출하지 않고 단일 최적 추론(`medium`)으로 통일하여 전송하며, 서버 엔진은 하위 호환성을 위해 `low / medium / high` 및 추론 미지원 폴백(`default`) 처리를 유지한다.

---

## 12. 모델 카탈로그와 동적 모델 지원 (하이브리드)

우리 시스템은 **(1) 사전 검증 정적 카탈로그(`models.json`)**, **(2) 공급자 API 스마트 필터링**, **(3) 단건 직접 검증(Direct Probe)**의 3중 하이브리드 체계로 동작한다. 향후 런타임 환경에서 공급자의 신규 모델이 출시되더라도 코드 수정이나 서버 재배포 없이 즉시 호환되도록 설계한다.

### 12.1 정적 카탈로그 (`models.json`)

앱에서 지원하는 모델의 표시 정보와 호출 설정 목록이다. 카탈로그 등재와 실제 프로젝트의 호출 성공은 별개이며, 미검증 모델의 `verified_at`은 `null`로 둔다. 서비스 계정 토큰 발급 성공만으로 개별 모델의 권한·가용성을 검증했다고 표시하지 않는다.

```json
{
  "key": "vertex/claude-opus-5-5",
  "provider": "anthropic",
  "endpoint": "vertex",
  "model_id": "claude-opus-5-5",
  "label": "Claude Opus 5.5",
  "icon_key": "claude",
  "tier": "flagship",
  "reasoning": {
    "low":    {"thinking": {"type": "adaptive"}, "output_config": {"effort": "low"}},
    "medium": {"thinking": {"type": "adaptive"}, "output_config": {"effort": "medium"}},
    "high":   {"thinking": {"type": "adaptive"}, "output_config": {"effort": "high"}}
  },
  "timeout_s": {"low": 25, "medium": 35, "high": 40},
  "verified_at": "YYYY-MM-DD",
  "doc_url": "https://..."
}
```

#### Vertex MaaS 모델 설정

| 표시 이름 | API 모델 ID | 호출 리전 | 기본 추론 매핑 |
|---|---|---|---|
| GPT OSS 120B | `openai/gpt-oss-120b-maas` | `global` | `reasoning_effort: medium` |
| DeepSeek V4.1 Flash | `deepseek-ai/deepseek-v4.1-flash-maas` | `global` | 공급자 기본값, 버전별 조절 옵션 추가 확인 필요 |
| GLM 5.2 | `zai-org/glm-5.2-maas` | `global` | `chat_template_kwargs.enable_thinking: true`, 강도 단계 없음 |
| Llama 4 Scout | `meta/llama-4-scout-17b-16e-instruct-maas` | `us-east5` | 추론 옵션 미전송 |
| Llama 4 Maverick | `meta/llama-4-maverick-17b-128e-instruct-maas` | `us-east5` | 추론 옵션 미전송 |

- 위 모델은 `provider/endpoint=vertex`, `api_style=openai_chat_completions`를 사용한다. 브랜드 아이콘은 라우팅과 독립적이며, GLM·Llama는 기존 `generic` 아이콘을 사용한다.
- `default_location`이 지정된 지원 모델은 지갑의 기본 리전보다 모델 설정을 우선한다. 하나의 서비스 계정으로 글로벌 모델과 Llama를 함께 사용할 수 있다. 지정되지 않은 모델은 기존 리전 입력을 따른다.
- DeepSeek 내부 키 `vertex/deepseek-v4.1-flash-1017`은 기존 지갑·전적 참조 호환을 위해 유지한다. 실제 API에는 날짜 없는 위 ID를 전송한다.
- 단건 검증과 게임 호출은 동일한 카탈로그 설정을 사용한다. GPT OSS·GLM 등 사고 모델의 단건 검증 출력 상한은 사고 토큰을 포함해 2,048이며, 정상 종료된 최종 `content`만 유효하다. `reasoning_content`와 `think` 블록은 게임 행동이나 관전 대사로 사용하지 않는다.
- `reasoning_note`, `availability_note`는 `ai_models.models[]` 및 단건 검증의 모델 객체에 추가되는 선택적 문자열이다. 구형 서버 응답에서는 빈 문자열로 처리하며 도감 상세에서 추론 차이와 호출 권한 확인 필요성을 안내한다.
- 프리뷰 제공 기간과 프로젝트의 모델 사용 권한은 실제 단건 호출로 별도 확인한다. 도감의 선택 가능 상태나 인증 연결 상태는 실제 게임 턴 성공을 뜻하지 않는다.
- 근거: [Google MaaS 추론 옵션](https://docs.cloud.google.com/gemini-enterprise-agent-platform/models/maas/capabilities/thinking), [DeepSeek V4.1 Flash](https://docs.cloud.google.com/gemini-enterprise-agent-platform/models/maas/deepseek/deepseek-v41-flash), [GLM 5.2](https://docs.cloud.google.com/gemini-enterprise-agent-platform/models/maas/zaiorg/glm-52), [Llama 4 Scout](https://docs.cloud.google.com/gemini-enterprise-agent-platform/models/partner-models/llama/llama4-scout).

### 12.2 동적 감지 및 Direct Probe 모델 사양 합성 (`DynamicModelSpec`)

카탈로그에 없는 모델이 목록 조회(6.2 B) 또는 단건 직접 검증(6.2 C)에서 확인되면, 서버가 런타임에 아래 규칙으로 `ModelSpec`(`is_dynamic=True`)을 자동 합성한다:

1. **표시 라벨 결정:**
   - 공급자 API가 공식 `display_name`을 반환한 경우(AI Studio, Anthropic) 이를 그대로 사용한다.
   - `display_name`이 없는 경우(OpenAI `/v1/models`, Direct Probe)에만 정규식으로 모델 ID의 버전·이름을 정제해 표시 라벨을 생성한다 (예: `gemini-4.0-argon-preview` → `Gemini 4.0 Argon`, `xai/grok-4.7` → `Grok 4.7`). UI에서는 `is_dynamic` 플래그로 추천 모델과 동적/직접 추가 모델을 구분한다.
2. **아이콘 키 결정:**
   - `grok` 또는 `xai/` 포함 → `grok`
   - `gemini` 포함 → `gemini`
   - `claude` 포함 → `claude`
   - `gpt` 또는 `^o[1-9]` 포함 → `gpt`
   - 그 외 알 수 없는 경우 → `generic`
3. **추론 파라미터 매핑 및 400 Fallback 상태 캐싱:**
   - Gemini 모델: 기본 `thinking_config.thinking_level = low / medium / high` 적용.
   - Claude 모델: 기본 `thinking: {"type": "adaptive"}` + `output_config.effort = low / medium / high` 적용 (단, `thinking` 활성화 시 `temperature` 설정을 제외하고 `max_tokens > budget_tokens` 보장).
   - Grok 모델 (Vertex OpenAPI): 기본 `reasoning_effort = low / medium / high` 적용.
   - OpenAI 모델: 기본 `reasoning.effort = low / medium / high` 적용.
   - **방어 및 상태 캐싱:** 동적 모델 호출 시 공급자로부터 추론·사고 파라미터 비호환으로 인한 400 Bad Request가 반환되면, 즉시 추론 파라미터를 제거한 표준 호출로 자동 1회 재시도한다. 이 재시도가 `200 OK`로 성공하면 해당 동적 모델 스펙에 `supports_reasoning = False`를 런타임 캐싱하여 **다음 턴부터는 400 에러 없이 즉시 표준 호출**을 수행하고, 좌석의 추론 수준 표기를 `기본`으로 전환한다 (`AI_REASONING_CHANGED`).

### 12.3 공급자별 추론 파라미터 대응표

| 공급자 | 파라미터 | low / medium / high 대응 |
|---|---|---|
| OpenAI (Responses API) | `reasoning.effort` | 같은 이름의 값 |
| Anthropic (API · Vertex 동일) | `thinking: {"type": "adaptive"}` + `output_config.effort` | 같은 이름의 값 |
| Gemini 3 이후 (AI Studio · Vertex, `Gemini 3.8 Flash` · `Gemini 4 Argon`) | `thinking_config.thinking_level` | 같은 이름의 값 |
| xAI Grok (Vertex OpenAPI, `Grok 4.7`) | `reasoning_effort` | 같은 이름의 값 |
| Gemini 2.5 | `thinking_config.thinking_budget` | 토큰 수로 대응 (예: 1024 / 4096 / 16384) |

- 같은 모델이 여러 경로(예: AI Studio와 Vertex의 Gemini)로 제공되면 키를 따로 둔다 (`gemini/…`, `vertex/…`). 표시 이름은 같다.

---

## 13. KRaleph0님과 정할 것 [협의]

| # | 내용 | 관련 요청서 |
|---|---|---|
| C1 | 로비 hook 지점 추가 방식 (PR로 올릴지, 직접 반영할지) | 001 |
| C2 | 계정 시스템이 생기면 세션에서 계정 id를 얻는 방법, 인증 정보 테이블을 둘 DB | 추후 |
| C3 | `PROTOCOL.md`에 AI 메시지를 언제, 어떤 버전으로 반영할지 | 001 |
| C4 | 클라이언트 WebSocket 연결·대기실 화면 일정과, AI 화면을 붙일 위치 | 추후 |
| C5 | 확정 결정사항 문서에 "AI 참가자·관전자" 항목 추가 여부 | 001 |
| C6 | 계정·DB 시스템 도입 시 판 종료 결과(`last_result` 및 참가 사람/AI 모델 정보)를 계정별 전적·매치 히스토리에 연동하는 방식 | 추후 |

---

## 14. 테스트

- 서버 단위 테스트는 `unittest`와 기존 `FakeClock` 방식을 따른다. 비동기 코드는 `unittest.IsolatedAsyncioTestCase`.
- 실제 LLM 대신 `providers/fake.py`가 정해진 응답·오류·지연을 돌려준다.
- 반드시 있어야 하는 테스트
  - 기존 테스트 전부 통과 (hook 없음 상태)
  - 비밀 값이 어떤 Outbox 메시지에도 나오지 않음
  - 구형 기기 지갑: 다른 기기 키로 복호화 실패. 계정 지갑: 다른 계정·마스터 키·변조 암호문 접근 실패
  - 사람이 있는 판의 관전자가 손패·`transfer.card`·비공개 이벤트를 받지 않음
  - AI 좌석이 받는 메시지가 같은 좌석의 사람이 받을 메시지와 같음
  - 우회 2단계 (`peek` 후 두 번째 호출에서만 `pass`)
  - 늦은 응답 폐기, 진행 중 호출 취소
  - 추론 수준 변경이 다음 호출부터 적용
  - 분당 한도 대기, 하루·판 한도 도달 시 규칙 봇 전환
  - 소유자만 자기 AI 수정 가능, 방장은 삭제만 가능
  - AI 닉네임이 방 안에서 겹치지 않음
  - 사람 0명 + AI 2~6명 판이 가짜 provider로 `GAME_OVER`까지 진행
- 실제 키 확인은 `server/scripts/ai_probe.py`로 수동 실행.
