# NPC 대전 상대 시스템 설계 명세 (v0.7)

- 작성: semplicevita
- 관련 문서: `docs/AI_FEATURE_SPEC.md`, `docs/AI_IMPLEMENTATION_PLAN.md`, `docs/requests/012-npc-system-and-room-ui.md`

## 1. 개요

바이러스 포커는 최대 6인이 참여하는 멀티플레이 블러핑 카드게임이다. 함께 플레이할 인원이 부족한 상황에서도 자연스러운 대국 경험을 제공하기 위해, 기존의 모델·추론 단계·4종 페르소나 선택 구조를 **고유한 이름·초상·말투·행동 성향을 가진 6명의 고정 NPC 캐릭터 시스템**으로 전환한다.

- 사용자는 대기실에서 LLM 모델명이 아니라 대전하고 싶은 **NPC 캐릭터**를 선택한다.
- 각 NPC의 판단은 기존 LLM 실행 인프라를 재사용하되, LLM 호출이 실패하거나 소유자가 이탈하더라도 **동일한 NPC 성향·대국 상태·대사를 유지하는 NPC 전용 규칙 봇(`npc_bot`)**이 대리 진행한다.
- 한 방에서 동일한 `npc_id`는 중복 추가할 수 없다 (인간 참가자 1명 + NPC 최대 5명, 또는 순수 NPC 관전 대국 시 최대 6명).
- NPC 이름은 항상 고정 이름을 사용하며, 인간 참가자와 닉네임이 같더라도 `2` 등의 숫자 접미사를 붙이지 않는다.

---

## 2. 고정 NPC 6인 카탈로그 및 행동 정책

### 2.1 NPC 6인 정의

| `npc_id` | 고정 이름 | 성향 라벨 | 캐릭터 소개 | 대국 단위 상태 |
|---|---|---|---|---|
| `cipher` | **사이퍼** | 집착형 | 한 번 정한 표적을 끝까지 물고 늘어지는 집요한 사냥꾼 | `focus_target`: 대국 시작 시 자신을 제외한 참가자 중 무작위 1명 고정 (탈락 시 생존자 중 재지정) |
| `raven` | **레이븐** | 복수귀 | 자신에게 격리소 카드를 먹인 상대에게 반드시 앙갚음하는 복수자 | `revenge_target`: 대국 시작 시 `None`, 피해 사건 발생 시 해당 상대 좌석으로 갱신 |
| `luke` | **루크** | 원칙주의자 | 정직한 정공법과 확률 계산으로 승부하는 원칙주의자 | 없음 |
| `byte` | **바이트** | 허풍쟁이 | 능청스러운 거짓말과 연막으로 상대를 흔드는 블러퍼 | 없음 |
| `jet` | **제트** | 판정광 | 폭탄 돌리기보다 직접 진위를 가려야 직성이 풀리는 승부사 | 없음 |
| `mocha` | **모카** | 편애꾼 | 마음에 든 상대를 아끼고 다른 상대부터 노리는 편애꾼 | `favorite_target`: 대국 시작 시 자신을 제외한 참가자 중 무작위 1명 고정 (인간 우선 없음) |

### 2.2 의사결정 우선순위 및 초기 가중치

모든 NPC는 `Game.view(seat)`가 허용하는 공개 정보와 본인 손패만 참조하며, 다음 우선순위로 수를 선택한다.

1. 게임 규칙상 합법적인 행동 확인 (`legal_actions`)
2. 행동별 방화벽 효과(일반 카드 전달 차단) 및 실제 카드 기준 자신의 즉각적인 패배 위험 검토
3. 기본 게임 상황 판단 (상대 탈락 킬각, 남은 카드 수 카운팅)
4. NPC 고유 성향에 따른 선호도 반영
5. 유효한 후보 중 최종 행동 선택

LLM에는 위 원칙과 현재 대국 상태(`focus_target`, `revenge_target`, `favorite_target`)를 프롬프트로 전달하고, 규칙 봇(`npc_bot`)은 동일한 원칙을 아래 초기 가중치로 수행한다.

| NPC | 규칙 봇 기본 선호 가중치 | 예외 조건 (고집을 유예하는 상황) |
|---|---|---|
| **사이퍼 (`cipher`)** | 유효 공격 대상 중 `focus_target`을 **약 75%** 우선 선택 | 일반 전달 시 표적 방화벽 회피. 실제로 보내는 카드가 다른 상대의 탈락 조건에 해당하면 압박 대상 변경 가능 |
| **레이븐 (`raven`)** | 유효 공격 대상 중 `revenge_target`을 **약 75%** 우선 선택 (`None`이면 일반 판단) | 일반 전달 시 원한 대상 방화벽 회피. 실제로 보내는 카드가 다른 상대의 탈락 조건에 해당하면 압박 대상 변경 가능 |
| **루크 (`luke`)** | `PLAY`/`PASS` 시 진실한 주장을 **약 80%** 선호 | 위험한 실제 카드 대신 안전한 카드를 우선 선택. 주장만 바꿔서는 먹는 카드가 바뀌지 않으므로 위기를 이유로 거짓말을 강제하지 않음 (`RESPOND`는 정상 방어) |
| **바이트 (`byte`)** | `PLAY`/`PASS` 시 거짓 주장을 **약 80%** 선호 | 해당 바이러스가 이미 모두 공개되어 거짓말이 즉시 간파당하는 등 불이익이 확실한 상황 |
| **제트 (`jet`)** | `RESPOND`에서 넘기기(`peek`)가 가능해도 직접 판정(`declare`)을 **약 85%** 선호 | 주장된 종류가 동종 4장 또는 아직 없는 여덟 번째 종류가 되는 경우, 혹은 가능한 실제 카드가 모두 즉시 탈락을 일으키는 경우 |
| **모카 (`mocha`)** | 다인전에서 `favorite_target` 외 유효 대상이 있으면 최애 회피를 **약 80%** 선호 | 2인전(1:1)이거나 합법 대상이 `favorite_target`뿐인 경우, 자기 생존 및 확정 승리 기회 (`RESPOND`에서는 최애의 공격도 정상 방어) |

#### 예외 판정의 정보·행동 경계

- 상대가 어떤 종류든 3장을 모았다는 사실만으로 공격 대상을 바꾸지 않는다. 본인이 보내거나 확인한 **실제 카드 종류**가 그 상대에게 동종 4장 또는 여덟 번째 종류가 되는지 확인한다.
- 일반 전달의 탈락 압박은 확정 승리가 아니다. 상대의 판정·우회에 따라 결과가 달라진다. `HOTFIX`처럼 바로 격리소에 옮기는 행동에서만 확정 탈락을 구분한다.
- 일반 전달은 방화벽을 피하지만, 방화벽으로 막히지 않는 `HOTFIX`·`FORCE_QUIT`까지 대상을 제외하지 않는다. 실제 카드가 없는 `FORCE_QUIT`은 동종 3장만으로 탈락 대상을 추정하지 않는다.
- 제트는 자신의 격리소가 위험하다는 이유만으로 모든 종류의 주장을 우회하지 않는다. 주장된 종류가 실제 탈락 조건인지, 혹은 남아 있을 수 있는 모든 카드가 치명적인지를 판단한다.
- 거짓말이 공개 정보만으로 불가능한지 판단할 때 본인 손패를 공개 카드에 더하지 않는다. 본인 판단용 남은 카드 계산은 확인한 전달 카드까지 포함해 별도로 처리한다.

### 2.3 레이븐(`raven`)의 원한 대상 갱신 규칙

