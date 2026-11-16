# 013. 인게임 2~6인 적응형 사이버 테이블탑 · 상대 손패 부채꼴 · 격리소 미니 카드화 개편 (블록 9)

| 항목 | 내용 |
|---|---|
| 요청 | semplicevita |
| 담당 | semplicevita, KRaleph0 |
| 상태 | 완료 (블록 9 구현 및 검증 완료) |
| 관련 명세 | `docs/NPC_OPPONENT_DESIGN.md` (4.7절, 5장), `docs/AI_IMPLEMENTATION_PLAN.md` |

## 1. 배경 및 목적

현재 인게임 화면(`GameActivity`, `OpponentView`, `QuarantineChips`, `CardView`, `activity_game.xml`)은 하단 내 손패(`HandView`)만 실제 카드 형태로 그려지고, 나머지 요소들은 프로토타입 단계의 단순 도형·텍스트 표현에 머물러 있다:
1. **카드 뒷면(`CardView.showBack()`):** 단색 회색(`#263238`) 바탕에 `?` 글자만 표시되어 중앙 전달 카드·관전 비공개 손패·상대 손패 연출의 시각적 완성도가 낮다.
2. **상대 손패(`OpponentView`):** `"손패 10"` 평문 텍스트로만 표시되어 상대가 카드를 쥐고 있다는 실체감이 없고, `TableFx.flyCard` 연출 시에도 텍스트 상자 중앙에서 카드가 갑자기 생성된다.
3. **격리소(`QuarantineChips`):** `16×16dp`(내 격리소 `22×22dp`) 정사각형 숫자 칩으로만 그려져 테이블 위에 누적된 '공개 바이러스 카드 더미'라는 직관성이 부족하다.
4. **테이블 바닥 및 중앙 스테이지(`activity_game.xml`):** 대기실·도감과 달리 단색 배경(`@color/table`) 위에 전달 카드만 떠 있어 테이블 구심점이 약하고, 하단 내 정보 줄(`myArea`)의 안내 문구와 격리소 표기가 비대칭으로 흩어져 있다.
5. **2~6인 인원수별 편차 미대응:** 2인전(상대 1명, 초기 손패 32장), 3인전(상대 2명·튜토리얼, 초기 손패 21~22장), 4인전(상단 1명 + 좌우 2명, 초기 손패 16장), 5인전(상단 2명 + 좌우 2명), 6인전(상단 3명 + 좌우 2명)의 좌석 밀도와 손패 볼륨 차이가 큰데도 단일 6인용 소형 박스 규격과 6인용 좌우 하단 오프셋이 일괄 적용되어 있다.

이를 해결하기 위해 서버 규칙·프로토콜 변경 없이 클라이언트 인게임 표현 계층을 **「2~6인 인원수별 적응형 사이버 테이블탑(Cyber Tabletop)」** 구조로 개편한다.

---

## 2. 변경 대상 파일 범위

- `client/app/src/main/java/com/viruspoker/game/CardView.java`
- `client/app/src/main/java/com/viruspoker/game/OpponentHandFanView.java` (신설)
- `client/app/src/main/java/com/viruspoker/game/QuarantineChips.java`
- `client/app/src/main/java/com/viruspoker/game/FirewallBadge.java`
- `client/app/src/main/java/com/viruspoker/game/OpponentView.java`
- `client/app/src/main/java/com/viruspoker/game/HandView.java`
- `client/app/src/main/java/com/viruspoker/game/SeatLayout.java` (2~6인 좌석 배치·충돌 보정 순수 지오메트리 헬퍼)
- `client/app/src/main/java/com/viruspoker/game/TableMatDrawable.java` (신설)
- `client/app/src/main/java/com/viruspoker/game/GameActivity.java`
- `client/app/src/main/java/com/viruspoker/ai/game/SeatProfileView.java`
- `client/app/src/main/res/layout/activity_game.xml`
- `client/app/src/main/res/drawable/bg_transfer_slot.xml` (신설)
- `client/app/src/main/res/values/themes.xml` (`ActionButton` 컴팩트 높이 조정)
- `docs/requests/README.md`
- 단위 테스트: `client/app/src/test/java/com/viruspoker/game/SeatLayoutTest.java` (2~6인 배치·스케일·부채꼴·충돌 보정 단위 테스트)

---

## 3. 핵심 개편 명세

