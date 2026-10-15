# 바이러스 포커 — AI 참가자 · 관전자 기능 명세 (v0.2)

- 작성: semplicevita
- 기준 코드: `main` 브랜치 `8c78b87` (2026-10-15)
- 범위: AI 참가자(LLM 좌석), 관전자 모드, AI API 인증 정보 관리, 추론 수준, 사용 한도, AI 오류 처리
- 표기
  - **[확정]** 합의된 요구사항
  - **[협의]** KRaleph0님과 정해야 하는 것 (11장)
- 게임 규칙은 `# 바이러스 포커 — 확정 결정사항 (재논의 전 먼저 확인).md`를 따른다. 이 기능은 규칙을 바꾸지 않는다.
- 구현 순서와 단계별 완료 조건: `docs/AI_IMPLEMENTATION_PLAN.md`
- 게임·로비 쪽에 먼저 필요한 작업 요청: `docs/requests/`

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
| **대리 진행** | 사람 좌석의 시간 초과(120초)·연결 끊김(8초)·이탈(1.5초) 시 규칙 봇이 대신 두는 기존 시스템 | KRaleph0 (기존) | `lobby.py`의 `_ai_wait`, `_auto_play` |
| **대체 행동** (fallback) | AI 참가자의 LLM 호출이 실패했을 때 규칙 봇이 그 행동 1번을 대신 두는 것 | semplicevita (신규) | `ai/runner.py` |
| **관전자** | 좌석 없이 방에 머무르며 게임을 보는 사람 | semplicevita (신규) | `ai/spectate.py` |
| **전체 공개 관전** | 관전자에게 모든 손패와 전달 중인 카드까지 보여 주는 모드. AI끼리만 하는 판에서만 허용 | 〃 | 〃 |
| **AI 지갑** | 한 사용자의 AI 인증 정보 묶음. 계정 시스템이 생기면 계정에 연결된다 (6.5절) | 〃 | `ai/credentials.py` |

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
| 계정·로그인 | 없음. `hello`에 닉네임만 보내고 메모리 세션 토큰을 받음 | API 키를 묶을 계정이 없다 → "AI 지갑"으로 분리하고 나중에 계정에 연결 (6.5절) |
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
- R2-1. 모델 이름은 사용자가 입력하지 않는다. 서버의 **모델 카탈로그(검증 추천 목록)**와 **스마트 동적 감지(신규 모델 자동 검색)**를 통해 확인된 공식 모델 중에서 고르고, 표시 이름(예: `Gemini 3.8 Flash`, `Claude Fable 5.1 (최신)`)은 시스템이 공증한다. 사용자가 무료 Flash 키를 등록하고 "Fable 5.1"이라고 속여 표시할 수 없다.
- R2-2. 게임이 시작되면 AI마다 무작위 닉네임(예: `Riki`)을 붙인다. 방 안에서 겹치지 않고, 사람 닉네임과도 겹치지 않는다.
- R2-3. 인게임 표시: 닉네임 + 보조 설명 `모델 표시 이름 · 추론 수준` (예: `Riki` / `Gemini 3.8 Flash · 높음`) + 모델 아이콘.
- R2-4. 대기실에서는 AI 좌석마다 모델·추론 수준·**추가한 사람**을 보여 준다 (예: `Claude Opus 5.5 · 낮음 — semplicevita 추가`).

**R3. 관전자**
- R3-1. 사람은 대기실에서 "플레이어" 또는 "관전자"를 고른다. 관전자는 좌석을 차지하지 않는다.
- R3-2. 관전자는 공개 정보만 본다 (손패 수, 격리소, 전달 중인 카드의 주장, 공개 이벤트).
- R3-3. 사람 플레이어가 한 명도 없는 판에서만 "전체 공개 관전"을 켤 수 있다. 이때 관전자는 모든 손패와 전달 중인 카드를 본다.
- R3-4. 사람이 참여한 판에서는 관전자에게 비공개 정보가 절대 가지 않는다.

