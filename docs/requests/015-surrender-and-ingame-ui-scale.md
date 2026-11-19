# 요청서 015: 인게임 `크게(1.15x)` 레이아웃·말풍선 정돈, 인게임 화면 크기 설정 및 항복 기능

| 항목 | 내용 |
|---|---|
| 번호 | 015 |
| 제목 | 인게임 크게 배율 레이아웃·말풍선 개선, 인게임 화면 크기 설정 및 즉시 항복 기능 |
| 요청 | semplicevita |
| 담당 | semplicevita, KRaleph0 |
| 상태 | 완료 |

---

## 1. 배경 및 목적

1. **인게임 `크게`(`UiScale.LARGE`) 레이아웃 과밀 및 말풍선 겹침 개선:**
   - 기존에는 `GameActivity`의 고정 `16:9` 안전영역(`safeArea`)에도 전역 `1.15f` 배율이 그대로 적용되어 세로 여유가 급감하고 `PixelFrame` 정수 확대 단계가 튀면서, 상단 좌석(`0°/315°/45°`) 말풍선이 좌석 초상·닉네임과 상단 HUD(`statusText`/`btnTalk`)를 가리거나 말풍선 테두리와 텍스트가 맞닿고 중앙 패널·상단 좌석 간격이 좁아지는 문제가 있었다.
2. **인게임 설정(`GameActivity.showSettings`) 내 `화면 크기` 조절 통일:**
   - 메인 화면 설정(`MainActivity.showUiScale`)과 동일하게 인게임 톱니바퀴 메뉴에서도 `작게 / 보통 / 크게`를 즉시 전환해 현재 대국·관전 상태를 유지한 채 화면 크기를 재적용한다.
3. **인게임 설정 내 즉시 `항복` 기능:**
   - 1명이 패배하면 종료되는 게임 규칙에 따라, 진행 중인 참가자가 자기 차례 여부와 무관하게 항복을 선택·확인하면 서버/로컬 엔진이 즉시 해당 좌석을 `SURRENDER` 패배로 판정하고 게임을 종료한다.

## 2. 변경 범위 및 프로토콜 계약

### 2.1 서버 (`server/`)
- `server/virus_poker/game.py`: `Game.surrender(pid)` 추가 (`@_action`, 유효 좌석 검사 후 `self._lose(pid, "SURRENDER")`), `_lose`에서 `pending_exploit`·`_resume` 초기화 보강.
- `server/virus_poker/lobby.py`: `GAME_ACTIONS` 및 `Lobby._apply`에 `"surrender"` 추가 (`GAME_OVER` 시 기존 `_finish(room)` 흐름으로 `last_result.reason = "SURRENDER"`, 전적·AI 정리·방 대기실 복귀 처리; 관전자는 기존 `_game_message`에서 거부).
- `server/PROTOCOL.md`: 클라이언트 → 서버 게임 행동 `surrender` 및 `GAME_OVER` 사유 `SURRENDER` 문서화.

### 2.2 클라이언트 (`client/`)
- **항복 (`Action.Type.SURRENDER`):** `Action.java`, `Protocol.java`, `LocalGame.java`, `LocalGameClient.java`, `EventText.java`(`"SURRENDER"` → `"항복"`).
- **인게임 화면 크기 (`UiScale.java`, `GameActivity.java`, `LocalGameClient.java`):**
  - `UiScale.gameFactorFor(Size)`: 메뉴·대기실 화면은 기존 배율(`0.85f / 1.0f / 1.15f`)을 유지하고, 고정 `16:9` 인게임 화면(`GameActivity`)은 `LARGE`에서 `1.09f` 테이블 균형 배율을 적용한다.
  - `GameActivity.showSettings()`에 `화면 크기`(변경 시 `ViewModel`을 통해 로컬 대국·로그·대사 상태 보존 후 `recreate()`) 및 진행 중 참가자용 `항복` 확인 메뉴를 추가한다.
- **테이블·말풍선·페이즈 전환 무이동 정돈 (`SeatProfileView.java`, `SeatLayout.java`, `OpponentView.java`, `SeatPlateDrawable.java`, `HandView.java`, `GameActivity.java`, `activity_game.xml`, `themes.xml`):**
  - `SeatProfileView`: `pixel_panel_digital_blue.png` 실제 테두리(`6px`) 이상의 내측 여백(`scale * 7 + dp(2)`), 균형 줄바꿈(`BREAK_STRATEGY_BALANCED`), 상단 `대사` 버튼 회피 및 위 공간 부족 시 좌석 가림 방지 보정.
  - `GameActivity` / `SeatLayout` / 인게임 뷰: 세로 여백 컴팩트화 및 하단 여유가 있을 때 `centerPanel`을 부드럽게 내려 상단 말풍선 공간과 좌석 간격을 확보한다.
  - 중앙 대결 패널(`centerPanel`) · 상단 상태 캡슐(`statusText`) 높이 고정: `ActionButton.Center`(`34dp`, `includeFontPadding=false`) 및 `centerPanel` 상시 여백(`6dp/2dp`), `transferLabel`·`claimBadge`·`resultText` `includeFontPadding=false` 적용으로 `actionPanel`(`진짜 / 가짜 / 넘기기`) 표시·숨김·`IDLE`·`CARD_REVEALED` 전환 시에도 중앙 패널 높이(`≤78dp` 슬롯 이내)와 좌석·테이블 Y좌표가 0px 유지되도록 고정하고, `statusText`에도 `includeFontPadding=false` + `minHeight="22dp"`를 적용해 `Bold/Regular` 폰트 전환 시 높이 점프를 제거한다.