### 3.1 픽셀 사이버 카드 뒷면 (`CardView.java`)
- 기존의 회색 단색 + `?` 텍스트 뒷면을 제거하고, **픽셀 프레임(`frameNormal`) + 다크 네이비 바탕(`#121C26`) + 사이버 청록 이중 내곽선(`#2B4C62`) 및 코너 도트 + 중앙 마름모/육각 코어 엠블럼(`#1B3244` 채움, `#4FC3F7` 테두리)** 구조의 사이버 카드 뒷면을 렌더링한다.
- **크기별 LOD(Level of Detail) 분기:**
  - `width >= 28dp` (중앙 `transferCard`, `exploitCard`, `HandView.hiddenHand`, `TableFx.ghost`): `PixelFrame.draw` + 내부 격자선·이중 보더·중앙 코어 엠블럼 전체 렌더링. 뒷면 묶음(`count > 1`, 일반 관전 `hiddenHand`)일 때는 우상단 묶음 두께 레이어(최대 3겹)와 장수 배지(`×N`)도 함께 표시한다.
  - `width < 28dp` (`OpponentHandFanView`의 미니 카드 뒷면): `frameNormal`의 `5/6/5/5px` 9패치 코너가 고배율에서 `14dp` 카드 폭을 과포화시키는 문제를 막기 위해 **`PixelFrame.draw`를 호출하지 않는다**. Canvas 직접 그리기 기반의 `1~1.5dp` 외곽 픽셀 보더(`#0A0F14` 외곽 + `#39596E` 림) + 다크 네이비 바탕 + 중앙 청록 마름모 코어만 선명하게 그리는 경량 LOD 헬퍼를 공용 제공한다.
- 앞면 묶음(`card != null && count > 1`)도 2~3인전 대용량 패(`count >= 4`)에서 볼륨감이 살아나도록 최대 겹침 두께 레이어를 기존 `2겹`에서 **`3겹`(`count >= 4`일 때)** 으로 확장한다. 단, `CardView.onDraw`의 `48×48` 도트 아트가 `2x`(`96px`)에서 `1x`(`48px`)로 축소되지 않도록(`420dpi 1.0x` 기준 `rect.width() >= 42.53dp` 필요) **3겹 스택 오프셋을 `2dp`(총 오프셋 `<= 6dp`, 유효 폭 `>= 44dp` 유지)** 로 제한한다.

### 3.2 상대 좌석 미니 손패 부채꼴 (`OpponentHandFanView.java` 신설 & `OpponentView.java` 개편)
- `OpponentView`에서 단독 텍스트 줄이던 `"손패 10"`을 제거하고, 좌석 중단 좌측에 **실제 미니 카드 뒷면들이 부채꼴(`-18° ~ +18°`)로 펼쳐진 `OpponentHandFanView`** 를 배치한다.
- **장수 구간별 3단계 시각 표현:**
  1. `handCount == 0`: 반투명(`alpha = 0.25`) 빈 카드 윤곽선 1장 + `0` 배지.
  2. `1 <= handCount <= maxFanCards`: 실제 남은 장수(`1장 ~ maxFanCards`)만큼만 미니 카드 뒷면을 부채꼴로 그려, 패가 줄어드는 후반전 긴장감을 숫자 없이도 직관적으로 전달한다.
  3. `handCount > maxFanCards`: `maxFanCards`(6인/5인/4인 `5장`, 3인 `6장`, 2인 `7장`) 부채꼴로 캡핑하고, **`handCount >= 15`(2~4인전 초반 대용량 패)** 일 때는 부채꼴 하단에 어두운 덱 두께 그림자(Stack Shadow 1~2겹)를 추가해 20~30장 패의 양감을 표현한다.
- 부채꼴 우측 하단에는 어두운 캡슐 배경(`#0B1014`) + 상태별 테두리(차례 `GameColors.TURN`, 응답 대기 `GameColors.HOLDING`, 기본 `#546E7A`)를 가진 **장수 알약 배지(`10`, `32` 등 두 자릿수 안전 수용)** 를 오버레이한다.
- 상대가 `active`(차례) 또는 `holding`(응답 고민 중)일 때는 부채꼴이 살짝 위로 들리며(`-1.5dp`) 강조된다.
- 활성/고민 시 확장 회전(`±21°`), 위로 들림(`-1.5dp`), 하단 덱 두께 그림자(1~2겹)가 경계에서 잘리지 않도록 `OpponentHandFanView`·`tableRow`·`OpponentView` 모두 `clipChildren=false` / `clipToPadding=false`를 적용하고 충분한 상하·좌우 여백을 확보한다.