**R4. 인증 정보 관리**
- R4-1. 지원: OpenAI API 키, Anthropic API 키, Google AI Studio(Gemini API) 키, Vertex AI 서비스 계정.
- R4-2. 인증 정보마다 사용자가 **별칭**을 붙일 수 있다 (카드 별칭처럼, 예: "개인 키", "GCP 크레딧"). 별칭은 본인에게만 보이며 게임 화면에 공개되지 않는다. 인게임 표시 이름은 R2를 따른다.
- R4-3. 등록 시 서버가 키를 확인하고, 공급자 API에서 사용 가능한 모델을 조회한다. 카탈로그에 등록된 검증 모델은 '추천 모델'로 우선 표시하고, 카탈로그에 없는 신규 텍스트/추론 모델은 스마트 필터링을 통해 '동적 감지 모델'로 추가 선택할 수 있게 한다 (6.2절).
- R4-4. 비밀 값은 서버에서 **이중 키 암호화**로 저장한다. 저장된 데이터와 서버 설정만으로는 운영자도 복호화할 수 없다 (6.4절).
- R4-5. 등록 이후 비밀 값은 어떤 응답·로그·이벤트로도 클라이언트에 돌아가지 않는다. 목록에는 별칭, 공급자, 마스킹된 힌트(`…a1B2`)만 보낸다.
- R4-6. 계정·DB는 KRaleph0님 담당이므로 독자 계정 시스템을 만들지 않는다. 소유자 식별과 저장소를 인터페이스로 분리해 나중에 연결한다.

**R5. 추론 수준**
- R5-1. 단계는 **낮음 / 중간 / 높음** 3가지로 통일한다 (API 값 `low` / `medium` / `high`). 일부 모델의 `max`, `xhigh`, `minimal`, `none` 등은 쓰지 않는다.
- R5-2. 카탈로그에는 3단계를 모두 지원하는 모델만 올린다 (공식 파라미터로 직접 대응하거나, 토큰 예산 방식이면 정해진 값으로 대응). 기본값은 중간.
- R5-3. 소유자는 게임 도중에도 자기 AI의 추론 수준을 바꿀 수 있다. **진행 중인 호출에는 적용하지 않고 다음 호출부터** 적용한다. 바뀌면 인게임 보조 설명도 바뀐다.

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
        DK["기기 키 (Android Keystore)"]
    end
    subgraph Server["FastAPI 서버 (단일 asyncio 이벤트 루프)"]
        APP["app.py - WebSocket, ticker, dispatch"]
        LOBBY["lobby.py (기존) - 방, 좌석, 대리 진행"]
        HOOKS["ai/hooks.py (신규) - AI 좌석, 관전자"]
        GAME["game.py (기존) - 규칙, view"]
        RUNNER["ai/runner.py (신규) - LLM 호출 관리"]
        LIMIT["ai/limits.py (신규) - 사용 한도"]
        PROV["ai/providers (신규)"]
        CRED["ai/credentials.py (신규) - 이중 키 암호화"]
        BOT["bot.py (기존) - 규칙 봇"]
    end
    EXT["외부 LLM API"]

    UI <-->|"JSON over wss"| APP
    DK -.->|"접속 시 전달"| APP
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
4. **안전망은 기존 대리 진행을 재사용한다.** AI 차례가 `AI_DEADLINE_S`(기본 75초) 넘게 끝나지 않으면 기존 `_auto_play`가 규칙 봇으로 1수 둔다.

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
    credentials.py             # 이중 키 암호화 · AI 지갑 · 저장소 인터페이스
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
- **순번 검사.** 로비의 방에 행동이 적용될 때마다 1씩 오르는 `action_seq`를 두고, AI는 호출 시작 시점의 값을 함께 제출한다. 다르면 버린다. 순번이 바뀌면 진행 중인 호출은 취소한다.
- **호출 타임아웃.** 기본 30초, 추론 수준 높음은 60초 (카탈로그에서 모델별로 덮어쓸 수 있음). 일시 오류는 남은 시간 안에서 1번만 재시도.
- **로비 안전망.** AI 차례가 `AI_DEADLINE_S`(75초) 동안 끝나지 않으면 기존 `_auto_play`가 규칙 봇으로 1수 둔다. 사유 `AI_TIMEOUT`.
- **표시 간격.** 행동 사이 최소 1.5초(기존 `BOT_DELAY_S`) — 관전자가 흐름을 따라갈 수 있게.
- **익스플로잇.** 기본 모드에서는 카드 심리전에 집중하며, 방 설정이 `exploits: true`인 게임에서는 인간 플레이어와의 완전한 동등성을 위해 LLM이 보유 익스플로잇을 인지하고 `use_exploit`을 호출할 수 있도록 프롬프트와 파서를 확장 지원한다. (`CHOOSE_EXPLOIT` 보유 한도 초과는 우선 규칙 봇 로직으로 안전 처리)
- **연속 실패.** 같은 AI가 3번 연속 실패하거나 인증 실패·한도 도달이면 판 끝까지 규칙 봇이 맡는다 (상태 `FALLBACK`). 헛된 호출과 비용을 막기 위함.
- **소유자 이탈.** 게임 중 소유자가 방을 나가면 그 AI는 판 끝까지 규칙 봇이 맡는다. 대기실에서 나가면 그 사람이 추가한 AI 좌석은 삭제된다.

