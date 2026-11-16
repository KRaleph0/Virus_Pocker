# 014. 인게임 1인칭 원근 테이블탑 공간 통합 · 카드 아트워크 가독성 정렬 · 중앙/HUD 정돈 (블록 10)

| 항목 | 내용 |
|---|---|
| 요청자 | semplicevita |
| 담당자 | semplicevita, KRaleph0 |
| 상태 | 요청 (블록 10 기획 재정비 확정) |
| 작성일 | 2026-11-15 |
| 선행 요청서 | `012-npc-system-and-room-ui.md`, `013-ingame-card-table-visual-overhaul.md` (블록 9 완료) |

---

## 1. 배경 및 재기획 목적

블록 9(`231ae61`)를 통해 인게임의 상대 손패 부채꼴(`OpponentHandFanView`), 미니 카드형 격리소 스택(`QuarantineChips`), 픽셀 카드 뒷면, 2~6인 좌석 규격(`SeatLayout`)이 안정적으로 자리 잡았고, 특히 **원색 카드 가독성과 깔끔한 3단 상대 좌석 카드 구성**은 실플레이 시 한눈에 정보가 들어오는 완성도를 보였습니다.

그러나 블록 10 초안 검수 과정에서 실제 화면을 점검한 결과 다음 두 가지 근본 문제가 확인되어 기획을 전면 재정비합니다:

1. **공간적 위화감 — "나와 상대가 같은 테이블 위에서 치고받는 느낌" 부재 (최우선 과제)**:
   - 기존 `TableMatDrawable`은 `cy = 0.42h, ry = 0.355h`의 대칭 평면 팔각형(`0.065h ~ 0.775h`)으로 잘려 있어, 상단 좌석(`0°/315°/45°`)은 보드 안쪽, 측면 좌석(`270°/90°`)은 좌우 베젤 걸침, **'나'(`myProfile`, `myStatusTray`, `handView`, `exploitSlot`)는 `0.775h` 아래 보드 밖 검은 여백(`#080E16`)**에 따로 떠 있습니다.
   - `centerPanel`은 `@id/center`(`0.42h`)가 아니라 `@id/myArea` 상단에 고정되어 있어(`Bottom_toTopOf="@id/myArea"`), `1.0x` 화면에서는 대기 중 `transferSlot`과 제시 중 대결 독 모두 테이블 정중앙 아레나 링(`0.42h`) 아래쪽으로 처지고 링 위쪽이 텅 비어 드러납니다.
   - 상단 팔각 모따기 모서리는 좌상단 `statusText`와 우상단 `대사`/`설정` 버튼 뒤를 어색하게 가로지릅니다.

2. **블록 10 초안의 과잉 장식으로 인한 '플레이어 카드·좌석 카드' 가독성 저하**:
   - **게임 카드 & 격리소(`CardView`, `QuarantineChips`)**: 3단 검정 박스 프레임(어두운 베이스 + 검정 음각 액자 창 + 하단 검은 리본 + 일러스트를 가리는 `×N` 알약 배지)과 미니 격리소 3단 어둠 분할은 블록 9의 최대 장점이던 **원색 직관성과 큰 타이포 가독성**을 오히려 떨어뜨렸습니다(예: 긴 한글명 `"방화벽업그레이드"` 압박, `×2` 알약의 그림 침범, 칙칙해진 격리소 칩).
   - **상대 좌석 카드(`OpponentView`, `SeatProfileView`)**: 이미 깔끔하던 블록 9 좌석 박스 안에 상단 가로 바 + 중단 구분선 + `tableRow` 둥근 시안 테두리 + `24dp` 초상화 사각 액자(`1dp` 인셋)를 덧씌우면서, 작은 좌석(`126~138dp`) 안에서 활성 `Glow`(`dp(5)`)와 선이 겹쳐 **오히려 시인성과 여백이 나빠졌습니다.**

따라서 재정비된 블록 10은 **"블록 9의 깔끔한 좌석·원색 카드 가독성을 살리면서, 빈 일러스트 보완과 1인칭 원근 테이블 공간 통합만 정확히 해결한다"**는 원칙 아래 아래 5대 축으로 개편합니다.

---

## 2. 수정 대상 파일 목록

