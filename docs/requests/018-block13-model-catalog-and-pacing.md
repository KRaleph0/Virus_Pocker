# 작업 요청서 018 — 블록 13 AI 모델 카탈로그 최신화 · 기본 추론 `low` 통일 · NPC 응답 지연 지터

| 항목 | 내용 |
|---|---|
| 번호 | 018 |
| 요청 | semplicevita |
| 담당 | semplicevita |
| 상태 | 완료 |
| 기준 문서 | `docs/NPC_OPPONENT_DESIGN.md`, `server/virus_poker/ai/models.json` |

---

## 1. 배경 및 목적

1. 기존 `server/virus_poker/ai/models.json`에 미노출 구 모델 15종과 구세대 모델 3종(`gemini-3.8-flash`, `llama-4-scout`)이 혼재되어 있었고, Vertex AI `vertex/deepseek-v4.1-flash-1017` 항목도 구 식별자(`deepseek-ai/deepseek-v4.1-flash-maas`)를 가리키고 있었다.
2. AI 추론 기본값이 `medium`으로 설정되어 있어 경량 모델 호출 시 불필요한 턴 지연이 발생했고, NPC 최소 응답 대기 시간이 `1.5초` 고정이라 턴이 지나치게 빠르게 넘어가거나 매 턴 간격이 기계적으로 일정하게 느껴졌다.
3. 최신 경량·고속 모델 6종으로 카탈로그를 일괄 정리하고, 기본 추론 수준을 `low`로 통일하며, NPC 일반 턴에 자연스러운 `3.0~4.0초` 미세 랜덤 지터를 적용한다.

---

## 2. 변경 범위 및 주요 내용

### 2.1 고정 지원 모델 6종 최신화 및 미노출 구 모델 15종 일괄 제거

- `server/virus_poker/ai/models.json`, `model_policy.py`, `catalog.py`, `providers/gemini_provider.py`, `providers/discovery.py`
- `client/app/src/main/java/com/viruspoker/ai/` (`ModelInfo.java`, `AiBrand.java`, `AiSettingsActivity.java`, `SecretPatternDetector.java`, `ai_settings_strings.xml`)
- 미노출 구 모델 15종 및 구세대 3종을 일괄 제거하고 아래 **6종만 정적 카탈로그에 유지**한다:

| 공급자 | 모델 키 | API 모델 ID | 표시 라벨 | 엔드포인트 / 추론 기본(`low`) |
|---|---|---|---|---|
| Google AI Studio | `gemini/gemini-4-hydrogen` | `gemini-4-hydrogen` | `Gemini 4 Hydrogen` | `gemini_generate_content`, `thinking_level: "low"` |
| OpenAI | `openai/gpt-6-luna` | `gpt-6-luna` | `GPT-6 Luna` | `openai_chat_completions`(Responses API), `reasoning.effort: "low"` |
| Anthropic | `anthropic/claude-haiku-5-5` | `claude-haiku-5-5` | `Claude Haiku 5.5` | `anthropic_messages`, `thinking.type: "adaptive"`, `output_config.effort: "low"` |
| GCP Vertex AI | `vertex/gemini-4-hydrogen` | `gemini-4-hydrogen` | `Gemini 4 Hydrogen` | `global`, `gemini_generate_content`, `thinking_level: "low"` |
| GCP Vertex AI | `vertex/deepseek-v4.1-flash-1017` | `deepseek-ai/deepseek-v4.1-flash-1017-maas` | `DeepSeek V4.1 Flash 1017` | `global`, `openai_chat_completions`, 기본 비추론 모드 (`VP_DEEPSEEK_REASONING`로 추론 전환 가능) |
| GCP Vertex AI | `vertex/meta/muse-ember-1.0` | `meta/muse-ember-1.0` | `Muse Ember` | `global`, `openai_responses` (`/locations/global/publishers/meta/v1/responses`, 모델 ID `muse-ember-1.0`, 무상태, `reasoning.effort: "low"`) |

- Vertex AI Meta Muse 계열 지원을 위해 `api_style: "openai_responses"`를 카탈로그·라우터(`GeminiProvider`)에 추가하고, `chat_template_kwargs` 400 오류도 추론 파라미터 폴백 대상으로 분류한다.

### 2.2 기본 추론 수준 `low` 일괄 통일 및 튜닝 오버라이드

- 서버(`seat.py`, `hooks.py`, `discovery.py`, `gemini_provider.py` probe)와 클라이언트(`AiProtocolMessages`, `AiSeatInfo`, `CredentialSummary`, `UsageSummary`)의 기본 추론 수준을 `low`로 통일한다.
- DeepSeek V4.1 Flash 1017은 빠른 응답과 지터 템포 정합을 위해 기본 비추론 모드를 사용하되, 로컬 실험·품질 검증을 위해 `VP_DEEPSEEK_REASONING` 환경변수(`off` / `low` / `1..100` / `high` 등)로 런타임 전환할 수 있게 한다.
- 출력 토큰 상한 잘림(`OUTPUT` 오류) 방지를 위해 일반 게임 호출에서 Gemini / Vertex OpenAI 호환 / OpenAI(Muse Responses) 페이로드의 인위적 `2048` 출력 상한을 제거하고, 필수 파라미터인 Anthropic의 `DEFAULT_MAX_TOKENS`는 `8192`로 상향한다.

### 2.3 NPC 응답 템포 미세 랜덤 지터(`3.0~4.0초`) 및 턴 계측 로그

- `server/virus_poker/ai/runner.py`, `hooks.py` (`lobby.py`의 `BOT_DELAY_S`는 미수정)
- 일반 `PLAY`·`RESPOND` AI 턴의 최소 응답 대기 시간을 매 턴 `3.0~4.0초` 균등 랜덤 지터(평균 `3.5초`)로 적용하고, `FALLBACK` 자동 대리 경로에도 동일하게 적용해 턴 리듬 이질감을 줄인다.
- 내부 `CHOOSE_EXPLOIT` 선택은 `1.5초`로 유지한다.
- 로컬 계측을 위해 `VP_BOT_DELAY_MIN_S` / `VP_BOT_DELAY_MAX_S` / `VP_EXPLOIT_DELAY_S` 및 `VP_AI_TURN_LOG`(JSONL, 비밀 값·원문 프롬프트 비기록) 환경변수를 지원한다.

---

## 3. 검증 계획

- 서버 전체 단위·통합 테스트 통과 (`python -m unittest discover -s tests -v`, DeepSeek 1017·Muse Ember·랜덤 지터·JSONL 계측 신규 테스트 포함)
- Android 단위 테스트 + `lintDebug` 통과
- AVD `1.0x`(보통)·`1.15x`(크게)에서 `AI 연결 현황`(신규 6종 카드) 및 `내 AI 지갑`(Vertex 안내 갱신) 시각 검수