### 5.4 LLM 입력과 출력

**입력**
- 시스템 지시: 게임 규칙 요약, 자기 좌석 번호, 출력 형식.
- 상태: 그 좌석의 `view` + 보조 정보 (종류별로 확인 가능한 장수, 각 플레이어 격리소 위험도).
- 최근 공개 기록: 그 좌석이 받은 `game_event` 최근 30개를 짧은 문장으로.
- 지금 가능한 행동 목록 (카드 id, 좌석 번호, 주장 후보).

**출력** — 공급자가 JSON 구조화 출력을 지원하면 사용하고, 아니면 프롬프트로 강제한다.

```json
{"action": "play", "card_id": 12, "target": 2, "claim": "MEMZ"}
{"action": "declare", "says_true": false}
{"action": "peek"}
{"action": "pass", "target": 3, "claim": "WANNACRY"}
```

- `parse.py`는 코드 블록·잡문을 걷어 내고 JSON 객체 1개만 받는다. 형식이 틀리거나 목록에 없는 값이면 실패로 처리한다.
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

- Vertex AI에는 OpenAI의 GPT 모델이 없다. GPT는 OpenAI API 키로만 쓴다.
- Vertex AI 서비스 계정 안내 문구: 이 용도 전용 서비스 계정을 만들고 `Vertex AI User` 역할만 줄 것, GCP 예산 알림을 켤 것.

### 6.2 등록 시 확인과 모델 조회 (하이브리드 디스커버리)

1. 형식 확인 (빈 값, 길이, Vertex JSON 필수 필드).
2. 공급자에 모델 목록을 요청해 키가 유효한지 확인한다.
   - OpenAI · Anthropic · AI Studio: 각 공급자의 모델 목록 API (`/v1/models`, `models.list` 등).
   - Vertex AI: 서비스 계정 권한 확인 후 Vertex Model Garden 조회 또는 대표 엔드포인트 핑.
3. **하이브리드 선택지 구성 (스마트 필터링):**
   - **(A) 사전 검증 카탈로그 모델 (추천 목록):** 우리 서버 카탈로그(`models.json`)에 등록되어 3단계 추론과 동작이 완벽히 검증된 모델.
   - **(B) 신규 모델 동적 감지 (최신 목록):** 카탈로그에 없더라도, 공급자 응답 중 아래 **스마트 필터**를 통과한 최신 텍스트/추론 모델을 자동으로 발굴하여 선택지에 포함한다:
     - *제외 대상:* 이미지 전용(DALL-E, Imagen), 임베딩(embedding), 오디오(TTS/STT/Whisper), 모더레이션, 파인튜닝 전용 베이스 모델.
     - *포함 대상:* 텍스트 생성(`generateContent`, `chat.completions`) 기능이 있는 핵심 플래그십/프리뷰 라인업 (`gemini-*`, `claude-*`, `gpt-*`, `o1-*`, `o3-*` 등).
4. **동적 감지 모델의 표시명 및 아이콘 자동 포맷팅:**
   - 정규식 파서가 모델 ID를 분석하여 자동으로 공식 아이콘 키(`gemini`, `claude`, `gpt`)를 매핑하고, 사용자에게 친숙한 표시명(예: `claude-fable-5-1-preview` → `Claude Fable 5.1 (최신)`)으로 가공한다.
5. **동적 감지 모델의 추론 파라미터 안전 처리 (Graceful Fallback):**
   - 카탈로그에 없는 신규 모델은 공급자의 표준 추론 옵션(Gemini는 `thinking_level`, Claude/OpenAI는 `effort`)을 기본 적용한다.
   - 만약 신규 모델이 해당 추론 파라미터를 지원하지 않아 400 오류가 발생하면, 서버가 즉시 **추론 파라미터를 제거한 일반 요청으로 자동 재시도**하여 게임이 멈추지 않게 보호한다.