| 구분 | 경로 | 작업 요약 |
|---|---|---|
| 테이블 보드 매트 | `client/app/src/main/java/com/viruspoker/game/TableMatDrawable.java` | • 대칭 `0.42h` 팔각형 폐기 → **1인칭 원근 사다리꼴 사이버 포커 테이블**(`0.082h` 북쪽 레일 ~ `0.77h` 내측 펠트 ~ `0.985h` 남쪽 플레이어 전면 레일) 구현<br>• `setArenaCenterY(float)` 추가로 아레나 링·레티클·스포트라이트를 실제 `centerPanel` 중심과 `1px` 오차 없이 일치 |
| 좌석·중앙 지오메트리 | `client/app/src/main/java/com/viruspoker/game/SeatLayout.java`<br>`client/app/src/test/java/com/viruspoker/game/SeatLayoutTest.java` | • `centerPanelTopPx(...)` 순수 계산 헬퍼 추가(`0.44h` 목표 중심 + 상단 좌석/하단 `myArea` 양방향 클램핑)<br>• 6인 상단 대각선(`315°/45°`) 반경 비율 보정(`0.90f`)으로 우상단 버튼 충돌 해소 및 원호 균형 정리<br>• `defaultTopPx`(`46dp`)·`minTopPx`(`26dp`)·`wingCenterY`를 원근 테이블 레일과 정합 |
| 인게임 레이아웃 & 액티비티 | `client/app/src/main/res/layout/activity_game.xml`<br>`client/app/src/main/java/com/viruspoker/game/GameActivity.java` | • `@id/center`(`vertical_bias="0.44"`) · `positionSeats()`에서 `centerPanel` 수직 중앙 정렬 + `TableMatDrawable.setArenaCenterY` 동기화<br>• 대기 중 `transferSlot` 정중앙 정렬(`centerInfoCol` `marginStart="8dp"`), 제시 중 홀로그램 대결 독(`bg_center_clash_dock`) + 바이러스 컬러 `claimBadge` 표시, 응답 차례 `hintText` 중복 대사 제거(알약 테두리 박스 없는 깔끔한 볼드 텍스트 유지, 관전 호환)<br>• `myProfile` 폭·플레이트 경량화, `myStatusTray` 절제된 매트 바 + `myQuarantine` `84dp` 상한(`1.15x` 방어), `statusText` `.mutate()`/`PixelUi.regular`/`maxWidth` 및 `logText` `▶ ` 중복 방지 |
| 카드 렌더러 & 도트 아트 | `client/app/src/main/java/com/viruspoker/game/CardView.java`<br>`client/app/src/main/java/com/viruspoker/game/CardPixelArt.java` *(신설)*<br>`client/app/src/main/java/com/viruspoker/game/GameColors.java`<br>`client/app/src/test/java/com/viruspoker/game/CardPixelArtTest.java` *(신설)* | • **블록 9 원색 바탕 + 큰 타이포(`code`/`×N`/`title`) 복원**(어두운 3단 검정 액자·하단 검정 리본·`×N` 알약 제거, `NO_ESCAPE` `#455A64` 최소 명도 보정·`48×48` 비례 스케일 보정만 적용)<br>• **미구현 바이러스 5종(`BN`, `WC`, `BZ`, `CH`, `NE`) + 익스플로잇 6종(`FQ`~`FW`) 전용 `14×14` 도트 일러스트(`1px` 다크 실루엣 아웃라인 포함)**를 어두운 창 없이 카드 원색 위에 직접 배치해 `ILOVEYOU`/`MEMZ`와 패밀리 룩 통일 |
| 미니 격리소 카드 | `client/app/src/main/java/com/viruspoker/game/QuarantineChips.java` | • 블록 10 초안의 3단 어둠 분할 제거 → **블록 9의 선명한 풀 원색 5:7 미니 카드 스택** 복원(`NO_ESCAPE` `#455A64` 보정 및 3장 적색 경고 유지) |
| 상대 좌석 · 프로필 | `client/app/src/main/java/com/viruspoker/game/OpponentView.java`<br>`client/app/src/main/java/com/viruspoker/ai/game/SeatProfileView.java` | • `OpponentView`의 3중 내부 장식선·`tableRow` 시안 박스 제거 및 `SeatProfileView`의 `24dp` 초상 사각 액자(`portraitBorder`)·`1dp` 축소·부제 다색화 제거 → **블록 9의 깔끔한 고가독성 3단 좌석 카드 복원**<br>• **유지할 실용 보완**: `SeatProfileView` 말풍선 화면 경계 클램핑(`onLayout`) 및 인간 아바타 `◈` 시안 표식 |
| HUD 배경 리소스 | `client/app/src/main/res/drawable/bg_center_clash_dock.xml`<br>`client/app/src/main/res/drawable/bg_hud_pill.xml`<br>`client/app/src/main/res/drawable/bg_my_status_tray.xml`<br>`client/app/src/main/res/drawable/bg_my_profile_plate.xml` | • `bg_center_clash_dock`: 절제된 반투명 중앙 대결 독<br>• `bg_hud_pill`: 상단 `statusText` 전용 저강도 코너 배지 (`hintText`에는 미사용)<br>• `bg_my_status_tray`, `bg_my_profile_plate`: 남쪽 테이블 레일과 자연스럽게 어우러지는 저강도 매트 바/명패 |