레이븐은 인과관계의 합리적 책임 소재보다 **자신이 격리소 카드를 먹게 된 사건의 직접 상대방**에게 원한을 품는다. 서버의 판 상태 추적기(`_RoomGameTracker`)는 다음 공개 사건에서 `revenge_target`을 결정론적으로 갱신한다.

1. **`CARD_REVEALED` 판정 사건:** 판정 결과 레이븐이 격리소에 카드를 먹었을 때(`eater == 레이븐`), 진위나 선공 여부와 무관하게 **해당 판정의 맞상대(`t.sender`와 `t.receiver` 중 레이븐이 아닌 좌석)**를 `revenge_target`으로 갱신한다.
2. **`HOTFIX_MOVED` 익스플로잇 사건:** 상대가 `HOTFIX`로 레이븐의 격리소에 카드를 넘겼을 때(`receiver == 레이븐`), **핫픽스를 사용한 `sender` 좌석**을 `revenge_target`으로 갱신한다.
3. 새로운 피해 사건이 발생하기 전까지 기존 `revenge_target`을 유지하며, 대국이 종료되면 모든 대국 단위 상태(`focus_target`, `revenge_target`, `favorite_target`)를 폐기한다.

---

## 3. 실행 경로 단일화 및 대사·연출 규칙

### 3.1 5대 실행 경로의 NPC 일관성

다음 모든 경로는 동일한 NPC 정체성(`npc_id`), 대국 단위 타깃 상태, NPC 대사 사전을 공유하며, 한 턴에는 하나의 실행 경로만 동작한다.

1. 정상 LLM 응답 (`runner.py`)
2. LLM 단건 시간 초과/오류 시 1턴 대체 (`runner.py` `_handle_failure` → `npc_bot.decide`)
3. 연속 3회 실패 또는 인증/모델 오류로 인한 지속 대체 (`runner.py` `AiSeatStatus.FALLBACK` → `npc_bot.decide`)
4. 게임 중 AI 소유자 방 이탈 (`lobby.py` `_auto_play` → `hooks.decide_auto_play` → `npc_bot.decide`): 소유자 이탈 시 진행 중인 비동기 LLM 태스크를 즉시 취소하고 외부 API 추가 호출을 중단하되, 행동 선택은 일반 봇이 아닌 `npc_bot`이 수행한다.
5. 익스플로잇 드로우 시 남길 카드 선택 (`CHOOSE_EXPLOIT` → `npc_bot.decide`): 별도 LLM 호출 지연 없이 캐릭터 성향과 현재 위험도에 따라 선택한다.

### 3.2 대사 진위 누출 방지 및 Fallback 표시

- **진위 비누출 대사 사전:** 기존 `CLAIM_TRUTH`, `CLAIM_LIE`처럼 실제 카드의 참/거짓과 직접 연결될 수 있는 대사 구조를 개편하여, 6인 NPC 전용 대사 사전(`NPC_EMOTE_PRESETS`)에서는 어떤 프리셋이 선택되어도 카드의 실제 진위가 공개 전에 노출되지 않게 한다.
- **Fallback 중 말풍선 유지:** 대리 진행 중에도 말풍선에 `"규칙 봇이 대신 판단하는 중…"`과 같은 시스템 안내 문구를 띄우지 않고, 일반 상태와 동일한 상황별 생각 힌트 및 NPC 고유 대사를 표시한다.
- **절제된 상태 표기:** 대리 진행 여부는 좌석 하단 부제(`SeatProfileView.subtitle`)에만 평상시 `집착형`, 대리 전환 시 **`집착형 · 자동 대리`** 형태로 작게 표시한다.

---

## 4. AI 지갑 · 연결 관리 및 호출 제한 제거

### 4.1 자체 호출 횟수 제한 제거

- 애플리케이션이 임의로 적용하던 대국당(`per_game`), 분당(`rpm`), 일별(`rpd`) 호출 횟수 제한과 이로 인한 자체 `LIMIT` 영구 전환 정책, 관련 설정 UI를 제거한다.
- 단일 요청 타임아웃, 공급자 API 자체의 할당량/429 오류 처리, 동일 턴(`(ai_sid, seq)`) 중복 호출 방지는 유지한다.

### 4.2 기본 실행 연결 (`default_connection`) 및 고정 노출 모델

- 노출 지원 모델은 다음 6종으로 고정하며 추론 수준은 서버 내부 설정(기본 `low`)으로 관리한다(상단 API 키 3종 → 하단 Vertex AI 3종):
  - Google AI Studio: `gemini/gemini-4-hydrogen` (`Gemini 4 Hydrogen`)
  - OpenAI: `openai/gpt-6-luna` (`GPT-6 Luna`)
  - Anthropic: `anthropic/claude-haiku-5-5` (`Claude Haiku 5.5`)
  - Vertex AI: `vertex/gemini-4-hydrogen` (`Gemini 4 Hydrogen`), `vertex/deepseek-v4.1-flash-1017` (`DeepSeek V4.1 Flash 1017`, `deepseek-ai/deepseek-v4.1-flash-1017-maas`), `vertex/meta/muse-ember-1.0` (`Muse Ember`, Responses API)
- Vertex 서비스 계정 1개로 여러 모델을 실행할 수 있으므로, 지갑의 기본 연결은 **`default_connection = {"credential_id": "...", "model_key": "..."}`** 복합 키로 저장한다.
- 메인 화면(`MainActivity`)의 왼쪽 메뉴는 위에서부터 **① `게임하기` → ② `튜토리얼` → ③ `NPC 도감`(`NpcCodexActivity` 직행) → ④ `AI 등록 · 연결 현황`(`내 AI 지갑` / `AI 연결 현황`)** 순서로 배치한다 (`블록 8`). 기존 `AiCodexActivity`는 6종 모델의 연결 상태를 확인하는 `AI 연결 현황`으로 유지하고, 6인 NPC의 대형 일러스트(초상)·성향·전술 프로파일·대표 대사를 감상하는 전용 액티비티 **`NpcCodexActivity`(`NPC 도감`)**를 별도로 제공한다.
- 서버 기본 추천과 클라이언트 노출 순서는 위 6종으로 일치시킨다. 동적 탐색 결과라도 지원 키와 정확히 일치해야 노출한다. 일치 항목이 없을 때 전체 목록으로 되돌리지 않는다.
- 최초 기본 연결은 지원 가능한 인증 정보를 등록하고 저장된 기본값이 없을 때만 자동 지정한다. 기존에 지정한 연결이 무효가 되면 사용자가 다시 지정한다.

### 4.3 대기실 연결 관리와 순환형 NPC 선택 캐러셀

1. **연결 설정 진입 (`RoomActivity`, 블록 4-1 구현):**
   - 블록 3에서 구현한 상시 연결 칩은 블록 4-1에서 하단 `NPC 설정` 버튼과 중앙 설정 패널(`RoomNpcDialog`)로 대체한다. 기존 `내 AI 지갑` 버튼 자리를 활용하며 새 행을 추가하지 않는다.
   - 평상시에는 모델명·키 목록을 숨긴다. 유효한 방 연결 또는 지갑 기본 연결이 있으면 캐릭터 선택·추가 시 연결 선택을 반복하지 않는다. 연결이 없거나 무효인 경우에만 등록/재선택을 안내한다.
   - 패널은 배경을 어둡게 처리하고 본문 가독성을 확보한다. 연결 목록의 임시 선택 후 `적용`으로 본인 NPC 전원에 반영하며, `취소`는 기존 선택을 유지한다. 목록이 길면 패널 내부에서만 세로 스크롤한다.
   - 지갑 기본 연결은 변경하지 않는다. 소유자 전용 `ai_room_connection` 응답을 받은 뒤 선택을 확정한다. 타인 NPC 변경 금지, 게임 시작 후 잠금, 오류·연결 단절·화면 복귀 시 재조회, 삭제된 키의 자동 대체 금지 계약은 유지한다.
   - 대기실 본문은 전체 세로 스크롤 없이 좌석 영역과 주요 행동 버튼을 배치하고, 6개 좌석의 가로 스와이프를 유지한다. 관전자·직전 결과는 한 줄 요약과 상세 패널로 분리한다. 보통/크게 배율에서 카드·버튼을 자르거나 글꼴을 강제 축소하지 않는다.