> API 키 자체에는 "어떤 모델용"이라는 정보가 없다. 하나의 키로 여러 모델을 쓸 수 있으므로, 서버가 키로 쓸 수 있는 모델(카탈로그 검증 모델 + 최신 동적 감지 모델)을 조회하고 사용자는 그중에서 버튼으로 고르는 방식이다. 무료/유료 등급도 키만으로는 알 수 없어서, 사용 한도 프리셋은 사용자가 고른다 (7장).

### 6.3 저장 형식

```text
StoredCredential
  id            : str    # 무작위
  wallet_id     : str    # 소유 지갑
  alias         : str    # 사용자가 붙인 별칭 (최대 20자, 본인에게만 표시)
  provider      : str    # openai / anthropic / gemini / vertex
  public_meta   : dict   # 비밀 아닌 정보: Vertex project_id·리전·서비스 계정 이메일, 키 힌트(뒤 4자리)
  models        : list   # 6.2에서 확인된 카탈로그 모델 키
  limits        : dict   # 7장
  ciphertext, nonce, key_version
  created_at, last_used_at, last_status
```

저장 위치: 계정·DB가 생기기 전에는 `server/data/ai_wallets.json` (암호문만 저장, git 제외). 저장소 인터페이스 뒤에 두어 나중에 DB로 바꾼다.

### 6.4 이중 키 암호화

비밀 값은 **서버 마스터 키**와 **사용자 기기 키** 두 개가 모두 있어야 복호화되게 한다.

```text
서버 마스터 키 (환경 변수 VP_CREDENTIAL_KEY, 32바이트) ─┐
                                                        ├─ HKDF-SHA256 ─→ 지갑 키 ─→ AES-256-GCM
사용자 기기 키 (앱이 생성, Android Keystore에 보관)  ───┘                    (AAD = wallet_id + credential id)
```

- **기기 키**: 앱이 처음 실행될 때 무작위 32바이트를 만들어 Android Keystore로 보호해 저장한다. 접속할 때마다 서버에 보내고, 서버는 세션 메모리에만 들고 있다가 세션이 끝나면 지운다. 서버는 기기 키를 저장하지 않는다 (지갑 확인용 해시만 저장).
- **서버 마스터 키**: 저장소·DB에 두지 않고 서버 환경 변수로만 받는다. 없으면 AI 인증 정보 기능이 꺼진다.
- 그 결과
  - 저장 파일(또는 DB)이 유출되어도 복호화할 수 없다.
  - 운영자가 저장 파일과 서버 설정을 모두 가지고 있어도, 사용자가 접속해 있지 않으면 복호화할 수 없다.
  - 비밀 값은 호출 직전에만 메모리에서 복호화하고 함수 지역 변수로만 다룬다.
- 한계 (사용자 안내에 포함): 서버가 사용자 대신 API를 호출하는 구조이므로 호출 순간에는 서버 메모리에 평문이 존재한다. 운영자가 서버 코드를 악의적으로 바꾸는 경우까지 막을 수는 없다. 그래서 **전용 키 사용과 공급자 콘솔의 사용 한도 설정**을 함께 권장한다.
- 앱을 지우거나 기기를 바꾸면 기기 키가 사라져 저장된 인증 정보를 쓸 수 없다 → 다시 등록하도록 안내한다 (API 키는 공급자 콘솔에서 언제든 다시 발급 가능).

### 6.5 AI 지갑과 계정 시스템 연결

- 계정이 생기기 전: 앱이 기기 키와 함께 `wallet_id`를 보관한다. 지갑 = 기기 하나. 로그인 기능이 아니라 "이 기기에 등록된 AI 인증 정보 묶음"이다.
- 계정이 생긴 뒤: 지갑을 계정 id에 연결한다 (`owner_id = account_id`). 기기 키는 두 번째 키로 계속 쓴다.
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

`OpenWallet`은 기기 키로 열린 지갑(세션 메모리에만 존재)이다.

### 6.6 노출 방지 규칙