---

## 3. 5대 개편 상세 명세

### 3.1 [축 1] 1인칭 원근 사다리꼴 테이블탑 & 나–상대 공유 공간 정립 (`TableMatDrawable`, `SeatLayout`)

화면 위쪽에서 아래쪽으로 갈수록 시야가 넓어지는 **1인칭 사다리꼴(투시) 사이버 테이블**을 그려, 화면 속 모든 참가자와 '나'가 하나의 테이블 가장자리에 둘러앉아 있는 공간감을 완성합니다.

1. **원근 사다리꼴 보드 외곽 & 상단 HUD 영역 분리 (`TableMatDrawable.java`)**:
   - **상단 여백(`0.00h ~ 0.082h`)**: 테이블 바깥 어두운 공간(`#070C13`)으로 분리해 좌상단 `statusText`(`y = 8..28dp`)와 우상단 `btnTalk`/`btnGameSettings`가 팔각 모서리 베젤선과 겹치지 않게 합니다.
   - **북쪽 원근 변 (`farTopY = 0.082h`, `farHalfW = 0.335w`) → 어깨 모따기 (`shoulderY = 0.21h`, `shoulderHalfW = 0.455w`) → 남쪽 끝 (`southY = 0.985h`, `southHalfW = 0.492w`)**:
     - 위에서 아래로 사선으로 넓어지는 사다리꼴 궤적을 그리며, 외곽 메탈 베젤(`#182E40`), 시안 네온 트랙(`0x6426C6DA`), 내측 보조 트랙(`0x3040E0FF`), 모서리 리벳을 둘러 입체 테이블 윤곽을 만듭니다.
2. **내측 사이버 펠트(`0.09h ~ 0.775h`) vs 남쪽 플레이어 전면 레일(`0.775h ~ 0.985h`) 분리**:
   - **내측 펠트(Playing Surface)**: `farTopY + dp(4)`부터 내 상태 트레이 하단·손패 상단 높이(`feltBottomY ≈ h * 0.775f`)까지 `RadialGradient`(`#1A3248 → #102131 → #0A1520`, 중심 `(cx, arenaCenterY)`)로 조명 처리하고, 사다리꼴 내부에만 클리핑해 미세 격자와 원근을 강조하는 내부 사다리꼴 트랙 라인(`0x1826C6DA`)을 그립니다.
   - **남쪽 전면 레일(Player Front Rail / Apron)**: `feltBottomY` 아래(`0.775h ~ 0.985h`)를 끊긴 검은 여백으로 버리지 않고, **어두운 가죽/메탈 톤의 테이블 전면 쿠션 레일(`#0C1824` 바탕 + 상단 `2dp` 하이라이트 림 `#1F3B52` + 은은한 시안 경계선 `0x4026C6DA`)** 로 이어 그립니다.
   - 이로써 내 손패(`handView`)·좌하단 내 명패(`myProfile`)·우하단 익스플로잇(`exploitSlot`)·진행 기록(`logText`)이 모두 **'테이블 남쪽 앞자리 레일' 위에 놓인 물리적 구성**으로 통합됩니다.
