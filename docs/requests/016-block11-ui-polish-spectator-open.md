# 작업 요청서 016: 블록 11 UI 폴리싱 · 구 기능 잔재 제거 · 상시 공개 관전 단순화

| 항목 | 내용 |
|---|---|
| 번호 | 016 |
| 제목 | 블록 11 UI 폴리싱 · 구 기능 잔재 제거 · 상시 공개 관전 단순화 |
| 요청 | semplicevita |
| 담당 | semplicevita, KRaleph0 |
| 상태 | 완료 |

---

## 1. 배경 및 목적

1. **구 기능 잔재 및 문구 정리:**
   - 이미 비노출로 전환되었던 기기 전적 집계(`AiStats*`), 호출 프리셋(`LimitPreset` / `CatalogResponse.presets` / `PAID_PLAN_REQUIRED` / `PRESET_RESTRICTED`), 이모지·개발자용 안내·구 모델 힌트 잔재를 제거한다 (`models.json` 카탈로그 모델 정리는 후속 블록 12에서 일괄 처리).
2. **관전 기능 단순화 (항상 전체 공개, 실시간 단일 모드):**
   - 대기실의 `NPC전 전체 공개 끔/켬` 토글(`btnReveal`)과 사람 참가 시 관전 차단/비공개 가림을 제거해, 관전자는 항상 모든 좌석 손패·익스플로잇·전달 카드·진위 배지·전체 이벤트를 볼 수 있게 단순화한다.
   - NPC가 인게임 말풍선으로 대사를 표현하므로 실시간 관전 하단·상세창의 `"속마음"` 출력(`ai_reasons`)을 제거하고, 관전 중에도 톱니 설정(`화면 크기`·카드 애니메이션)을 열 수 있도록 허용한다.
3. **인게임 · AI · 도감 · 결산 화면 시각 정돈:**
   - 온라인 판 시작 시 조작을 막던 `"이번 판 익스플로잇"` 모달을 실제 익스플로잇 `CardView` 썸네일이 담긴 비차단 상단 배너 + 진행 기록 추가로 전환한다 (`혼자 하기` 모달은 유지).
   - `크게(1.15x)` 포함 전 화면에서 말풍선 브래킷 여백, `AI 연결 현황` 3×2 1화면 수용 및 `★ 기본 모델`·공급자 구분, `내 AI 지갑` 가로 2열 분할 및 버튼 비잘림, `NPC 도감` 어절 균형 줄바꿈, `NPC 대국 결산` 2열 그리드, 빈 좌석 `+ NPC 추가` 모달 제목 구분을 반영한다.

---

## 2. 변경 범위 및 프로토콜 계약

### 2.1 서버 (`server/`)
- `server/virus_poker/ai/spectate.py`: `spectator_view`가 사람 플레이어 포함 여부와 무관하게 항상 `hand`, `exploit`, `transfer.card`, `is_bluff` / `verdict_badge` / `verdict_label`을 공개하고 `ai_reasons` 필드를 제거한다. `can_reveal_to_spectators`, `event_visible_to_spectator`도 상시 `True`를 반환한다.
- `server/virus_poker/ai/hooks.py`: `on_game_started`, `_spectator_state_msg`, `decorate_room`, `spectator_broadcast`에서 상시 공개 관전 및 `ai_reasons` 미전송으로 통일한다.
- `server/PROTOCOL.md`: `room.reveal_to_spectators` 및 `spectator_state` 명세를 상시 공개·`ai_reasons` 제거 기준으로 갱신한다.
- `server/tests/`: `test_ai_spectate.py`, `test_ai_lobby.py`, `test_ai_enhancements.py`, `test_ai_spectator_shared.py` 검증 갱신.

### 2.2 클라이언트 (`client/`)
- **구 기능 잔재 제거:**
  - `com.viruspoker.ai.stats.*`(`AiStatsAggregator`, `AiStatsPayload`, `AiStatsStore` 및 단위 테스트) 제거, `AiConnection.java` 호출 제거.
  - `ModelInfo.java`에서 `LimitPreset` 및 `CatalogResponse.presets` 제거, `AiCodexState.java` 및 `AiCodexActivity.java`에서 `PAID_PLAN_REQUIRED` / `PRESET_RESTRICTED` 제거.
  - `ai_codex_strings.xml`, `ai_settings_strings.xml`, `ai_spectator_strings.xml` 미사용 문자열 정리.
- **관전 단순화 & 인게임 배너 (`SpectatorStateView`, `SpectatorSnapshot`, `SpectatorGameClient`, `SpectatorPlayback`, `GameActivity`):**
  - `SpectatorStateView` / `GameActivity`에서 비공개 가림 분기 및 실시간 `"속마음"` 출력 제거, `btnGameSettings` 관전 중 노출(`항복` 제외), `RetainedHost.followSeat` + `SpectatorGameClient.presetFollow`로 화면 크기 변경 시 관전 좌석 유지.
  - 온라인 대국 시작 시 `showRotationBanner`로 비차단 `CardView` 익스플로잇 배너(4.5초 자동 닫힘/탭 닫기 + 진행 기록) 표시 (`혼자 하기` `showRotation` 모달 유지).
- **UI/레이아웃 정돈:**
  - `SeatProfileView.java`: 디지털 말풍선 내측 패딩(`hPad = scale * 9 + dp(4)`, `vPad = scale * 8 + dp(3)`) 확대.
  - `activity_room.xml`, `RoomActivity.java`, `SoloRoomActivity.java`, `RoomNpcDialog.java`, `room_npc_strings.xml`: `btnReveal` 제거, 빈 좌석 탭 시 지갑 미설정 모달 제목을 `"NPC 추가"`로 구분.
  - `AiCodexActivity.java`: 가로 3×2 그리드 + 상단 여백 압축으로 `1.0x`/`1.15x` 모두 한 화면 6종 수용, 활성 기본 모델 `★ 기본 모델` 배지 및 `Google AI Studio · API 키` / `Vertex AI · 서비스 계정` 구분 명시.
  - `AiSettingsActivity.java`: 가로 2열 분할(`screenWidthDp >= 600`), 감지 배지 고정 공간으로 `키 등록 · 모델 연결` 비잘림, 이모지 제거, 게이머 친화 문구 및 `showProbeModelDialog` 구 모델 힌트 제거.
  - `AiResultActivity.java`: `screenWidthDp >= 560`에서 `NPC별 대국 기록` 2열 그리드 배치.
  - `NpcCodexActivity.java`: `introView` 어절 단위 균형 줄바꿈(`applyBalancedIntroText`) 적용.