- 비밀 값은 어떤 서버→클라이언트 메시지에도 넣지 않는다.
- 인증 정보 객체의 `repr`/`str`은 비밀 값을 가린다. 로그·예외 메시지는 마스킹 함수를 거친다.
- 공급자 SDK 예외 문자열을 클라이언트에 그대로 보내지 않고, 오류 종류와 정해진 한국어 문장으로 바꾼다.
- 다른 사람의 인증 정보는 별칭조차 보이지 않는다. 대기실에는 모델·추론 수준·추가한 사람 닉네임만 보인다.
- 전송은 Cloudflare Tunnel의 `wss://`(TLS)를 쓴다. 개발용 `ws://`에서는 실제 키를 등록하지 않는다.
- Android: 입력 칸은 비밀번호 형식, 전송 후 즉시 비우고 저장하지 않는다. 서비스 계정 JSON은 파일 선택기(Storage Access Framework)로 읽는다. 인증 정보 화면은 `FLAG_SECURE`로 화면 캡처를 막는다.

---

## 7. 사용 한도와 프리셋

### 7.1 항목

| 항목 | 뜻 | 한도에 걸리면 |
|---|---|---|
| 분당 최대 호출 | 1분에 보낼 수 있는 요청 수 | 차례가 올 때까지 기다림 ("호출 한도 대기 중" 표시). 마감을 넘기면 규칙 봇 |
| 하루 최대 호출 | 하루 요청 수 | 판 끝까지 규칙 봇 + 초기화 시각 안내 |
| 한 판 최대 호출 | 이 키로 한 판에 쓸 요청 수 | 판 끝까지 규칙 봇 |

- 한도는 **인증 정보 단위**로 센다. 같은 키로 AI 여러 명을 넣으면 한도를 나눠 쓴다.
- 하루 집계 초기화 시각은 프리셋에 정한다 (AI Studio는 태평양 시간 자정 = 한국 시간 오후 4시(서머타임) 또는 5시).

### 7.2 프리셋

숫자는 `server/virus_poker/ai/presets.json`에서 관리한다. 아래는 초기값이며, **구현 시 각 공급자 콘솔의 실제 한도를 확인해 고친다** (공급자가 수시로 바꾼다).

| 공급자 | 프리셋 | 내용 | 안내 문구 (예) |
|---|---|---|---|
| AI Studio | **무료 티어** (기본) | 모델 등급별 보수적 값 (Flash급과 Pro급을 따로) | "무료 키는 분당·하루 호출 수가 정해져 있어요. 같은 Google 프로젝트의 키는 한도를 함께 씁니다. 무료 티어에서는 입력 내용이 Google 서비스 개선에 쓰일 수 있어요 (게임 상태만 보내며 개인정보는 보내지 않습니다)." |
| AI Studio | 유료 (결제 연결) | 넉넉한 값 | "결제를 연결한 프로젝트용이에요. 비용이 청구되니 한 판 최대 호출을 꼭 정해 두세요." |
| OpenAI | 기본 | 신규 계정 등급 기준 보수적 값 | "OpenAI는 사용량에 따라 비용이 청구돼요. 콘솔에서 월 사용 한도도 함께 설정하세요." |
| Anthropic | 기본 | 신규 계정 등급 기준 보수적 값 | 〃 |
| Vertex AI | **직접 설정** (기본) | 모든 항목 직접 입력 + 리전 | "GCP 프로젝트의 할당량과 크레딧에 맞춰 직접 정하세요. 예산 알림 설정을 권장해요." |
| 모두 | 직접 설정 | 모든 항목 직접 입력 | — |

### 7.3 대기실 안내

- 같은 키를 쓰는 AI 수와 분당 한도로 예상 대기 시간을 계산해 보여 준다.
  예: "무료 키 1개를 AI 4명이 함께 쓰면 한 수마다 최대 약 8초 기다릴 수 있어요."
- 하루 한도가 얼마 남지 않았으면 게임 시작 전에 알려 준다.
- 판이 끝나면 소유자에게 "이번 판: 호출 42회, 토큰 약 9만" 같은 요약을 보여 준다.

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
| `ai_wallet_open` | `wallet_id?`, `device_key` | 접속 후 지갑 열기. `wallet_id`가 없으면 새 지갑 생성 |
| `list_ai_models` | — | 카탈로그 (모델 표시 이름, 공급자, 아이콘 키) |
| `add_credential` | `provider`, `alias`, `secret`, `location?`, `limits` | 인증 정보 등록 → 확인·모델 조회 후 결과 |
| `update_credential` | `id`, `alias?`, `limits?` | 별칭·한도 변경 (비밀 값은 바꾸지 않음 — 바꾸려면 삭제 후 재등록) |
| `remove_credential` | `id` | 삭제 |
| `check_credential` | `id` | 연결 다시 확인 |
| `add_ai_seat` | `model_key`, `credential_id`, `reasoning` | 대기실, 누구나, 빈자리가 있을 때 |
| `update_ai_seat` | `ai_id`, `reasoning?`, `model_key?`, `credential_id?` | 소유자만. 게임 중에는 `reasoning`만 |
| `remove_ai_seat` | `ai_id` | 대기실, 소유자 또는 방장 |
| `set_role` | `role` (`player` / `spectator`) | 대기실, 본인 |
| `update_room` | (기존 필드) + `reveal_to_spectators?` | 방장 |