3. **좌석–레일 관계 일관화 (`SeatLayout.java`, `GameActivity.java`)**:
   - **상단 좌석 (`0°`, `315°`, `45°`)**: `defaultTopPx = dp(46)`(`1.0x` 기준 `0.112h`), `minTopPx = dp(26)`으로 설정해 북쪽 레일(`0.082h`) 안쪽 테두리에 나란히 기대어 앉은 높이(`~10~15dp` 여유, 말풍선 안전)로 맞춥니다.
   - **6인 대각 좌석 (`315°/45°`) 비율 보정**: `SeatLayout.SPECS`의 6인 `ellipseMultiplier`를 `1.0f → 0.90f`로 조정해 `0°`와의 좌우 간격을 균형 있게 좁히고, 우상단 `btnTalk`/`btnGameSettings`와 북동쪽 어깨 모따기 밖으로 겹치지 않게 합니다.
   - **측면 좌석 (`270°`, `90°`)**: 사다리꼴 측면 변이 `0.21h ~ 0.80h` 구간에서 `±0.455w ~ ±0.483w`까지 넓어지므로, 측면 좌석(`wingCenterY`)이 4·5·6인 모두에서 테이블 측면 레일 안쪽/경계선 위에 자연스럽게 걸쳐 앉게 됩니다.

---

### 3.2 [축 2] 중앙 대결 구역(`centerPanel`)의 테이블 정중앙 정렬 & 중복 안내문 제거

1. **아레나 링과 `centerPanel` 중심 `1px` 동기화 (`activity_game.xml`, `GameActivity.java`, `SeatLayout.java`)**:
   - `@id/center`의 `layout_constraintVertical_bias`를 `0.44`로 설정합니다 (`1.0x` 화면 상단 좌석 바닥 `~131dp`와 `myArea.top ~255dp`의 균형 중심 근방).
   - `activity_game.xml`에서 `centerPanel`을 `@id/myArea` 상단(`Bottom_toTopOf`)에 묶어 두던 제약을 제거하고(`Top_toTopOf="parent"`, 가로 중앙), `GameActivity.positionSeats()`에서 **`SeatLayout.centerPanelTopPx(safeH, centerRatio=0.44f, panelH, minSeatBottom + clearance, myAreaTop - dp(3))`** 를 계산해 `centerPanel`의 `topMargin`을 정확히 배치합니다.
   - 동시에 `tableMat.setArenaCenterY(panelTop + panelH * 0.5f)`를 호출해 `TableMatDrawable`의 **중앙 아레나 링 · 조준 레티클 · 방사형 스포트라이트 중심을 실제 `centerPanel`(`transferSlot`) 정중앙과 1px 오차 없이 일치**시킵니다:
     - `1.0x`: 대기 중 `transferSlot`과 제시 중 대결 독이 아레나 링 정중앙(`~181dp`)에서 한 치도 내려앉지 않고 정확히 겹칩니다.
     - `1.15x` 최악 조건(관전 전체 공개 `2줄 속마음 + 경고` 시 `myArea.top ~ 187dp`): `myAreaTop - dp(3)` 하한 클램프가 작동해 `centerPanel`과 아레나 링이 함께 위쪽으로 몇 dp 자동 이동하며 겹침을 원천 차단합니다.
2. **홀로그램 대결 독 & 바이러스 컬러 주장 배지 (`bg_center_clash_dock.xml`, `GameActivity.renderCenter`)**:
   - `transferSlot`의 `marginEnd="8dp"`를 제거하고 `centerInfoCol`에 `marginStart="8dp"`를 두어, 대기 중(`centerInfoCol` `GONE`) `transferSlot`이 좌측 `4dp` 치우침 없이 정중앙에 서게 합니다.
   - 제시/공개 중에는 `centerPanel`에 절제된 다크 글래스 독(`bg_center_clash_dock`, `#D809131E` 바탕 + `1dp` `#4826C6DA` 보더, 높이 `<= 82dp`)을 켜고, **1줄 송수신(`루크 ▶ 나`) + 2줄 바이러스 컬러 네온 배지(`claimBadge`: `주장 · MZ MEMZ`) + 3줄 `[진짜] [가짜] [넘기기]`** 를 표시합니다.
