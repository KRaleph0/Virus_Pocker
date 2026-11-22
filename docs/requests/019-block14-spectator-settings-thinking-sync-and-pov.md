# 작업 요청서 019 — 블록 14 관전 설정 통일 · NPC 고민 애니메이션 동기화 · 관전 시점 전환 개선

| 항목 | 내용 |
|---|---|
| 번호 | 019 |
| 요청 | semplicevita |
| 담당 | semplicevita, KRaleph0 |
| 상태 | 완료 |
| 기준 문서 | `docs/NPC_OPPONENT_DESIGN.md`, `docs/requests/016-block11-ui-polish-cleanup-and-spectator.md`, `docs/requests/017-block12-ingame-speech-turn-ui-overhaul.md`, `docs/requests/018-block13-model-catalog-and-pacing.md` |

---

## 1. 배경 및 현황 진단

블록 13(모델 6종 최신화·`3.0~4.0초` NPC 응답 지터) 적용 후 관전 및 일반 온라인 플레이 실기 점검에서 세 가지 UI/연출 결함이 확인되었다.

### 1.1 관전 모드 상단 버튼 중복 및 톱니바퀴 설정 불일치

1. **불필요한 `[관전 메뉴]` 버튼 잔존 (`activity_game.xml` `btnTalk`, `GameActivity.showSpectatorMenu()`):**
   - 현재 관전 화면 오른쪽 위에는 톱니바퀴(`btnGameSettings`) 옆에 별도의 `[관전 메뉴]` 버튼이 노출된다.
   - 내부 항목 5종 중 `나가기`를 제외한 나머지는 모두 인게임 화면 조작으로 대체 가능하거나 구 기능 잔재이다:
     - `좌석 선택` → 테이블 위의 상대 좌석을 직접 탭하면 즉시 시점 전환
     - `좌석 상세` → 하단 `myProfile` 또는 `exploitCard`를 탭하면 동일하게 `showPlayerDetail(view.you)` 표시
     - `최신으로` → 블록 11에서 리플레이 기능이 제거된 뒤 남은 잔재
     - `NPC 결산 보기` → 게임 종료 시 `showGameOver()` 안내창에 이미 제공
2. **모드별 톱니바퀴(`설정`) 구성 불일치 (`GameActivity.showSettings()`, `MainActivity.showSettings()`):**
   - 프로젝트 전체 액티비티 중 설정 톱니바퀴를 제공하는 화면은 `MainActivity`(`btnSettings`)와 `GameActivity`/`SpectatorActivity`(`btnGameSettings`) 두 곳이다.
   - 플레이어 온라인 대국 설정은 `[화면 크기(BLUE)]` · `[항복(RED)]` · `[닫기(WHITE)]` 3버튼 대칭 구조이나, 관전 모드 톱니바퀴에는 `나가기`가 빠져 `[화면 크기(BLUE)]` · `[닫기(WHITE)]`만 노출된다(별도 `[관전 메뉴]`에는 반대로 `화면 크기`·`카드 애니메이션`이 없음).
   - 혼자 하기 모드는 `항복`과 `나가기`가 중복으로 함께 있어 4버튼이 되며, 튜토리얼 모드도 `나가기`가 흰색(`WHITE`)으로 되어 있고, 온라인 참가자 `GAME_OVER` 상태에서 결과창을 닫은 뒤에는 톱니바퀴에 `나가기`가 없다.
   - 또한 설정에서 `카드 애니메이션` 토글을 끄고 켤 때 `redrawAll(safeArea)`만 호출해 카드 깜빡임은 멈추지만, 프로필 초상화의 고민 페이드 애니메이션은 즉시 반영되지 않는다.

### 1.2 NPC "고민 중…" 애니메이션 간헐적 미노출 (플레이 · 관전 공통)

관전과 일반 플레이 모두에서 NPC 차례일 때 좌석 초상화 페이드(`ALPHA 1.0 ↔ 0.45`) 및 하단 상태 줄(`고민 중.`/`..`/`...`)·중앙 힌트 표시가 대부분 나오지 않고 간헐적으로만 잠깐 보였다. 코드 점검 결과 **4개 원인이 복합 작용**하고 있다.

