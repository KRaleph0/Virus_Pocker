# 012. 고정 6인 NPC 대전 상대 전환 및 대기실·인게임 UI 개편

| 항목 | 내용 |
|---|---|
| 요청 | semplicevita |
| 담당 | semplicevita, KRaleph0 |
| 상태 | 진행 중 (블록 1~2 완료 · 블록 3~5 순차 구현) |
| 관련 명세 | `docs/NPC_OPPONENT_DESIGN.md` |

## 1. 배경 및 목적

기존의 모델·추론 단계·4종 페르소나 선택 방식과 모델 도감/전적 화면을 개편하여, 사용자가 대기실에서 고유한 이름·초상·성격을 가진 **6명의 고정 NPC(`사이퍼`, `레이븐`, `루크`, `바이트`, `제트`, `모카`)**를 선택해 대국할 수 있도록 전환한다.
동시에 LLM 호출 실패나 소유자 이탈 시에도 동일한 NPC 성향과 대사를 유지하는 `npc_bot` 대리 진행 경로를 연결하고, 대기실 연결 선택과 캐릭터 추가 UX를 간소화한다.

## 2. 공통 및 연관 파일 변경 범위

1. **서버 로비 및 AI 훅 (`server/virus_poker/lobby.py`, `server/virus_poker/ai/*`)**:
   - `lobby.py`의 `_auto_play()`에서 `bot.decide(room.game.view(seat), self.rng)`를 직접 호출하던 부분을 `self.hooks.decide_auto_play(room, seat)`로 위임한다 (`NullHooks`는 기존 `bot.decide` 그대로 호출하여 인간 이탈 봇 동작을 100% 보존하고, `AiLobbyHooks`는 NPC 좌석일 때 `npc_bot.decide`와 NPC 대사 이벤트를 적용).
   - `seat.py`, `hooks.py`에 `npc_id` 필드를 도입하고 한 방 내 동일 `npc_id` 중복 추가를 차단하며, 고정 NPC 이름을 그대로 사용한다.
   - 애플리케이션 자체의 `RPM`, `RPD`, `per_game` 누적 호출 제한과 `LIMIT` 전환을 제거한다.
2. **메인 화면 메뉴 (`client/.../menu/MainActivity.java`, `res/values/strings.xml`)**:
   - 기존 `AI 등록 · 도감` 메뉴 및 팝업 버튼 명칭을 **`AI 등록 · 연결 현황`**(`내 AI 지갑` / `AI 연결 현황`)으로 변경한다.
3. **대기실 화면 (`client/.../menu/RoomActivity.java`, `res/layout/activity_room.xml`, `ai/lobby/AiSeatSheet.java`)**:
   - 대기실 상단에 본인 지갑의 활성 실행 연결(`credential_id + model_key`)을 원탭으로 전환하는 인라인 선택 칩 바를 배치한다.
   - 대기실 좌석 카드를 `+ NPC 추가 (캐릭터 선택)` 및 배치된 NPC의 `초상 + 고정 이름 + 성향` 표시로 개편하고, 예상 대기 시간 안내 문구를 제거한다.
   - `AiSeatSheet.java`를 6명의 고정 NPC 카드를 좌우 스와이프/화살표로 순환 탐색하는 **무한 루프 캐릭터 선택 캐러셀**로 개편한다.
4. **인게임 좌석 프로필 및 지갑/연결 현황 (`client/.../ai/game/SeatProfileView.java`, `ai/settings/AiSettingsActivity.java`, `ai/codex/AiCodexActivity.java`)**:
   - `SeatProfileView`에서 브랜드 로고·모델명 대신 NPC 소형 초상, 고정 이름, 성향 부제(`집착형` / 대리 시 `집착형 · 자동 대리`)를 표시하고, 말풍선에는 시스템 상태 문구 대신 NPC 고유 대사와 생각 힌트만 표시한다.
   - `AiSettingsActivity`에서 호출 제한/추론 수준 설정 UI를 제거하고 `기본 연결` 지정 기능을 추가한다.
   - `AiCodexActivity`에서 4종 페르소나 탭과 모델 전적 UI를 비노출하고 `AI 연결 현황` 화면으로 간소화한다.

## 3. 호환성 및 검증 기준

- 기본 게임 규칙(`game.py`, `cards.py`)과 인간 플레이어 이탈 시 동작하는 일반 규칙 봇(`bot.py`)의 기존 테스트는 수정 없이 그대로 통과해야 한다.
- `Game.view(seat)` 공정성 경계 및 인간 참가 대국의 관전 비공개 원칙을 유지한다.
- 블록별 구현 시 서버 `unittest` 및 Android `testDebugUnitTest`, `lintDebug`, `assembleDebug` 통과를 확인한다.