### 3.3 격리소 정사각형 칩 → 미니 바이러스 카드 스택 (`QuarantineChips.java`)
- 기존의 정사각형 숫자 칩(`16×16dp` / `22×22dp`)을 **실제 카드 비율(`5:7`)의 미니 바이러스 카드 스택**으로 전면 교체한다:
  - **상대 격리소:** 카드 1종류당 `15×21dp`(6인) ~ `18×25dp`(2인).
  - **내 격리소(`myQuarantine`):** 카드 1종류당 `20×28dp`.
- 각 미니 카드는 **픽셀 카드 테두리 + 바이러스 고유 색상 바탕 + 상단 바이러스 약자(`LV`, `MZ`, `WC` 등) + 하단 중첩 장수(`×2`, `×3`, 1장은 생략 가능)** 를 그리며, 동일 바이러스가 2~3장 쌓이면 우측·하단으로 `1.5dp`씩 어두운 카드 두께 레이어를 겹쳐 그린다.
- **균일 외곽 높이 고정:** 1장 카드와 2~3장 중첩 카드(`1.5dp × 2 = 3dp` 두께 레이어) 간 세로 높이 점프(`3dp`)를 막기 위해, 각 미니 카드 슬롯의 외곽 높이를 `cardH + stackReserveDp`(`stackReserveDp = 2.5~3dp`, `myQuarantine` 컨테이너 높이 약 `30~31dp`)로 균일하게 예약한다.
- 동일 바이러스 **3장(`SAME_VIRUS_LIMIT - 1`)** 달성 시 적색(`#FF1744`) 경고 테두리와 상단 경고 도트를 표시한다.
- **빈 격리소 플레이스홀더:** 격리소가 0장일 때도 높이가 변하지 않도록 반투명 점선 미니 카드 슬롯 1칸(`0`)을 표시한다 (`quarantineView(id)`가 항상 유효한 좌표를 갖도록 보장).
- **다중 종류 수집 시 가로 폭 자동 오버랩(상대 + 내 격리소 공통):** 상대가 4~7종의 서로 다른 바이러스를 모았을 때 좌석 가로 폭이 늘어나 옆 좌석과 겹치지 않도록, 또한 `1.15x` 익스플로잇 활성 하단 트레이(`~270dp` 폭)에서도 `myQuarantine`이 옆의 `myInfo`/`myDanger`를 밀어내지 않도록 **상대·내 격리소 모두에 `maxRowWidthDp`(`myQuarantine` 약 `92~104dp`)를 지정**하고, 가용 폭 초과 시 미니 카드들을 가로 음수 마진(오버랩)으로 자동 수납한다.

### 3.4 `OpponentView` 3단 고정 높이 레이아웃 · `FirewallBadge` 보정 · `TableFx` 앵커 정밀 연동
- `OpponentView` 내부를 **고정 높이 3단 구조**로 재설계하여 턴 변경이나 특수 카드 획득 시에도 좌석 세로 높이가 1px도 흔들리지 않게 한다:
  1. **상단 (`SeatProfileView`):** `LayoutParams` 너비를 기존 고정 `112dp`에서 **`MATCH_PARENT`** 로 변경해 좌석 전체 가로 중앙 정렬을 유지한다(말풍선 `bubbleLayer` 중심축 보존). `24dp` 도트 초상 + 이름 + 성향 부제로 구성하며, `SeatProfileView`의 `name.maxWidth`는 좌석 폭에 비례해 동적으로 늘려 2~4인전 와이드 좌석에서 긴 이름 잘림을 막는다.
  2. **중단 (`tableRow`):** 고정 폭 행 좌측 `OpponentHandFanView`(미니 손패 부채꼴 + 장수 배지) + 우측 `QuarantineChips`(미니 바이러스 카드 스택).
  3. **하단 (`footerRow`, 고정 높이 `13dp`):** 좌측 인라인 상태 배지(`차례` / `고민` / `EX` / `방화벽` — 평소에는 숨기되 행 높이는 `danger` 기준으로 고정 유지) + 우측 `DangerMeter`(가변 폭 `0dp, weight=1`). `FirewallBadge.append` (`FirewallBadge.java`)가 빈 버퍼에도 `" · "`를 선행 삽입하던 문제를 `sb.length() > 0` 조건으로 수정해 방화벽만 보유한 상대 배지가 `" · 🛡️2"`가 아닌 `"🛡️2"`로 출력되게 한다.