1. **서버가 지터 대기 전에 `THINKING` 상태를 먼저 해제 (`server/virus_poker/ai/runner.py:767-771` — 주원인):**
   - `AiRunner._execute_turn()`이 모델 응답(DeepSeek 1017 기준 평균 `~0.98초`)을 받자마자 `st.seat.status = AiSeatStatus.READY` 및 `AI_STATUS(READY)`를 즉시 브로드캐스트한 **뒤에** `await self._ensure_min_delay(start_time, target_delay_s)`(`~2.5초` 추가 대기)를 수행한다.
   - 클라이언트에서는 `0.0~1.0초` 구간에 직전 턴의 카드 비행/공개 연출이 진행되어 `busy() == true`(`live == false`) 상태다. 연출이 끝나 `live == true`가 되는 `~1.0초` 시점에는 서버가 이미 `READY`를 보낸 뒤이므로, 남은 `~2.5초` 대기 동안 `presentation.thinking(id)`가 `false`가 되어 애니메이션이 아예 켜지지 않는다. API 응답이 우연히 `1.3초` 이상 걸린 턴에서만 `0.2~0.3초` 잠깐 깜빡였다.
2. **관전 클라이언트의 구 `2500ms` 후속 지연 잔존 (`GameActivity.java:847-852` — 관전 치명 원인):**
   - `pumpFrames()`가 관전 모드일 때 프레임마다 `post.add(done -> handler.postDelayed(done, Math.max(0, 2500 - elapsed)))`를 강제로 끼워 넣는다.
   - 이 지연은 블록 13의 서버 지터(`3.0~4.0초`) 도입 전에 봇 턴이 너무 빠르게 지나가지 않도록 넣어 둔 임시 보정이다. 현재는 `pre` 카드 연출(`~0.9초`) + `post` 강제 대기(`~2.5초`) 동안 `playing != null`(`busy() == true`)이 유지되어 한 턴의 ~95% 구간에서 `live`가 `false`로 묶여 버린다.
3. **상태 스냅샷 적용 시 진행 중인 `THINKING` 힌트 덮어쓰기 (`InGamePresentation.java:42`, `GameActivity.java:901, 460`):**
   - 턴이 NPC로 넘어가는 순간 서버가 먼저 보내는 `game_state`/`spectator_state`에는 `AiRunner._begin_call()` 진입 직전의 상태(`READY`)가 담겨 있고, `1ms` 뒤 `AI_STATUS(THINKING)` 이벤트가 도착한다.
   - 그러나 클라이언트의 큐에 쌓인 프레임이 카드 연출 종료 후 `applyState()` → `presentation.setSeats(seatInfos)`를 실행하면 `hints.clear()`가 호출되어, 이미 수신해 둔 실시간 `THINKING` 상태가 스냅샷의 구 `READY`로 되돌려진다.
4. **`FALLBACK` / `CHOOSE_EXPLOIT` / 과도기 공백 및 애니메이션 설정 미연동 (`runner.py:718-753`, `GameActivity.java:1182`, `SeatProfileView.java:560-570`):**
   - `FALLBACK` 자동 대리 경로와 `CHOOSE_EXPLOIT` 경로는 `THINKING` 대신 `FALLBACK`/`READY`를 송신하므로 `presentation.thinking(id)`가 `false`다.
   - `SeatProfileView.updateAnimation()`은 `CardView.isAnimated(getContext())` 설정을 확인하지 않아 카드 애니메이션을 꺼도 초상화 페이드가 계속 동작한다.

### 1.3 관전 모드 좌석 탭 시점 전환 시 급격한 깜빡임·튐 현상

관전 중 다른 플레이어 좌석을 탭해 시점을 바꿀 때 화면 전체가 번쩍이며 좌석들이 순간 겹쳤다가 튀어 오르는 현상이 발생한다. 코드 점검 결과 **4개 원인**이 확인되었다.

1. **단순 시점 전환에도 전체 화면 초기화(`clearSpectatorScene`) 실행 (`SpectatorGameClient.java:44-52`):**
   - `follow(seat)`가 같은 좌석 탭 여부도 거르지 않고 무조건 `jumpToLive()` → `resetScreen.run()`(`clearSpectatorScene()`)을 호출한다.