2. **순환형 캐릭터 선택 통합 캐러셀 (`AiSeatSheet`, 블록 4-3 구현):**
   - **AI 설정/모델 정보 완전 은닉:** 게임 몰입을 방해하지 않도록 캐러셀 내부에는 현재 선택된 AI 모델명, 키 별칭, 추론 수준, 연결 상태 배너 등을 일절 표시하지 않는다 (AI 연결 확인·변경은 오직 대기실 하단 `NPC 설정` 모달이나 메인 메뉴 `AI 등록 · 연결 현황`에서만 수행).
   - **중앙 포커스 카드 압축 및 좌우 일부 노출(Peek) 레이아웃:**
     - 가로 화면(`1.0x 보통`, `1.15x 크게`)의 세로 높이에 맞춰 중앙 포커스 카드는 **`NPC 초상(56~64dp)` + `고정 이름` + `성향 태그(예: 집착형)` + `한 줄 캐릭터 소개`** 중심으로 압축해 여유 공간을 확보한다.
     - 좌우에는 이전·다음 NPC 카드(축소·감광된 초상 + 이름)가 일부 보이도록(Peek) 배치하고, `<` `>` 버튼 또는 좌우 카드 탭/스와이프로 `1→2→3→4→5→6→1` 무한 순환 탐색한다.
     - **인터랙티브 2D 스케일 슬라이드 전환 (`블록 7` 고도화):** 손가락을 대고 좌우로 끌 때(`ACTION_MOVE`) 카드가 정적으로 머무르지 않고 5슬롯(`-2..+2`) 연속 보간 트랙을 따라 이동 거리(`progress = dx / stepX`)만큼 위치(`translationX`)·크기(`scale`)·투명도(`alpha`)·소개글 노출도가 실시간으로 변하며("넘어갈랑 말랑"), 손을 뗄 때 임계값(30% 또는 Fling) 미만이면 제자리 탄성 복귀(Snap-back), 이상이면 남은 거리 슬라이드 후 점프 없이 다음/이전 카드로 안착한다. `<` `>` 버튼 클릭 및 좌우 미리보기 카드 탭 시에도 동일한 `220ms` 슬라이드 애니메이션을 재생한다.
   - **빈 좌석 추가 vs 기존 배치된 NPC 좌석 클릭 시 통합 동작 (통합 캐러셀):**
     - **빈 좌석(`+ NPC 추가`) 탭 시:** 카탈로그 순서(`사이퍼`→`레이븐`→`루크`→`바이트`→`제트`→`모카`) 중 아직 방에 없는 첫 번째 NPC에 포커스를 맞춰 캐러셀을 연다. 하단 주 버튼은 `[NPC 추가]`(`add_ai_seat` + `npc_id`)로 동작하며, 이미 방에 참가 중인 다른 NPC로 순환하면 순서를 건너뛰지 않고 카드에 `참가 중` 배지를 표시하며 주 버튼을 비활성화한다.
     - **이미 배치된 내 NPC 좌석 탭 시:** 별도 간이 메뉴를 두지 않고 **동일한 캐러셀을 해당 NPC에 포커스된 상태로 연다.**
       - 현재 배치된 NPC 위치에 있을 때는 좌석에서 빼는 **`[좌석에서 제외]`**(또는 `[NPC 삭제]`, `remove_ai_seat`) 버튼을 활성화한다.
       - 좌우로 순환해 아직 방에 없는 다른 가용 NPC를 고르면 **`[이 NPC로 변경]`**(`update_ai_seat` + `npc_id`) 버튼을 활성화하여 즉시 캐릭터를 교체할 수 있게 한다 (방장은 타인 소유 NPC 좌석 탭 시 제외만 가능).
3. **대기실 좌석 카드 초상 배치 (`MenuUi.seatCard`, `RoomActivity`, 블록 4-3 구현):**
   - 대기실 `132dp` 폭 좌석 카드 상단에 정사각형 초상 슬롯(`36~40dp`)을 추가하여, 배치된 NPC 좌석에 **`NPC 초상 + 고정 이름 + 성향 라벨 + 상태 문구(눌러서 변경 / 참가 중)`**를 표시한다.
   - 향후 인간 플레이어의 프로필 사진 기능 확장 시에도 동일한 `MenuUi.seatCard` 초상 슬롯 규격을 공용으로 사용할 수 있도록 오버로드/선택적 파라미터로 설계한다.

### 4.4 NPC 6인 초상 규격 및 튜토리얼 연동 (`블록 4-2`)

- **초상 에셋 규격:**
  - 기존 픽셀 에셋(`private_docs/Pixel UI & HUD/Sprites/Portraits/`의 `20×25 px` ~ `22×35 px` 도트 흉상) 및 `CoachMarkView.java`(`PORTRAIT_DP = 72`, `setFilterBitmap(false)`)와 호환되도록 **`32×32 px` (또는 `24×24 px`) 1:1 정사각형 투명 배경 도트 PNG(또는 픽셀 Drawable)** 규격을 사용한다.
  - Nearest-Neighbor(`FilterBitmap=false`) 렌더링을 통해 원본 1종으로 캐러셀(`56~64dp`), 튜토리얼(`72dp`), 대기실 좌석 카드·결산 카드(`36dp`), 인게임 좌석 프로필(`24dp`)에 공통 사용한다.
  - 아티스트 최종 원화 수령 전까지는 범용 도트 사이버 마스크 실루엣에 6인의 고유 테마 컬러를 적용한 임시 도트 초상(`npc_portrait_cipher`, `npc_portrait_raven`, `npc_portrait_luke`, `npc_portrait_byte`, `npc_portrait_jet`, `npc_portrait_mocha`)을 먼저 배치하고, 추후 동일 리소스 이름으로 1:1 파일 교체한다.
  - **6인 고유 테마 컬러:**
    - `cipher` (사이퍼 · 집착형): 퍼플 (`#CE93D8`)
    - `raven` (레이븐 · 복수귀): 크림슨 레드 (`#EF5350`)
    - `luke` (루크 · 원칙주의자): 사이버 블루 (`#4FC3F7` — 튜토리얼 `LUKE_SAYS` 색상과 동일)
    - `byte` (바이트 · 허풍쟁이): 앰버 골드 (`#FFD54F` — 튜토리얼 `BYTE_SAYS` 색상과 동일)
    - `jet` (제트 · 판정광): 네온 민트 (`#69F0AE`)
    - `mocha` (모카 · 편애꾼): 코랄 오렌지 (`#FF8A65`)
- **튜토리얼(`TutorialScript.java` · `CoachMarkView.java`) 초상 연동:**
  - `TutorialScript.java`의 `LUKE_SAYS`, `BYTE_SAYS`(`CoachMarkView.Speaker`)에 `portraitRes`로 각각 `루크`와 `바이트`의 초상 리소스를 연결하고, `CoachMarkView`는 `PixelUi.pixelDrawable`(`setFilterBitmap(false)`)을 통해 도트 흐림 없이 `72dp`로 렌더링하여 튜토리얼부터 본 게임까지 동일한 NPC 비주얼이 이어지게 한다.