3. **하단 `hintText` 중복 대사 제거 (깔끔한 텍스트 유지)**:
   - `v.canRespond()`일 때 `"진위를 판정하거나 다른 상대에게 넘기세요"` / `"캡차 적용 · 진짜 또는 가짜로 판정하세요"`만 반환해 중앙 독과 문구 중복을 없앱니다.
   - 단, 블록 10 초안처럼 `hintText`에 외곽선 알약(`bg_hud_pill`)을 씌워 `centerPanel`과 `myStatusTray` 사이에 3단 테두리 박스가 겹치지 않도록 **`hintText`는 테두리 박스 없는 선명한 노란 볼드 텍스트**로 유지합니다(블록 9처럼 시야가 탁 트이고, 관전 모드 `thoughtScroll` `12sp` 2줄 클리핑과도 100% 호환).

---

### 3.3 [축 3] 블록 9 원색 가독성 기반 카드 아트워크 통합 (`CardView`, `CardPixelArt`, `QuarantineChips`)

블록 9에서 이미 검증된 **선명한 카드 원색과 시원한 타이포 가독성**을 온전히 되살리고, 그림이 비어 있던 종목만 기존 `ILOVEYOU`/`MEMZ`와 같은 도트 화풍으로 메웁니다.

1. **`CardView.java` 과잉 프레임 제거 & 원색/타이포 복원**:
   - 블록 10 초안의 어두운 베이스(`0.72f`), 상단 헤더 분할 바, 검정 음각 액자 창, 하단 검은 리본 배너, 그림 위 `×N` 알약 배지를 **모두 제거**합니다.
   - **블록 9 원색 바탕 & 레이아웃 복원**:
     - 카드 전체 면을 선명한 바이러스/익스플로잇 고유 원색(`GameColors.cardFaceColor(...)` — `NO_ESCAPE`만 어두운 테이블 위 가독성을 위해 `#455A64`로 최소 보정; 익스플로잇도 원색 명도를 `darker(exploit.color, 0.82f)` 수준으로 밝게 유지)으로 채웁니다.
     - 좌측 상단에 `code`(`rect.width() * 0.30f`)와 바로 그 아래 `×N`(`rect.width() * 0.22f`)을 배치해 부채꼴 손패에서 겹쳐도 숫자가 명확히 보이고 **중앙 아트워크를 절대 가리지 않게** 합니다.
     - 하단 카드 이름(`shortName` 또는 `exploit.displayName`)은 리본 안에 가두지 않고 블록 9의 큼직한 비율(`rect.width() * 0.22f` / `0.20f`, 너비 초과 시 자동 축소) + 가독 그림자(`shadowLayer`)로 그려 `"WannaCry"`·`"방화벽업그레이드"` 같은 긴 이름도 시원하게 읽히게 합니다.
   - **전 종목 픽셀 아트워크 자연 이식**:
     - `ILOVEYOU`·`MEMZ`(`48×48` 도트 PNG): 카드 폭·액자 여백에 맞춘 유연 정수배/비례 크기(`Math.min(ART_SIZE * Math.max(1, (int)(rect.width()*0.82f/ART_SIZE)), ...)` 또는 `44dp` 이상 선명 맞춤)로 `centerY = rect.top + rect.height() * 0.46f`에 선명하게 배치합니다.
     - **`You Are An Idiot`(`137×100` PNG)**: 기존 밝은 노랑 바탕(`#FBC02D`)과 문구 중심(`0.62f`) 구성을 그대로 유지합니다.
     - **PNG가 없는 바이러스 5종(`BN`, `WC`, `BZ`, `CH`, `NE`) & 익스플로잇 6종(`FQ`~`FW`)**: 신설 `CardPixelArt`의 `14×14` 도트 일러스트를 검은 액자 박스 없이 **원색 카드 바탕 중앙(`centerX = rect.centerX()`, `centerY = rect.top + rect.height() * 0.47f`)에 직접 렌더링**합니다.
     - 각 `14×14` 엠블럼은 외곽 테두리 셀에 **`1px` 다크 실루엣 아웃라인(`#0D141C`)** 을 포함하도록 설계해, `WANNACRY` 빨강·`BONZI` 파랑 같은 원색 바탕 위에서도 `ILOVEYOU` 편지봉투/`MEMZ` 모니터처럼 칼같이 선명한 도트 아트로 어우러집니다 (`CardPixelArtTest`로 `14×14` 크기·비공백 셀·전 종목 커버리지·다크 외곽선 무결성 검증).