2. **모든 `OpponentView` 파괴·재생성 및 1~2프레임 좌상단 `(0, 0)` 겹침 (`GameActivity.java:364-388, 922-940`):**
   - `clearSpectatorScene()`이 기존 `OpponentView`를 `safeArea.removeView(seat)`로 전부 제거하고 `handView`·`myQuarantine`·`transferCard`·`statusText`·**전체 진행 기록(`log`)**·**대사/힌트(`presentation`)**까지 전부 비운다.
   - 직후 `applyState()` → `buildSeats()`가 새 `OpponentView`들을 제약 조건 없이 `safeArea.addView(seat)`한 뒤 `positionSeats()`와 `anchorTableToSeats()`를 `safeArea.post(...)`로 다음 프레임에 미룬다. 그 사이 1~2프레임 동안 새 좌석들이 좌상단 `(0, 0)`에 겹쳐 그려졌다가 제자리로 순간 이동한다.
3. **재생성된 `QuarantineTrayView`의 불필요한 진입/재배치 연출 (`QuarantineTrayView.java:145-162`):**
   - 손패와 격리소가 한 프레임 비워졌다가 다시 채워지고, 재사용/재생성 과정에서 의도치 않은 슬라이드·드롭 상태가 섞인다.
4. **시점 전환 시각 피드백 부재:**
   - 전환이 1프레임 스냅으로 뚝 끊겨, 어느 좌석이 하단 시점으로 내려왔는지 시선 이동을 안내하는 미세한 정착 연출이 없다.

---

## 2. 세부 변경 설계

### 2.1 관전 메뉴 버튼 삭제 및 전 화면 톱니바퀴 설정 통일

1. **`[관전 메뉴]` 버튼(`btnTalk`) 및 중복 메뉴 완전 제거:**
   - `client/app/src/main/res/layout/activity_game.xml`:
     - `@+id/btnTalk` 제거.
     - `statusText`의 `app:layout_constraintEnd_toStartOf` 대상을 `@id/btnGameSettings`로 변경해 상단 상태 바 가용 폭을 확보.
   - `client/app/src/main/java/com/viruspoker/game/GameActivity.java`:
     - `btnTalk` 필드·초기화·활성화 갱신 제거.
     - `showSpectatorMenu()`, `showFollowPicker()` 메서드 제거.
   - `client/app/src/main/java/com/viruspoker/ai/game/SeatProfileView.java`:
     - `TOP_RIGHT_HUD_IDS`에서 `R.id.btnTalk` 제거(`R.id.btnGameSettings`만 유지).
   - `client/app/src/main/res/values/ai_spectator_strings.xml`:
     - 미사용 `spectator_menu` 문자열 정리.

2. **모든 톱니바퀴 설정 창 규격 통일 (`GameActivity.showSettings()`, `MainActivity.showSettings()`):**
   - 공통 상단/토글: 제목 `"설정"`, 안내 문구 `"소리·진동 설정은 준비 중입니다"`, `카드 애니메이션` ON/OFF 토글 행.
   - 공통 버튼 배치 원칙: **모든 화면·모드에서 예외 없이 3버튼 대칭 구조** — 왼쪽 `[화면 크기 (BLUE)]` · 중앙 `[모드 핵심 종료/보조 버튼]` · 오른쪽 `[닫기 (WHITE)]`.

| 화면 / 모드 | 상단 우측 HUD | 설정 창 버튼 구성 (왼쪽 → 중앙 → 오른쪽) | 중앙 버튼 동작 |
|---|---|---|---|
| 메인 (`MainActivity`) | 톱니 (`btnSettings`) | `[화면 크기 (BLUE)]` · `[크레딧 (BLUE)]` · `[닫기 (WHITE)]` | 크레딧 화면 이동 (기존 유지) |
| 온라인 참가자 (진행 중) | 톱니 (`btnGameSettings`) | `[화면 크기 (BLUE)]` · `[항복 (RED)]` · `[닫기 (WHITE)]` | `confirmSurrender()` 확인창 (기존 유지) |
| **혼자 하기 (`Solo`, 진행 중)** | 톱니 (`btnGameSettings`) | **`[화면 크기 (BLUE)]` · `[항복 (RED)]` · `[닫기 (WHITE)]`** | `confirmSurrender()` (중복 `나가기` 버튼 삭제) |
| **온라인 관전 (`SpectatorActivity`)** | **톱니 (`btnGameSettings`) 단독** | **`[화면 크기 (BLUE)]` · `[나가기 (RED)]` · `[닫기 (WHITE)]`** | **`confirmSpectatorExit()`** (진행 중이면 `"관전을 나갈까요?"` 확인창, 종료 후면 즉시 `finish()`) |
| 튜토리얼 / 게임 종료 후 (`GAME_OVER`) | 톱니 (`btnGameSettings`) | `[화면 크기 (BLUE)]` · `[나가기 (RED)]` · `[닫기 (WHITE)]` | `finish()` (중앙 빨간 버튼 통일) |

   - **관전 모드 화면 크기 변경(`UiScale`) 동작 점검:**
     - `SpectatorActivity extends GameActivity`이므로 `UiScale.effectiveFactor()`의 게임 배율(`작게 0.85x` / `보통 1.0x` / `크게 1.09x`)이 동일 적용된다.
     - `showUiScale()` → `saveStateForRecreate()`가 `host.followSeat`와 `host.log`를 보존하고 `recreate()` 후 `SpectatorSocket.start()`가 `lastSpectatorState()`를 즉시 복원하므로, 관전 중 화면 크기를 바꿔도 팔로우 중이던 좌석과 진행 기록이 유지된다.
   - **`카드 애니메이션` 토글 즉시 반영:**
     - `GameActivity.showSettings()`의 `SettingToggle` 콜백에서 `redrawAll(safeArea)`에 더해 `renderProfiles()`를 함께 호출해, 초상화 고민 애니메이션과 점(`. / .. / ...`)도 토글 즉시 멈추거나 재개되게 한다.