### 4.5 인게임 좌석 프로필 · 상세창 · 상태 문구 몰입도 정비 (`블록 5`)

- **인게임 좌석 프로필 (`SeatProfileView.java`):**
  - 기존의 공급자 브랜드 아이콘(`AiBrandIcon`)과 모델명(`modelLabel`) 표시를 제거하고, **`NPC 소형 초상(24dp)` + `고정 이름(사이퍼)` + `성향 부제(집착형 / 대리 시 집착형 · 자동 대리)`**만 표시한다.
- **인게임 생각 힌트 및 상태 문구 (`InGamePresentation.java` · `AiSeatInfo.java`):**
  - `FALLBACK` 상태에서 `"규칙 봇이 대신 진행 중"`을 반환하거나 기본 생각 문구로 `"AI 생각 중…"`을 띄우던 메타 표현을 제거하고, `"수를 읽는 중…"` 또는 서버가 전달한 단계별 행동 힌트(`"손패를 스캔하며 타깃을 고르는 중…"` 등)만 자연스럽게 표시한다 (`ai_game_strings.xml` 등의 `"최근 판단 근거"`는 `"최근 속마음"`으로 정리).
- **인게임 좌석 상세창 및 나가기 문구 (`GameActivity.java`):**
  - 상대/내 좌석을 탭했을 때 열리는 `showPlayerDetail(id)`에서 `ai.modelLabel` 출력과 구 4종 `페르소나 변경` 버튼(`canEditPersona`, `showPersonaPicker`)을 **완전히 제거**한다.
  - 대신 NPC 좌석일 경우 **`성향: <npcTrait>\n"<한 줄 캐릭터 소개>"`**와 현재 생각 힌트/대사를 표시하여 캐릭터성을 강화한다.
  - 온라인 대국 중 나가기 확인 팝업의 `"나가면 이 판이 끝날 때까지 AI가 내 자리를 대신 둡니다"` 문구를 `"나가면 이 판이 끝날 때까지 자동으로 대리 진행됩니다"`로 정비한다.

### 4.6 판 종료 `NPC 대국 결산` 전면 개편 및 소유자 AI 사용량 은닉 (`블록 6`)

기존에 모델 성능 비교·진단용으로 설계되었던 `"AI 매치 결산"` 화면과 서버 통계 라벨을 **NPC 캐릭터 테마 대국 보고서(`NPC 대국 결산`)**로 전면 개편하고, AI 호출/토큰 등 기술 지표는 소유자가 직접 펼쳐 볼 때만 나타나도록 은닉한다.

1. **진입 링크 및 화면 제목 · 안내 문구 개편 (`room_npc_strings.xml`, `ai_result_strings.xml`, `GameActivity.java`):**
   - 대기실 직전 결과 링크: `· AI 결산 보기` → **`· NPC 결산 보기`**
   - 인게임 종료 오버레이 및 관전 메뉴 버튼: `AI 결산 보기` → **`NPC 결산 보기`**
   - 결산 화면 기본 제목: `AI 매치 결산` → **`NPC 대국 결산`**
   - 빈 상태 안내: `이 판에는 AI 참가자가 없었습니다.` → **`이 판에는 참가한 NPC가 없었습니다.`**
   - 칭호 없음 안내: `이번 판에는 칭호 획득 조건을 충족한 AI가 없습니다.` → **`이번 판에는 칭호를 획득한 NPC가 없습니다.`**
   - 기록 섹션 제목: `AI별 플레이 기록` → **`NPC별 대국 기록`**
   - 판단 근거 미존재 안내: `이 AI는 공개할 판단 근거를 남기지 않았습니다.` → **`남겨진 속마음 기록이 없습니다.`**
2. **결산 좌석 카드 구성 개편 (`AiResultActivity.java`, `UsageSummary.java`, `AiMatchResult.java`):**
   - 좌측 아이콘: `AiBrandIcon.view(...)` 브랜드 로고를 제거하고 **`NPC 초상(36dp)`**을 표시한다.
   - 헤더 문자열: `nickname · modelLabel · personaLabel` 조합을 폐기하고, 서버가 내려주는 `nickname`(`사이퍼`)과 `npc_trait`(`집착형`, 미수신 시 `NpcProfile` 카탈로그 폴백)을 결합해 **`사이퍼 · 집착형`**만 표시한다 (모델명 본문 비노출).
   - 본문 표시 항목:
     1. `블러핑 성공 X/Y회 (Z%) · 의심 적중 A/B회 (C%)`
     2. 대표 속마음(`highlight_label` + `highlight_reason`): 예) `상대를 속인 블러핑\n“...”` 또는 `마지막 속마음\n“...”`
   - 기존에 카드 본문마다 상시 노출되던 `AI 응답 N회 · 평균 응답 N초` 및 `내 AI 토큰 · 입력/출력/합계` 줄은 **NPC 카드 본문에서 제거**한다.
3. **서버 하이라이트 칭호 및 판단 라벨 개편 (`server/virus_poker/ai/runner.py`, `hooks.py`):**
   - `hooks.py` (`on_game_finish`) 및 `AiMatchResult.Detail`의 기본 하이라이트 라벨을 `"마지막 AI 판단"` / `"AI 판단"`에서 **`"마지막 속마음"`** / **`"결정적 속마음"`**으로 변경한다 (성공 장면 라벨인 `"상대를 속인 블러핑"`, `"상대의 넘기기를 유도한 블러핑"`, `"거짓말을 간파한 의심"`은 유지).
   - `runner.py` (`compute_post_game_awards`)의 하이라이트 칭호에서 AI 속도/인간 대비 표현을 제거하고 순수 인게임 플레이 칭호로 개편한다:
     - `BEST_BLUFFER`: **`오늘의 사기꾼`** (`블러핑 성공 X/Y회`) — 유지
     - `SHARP_DETECTIVE`: 기존 `"인간 거짓말 탐지기"` → **`거짓말 탐지기`** (`거짓말 간파 X/Y회`)로 명칭 변경
     - `POKER_FACE`: **`무결점 포커페이스`** (`블러핑 X전 전승`, 시도 2회 이상 & 성공률 100%) — 유지
     - 기존 `SPEED_DEMON` (`번개 두뇌`, `평균 응답 Nms`)은 API 응답 지연시간을 노출하는 메타 칭호이므로 **산출 대상에서 제거**한다.
4. **소유자 전용 AI 사용량(모델·호출 수·응답 시간·토큰) 하단 접이식 은닉 (`AiResultActivity.java`):**
   - 일반 참가자나 관전자 화면, 혹은 내가 추가한 NPC가 없는 판에서는 AI 호출 수·응답 시간·토큰 안내를 본문에 노출하지 않는다.
   - 본인에게 수신된 `ai_usage`(`store.usage()`)에 내가 추가한 NPC 항목이 있을 때만, 결산 화면 최하단에 **`[내 AI 사용량 상세 보기 ▾]`** (`펼치기/접기` 토글, 기본값 **접힘 `GONE`**) 버튼과 접이식 컨테이너를 배치한다.
   - 사용자가 토글을 눌러 펼쳤을 때만 내 소유 NPC별 `닉네임 · 사용 모델명(modelLabel) · 호출 횟수 · 평균 응답 시간 · 입력/출력/합계 토큰`과 추정치 안내 문구(`ai_result_usage_note`)를 표시한다.

---

### 4.7 인게임 2~6인 적응형 사이버 테이블탑 · 손패 부채꼴 · 격리소 카드화 개편 (`블록 9`, 요청서 `013`)