- **`TableFx` 출발·도착 앵커 세분화 및 기존 애니메이션 버그 수정 (`GameActivity.planFx`):**
  - `OpponentView.handAnchor()` → `OpponentHandFanView` 반환. `CARD_GIVEN`, `CARD_PASSED`, `SYSTEM_RESTORED`, `P2P_SHARED`(`shuffleHands`) 연출에서 카드가 좌석 박스 중앙이 아닌 **상대의 미니 손패 부채꼴 위치에서 뽑혀 나오고 들어가도록** 연결한다 (`SYSTEM_RESTORED` 착지 시 상대면 `endScale = 0.45f`, 자신이면 `1.0f` 적용).
  - `OpponentView.quarantineAnchor()` → `chips` 컨테이너 반환. `CARD_QUARANTINED`, `HOTFIX_MOVED` 연출에서 카드가 정확히 **상대의 미니 격리소 카드 슬롯 위치로 착지/이탈**하도록 연결한다.
  - **`CARD_QUARANTINED` 무음 스킵 수정:** 기존에는 `transferCard.setVisibility(View.INVISIBLE)` 직후 `fx.flyCard(transferCard, ...)`를 호출해 `TableFx.laidOut()`의 `VISIBLE` 검사에서 애니메이션이 스킵되었다. 항상 `VISIBLE`인 **중앙 슬롯 래퍼 `@+id/transferSlot`(`FrameLayout` Pedestal)** 을 신설해 `CARD_QUARANTINED` 비행의 출발(`from`) 앵커로 사용한다.
  - 튜토리얼(`TutorialScript.Host.seat(id)`) 및 `fx.pulse(seatView(id))`는 기존처럼 `OpponentView` 전체를 가리켜 코치마크 스포트라이트와 좌석 펄스 연출을 100% 보존한다.

### 3.5 2인 ~ 6인 인원수별 반응형 배치 & 소형/확대 화면 상하 충돌 방지 (`GameActivity.positionSeats`, `SeatLayout`, `HandView`, `SeatProfileView`)
- **고정 외곽 좌석 폭 vs 내부 예산 분리:** `OpponentView`의 좌우 픽셀 프레임 패딩(`dp(8)×2 = 16dp`)을 포함한 **고정 외곽 좌석 폭**을 인원수(`2~6인`)별로 고정해, 바이러스가 누적되어도 좌석 폭이 늘어나거나 초기 `positionSeats()` 측정과 어긋나지 않게 한다:
  - **2인전 (`[0°]`):** 결투형 와이드 좌석(외곽 고정 `172dp` / 내부 `156dp`), 미니 손패 최대 `7장` 부채꼴, 격리소 미니 카드 `18×25dp`, 말풍선 최대 폭 `204dp`.
  - **3인전 (`[315°, 45°]` · 튜토리얼 포함):** 중형 와이드 좌석(외곽 고정 `148dp` / 내부 `132dp`), 미니 손패 최대 `6장` 부채꼴, 상단 두 좌석이 양 구석으로 너무 벌어지지 않도록 가로 반경 `0.72a` 보정, 말풍선 최대 폭 `184dp`.
  - **4인전 (`[270°, 0°, 90°]`):** 표준형 좌석(외곽 고정 `138dp` / 내부 `122dp`), 상단에 `0°` 1명뿐이므로 좌우 날개(`270°`, `90°`)를 6인전처럼 바닥 가까이 내리지 않고 중상단 대칭선(`profileTop + height * 0.85f + dp(18)`)에 배치, 말풍선 최대 폭 `204dp`.
  - **5인전 (`[270°, 315°, 45°, 90°]`):** 정북(`0°`)이 비어 있으므로 `315°`·`45°` 가로 반경을 안쪽(`0.78a`, 즉 `±0.55a`)으로 모아 좌우 날개 좌석과 대각선 간격을 확보, 좌석 외곽 고정 `130dp`(내부 `114dp`), 말풍선 최대 폭 `184dp`.
  - **6인전 (`[270°, 315°, 0°, 45°, 90°]`):** 컴팩트 좌석(외곽 고정 `126dp` / 내부 `110dp`), 미니 손패 최대 `5장` 부채꼴, 격리소 `15×21dp`, 말풍선 최대 폭 `176dp`(`tableWidth / 4`).