---

### 2.2 NPC "고민 중…" 애니메이션 서버·클라이언트 동기화

#### A. 서버 (`server/virus_poker/ai/runner.py`)

1. **`AI_STATUS(READY)` 방출 시점을 지터 대기 이후로 이동:**
   - `_execute_turn()`에서 모델 응답 수신 직후 `st.seat.status = AiSeatStatus.READY`와 `AI_STATUS(READY)`를 먼저 내보내지 않고, **`await self._ensure_min_delay(start_time, target_delay_s)`가 끝난 직후(`_deliver_submit` 직전)**에 `READY` 전환 및 `AI_STATUS(READY)` 이벤트를 방출한다.
   - 이에 따라 클라이언트는 카드 연출 종료(`~0.9초`) 이후부터 실제 행동 제출(`3.0~4.0초`)까지 **`~2.1~3.1초` 동안 안정적으로 `THINKING` 상태**를 수신·유지할 수 있다.
2. **`FALLBACK` / `CHOOSE_EXPLOIT` 대기 구간 상태 일관성 유지:**
   - `FALLBACK` 자동 대리 경로(`_execute_turn` 내 `FALLBACK` 분기)와 `CHOOSE_EXPLOIT` 경로에서도 지터 대기 중에는 `THINKING` 상태를 먼저 알리고, 대기 완료 후 제출 직전에 기존 종료 상태(`FALLBACK` 또는 `READY`)로 전환한다.
   - 기존 단위 테스트(`test_ai_enhancements.py`의 `codes[-1] == "READY"` 및 `test_ai_runner.py`의 `FALLBACK` 상태 검증)와의 계약을 그대로 유지한다.

#### B. 클라이언트 (`GameActivity.java`, `InGamePresentation.java`, `SeatProfileView.java`)

1. **관전 모드 구 `2500ms` 강제 `post` 대기 제거 (`GameActivity.pumpFrames()`):**
   - `GameActivity.java:847-852`의 `Math.max(0, 2500 - elapsed)` 후속 지연을 삭제한다.
   - 카드 이동·공개·격리소 귀속 등 실제 시각 연출(`pre`/`post` FX, `~0.8~1.1초`)만 자연스럽게 재생하고 즉시 `playing = null`(`live = true`)로 전환한다. 턴 간격 페이싱은 서버의 `3.0~4.0초` 지터가 단일 책임으로 담당한다.
2. **`InGamePresentation.setSeats()`의 실시간 `THINKING` 덮어쓰기 방지 (`InGamePresentation.java`):**
   - `setSeats(List<SeatInfo> seats)`가 매번 `hints.clear()`로 실시간 이벤트 상태를 무조건 지우지 않고, 동일 좌석에 대해 실시간 `AI_STATUS(THINKING)`가 이미 반영되어 있고 스냅샷이 구 상태(`READY`)인 경우 해당 `THINKING` 상태를 보존하도록 병합한다.
   - 단, 좌석 구성 자체가 바뀌거나(`seatId` 불일치) 턴 행동자가 변경되면 이전 행동자의 `THINKING` 힌트는 정리한다.