프로토타입 형태의 인게임 표현(회색 `?` 카드 뒷면, `"손패 10"` 평문 텍스트, `16dp` 정사각형 숫자 칩 격리소, 단색 테이블 바닥, 6인 단일 박스 규격)을 **2~6인 인원수별 적응형 사이버 테이블탑(Cyber Tabletop)** 구조로 전면 개편한다 (세부 파일 및 호환 경계는 `docs/requests/013-ingame-card-table-visual-overhaul.md` 참고).

1. **픽셀 사이버 카드 뒷면 (`CardView.java`):**
   - 단색 회색 + `?` 글자 뒷면을 제거하고, **픽셀 카드 테두리(`frameNormal`) + 다크 네이비 바탕(`#121C26`) + 사이버 청록 이중 내곽선(`#2B4C62`)·코너 도트 + 중앙 마름모/육각 코어 엠블럼(`#1B3244` 채움, `#4FC3F7` 테두리)**을 렌더링한다.
   - `width >= 28dp`(중앙 `transferCard`, `exploitCard`, `HandView.hiddenHand`, `TableFx.ghost`)에서는 `PixelFrame.draw` + 전체 디테일과 뒷면 묶음 두께(최대 3겹 + `×N` 배지)를 그리고, `width < 28dp`(상대 미니 손패)에서는 **`PixelFrame.draw`를 호출하지 않고** Canvas 직접 1~1.5dp 픽셀 보더(`#0A0F14` 외곽 + `#39596E` 림) + 네이비 바탕 + 중앙 청록 마름모 코어만 그리는 경량 LOD(Level of Detail)를 적용해 고배율 코너 과포화와 축소 자글거림을 방지한다.
   - 앞면 묶음(`card != null && count >= 4`)도 2~3인전 대용량 패에서 볼륨감이 살아나도록 최대 겹침 두께를 `2겹 → 3겹`으로 확장하되, `48×48` 도트 아트가 `2x`에서 `1x`로 축소되지 않도록 **스택 오프셋을 `2dp`(총 `<= 6dp`, 유효 폭 `>= 44dp` 유지)** 로 제한한다.
2. **상대 좌석 미니 손패 부채꼴 (`OpponentHandFanView.java` 신설, `OpponentView.java`, `FirewallBadge.java`):**
   - `OpponentView`에서 `"손패 10"` 텍스트 줄을 제거하고, 좌석 중단 좌측에 **미니 카드 뒷면을 부채꼴(`-18° ~ +18°`)로 펼친 `OpponentHandFanView` + 우측 하단 장수 알약 배지(`10`, `32` 등)**를 배치한다(`OpponentHandFanView`·`tableRow`·`OpponentView` 모두 `clipChildren=false` 유지).
   - `1 <= handCount <= maxFanCards` 구간에서는 실제 남은 장수만큼만 부채꼴 카드를 그려 후반 패 고갈을 직관적으로 보여주고, `handCount >= 15`(2~4인전 초반)에서는 부채꼴 아래에 덱 두께 그림자(1~2겹)를 추가한다.
   - `OpponentView`는 **① 상단 `SeatProfileView`(`MATCH_PARENT` · 가로 중앙 정렬 유지 — 상단 말풍선 `bubbleLayer` 중심축 보존 · 좌석 폭 비례 `name.maxWidth` 확장) → ② 중단 `[OpponentHandFanView | QuarantineChips]` → ③ 하단 `[인라인 상태 배지(차례/고민/EX/방화벽) | DangerMeter]`(고정 높이 `13dp`)**의 3단 구조로 설계해 턴/상태 변화 시 높이 점프를 `0px`로 유지한다. `FirewallBadge.append`가 빈 버퍼에 `" · "`를 선행 삽입하던 버그도 함께 수정(`sb.length() > 0` 조건)한다.
   - `TableFx` 연동: `OpponentView.handAnchor()`와 `quarantineAnchor()`를 통해 `CARD_GIVEN`, `CARD_PASSED`, `SYSTEM_RESTORED`(상대 착지 축소율 `0.45f`), `P2P_SHARED`(`shuffleHands`)는 상대 미니 손패 부채꼴에서, `CARD_QUARANTINED`, `HOTFIX_MOVED`는 상대 미니 격리소 카드 슬롯에서 카드가 출발·착지하도록 정밀 연결한다. 또한 `transferCard`를 감싸는 항상 `VISIBLE`인 **`@+id/transferSlot` Pedestal** 을 신설해 `CARD_QUARANTINED` 비행 출발 앵커로 사용함으로써 기존 `transferCard INVISIBLE`로 인한 애니메이션 무음 스킵 버그를 해결한다 (`TutorialScript.Host.seat(id)`와 `fx.pulse(seatView(id))`는 기존처럼 `OpponentView` 전체를 유지).
3. **격리소 정사각형 칩 → 미니 바이러스 카드 스택 (`QuarantineChips.java`):**
   - `16dp`/`22dp` 정사각형 숫자 칩을 **실제 카드 비율(`5:7`)의 미니 픽셀 바이러스 카드(상대 `15×21dp ~ 18×25dp`, 내 격리소 `20×28dp`)**로 교체한다.
   - 픽셀 카드 테두리 + 바이러스 색상 바탕 + 상단 약자(`LV`, `MZ`, `WC` 등) + 2~3장 중첩 시 우하단 카드 두께 레이어(`1.5dp`) 및 `×2`/`×3` 표기를 그리며, 3장(`SAME_VIRUS_LIMIT - 1`)은 적색(`#FF1744`) 경고 테두리로 강조한다. 1장/다장 간 `3dp` 높이 점프가 생기지 않도록 균일 외곽 슬롯 높이(`cardH + stackReserveDp`, `myQuarantine` 약 `30~31dp`)를 고정한다.
   - 0장일 때도 반투명 점선 빈 카드 슬롯 1칸을 유지하고, 다종(4~7종) 수집 시 상대 격리소뿐 아니라 **내 격리소(`myQuarantine`, `maxRowWidthDp` 약 `92~104dp`)에도 가로 자동 오버랩**을 적용해 좌석·트레이 폭을 넘지 않게 한다.
4. **2인 ~ 6인 인원수별 반응형 좌석 배치 · 크기 · 충돌 방지 (`GameActivity.positionSeats`, `SeatLayout`, `HandView`, `SeatProfileView`):**
   - `OpponentView` 좌우 패딩(`8dp × 2 = 16dp`)을 포함한 **고정 외곽 좌석 폭** 기준으로 인원수별 규격을 분리해 바이러스 누적 중에도 좌석 폭이 늘어나지 않게 한다:
   - **2인전(`[0°]`, 초기 32장):** 결투형 와이드 좌석(외곽 고정 `172dp` / 내부 `156dp`), 부채꼴 최대 `7장`(`16×22dp`), 격리소 카드 `18×25dp`, 말풍선 최대 폭 `204dp`.
   - **3인전(`[315°, 45°]`, 초기 21~22장, 튜토리얼 포함):** 중형 와이드 좌석(외곽 고정 `148dp` / 내부 `132dp`), 부채꼴 최대 `6장`(`15×21dp`), 두 좌석이 양 구석으로 찢어지지 않도록 가로 반경 `0.72a` 보정, 말풍선 최대 폭 `184dp`.
   - **4인전(`[270°, 0°, 90°]`, 초기 16장):** 표준형 좌석(외곽 고정 `138dp` / 내부 `122dp`), 부채꼴 최대 `5장`(`15×21dp`), 상단에 `0°` 1명뿐이므로 좌우 날개(`270°`, `90°`)를 6인전처럼 바닥 가까이 내리지 않고 중상단 대칭선(`profileTop + height * 0.85f + dp(18)`)에 배치, 말풍선 최대 폭 `204dp`.
   - **5인전(`[270°, 315°, 45°, 90°]`, 초기 12~13장):** 정북(`0°`)이 비어 있으므로 `315°`·`45°` 가로 반경을 `0.78a`(`±0.55a`)로 안쪽으로 모아 오각형 아치 형성, 좌석 외곽 고정 `130dp`(내부 `114dp`), 부채꼴 최대 `5장`(`14×20dp`), 말풍선 최대 폭 `184dp`.
   - **6인전(`[270°, 315°, 0°, 45°, 90°]`, 초기 10~11장):** 고밀도 컴팩트 좌석(외곽 고정 `126dp` / 내부 `110dp`), 부채꼴 최대 `5장`(`14×20dp`), 격리소 `15×21dp`, 말풍선 최대 폭 `176dp`(`tableWidth / 4`).
   - **상·하단 세로 충돌 방지(`1.15x` / 2인 `0°`):** `profileTop` 기준치를 `50~54dp`로 하향하고 `safeArea` 높이 대비 단축 화면 동적 클램핑을 적용하며, `HandView` 세로 여백(`~84~86dp`)·`myWarning`(`15~16dp`)·`actionPanel` 버튼 높이(`38~40dp`)를 컴팩트화해 `actionPanel` 표시 중에도 `0°` 좌석과 `centerPanel`이 겹치지 않게 한다.