2. **`QuarantineChips.java` (`MiniQuarantineCardView`) 블록 9 원색 복원**:
   - 작은 `15×21dp` / `20×28dp` 미니 카드 내부의 상단 헤더 띠·어두운 중간(`0.72f`)·하단 검은 배너를 제거하고, **블록 9의 선명한 풀 원색 미니 카드 + 우하단 스택 두께 + `3장` 적색 경고 테두리**로 복원합니다(`NO_ESCAPE` `#455A64` 최소 보정만 공유).

---

### 3.4 [축 4] 상대 좌석 카드(`OpponentView`, `SeatProfileView`) 블록 9 고가독성 복원

1. **과잉 내부 장식 제거 (`OpponentView.java`, `SeatProfileView.java`)**:
   - `OpponentView.onDraw()`에서 좌석 박스 내부에 추가했던 상단 가로 포인트 바, `tableRow` 상단 가로 구분선, `tableRow` 둥근 시안 음각 테두리 박스를 **전부 제거**해 `Glow`(`dp(5)`)와의 테두리 충돌과 내부 답답함을 없앱니다.
   - `SeatProfileView`에서 `24dp` 도트 초상화에 덧씌웠던 사각 픽셀 액자(`portraitBorder`)·`1dp` 인셋 패딩과 `subtitle` 다색 파스텔화를 **제거**하여, 블록 9처럼 `24dp` 도트 초상 전체 면적과 흰 이름 + 고대비 `#B0BEC5` 부제가 깔끔하게 읽히도록 복원합니다.
2. **유지할 최소 실용 개선 (`SeatProfileView.java`)**:
   - **말풍선 화면 경계 클램핑 (`onLayout`)**: `1.15x` 5~6인전에서 좌우/대각 좌석 말풍선이 `safeArea` 화면 바깥으로 잘리지 않게 안쪽으로 당겨주는 보정은 유지합니다.
   - **인간 플레이어 아바타 시안 심볼화**: 단조로운 노란 점 `●` 대신 깔끔한 시안 사이버 심볼 **`◈`**(`U+25C8`, `#4FC3F7`, 폰트 공통 지원 검증 완료)를 과한 사각 박스 보더 없이 깔끔하게 표시합니다.

---

### 3.5 [축 5] 하단 '내 자리' & 코너 HUD 박스 피로도 완화

블록 10 초안의 과한 테두리 캡슐 남발을 줄여 테이블 남쪽 레일과 자연스럽게 통합합니다.

1. **좌하단 내 명패 (`@+id/myProfile`)**:
   - `156dp` → **`144dp`** 로 약간 슬림하게 줄여 중앙 `handView` 가용 폭(`1.15x` 익스플로잇 동시 표시)에 `+12dp` 여유를 보태고, 두꺼운 테두리 박스 대신 은은한 저강도 남쪽 좌석 명패(`bg_my_profile_plate`: `#8808121B` 바탕 + `1dp` `#2E4E68` 헤어라인 테두리, 상하 패딩 `2dp`)로 남쪽 레일 위 좌석 감각을 줍니다.
2. **하단 중앙 내 상태 트레이 (`@+id/myStatusTray`)**:
   - `myArea` 좌우 `4dp`, `myQuarantine` `maxRowWidthDp = 84` 상한(`1.15x` + 8종 동시 표시 오버플로 방어)은 유지하되, 배경(`bg_my_status_tray`)을 짙은 검정 박스 대신 내측 펠트 남쪽 경계 위에서 떠 보이지 않는 반투명 매트 트레이(`#B808131E` + `1dp` `#3826C6DA`)로 정돈합니다.
3. **좌상단 턴 배지(`statusText`) & 우하단 진행 기록(`logText`)**:
   - `statusText`는 북쪽 테이블 레일 위(`0.082h` 바깥)에서 `bg_hud_pill.xml`(`.mutate()`로 내 차례 `GameColors.TURN` 강조 + 비차례 `PixelUi.regular` + `singleLine`·`maxWidth` + `"◈ 턴 ..."` 접두)을 유지해 헤더 뱃지로 정돈합니다.
   - `logText`는 `"▶ "`가 이미 포함된 이벤트 문자열 중복 접두를 방지합니다.

---

## 4. 지오메트리 · 호환성 검증 예산 (`1.0x` & `1.15x`)