3. **NPC 고민 판정 단일화 (`GameActivity.isThinkingNpc()`):**
   - `renderProfiles()`와 `hint(GameView v)`에서 `isThinkingNpc(int id, int actor, boolean live)` 헬퍼를 공통 사용한다:
     - `!live || id != actor || view.phase == Phase.GAME_OVER` → `false`
     - 온라인: `presentation.thinking(id)`이거나 `seatInfo(id) != null && seatInfo(id).ai != null`이면 `true` (사람 참가자는 `seat.ai == null`이므로 사람 차례에는 고민 애니메이션이 켜지지 않음).
     - 혼자 하기(`!online`): `id != view.you`이면 `true` (로컬 봇 차례에도 동일한 고민 연출 제공; 혼자 하기에서도 `timerTick` 또는 경량 500ms 점 갱신을 동작시켜 `고민 중.`/`..`/`...`가 자연스럽게 흐르게 함).
   - 관전 모드 중앙 `hintText`: `!busy() && isThinkingNpc(actor, actor, true)`이면 `nameOf(actor) + " · " + (aiHint가 있으면 aiHint, 없으면 "고민 중" + dots)`를 표시해, 하단 팔로우 좌석(`view.you`)이 행동 중인 턴에도 고민 중임을 명확히 보여 준다.
   - 하단 `myProfile` 역시 관전 모드에서 `isThinkingNpc(view.you, actor, live)`를 그대로 전달해 초상화 페이드가 일관되게 동작하게 한다.
4. **초상화 페이드 애니메이션의 `CardView.isAnimated` 설정 연동 (`SeatProfileView.java`):**
   - `SeatProfileView.updateAnimation()`의 실행 조건에 `CardView.isAnimated(getContext())`를 추가한다.
   - `카드 애니메이션`이 OFF이면 초상화 알파를 `1.0f`로 고정하고, ON일 때만 `1.0f ↔ 0.45f`(`1100ms` 반복) 페이드를 실행한다.

---

### 2.3 관전 모드 3D 원근 테이블 회전 및 부드러운 시점 전환 (In-Place 좌석 재매핑)

#### A. 시점 전환과 전체 화면 초기화 분리 (`SpectatorGameClient.java`)

- `SpectatorGameClient`에 **경량 시점 전환 콜백(`onPerspectiveSwitch`)**을 `resetScreen`과 분리해 추가한다(기존 2-인자 생성자는 `onPerspectiveSwitch = resetScreen`으로 위임해 하위 호환 유지).
- `follow(int seat)` 동작 규칙:
  1. 유효 범위 밖이거나 **`seat == followed`(이미 보고 있는 좌석)**이면 즉시 반환(무동작, 불필요한 리렌더 차단).
  2. 유효한 다른 좌석이면 `followed = seat`, `pending.clear()`로 미적용 이벤트만 비우고, `resetScreen` 대신 **`onPerspectiveSwitch.run()`**을 호출한 뒤 즉시 `listener.onState(latest.perspective(followed))`를 전달한다.
- `clearSpectatorScene()`(`resetScreen`)은 연결 끊김, 방 전환, 새 게임 시작, 극단적 백로그(`frames.size() >= 12`) 복구 전용으로만 유지한다.

#### B. In-Place 좌석 슬롯 재매핑 및 격리소 스냅 (`GameActivity.java`, `OpponentView.java`, `QuarantineTrayView.java`)

1. **`prepareSpectatorPerspectiveSwitch()` (`GameActivity.java`):**
   - 진행 중인 카드 이동 연출 및 이전 시점 회전 애니메이션을 안전하게 중단(`fx.cancel()`, `cancelPovRotation()`, `playing = null`, `frames.clear()`, `pendingEvents.clear()`, `claimPicker.hide()`, `chooseShown = false`)한다.
   - **보존 대상:** `seats`(이미 좌표·크기가 잡힌 `OpponentView` 인스턴스들), `log`(진행 기록), `presentation`(대사 말풍선·AI 상태 힌트), `tableMat` 앵커, `statusText`, `centerPanel`, `transferCard`.
   - 이전 시점 ID(`povFromSeat`)를 기록하고 단발성 플래그 `perspectiveSwitching = true`를 세운다.