5. **사이버 테이블 보드 매트 & 중앙 검역 스테이지 · 하단 대시보드 정돈 (`TableMatDrawable.java`, `activity_game.xml`):**
   - `safeArea` 배경에 `TableMatDrawable`(다크 사이버 격자 + 타원/팔각 테이블 보드 트랙 라인, `@id/center`의 `vertical_bias="0.42"`에 맞춘 `height * 0.42f` 중심 정렬)을 적용하고(`ConstraintSet` 호환을 위해 자식 뷰 추가 없이 배경 `Drawable`로 처리), 중앙 `transferCard`를 항상 `VISIBLE`인 **`@+id/transferSlot`** 음각 카드 슬롯(Pedestal) 안에 배치한다.
   - 하단 `myArea`의 `hintText`·`myWarning`을 가로 중앙 정렬(`gravity="center"`, 관전 `thoughtScroll` 교체 호환 유지)하고, 내 상태 텍스트(`myInfo`)를 `"손패 N"` + 방화벽(관전 `"관전 · 손패 N"`)으로 간결화해 `myQuarantine`(`20×28dp`, `maxRowWidthDp` 캡) 및 위험 게이지와 함께 `1.15x` 익스플로잇 활성 폭(`~270dp`) 안에서도 1줄 대시보드 트레이로 유지한다.

### 4.8 인게임 1인칭 원근 테이블탑 공간 통합 · 카드 아트워크 가독성 정렬 · 중앙/HUD 정돈 (`블록 10`, 요청서 `014`)

블록 9의 깔끔한 상대 좌석·원색 카드 가독성을 해치지 않으면서, "나와 상대가 같은 테이블 위에 둘러앉아 플레이하는 공간감"과 미구현 카드 도트 아트워크를 정확히 보완하기 위해 다음 5대 개편을 적용한다 (상세 명세 및 `1.0x`/`1.15x` 지오메트리 예산은 `docs/requests/014-ingame-commercial-polish-and-card-art.md` 참고):

1. **1인칭 원근 사다리꼴 테이블탑 & 좌석·중앙 아레나 공간 통합 (`TableMatDrawable.java`, `SeatLayout.java`):**
   - `0.42h` 대칭 팔각형(`0.065h~0.775h`에서 잘려 내 영역과 분리되던 구조)을 폐기하고, 상단 HUD(`0~0.082h`) 아래 **북쪽 레일(`0.082h`) → 어깨 모따기 → 사선 측면 레일 → 남쪽 내 앞 펠트 경계(`0.775h`) 및 전면 쿠션 레일(`0.775h~0.985h`)** 로 이어지는 1인칭 투시 사다리꼴 테이블을 그린다.
   - `SeatLayout.centerPanelTopPx(...)`(`0.44h` 목표 중심 + 상/하 클램핑), 6인 대각 비율(`0.90f`), `defaultTopPx`(`46dp`)·`minTopPx`(`26dp`)를 적용하고 `TableMatDrawable.setArenaCenterY(...)`와 연동해, 대기 `transferSlot`과 제시/공개 `centerPanel`이 항상 테이블 아레나 링·레티클 정중앙에 겹치게 만든다.
2. **블록 9 원색 가독성 기반 전 종목 카드 아트워크 통합 (`CardView.java`, `CardPixelArt.java` 신설, `QuarantineChips.java`):**
   - 어두운 3단 검정 액자·하단 검정 리본·그림 위 `×N` 알약을 배제하고, 블록 9의 선명한 풀 원색 바탕(`NO_ESCAPE` `#455A64` 최소 보정)·좌상단 `code`/`×N`·큼직한 하단 타이틀·선명한 풀 원색 `MiniQuarantineCardView`를 유지·복원한다.
   - 외부 비트맵이 없던 5종 바이러스(`BN`, `WC`, `BZ`, `CH`, `NE`)와 6종 익스플로잇(`FQ`~`FW`)에 **`1px` 다크 실루엣 아웃라인이 포함된 `14×14` 픽셀 엠블럼**을 검은 창 없이 원색 바탕 중앙에 직접 배치해 `ILOVEYOU`·`MEMZ`와 같은 도트 화풍으로 통일한다.
3. **상대방 좌석 카드(`OpponentView`, `SeatProfileView`) 블록 9 고가독성 복원:**
   - `OpponentView`의 3중 내부 장식선/`tableRow` 시안 박스 및 `SeatProfileView`의 `24dp` 초상 사각 액자·부제 다색화를 제거해 `Glow`(`dp(5)`)와 선 충돌 없이 블록 9의 깔끔한 3단 좌석으로 되돌리고, 말풍선 경계 클램핑(`onLayout`)과 인간 아바타 `◈` 심볼만 유지한다.
4. **중앙 대결 독(`centerPanel`) & 바이러스 컬러 `claimBadge` & 비중복 `hintText` (`activity_game.xml`, `GameActivity.java`):**
   - 제시/공개 중 `centerPanel`에 절제된 `bg_center_clash_dock`과 바이러스 컬러 네온 주장 배지(`주장 · MZ MEMZ`)를 표시하고, 대기 중에는 `centerInfoCol` `GONE` + `marginStart="8dp"`로 `transferSlot` 정중앙을 유지한다.
   - 응답 차례 `hintText`에서 중앙 독과 겹치는 대사 반복만 제거하고, 외곽 알약 테두리 없는 깔끔한 노란 볼드 텍스트(관전 `thoughtScroll` 호환)를 유지한다.
5. **하단 '내 자리' & 코너 HUD 박스 피로도 완화:**
   - `myProfile`(`144dp` 경량 명패)·`myStatusTray`(남쪽 펠트 림 위 저강도 매트 바 + `myQuarantine` `84dp` 상한)·`statusText`(북쪽 레일 위 `bg_hud_pill` `.mutate()` + `PixelUi.regular` + `maxWidth`)·`logText`(`▶ ` 중복 방지)를 남쪽 테이블 레일 및 상단 헤더에 맞게 정돈한다.

---

## 5. 단계별 구현 로드맵 (블록 1 ~ 블록 12)