### 9.2 서버 → 클라이언트

| type / 필드 | 내용 |
|---|---|
| `ai_wallet` | `wallet_id`, `credentials: [{id, alias, provider, hint, models, limits, usage_today, status}]` — 본인에게만 |
| `ai_models` | `models: [{key, label, provider, icon_key}]` |
| `room.members[].role` | `player` / `spectator` |
| `room.ai_seats` | `[{ai_id, model_key, model_label, icon_key, reasoning, owner, owner_nickname}]` |
| `room.reveal_to_spectators` | bool |
| `game_state.seats[i].ai` | AI 좌석이면 `{nickname, model_label, icon_key, reasoning, owner_nickname, status}`, 사람이면 `null`. 좌석의 `nickname`에는 AI 닉네임이 들어간다 |
| `spectator_state` | 관전자용 `seats`, `view`(10장), `timer`, `reveal` |
| `game_event` `AI_FALLBACK` | `player`, `reason` — 규칙 봇이 대신 둠 |
| `game_event` `AI_REASONING_CHANGED` | `player`, `reasoning` — 표시 갱신용 |
| `ai_notice` | `ai_id`, `kind`, `message` — 소유자에게만 |
| `ai_usage` | 판 종료 시 소유자에게: AI별 호출 수·토큰 수 |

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

`spectate.py`가 `Game` 객체를 읽어 만든다 (`game.py`는 수정하지 않음).

### 10.2 규칙

- 전체 공개는 방 설정 `reveal_to_spectators = true` **그리고** 게임 시작 시 모든 좌석이 AI 참가자일 때만 켜진다. 판 도중에는 바뀌지 않는다.
- 역할 변경은 대기실에서만. 관전자는 정원 계산에서 빠진다 (정원 = 사람 플레이어 + AI 좌석).
- 관전자가 게임 행동을 보내면 `error`. 관전자가 나가도 대리 진행 좌석은 생기지 않는다.

---

## 11. 화면 (클라이언트)

클라이언트 로비·대기실·WebSocket 연결이 먼저 있어야 붙일 수 있다.

| 화면 | 내용 |
|---|---|
| 설정 > AI 연결 | 인증 정보 목록 (별칭, 공급자 아이콘, 힌트, 쓸 수 있는 모델 수, 오늘 사용량, 상태). 추가: 공급자 선택 → 키 입력 또는 JSON 파일 선택 → 별칭 → 사용 한도 프리셋(설명 포함) → 확인 결과. 수정(별칭·한도), 삭제, 연결 확인 |
| 대기실 | "AI 추가" (누구나) → 내 인증 정보 → 그 키로 쓸 수 있는 모델(공급자별, 아이콘) → 추론 수준(낮음/중간/높음). AI 좌석 카드: 아이콘, 모델, 추론 수준, 추가한 사람. 내 AI는 수정·삭제, 방장은 모든 AI 삭제. 내 역할 플레이어/관전자. 방 설정 "전체 공개 관전". 예상 대기 시간 안내 |
| 인게임 (좌석 프로필) | **일관된 좌석 프로필 카드 UI**: 모든 좌석(사람/AI)이 동일한 규격의 프로필 카드 컴포넌트로 렌더링됨.<br>• **사람**: 아바타 아이콘 + 닉네임 + 보조 라벨 `플레이어`<br>• **AI**: 공급자 공식 로고 아이콘 + AI 닉네임 + 보조 라벨 `모델명 · 추론 수준` (예: `Gemini 3.8 Flash · 높음`) + 실시간 상태(생각 중 / 한도 대기 / 봇 대체)<br>• **테이블 토크 (하스스톤식 대사 프리셋)**: 자유 텍스트 직접 입력을 배제하고 모바일 최적화된 하스스톤 스타일 대사 휠/프리셋 버튼 제공. 맥락 템플릿 자동 치환(`"{claim} 맞아요. 진짜로요."`, `"이거 {claim} 절대 아닙니다"`) 지원. 사람과 AI가 동일한 프리셋 체계로 발신하여 프로필 카드 위에 말풍선(Speech Bubble) 렌더링<br>• 내 AI 좌석 터치 시 추론 수준 변경 팝업 제공 |
| 관전 | 입력 없는 읽기 전용 게임 화면. 전체 공개 시 모든 손패 앞면. **관전 따라가기**: 관전자가 특정 좌석 카드를 터치하면 해당 플레이어 1인칭 시점으로 뷰포트 전환 |
| 판 종료 | 내 AI별 사용량 요약 (호출 수, 토큰, 블러핑/의심 통계) |