2. **In-Place 좌석 재매핑(뷰 파괴·재생성 제거):**
   - 인원 수가 동일하고 기존 좌석 슬롯 수(`seats.size() == n - 1`)가 일치하면 **`removeView`/`addView`와 `positionSeats()`를 전혀 호출하지 않고**, 기존 슬롯 뷰 `0 .. n-2`를 시계 방향 새 좌석 ID `(nextView.you + 1 + k) % n`에 **제자리 재매핑**한다:
     - 각 `OpponentView`의 클릭 리스너 대상 ID를 새 `newId`로 갱신.
     - `OpponentView.resetForPerspective()` → `QuarantineTrayView.snapReset()`을 호출해 `bound = false`, `growStart = 0L`, `dropStart[] = 0L`으로 초기화한 뒤 `bind()`가 새 플레이어의 격리소 카드를 엉뚱한 슬라이드·드롭 연출 없이 즉시 스냅 표시하게 한다.
     - `myQuarantine`과 `handView`도 빈 프레임을 거치지 않고 새 팔로우 좌석 데이터로 바로 바인딩한다.
3. **최초 테이블 진입 시 `(0, 0)` 겹침 차단 (`buildSeats()` / `positionSeats()`):**
   - 관전·플레이 공통으로 `buildSeats()`가 좌석을 처음 생성할 때 `INVISIBLE`로 추가하고, 첫 `positionSeats()`가 좌표를 배치한 직후 `VISIBLE`로 전환해 첫 진입 시 좌상단 겹침 깜빡임도 함께 없앤다.

#### C. 3D 원근 테이블 회전 + 좌석 궤도 공전 연출 (`TableMatDrawable.java`, `GameActivity.java`)

`TableMatDrawable`은 이미 3D 바닥 평면 좌표 `(X ∈ [-1, 1], Z ∈ [Z_NEAR, Z_FAR])`를 원근 투영(`px = cx + fx·X/Z`, `py = yH + fy/Z`)해 그리는 구조이므로, 외부 3D 엔진 없이 순수 Java Canvas와 View 속성 애니메이션만으로 실제 3D 테이블 회전 연출을 구현할 수 있다.

1. **`TableMatDrawable.setTableYawDeg(float deg)` 추가 (실시간 3D 원근 회전):**
   - 테이블 로컬 좌표 `(u = x, v = (z - zMid) / halfZ) ∈ [-1, 1]²`를 중심 `(0, zMid)` 기준으로 `yaw` 라디안만큼 2D 평면 회전한 뒤 `(rx = ru, rz = zMid + rv·halfZ)`로 원근 투영한다(할당 없는 멤버 버퍼 사용, `rz` 최솟값은 `45°`에서도 `~0.61 > 0`으로 카메라 평면 관통 없음).
   - 테이블 바깥 그림자·나무 테두리·나무결 8선·내부 경사면·펠트·점선 네온 트랙·중앙 아레나 링이 모두 일체로 3D 원근 회전한다. 상단 천장 조명(`lampShader`)과 원근 음영(`woodShader`)은 고정 유지해 테이블이 조명 아래서 실제로 돌아가는 입체감을 살린다.
   - 회전 목표 각도를 `90°` 대칭(`+90°` / `-90°` / `+180°`)으로 맞춤으로써 회전 종료 시 원래 직사각형 테이블 형태와 **1px 오차 없이 완벽히 일치(무스냅)**한다:
     - 왼쪽 편 좌석 탭(`cwSteps * 2 < n`): `+90°` (왼쪽 좌석이 하단으로 내려오는 방향, `360ms`)
     - 오른쪽 편 좌석 탭(`cwSteps * 2 > n`): `-90°` (오른쪽 좌석이 하단으로 내려오는 방향, `360ms`)
     - 정반대(정면) 좌석 탭(`cwSteps * 2 == n`, 2인/4인/6인): `+180°` (테이블 반 바퀴 회전, `420ms`)
2. **좌석·손패 2단계 궤도 공전 + 중간 지점 무흔적 교체 (`GameActivity`):**
   - `ValueAnimator` (`0f → 1f`, `AccelerateDecelerateInterpolator`, `360ms` / 180°는 `420ms`)를 단일 클록으로 구동한다.
   - **전반부 (`t: 0.0 → 0.5`):** 테이블이 `0° → targetYaw/2`로 회전하는 동안 기존 `OpponentView`들이 회전 방향을 따라 타원 궤도 호로 미끄러지며(`translationX/Y`, 미세 원근 `scale`, `alpha 1.0 → 0.12`), 하단 `myArea`(`handView`·`myProfile`·`myQuarantine`·`exploitSlot`)도 회전 방향으로 부드럽게 빠져나간다(`translationX`, `rotationY` 미세 3D 기울기, `alpha 1.0 → 0.0`).
   - **정중앙 지점 (`t = 0.5` 통과 시 1회):** 뷰들이 가장 빠른 회전 구간에 있을 때 **In-Place 좌석 재매핑**과 새 `GameView` 적용을 수행한다(교체 순간 깜빡임·튐 0).
   - **후반부 (`t: 0.5 → 1.0`):** 테이블이 `targetYaw/2 → targetYaw`(종료 후 `0°` 정규화)로 마무리 회전하는 동안 새 좌석들이 반대편 궤도 호에서 제자리로 안착(`translationX/Y → 0`, `scale → 1.0`, `alpha 0.12 → 1.0`)하고, 새 하단 `myArea`가 탭한 좌석 방향에서 정면으로 들어온다(`translationX → 0`, `rotationY → 0`, `scale 0.94 → 1.0`, `alpha 0.0 → 1.0`).