| 블록 | 상태 | 범위 | 주요 작업 및 완료 기준 |
|---|---|---|---|
| **블록 1** | 완료 | 서버 NPC 카탈로그 · 지갑 기본 연결 · 호출 제한 제거 | • `server/virus_poker/ai/npc.py` 신설 (6인 NPC 메타데이터 및 대사 사전)<br>• `seat.py`, `hooks.py`에 `npc_id` 도입, 방 내 중복 추가 거부, 고정 이름 유지<br>• 지갑 `default_connection` 저장 및 방 내 내 NPC 연결 일괄 변경 핸들러 추가<br>• `limits.py`, `presets.json`, `runner.py`, `hooks.py`의 자체 `RPM`/`RPD`/`per_game` 제한 제거 |
| **블록 2** | 완료 | 서버 NPC 행동 엔진(`npc_bot.py`) · 대국 상태 · 프롬프트 통합 | • `server/virus_poker/ai/npc_bot.py` 신설 (판 단위 타깃 상태, 75~85% 가중치 및 방화벽·위기·2인전 모카 예외, `CHOOSE_EXPLOIT`, 대사 반환)<br>• `hooks.py` 레이븐 원한 사건(`CARD_REVEALED`, `HOTFIX_MOVED`) 갱신 연동<br>• `prompt.py`, `prompt_compact.py` 6인 NPC 성향 및 타깃 상태 반영<br>• `runner.py` 및 `lobby.py`(`_auto_play` → `hooks.decide_auto_play`) 경로 단일화 |
| **블록 3** | 완료 | Android 지갑 간소화 · `AI 연결 현황` · 대기실 인라인 칩 | • `MainActivity` 메뉴명(`AI 등록 · 연결 현황`) 및 팝업 문구 갱신<br>• `AiSettingsActivity` 한도/추론 입력 제거 및 `기본 연결` 원탭 지정 구현<br>• `AiCodexActivity`를 `AI 연결 현황` 화면으로 간소화 (페르소나·전적 UI 비노출)<br>• `RoomActivity` + `activity_room.xml` 인라인 연결 선택 칩 바 구현 |
| **블록 3.5** | 완료 | NPC 예외 판정 · 연결 상태 정합성 보완 | 실제 카드·행동별 예외로 범위 축소, 지갑 기본값/방 선택 분리, 소유자 전용 확인 응답, 지원 6종 일치, 지갑 화면 보호 및 배율별 검증 |
| **블록 4-1** | 완료 | 대기실 정리 · `NPC 설정` 모달 · 전역 한국어 문구/정렬 | • 좌석 스트립(`MenuUi.seatCard` `132dp`, 가로 스와이프·페이딩 에지) 공통화 및 전체 세로 스크롤 제거<br>• 하단 `NPC 설정` 버튼 + 중앙 `RoomNpcDialog` 모달(초안 선택·적용, 빈 지갑 시 키 등록 유도 및 복귀 후 자동 재오픈)<br>• 골드 `코드 · 복사` 버튼, 평문 클릭형 `관전자 N명` 모달, 조건부 결산 링크 및 44개 파일 한국어 어조·정렬 정비 (`acbfab4`) |
| **블록 4-2** | 완료 | 클라이언트 NPC 6인 카탈로그 · 임시 초상 · 프로토콜 모델 전환 · 튜토리얼 연동 | • Android `NpcProfile` 신설 (6인 고정 ID, 이름, 성향, 한 줄 소개, 고유 테마 컬러, 초상 리소스 매핑)<br>• `32×32 px` 6인 임시 도트 초상(`npc_portrait_<id>`) 추가 및 `PixelUi.pixelDrawable`(`setFilterBitmap(false)`) 적용<br>• `AiSeatInfo`, `AiProtocolMessages`, `UsageSummary`, `AiMatchResult`에 `npc_id` / `npc_trait` 파싱·전송 반영<br>• `TutorialScript.java`(`LUKE_SAYS`, `BYTE_SAYS`)에 루크·바이트 초상 연결 및 AVD `1.0x`/`1.15x` 검증 완료 (`b5b7c02`) |
| **블록 4-3** | 완료 | 대기실 NPC 선택 통합 캐러셀(`AiSeatSheet`) 및 좌석 카드 초상 적용 | • `AiSeatSheet` / `AiSeatSelection`을 6인 무한 순환(`1↔6`) + 중앙 포커스 카드(초상·이름·성향·한 줄 소개 압축) + 좌우 일부 노출(Peek) 통합 캐러셀로 전면 교체 (AI 모델/연결 상태 문구 완전 은닉)<br>• 빈 좌석 탭 시 `[NPC 추가]`, 이미 배치된 내 NPC 좌석 탭 시 해당 NPC 포커스 오픈 + 다른 가용 NPC로 `[이 NPC로 변경]`(`update_ai_seat`) 및 현재 NPC `[좌석에서 제외]`(`remove_ai_seat`) 통합 지원<br>• `MenuUi.seatCard` 및 `RoomActivity.renderSeats()`에 NPC 초상 표시 및 `1.0x`/`1.15x` AVD 검수 (`43cb0e6`) |
| **블록 5** | 완료 | 인게임 NPC 좌석 프로필 · 상세창 · 말풍선 몰입도 정비 | • `SeatProfileView`에서 브랜드 아이콘(`AiBrandIcon`)·모델명 제거 → `NPC 소형 초상 + 고정 이름 + 성향 부제(집착형 / 집착형 · 자동 대리)` 표시<br>• `InGamePresentation`의 `"AI 생각 중…"` / `"규칙 봇이 대신 진행 중"` 메타 문구 제거<br>• `GameActivity.showPlayerDetail()`에서 `modelLabel` 및 구 `페르소나 변경`(`showPersonaPicker`) 제거, NPC 성향·소개 표시, 나가기 확인 문구 정비 및 `1.0x`/`1.15x` AVD 검수 (`c8c4623`) |
| **블록 6** | 완료 | 판 종료 `NPC 대국 결산` 전면 개편 및 소유자 AI 사용량 은닉·분리 | • 서버 `runner.py`에서 `SPEED_DEMON`(`번개 두뇌`) 칭호 제거 및 `SHARP_DETECTIVE`를 `거짓말 탐지기`로 변경, `hooks.py` 기본 라벨을 `"마지막 속마음"`으로 변경<br>• 클라이언트 결산 진입/화면 문구를 `"NPC 결산 보기"` / `"NPC 대국 결산"` / `"NPC별 대국 기록"`으로 전면 개편<br>• `AiResultActivity` 좌석 카드에 `NPC 초상 + 이름 · 성향 + 블러핑/의심 성적 + 속마음`만 표시하고 모델명·호출 수·응답 시간 제거<br>• 소유자 전용 AI 통계(모델·호출 수·응답 시간·토큰)는 하단 접이식 `[내 AI 사용량 상세 보기 ▾]`(기본 접힘)로 은닉·분리 및 `1.0x`/`1.15x` AVD 검수 (`06b5b63`) |
| **블록 7** | 완료 (`b4d6689`) | 대기실 NPC 캐러셀(`AiSeatSheet`) 인터랙티브 스와이프 · 전환 애니메이션 고도화 | • `AiSeatSheet` 캐러셀을 `stageWidth` 기반 5슬롯(`-2..+2`) 연속 2D 스케일 슬라이드 트랙(`CarouselStageView`)으로 전환(드래그 중 다이얼로그 높이 고정 및 브로드캐스트 보호 포함)<br>• 드래그 도중(`ACTION_MOVE`) 손가락 이동 거리(`progress`)에 비례해 위치·크기·투명도·소개글 페이드가 실시간 추적("넘어갈랑 말랑")되며, 손을 뗄 때 임계값 미만이면 탄성 복귀(Snap-back), 이상이면 남은 거리 슬라이드 후 점프 없이 안착<br>• `◀` / `▶` 화살표 버튼 및 좌우 미리보기 탭에도 동일한 슬라이드 애니메이션 연동(`CardView.isAnimated` 존중) 및 순수 보간 헬퍼 단위 테스트 + `1.0x`/`1.15x` AVD 검수 |
| **블록 8** | 완료 (`e2c3368`) | 메인 화면 `NPC 도감` 메뉴 추가 및 전용 도감 액티비티(`NpcCodexActivity`) 신설 | • `MainActivity` 메뉴 순서를 `게임하기` → `튜토리얼` → **`NPC 도감`** → `AI 등록 · 연결 현황` 4줄(`24sp`, 1.15x 안전 간격)로 개편<br>• `NpcProfile`에 영문 코드네임, 핵심 키워드 3종, 실제 `npc_bot.py` 규칙 정합 전술 프로파일 해설, 대표 대사 3종 확장<br>• `NpcCodexActivity` 신설: `16:9 safeArea` + 상단 헤더 + 가로 2단 쇼케이스 패널(좌측 `68dp` 대형 도트 초상·이름·성향 배지·소개 / 우측 줄바꿈 키워드 칩·전술 프로파일·대표 대사 순환 박스 + 가로 스와이프/화살표 전환) + 하단 6인 콤팩트 로스터 독 및 `1.0x`/`1.15x` AVD 검수 |
| **블록 9** | 완료 (`231ae61`) | 인게임 2~6인 적응형 사이버 테이블탑 · 손패 부채꼴 · 격리소 미니 카드화 개편 | • `CardView` 픽셀 사이버 카드 뒷면(`>=28dp` `PixelFrame.draw`+풀 디테일/3겹 스택, `<28dp` Canvas 직접 `1~1.5dp` 경량 LOD, 앞면 3겹 `off=2dp`) 구현<br>• `OpponentHandFanView` 신설·`OpponentView` 3단 고정 높이(`MATCH_PARENT` `SeatProfileView` · `clipChildren=false` · `FirewallBadge` 빈 버퍼 보정) 개편<br>• `QuarantineChips` `5:7` 미니 바이러스 카드 스택(균일 외곽 높이 `cardH+stackReserveDp`, 3장 적색 경고, 0장 빈 슬롯, 상대+`myQuarantine` `92~104dp` 자동 오버랩)<br>• `GameActivity`·`SeatLayout`·`HandView`·`SeatProfileView`: 좌우 패딩 포함 **고정 외곽 폭(`126~172dp`)** 2~6인 반응형 배치 + `1.15x`/2인 `0°` 상하 충돌 방지(`profileTop 50~54dp`+동적 클램핑, `HandView ~84~86dp`, `actionPanel 38~40dp`) + `@+id/transferSlot`(`VISIBLE`) `CARD_QUARANTINED` 비행 수정 및 `SYSTEM_RESTORED` `0.45f`·`handAnchor`/`quarantineAnchor` 연동<br>• `TableMatDrawable`(`height*0.42f` 중심 트랙)·`@+id/transferSlot`·하단 `"손패 N"` 중앙 대시보드 정돈 및 `1.0x`/`1.15x` 2~6인·관전·튜토리얼 실화면 검수 |
| **블록 10** | 진행 예정 | 인게임 1인칭 원근 테이블탑 공간 통합 · 카드 아트워크 가독성 정렬 · 중앙/HUD 정돈 | • `TableMatDrawable` 1인칭 원근 사다리꼴 테이블(`0.082h` 북쪽 레일 ~ `0.775h` 내측 펠트 ~ `0.985h` 남쪽 전면 레일) 및 `SeatLayout.centerPanelTopPx`·6인 `0.90f`·`setArenaCenterY`로 좌석·내 자리·중앙 아레나 동심 통합<br>• `CardView`·`QuarantineChips` 과잉 검정 액자/리본/3단 분할 제거 → 블록 9 선명한 풀 원색·좌상단 `code`/`×N`·큰 타이포 복원 + `CardPixelArt`(`1px` 다크 아웃라인 `14×14` 도트 엠블럼 11종) 원색 바탕 직접 배치<br>• `OpponentView`·`SeatProfileView` 과잉 내부 장식선/음각 박스/초상 액자 제거 → 블록 9 깔끔한 3단 좌석 복원(말풍선 경계 클램프·인간 `◈` 표식 유지)<br>• 중앙 `centerPanel` 대결 독(`marginStart="8dp"` 정중앙, 컬러 `claimBadge`) + 비중복 `hintText`(외곽 알약 박스 제거) + 경량 `myProfile`/`myStatusTray`(`84dp` 상한)/`statusText`/`logText` 정돈 및 `1.0x`/`1.15x` 2~6인·관전·튜토리얼 AVD 검수 (`014`) |
| **블록 11** | 완료 (`0a65a72`) | UI 폴리싱 · 구 기능 잔재 제거 · 상시 공개 관전 단순화 (요청서 `016`) | • 기기 전적(`AiStats*`), 호출 프리셋(`LimitPreset`), 무료 제한 분기 및 구 힌트·이모지 잔재 정리<br>• 관전자 비공개 토글(`btnReveal`) 및 실시간 관전 속마음(`ai_reasons`) 제거 → 상시 공개 단일 관전, 관전 톱니 설정(`화면 크기`) 개방 및 시점 보존<br>• 온라인 판 시작 비차단 `CardView` `"이번 판 익스플로잇"` 배너, 말풍선 브래킷 여백, `AI 연결 현황` 3×2·기본 배지, `내 AI 지갑` 2열 분할·비잘림, `NPC 대국 결산` 2열 그리드, `NPC 도감` 어절 줄바꿈, `+ NPC 추가` 제목 구분 정비 |
| **블록 12** | 완료 | 인게임 대사·턴 상태 UI 전면 개편 (요청서 `017`) | • 대사(`TALK`)와 AI 생각 힌트 역할 분리: 말풍선은 캐릭터 대사만 표시, AI 생각 힌트는 중앙 `hintText`(`12sp` 슬레이트) 및 좌석 하단 점 애니메이션으로 통합<br>• 전용 `SpeechBubbleDrawable`(다크 슬레이트 글래스 + 화자 포인트 바 + 방향성 꼬리) 및 `SpeechBubblePlacement`(2~6인 전 각도 스마트 배치·HUD/초상화 비침범·천장 자동 회피) 신설<br>• 단일 포커스 수명주기(`3.5~5.2초`, 인간 대사 `2.5초` 보호), 좌하단 픽셀 대사 버튼(`btnPlayerTalk`) 이동(우상단은 톱니/관전 메뉴 전용), 좌상단 `statusText` 단계별 정확 표기 및 내 행동 차례 전용 강조 반영 |
| **블록 13** | 완료 | AI 모델 카탈로그 최신화 · 기본 추론 `low` 통일 · NPC 응답 지터 (요청서 `018`) | • `models.json` 미노출 구 모델 15종 및 구세대 3종 제거 → 최신 6종(`Gemini 4 Hydrogen` ×2, `DeepSeek V4.1 Flash 1017`, `Muse Ember`, `GPT-6 Luna`, `Claude Haiku 5.5`) 확정<br>• Vertex AI Meta Muse Responses API(`openai_responses`) 라우팅 및 DeepSeek 1017 `chat_template_kwargs` 지원 추가<br>• 서버·클라이언트 기본 추론 수준 `low` 통일, NPC 일반 턴 `3.0~4.0초` 미세 랜덤 지터(`CHOOSE_EXPLOIT` `1.5초`) 및 구조화 JSONL 턴 계측 환경 구축 |