- **`1.15x` / 2인 정북(`0°`) ↔ `centerPanel` 세로 충돌 해소:**
  - `1.15x` 배율(가용 `safeArea` 높이 `~358dp`)에서 `myQuarantine` 높이 증가(`22dp → 30~31dp`) 시 기존 `profileTop = 74dp` 기준으로는 `0°` 좌석 하단과 `actionPanel` 표시 시 `centerPanel` 상단이 겹치므로 다음을 동시 적용한다:
    1. `profileTop` 기준치를 **`50~54dp`** 로 하향 조정(상단 중앙에는 HUD가 없고 말풍선 여백만 필요)하고, `SeatLayout` / `positionSeats()`에서 `safeArea` 가용 높이 대비 `myArea`/`centerPanel` 예상 상단과의 여백을 계산하는 **단축 화면 동적 클램핑**을 적용한다.
    2. `HandView.onMeasure` 세로 외곽 여백을 카드 시각 크기(`54×76dp`)는 유지한 채 `~84~86dp` 수준으로 컴팩트화한다(`clipChildren=false` 유지).
    3. `myWarning` 높이(`15~16dp`) 및 `actionPanel` 버튼 `minHeight`(`38~40dp`)를 컴팩트화해 중앙 스테이지와 상단 좌석 간 여유를 확보한다.

### 3.6 사이버 테이블 보드 매트 & 중앙 검역 스테이지 · 하단 내 트레이 정돈 (`TableMatDrawable.java`, `activity_game.xml`)
- `safeArea` 배경에 `TableMatDrawable`을 적용해 다크 사이버 격자 질감과 중앙 타원형/팔각형 테이블 트랙 라인을 그려 넣는다 (`ConstraintSet.clone(safeArea)`에 영향을 주지 않도록 자식 `View` 추가 없이 배경 `Drawable`로 처리). 트랙의 중심 Y는 `activity_game.xml`의 `@id/center`(`layout_constraintVertical_bias="0.42"`)에 맞춰 **`bounds.height() * 0.42f`** 로 정렬한다.
- 중앙 `transferCard`를 항상 `VISIBLE` 상태인 **`@+id/transferSlot`(`FrameLayout` 음각 픽셀 카드 슬롯 Pedestal)** 으로 감싸 카드가 없을 때도 테이블 중앙 스테이지의 중심점을 잡아주고 `CARD_QUARANTINED` 비행 앵커로도 활용하며, 전달 중일 때는 발신→수신 배지와 주장 문구가 정돈된 스테이지 패널 안에 표시되게 한다.
- 하단 `myArea`의 `hintText`와 `myWarning`을 가로 중앙 정렬(`gravity="center"`)로 맞추고(관전 모드의 `thoughtScroll` 교체 로직 완벽 호환 유지), 내 상태 텍스트(`myInfo`)를 `"손패 N"` + 방화벽 배지(관전은 `"관전 · 손패 N"`)로 간결화해 **`myQuarantine`(`maxRowWidthDp` 캡 적용, `20×28dp` 스택, 고정 높이 `30~31dp`)** 및 `"위험 게이지"`와 함께 `1.15x` + 익스플로잇 활성 폭(`~270dp`) 안에서도 1줄 대시보드 트레이로 정돈한다.

---

## 4. 호환성 및 검증 기준

- 서버 코드 및 통신 프로토콜은 수정하지 않으며, 로컬 연습(2~6인), 튜토리얼(3인), 온라인 대국(2~6인), 관전(`SpectatorActivity` 일반/전체 공개) 모든 모드에서 동작해야 한다.
- 튜토리얼(`TutorialScript`)의 모든 코치마크 스포트라이트(`hand`, `handCard`, `seat`, `pickerOption`, `myQuarantine`, `myDanger`, `exploitCard`, `doubtButton`, `passButton`)가 가려지거나 어긋나지 않아야 한다.
- Android JUnit 테스트(`testDebugUnitTest`), `lintDebug`(오류 0), `assembleDebug` 통과 및 AVD `1.0x`/`1.15x`에서 **2인 · 3인(튜토리얼 포함) · 4인 · 5인 · 6인** 전 인원 테이블 캡처 검수를 수행한다.