3. **안전장치 및 설정 연동:**
   - 회전 중 `povRotating == true`를 `busy()`에 포함해, 회전이 끝나기 전에 도착한 서버 `spectator_state`의 카드 비행 연출(`TableFx`)이 틀어진 중간 좌표로 날아가지 않고 테이블 안착 직후 정확한 좌표로 재생되게 한다.
   - 회전 도중 다른 좌석을 연속 탭하면 진행 중인 `ValueAnimator`를 즉시 취소하고 모든 변환·`tableYaw`를 `0`으로 정리한 뒤 최신 대상 기준으로 바로 전환한다.
   - `카드 애니메이션` 설정이 OFF이면 `ValueAnimator`를 실행하지 않고 0ms 즉시 In-Place 전환한다.

---

## 3. 수정 대상 파일 및 호환성 검토

### 3.1 서버
| 파일 | 담당 영역 | 변경 요약 |
|---|---|---|
| `server/virus_poker/ai/runner.py` | semplicevita | `AI_STATUS(READY)` / `FALLBACK` 종료 상태 방출 시점을 `_ensure_min_delay` 이후(`_deliver_submit` 직전)로 이동, 대기 구간 `THINKING` 상태 유지 |
| `server/virus_poker/lobby.py`, `server/PROTOCOL.md` | KRaleph0 (협업) | 방 생성 시 `Room.exploits` 기본값을 `True`(켬)로 통일해 게임 규칙(`Rules.exploits_enabled=True`) 및 혼자 하기 대기실 기본값과 일치시킴 |
| `server/tests/test_ai_runner.py`, `test_lobby.py`, `test_accounts.py`, `test_ai_lobby.py`, `test_ai_results.py` | semplicevita | 지터 대기 중 `THINKING` 유지 회귀 테스트 추가, 기본 익스플로잇 켬에 맞춘 `CHOOSE_EXPLOIT` 처리 및 기본값 검증 반영 |

### 3.2 Android 클라이언트 (Java)
| 파일 | 담당 영역 | 변경 요약 |
|---|---|---|
| `client/app/src/main/res/layout/activity_game.xml` | KRaleph0 (협업) | `btnTalk` 삭제, `statusText` 끝 제약을 `@id/btnGameSettings`로 재연결 |
| `client/app/src/main/res/values/ai_spectator_strings.xml` | semplicevita | 미사용 `spectator_menu` 정리 |
| `client/app/src/main/java/com/viruspoker/game/GameActivity.java` | KRaleph0 (협업) | `btnTalk`/`showSpectatorMenu`/`showFollowPicker` 제거, `showSettings()` 전 모드 3버튼 통일(혼자 하기 중복 `나가기` 삭제·관전 `[화면 크기][나가기(RED)][닫기]`), `pumpFrames()` 2500ms 관전 지연 삭제, `isThinkingNpc()` 일관 적용, `prepareSpectatorPerspectiveSwitch()` + In-Place 좌석 재매핑 + 3D 테이블 회전·좌석 궤도 공전 애니메이션, 최초 진입 `INVISIBLE→VISIBLE` |
| `client/app/src/main/java/com/viruspoker/game/TableMatDrawable.java` | KRaleph0 (협업) | `setTableYawDeg(float)` 추가 — 기존 3D `(X, Z)` 원근 투영 좌표계에서 테이블 전체(그림자·나무 테두리·결·펠트·네온 트랙·중앙 링)를 무할당 회전 투영 |
| `client/app/src/main/java/com/viruspoker/game/OpponentView.java` | KRaleph0 (협업) | `resetForPerspective()` 추가 (시점 재매핑 시 격리소 스냅 리셋 및 이전 강조/애니메이션 정리) |
| `client/app/src/main/java/com/viruspoker/game/QuarantineTrayView.java` | KRaleph0 (협업) | `snapReset()` 추가 (`bound = false`, `growStart = 0L`, `dropStart` 0 초기화) |
| `client/app/src/main/java/com/viruspoker/ai/game/InGamePresentation.java` | semplicevita | `setSeats()`에서 스냅샷의 구 `READY`가 실시간 `THINKING` 힌트를 덮어쓰지 않도록 보호 |
| `client/app/src/main/java/com/viruspoker/ai/game/SeatProfileView.java` | semplicevita | `TOP_RIGHT_HUD_IDS`에서 `btnTalk` 제거, `updateAnimation()`에 `CardView.isAnimated` 조건 연동 |
| `client/app/src/main/java/com/viruspoker/ai/spectator/SpectatorGameClient.java` | semplicevita | `onPerspectiveSwitch` 콜백 분리, 동일 좌석 `follow()` 무동작 처리, 시점 전환 시 `resetScreen` 대신 경량 콜백 호출 |
| `client/app/src/test/java/com/viruspoker/ai/spectator/SharedSpectatorTest.java` | semplicevita | `follow()` 시 `onPerspectiveSwitch` 호출·동일 좌석 무동작·`jumpToLive()` 전체 초기화 구분 검증 추가 |
| `client/app/src/test/java/com/viruspoker/ai/game/InGamePresentationTest.java` | semplicevita | `AI_STATUS(THINKING)` 수신 직후 구 `READY` 스냅샷 `setSeats()` 호출 시 `THINKING` 보존 단위 테스트 추가 |