1. **세로 축 검증 (`1.0x: safeH=411.4dp`, `1.15x: safeH=357.7dp`)**:
   - **상단 HUD (`0 ~ 28dp`)**: `farTopY = 0.082h` (`1.0x` `33.7dp`, `1.15x` `29.3dp`) → `statusText`가 북쪽 레일 베젤과 겹치지 않습니다.
   - **상단 좌석 (`0°/315°/45°`)**: `1.0x` `top=46dp` → `46..131dp`, `1.15x` 클램프 `top>=26dp` → `26..111dp`. 북쪽 레일 안쪽에서 말풍선(`~18~26dp`)과 공존합니다.
   - **중앙 아레나 & `centerPanel` (`80~82dp` 높이)**: `1.0x` 목표 `0.44h`(`181dp`, `140..222dp`) → 상단 좌석 하단(`131dp`)과 `myArea.top`(`255dp`) 모두 `>= 9~33dp` 여유; `1.15x` 정상 `157dp`(`117..197dp`) 및 관전 최악(`myArea.top=187dp`) 시 클램프 `102..184dp`로 아레나 링과 동심 정렬을 유지한 채 `>= 3dp` 간격을 확보합니다.
   - **남쪽 테이블 앞 레일 (`0.775h ~ 0.985h`)**: `1.0x` `319..405dp`, `1.15x` `277..352dp` → 내 `handView`, `myProfile`, `exploitSlot`이 모두 테이블 앞 레일 위에 안착합니다.
2. **기존 테스트 & 게임 흐름 호환성**:
   - `SeatLayoutTest`의 인원수별 스펙 불변식·타원 축·비충돌 테스트 + 신규 `centerPanelTopPx` 단위 테스트 통과.
   - `CardPixelArtTest`의 `14×14` 그리드·비공백·외곽 실루엣·전 종목 커버리지 검증.
   - `TutorialScript.Host` 스포트라이트 뷰 ID 및 `TableFx` 앵커(`handAnchor`, `quarantineAnchor`, `transferSlot` 0px 정중앙) 100% 보존.
   - `SpectatorActivity` 관전 `thoughtScroll` 2줄 클리핑 및 전체 공개/일반 비공개 경계 100% 보존.

---

## 5. 완료 확인 기준 (Acceptance Criteria)

1. **테이블 공간감 & 중심축 일치 검수**: `1.0x`/`1.15x` 전 인원(2~6인)에서 북쪽·측면 상대와 남쪽 내 영역(`handView`, `myProfile`, `myStatusTray`, `exploitSlot`)이 하나의 1인칭 원근 사다리꼴 테이블 위에 둘러앉은 구도로 자연스럽게 통합되고, 대기 `transferSlot`과 제시/공개 `centerPanel`이 테이블 아레나 링·레티클 정중앙과 정확히 일치할 것. 상단 HUD(`statusText`, `btnTalk`, `btnGameSettings`)와 북쪽 베젤선 간 어색한 관통이 없을 것.
2. **카드 & 좌석 가독성 복원 + 전 종목 도트 아트 검수**: `CardView`와 `QuarantineChips`가 블록 9의 선명한 풀 원색·큰 타이포·비중첩 좌상단 `×N` 가독성을 회복하고, `BN`/`WC`/`BZ`/`CH`/`NE` 5종과 익스플로잇 6종에 `1px` 다크 아웃라인이 들어간 `14×14` 도트 일러스트가 원색 바탕 위에 이질감 없이 표시될 것. `OpponentView`/`SeatProfileView`는 과한 내부 선·음각 박스·초상 액자 없이 블록 9 수준의 깔끔한 고가독성을 유지하면서 말풍선 경계 클램프·인간 `◈` 표식을 유지할 것.
3. **중앙/코너 HUD 정돈 & 전 조건 무충돌 검수**: `centerPanel` 대결 독 + `claimBadge`, 비중복 `hintText`(박스 테두리 없음), 경량 `myProfile`/`myStatusTray`/`statusText`가 `1.0x`/`1.15x` 2~6인·익스플로잇 8종·튜토리얼·관전 전체/일반 모드에서 잘림/겹침 없이 동작하며 서버 292개 + Android JUnit + `lintDebug`(오류 0) 통과 및 실화면 캡처 검증을 완료할 것.