**좌석 아이콘**: 앱에 공식 브랜드 로고 및 기본 아바타 리소스를 내장하고, 서버는 `icon_key`(`gemini`, `claude`, `gpt`, `generic`)만 전송한다. 미등록 키는 `generic` 기본 아이콘으로 폴백된다.

**추론 수준 표기**: 화면에는 `낮음 / 중간 / 높음`, 데이터는 `low / medium / high`.

---

## 12. 모델 카탈로그와 동적 모델 지원 (하이브리드)

우리 시스템은 **(1) 사전 검증 정적 카탈로그(`models.json`)**와 **(2) 최신 신규 모델 동적 감지 파서**의 하이브리드 체계로 동작한다. 향후 런타임 환경에서 공급자의 신규 모델이 출시되더라도 코드 수정이나 서버 재배포 없이 즉시 호환되도록 설계한다.

### 12.1 정적 카탈로그 (`models.json`)

우리가 직접 파라미터와 성능을 검증한 추천 모델 목록.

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
  "timeout_s": {"low": 30, "medium": 30, "high": 60},
  "verified_at": "YYYY-MM-DD",
  "doc_url": "https://..."
}
```

### 12.2 동적 감지 모델 사양 자동 합성 (`DynamicModelSpec`)

카탈로그에 없는 신규 모델이 공급자 API에서 발견되면, 서버가 런타임에 아래 규칙으로 `ModelSpec`을 자동 합성한다:

1. **표시 라벨 포맷팅:**
   - 정규식으로 버전/이름을 정제하고 접미사 `(최신)` 부여 (예: `gemini-4.0-argon-preview` → `Gemini 4.0 Argon (최신)`).
2. **아이콘 키 결정:**
   - `gemini` 포함 → `gemini`
   - `claude` 포함 → `claude`
   - `gpt` 또는 `o1`/`o3` 등 포함 → `gpt`
   - 그 외 알 수 없는 경우 → `generic`
3. **추론 파라미터 매핑 및 400 Fallback:**
   - Gemini 신규 모델: 기본 `thinking_config.thinking_level = low / medium / high` 적용.
   - Claude/OpenAI 신규 모델: 기본 `effort = low / medium / high` 적용.
   - **방어 로직:** 신규 모델 호출 시 공급자로부터 파라미터 비호환(400 Bad Request)이 반환되면, 즉시 추론 파라미터를 제거한 표준 호출로 자동 1회 재시도하여 중단을 방지한다.

### 12.3 공급자별 추론 파라미터 대응표

| 공급자 | 파라미터 | low / medium / high 대응 |
|---|---|---|
| OpenAI (Responses API) | `reasoning.effort` | 같은 이름의 값 |
| Anthropic (API · Vertex 동일) | `thinking: {"type": "adaptive"}` + `output_config.effort` | 같은 이름의 값 |
| Gemini 3 이후 (AI Studio · Vertex) | `thinking_config.thinking_level` | 같은 이름의 값 |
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

---

## 14. 테스트

- 서버 단위 테스트는 `unittest`와 기존 `FakeClock` 방식을 따른다. 비동기 코드는 `unittest.IsolatedAsyncioTestCase`.
- 실제 LLM 대신 `providers/fake.py`가 정해진 응답·오류·지연을 돌려준다.
- 반드시 있어야 하는 테스트
  - 기존 테스트 전부 통과 (hook 없음 상태)
  - 비밀 값이 어떤 Outbox 메시지에도 나오지 않음
  - 기기 키 없이(또는 다른 기기 키로) 복호화 실패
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