### 3.3 호환성 및 비수정 범위
- `server/virus_poker/game.py`, `cards.py`, `bot.py`, `app.py`는 수정하지 않는다(`lobby.py`는 방 생성 시 `Room.exploits = True` 기본값 1줄만 반영).
- WebSocket 메시지 형식 자체의 호환성 깨짐 없음(`create_room` 생략 시 기본 `exploits`만 `true`로 변경).
- `MainActivity`의 `[화면 크기] · [크레딧] · [닫기]` 구조는 이미 통일 규격에 부합하므로 변경하지 않는다.

---

## 4. 검증 계획

1. **자동화 테스트 및 정적 검사:**
   - 서버 전체 테스트: `python -m unittest discover -s tests -v` (지터 대기 중 `THINKING` 유지 및 종료 시점 `READY` 방출 타이밍 검증 포함)
   - Android 단위 테스트 + Lint: `gradlew.bat testDebugUnitTest lintDebug` (`SharedSpectatorTest`, `InGamePresentationTest` 신규 케이스 포함, Lint 오류 0건)
2. **AVD 실화면 검수 (`1.0x` 보통 / `1.15x` 크게):**
   - **관전 상단 HUD 및 설정 창:** `[관전 메뉴]` 버튼 완전 제거 확인, 톱니바퀴 클릭 시 모든 모드(메인/온라인/혼자 하기/관전/튜토리얼)가 3버튼 대칭 구조로 표시되는지, 관전 중 `화면 크기` 변경 후 팔로우 좌석·로그 보존 및 `카드 애니메이션` 토글 정상 동작 확인.
   - **플레이어/관전 NPC 고민 애니메이션:** 실제 서버 연결 대국 및 관전에서 NPC 턴 시작 후 카드 연출이 끝나면 매 턴 일관되게 초상화 알파 페이드 + `고민 중.`/`..`/`...` + 중앙 힌트가 표시되고, 행동 제출 시 즉시 해제되는지 연속 캡처 검증. `카드 애니메이션` OFF 시 초상화 페이드가 멈추는지도 확인.
   - **관전 3D 시점 전환:** 왼쪽(`+90°`)·오른쪽(`-90°`)·정면(`+180°`) 좌석을 탭할 때 테이블 3D 원근 회전과 좌석 궤도 공전이 `(0, 0)` 겹침·전체 깜빡임·진행 기록/말풍선 소실 없이 부드럽게 이어지는지, 연속 빠른 탭 및 `카드 애니메이션` OFF 시 즉시 전환, 같은 좌석 재탭 시 무동작인지 확인.
3. **후속 QA 메모:**
   - 블록 14 구현 완료 후 실기 완주 테스트를 통해 체감 템포를 점검하며, 필요 시 지터 범위 미세 조정을 별도 판단한다.
