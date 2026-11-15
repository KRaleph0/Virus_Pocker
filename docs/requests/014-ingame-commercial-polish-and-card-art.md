# 014. 인게임 전체 화면 상용 카드게임급 아트워크 · 테이블 보드 · 중앙 대결 스테이지 · HUD 콘솔 전면 폴리싱 (블록 10)

| 항목 | 내용 |
|---|---|
| 요청자 | semplicevita |
| 담당자 | semplicevita, KRaleph0 |
| 상태 | 요청 (블록 10 구현 명세 확정) |
| 작성일 | 2026-11-15 |
| 선행 요청서 | `012-npc-system-and-room-ui.md`, `013-ingame-card-table-visual-overhaul.md` (블록 9 완료) |

---

## 1. 배경 및 목적

블록 9(`231ae61`)를 통해 상대방 좌석 내부의 미니 손패 부채꼴(`OpponentHandFanView`), 격리소 5:7 미니 카드 스택(`QuarantineChips`), 픽셀 사이버 카드 뒷면(`CardView.drawCyberBack`), 그리고 2~6인 적응형 배치(`SeatLayout`)가 완성되었습니다.

그러나 실제 플레이어 시선에서 **인게임 화면 전체의 거시적 인상(Macro Visual Impression)**을 점검한 결과, 여전히 다음 5가지 영역에서 "초기 프로토타입 틀"이 남아 있어 상용 모바일 카드 게임(하스스톤, 발라트로, 마블 스냅, 모바일 홀덤 등)과 같은 시각적 밀도와 완성도를 주지 못하고 있습니다:

1. **내 손패·중앙·익스플로잇 카드 앞면의 미완성 인상 (`CardView.java`)**:
   - 기본 바이러스 8종 중 3종(`ILOVEYOU`, `MEMZ`, `You Are An Idiot`)만 도트 일러스트가 있고, 나머지 **5종(`BN 익사한 벤`, `WC WannaCry`, `BZ BonziBuddy`, `CH CIH`, `NE No Escape`)과 익스플로잇 6종(`FQ`, `CP`, `HF`, `SR`, `P2`, `FW`)은 그림도 내부 액자 틀도 없는 단색 사각형 + 텍스트**로만 그려져 있어 손패의 절반 이상이 '임시 색종이 카드'처럼 보입니다.
2. **테이블 보드판(`TableMatDrawable.java`)의 지나치게 낮은 대비**:
   - 선 불투명도가 낮고 외곽 레일과 안쪽 보드 상판의 명암·조명 차이가 거의 없어, 눈으로 볼 때 게임판(Tabletop)이 느껴지지 않고 어두운 공간에 상자들이 떠 있는 것처럼 보입니다.
3. **중앙 대결 구역(`centerPanel`)의 평면 텍스트 나열 및 하단 안내문(`hintText`) 중복**:
   - 화면 정중앙의 가장 중요한 대결 구역이 아무런 스테이지 독(Dock) 없이 흰색 기본 텍스트(`루크 → 나 \n "MEMZ"`)와 버튼만 나열되어 있으며, 바로 아래 `hintText`에서 `루크: "이건 MEMZ야" — 진짜 / 가짜 / 넘기기`라고 **동일한 내용을 두 번 중복 출력**(게다가 `1.15x`에서는 말줄임 `…` 발생)하고 있습니다.
4. **상대방 좌석(`OpponentView`, `SeatProfileView`)의 천편일률적인 어두운 프레임 인상**:
   - 모든 상대 좌석이 동일한 기본 픽셀 좌석 프레임(`pixel_seat_frame*`) 안의 단조로운 어두운 바탕에 무테두리 `24dp` 초상화로만 그려져 있어 NPC별 고유 컬러 개성이 드러나지 않고, 상단 프로필과 중단 카드 구역(`[손패 팬 | 격리소]`) 사이의 입체적 층위가 없습니다.
5. **하단 '내 영역(Player Cockpit)' 및 상하단 모서리 HUD의 쌩글자 방치**:
   - 좌상단 `턴 15 · 루크 차례`(`statusText`), 좌하단 `● 나`(`myProfile`), 중앙 하단 `손패 5 · 방2 [격리소] 위험 [===]`(`myArea` 대시보드 줄)가 아무런 HUD 캡슐이나 콘솔 플레이트 없이 배경 위에 쌩글자로 떠 있어 화면 전체의 마감 완성도를 떨어뜨립니다.

본 요청서는 기존 게임 규칙·2~6인 좌석 외곽 치수(`SeatLayout.SPECS`)·튜토리얼(`TutorialScript`)·관전(`SpectatorActivity`) 계약을 **100% 그대로 보존**하면서, 위 5대 영역을 상용 모바일 카드 게임 수준으로 전면 폴리싱하는 상세 명세입니다.

---

## 2. 수정 대상 파일 목록

| 구분 | 경로 | 작업 요약 |
|---|---|---|
| 카드 렌더러 | `client/app/src/main/java/com/viruspoker/game/CardView.java` | • **전 카드 앞면 3단 TCG 내부 레이아웃**(상단 코드 헤더 + 중앙 음각 아트 액자 창·좌상단 `×N` 배지 + 하단 다크 리본 타이틀 배너) 적용 (`!pixel` 분기 `inner` 초기화·`ID` 노랑 대비·`NE` 밝은 슬레이트 보정 포함)<br>• **미구현 바이러스 5종(`BN`, `WC`, `BZ`, `CH`, `NE`) + 익스플로잇 6종(`FQ`, `CP`, `HF`, `SR`, `P2`, `FW`) 전용 고밀도 픽셀 엠블럼 아트워크(`CardPixelArt`)** 렌더러 통합 |
| 카드 픽셀 아트 헬퍼 | `client/app/src/main/java/com/viruspoker/game/CardPixelArt.java` *(신설)*<br>`client/app/src/test/java/com/viruspoker/game/CardPixelArtTest.java` *(신설)* | • 외부 PNG가 없는 바이러스 5종 및 익스플로잇 6종의 `14×14` 정수 도트 그리드 데이터·멀티컬러 픽셀 엠블럼 렌더러 분리 (`Canvas`/`Paint` 스텁 JVM에서도 `CardPixelArtTest`로 전 종목 그리드 무결성 검증 가능) |
| 테이블 보드 매트 | `client/app/src/main/java/com/viruspoker/game/TableMatDrawable.java` | • **외곽 메탈 레일(`#080E16`) vs 내부 팔각 보드 상판(`RadialGradient` 중앙 스포트라이트 `#1D364D → #122334 → #0B1622`)** 명암 분리 (`cy = h * 0.42f` 유지)<br>• 입체 이중 베젤 레일 + 8꼭짓점 네온 리벳 + 중앙 대결 아레나 링(`drawArenaRing`) 강화 |
| 상대/내 프로필 뷰 | `client/app/src/main/java/com/viruspoker/ai/game/SeatProfileView.java` | • NPC 초상(`24dp`)에 **NPC 고유 `accentColor` 픽셀 액자 테두리(`#0E1924` 바탕 + `dp(1)` 인셋/`foreground` 네온 보더로 `32×32` 도트 면적 보존)** 적용<br>• 인간 플레이어(`ai == null`) 아바타(`24dp`)도 단순 노란 점(`●`) 대신 **사이버 오퍼레이터 배지 프레임(`#0E2233` 바탕 + `#4FC3F7` 시안 보더 + `◈` 픽셀 심볼)** 적용<br>• 부제(`subtitle`, 성향 라벨)에 NPC 테마 컬러 파스텔 톤 반영 |
| 상대 좌석 뷰 | `client/app/src/main/java/com/viruspoker/game/OpponentView.java` | • **0px 레이아웃 오버헤드 2단 입체 스테이션화**: `setWillNotDraw(false)` + `onDraw`에서 `PixelUi.seat` 프레임·`Glow`(`dp(5)` 전경 테두리)와 겹치지 않게 상단 포인트 라인·`tableRow` 상단 테마 구분선 및 **음각 카드 홈(Recessed Card Bay `#B8060D14` + `#4426C6DA` 인셋 보더)** 렌더링<br>• `bindProfile` 시 NPC `accentColor`를 좌석 포인트 컬러로 연동 |
| 격리소 미니 카드 | `client/app/src/main/java/com/viruspoker/game/QuarantineChips.java` | • `MiniQuarantineCardView`에도 미니 상단 헤더 밴드 + 하단 다크 배너 톤을 가미해 본 카드(`CardView`)와 디자인 패밀리 룩 통일 (`3장` 적색 경고 테두리·코너 도트 유지) |
| 인게임 레이아웃 & 액티비티 | `client/app/src/main/res/layout/activity_game.xml`<br>`client/app/src/main/java/com/viruspoker/game/GameActivity.java` | • **중앙 홀로그램 대결 독(`centerPanel`)**: 제시/공개 중 `bg_center_clash_dock` 표시(높이 `<= 78~82dp` 보존), 대기 중에는 `centerInfoCol`만 `GONE`으로 접고 `@+id/transferSlot`은 `VISIBLE` + 정중앙(`marginStart` 이동으로 4dp 치우침 해소) 유지<br>• **바이러스 컬러 주장 배지(`claimBadge`)**: 평문 대신 **`주장 · MZ MEMZ`** 바이러스 고유 색상 네온 캡슐 배지 렌더링<br>• **하단 `hintText` 중복 제거 및 `13sp` 캡슐화**: 응답 차례 전술 안내문(`bg_hud_pill` 패딩 제외 · 관전 모드 초기화 포함)<br>• **상하단 4대 코너 HUD 마감**: 좌상단 `statusText`(`.mutate()` + `maxWidth` + `PixelUi.regular`), 좌하단 `myProfile`, 하단 중앙 `myStatusTray`(`1.15x` 폭 보정), 우하단 `logText`(`▶ ` 중복 방지) 적용 |
| HUD 배경 리소스 | `client/app/src/main/res/drawable/bg_center_clash_dock.xml` *(신설)*<br>`client/app/src/main/res/drawable/bg_hud_pill.xml` *(신설)*<br>`client/app/src/main/res/drawable/bg_my_status_tray.xml` *(신설)*<br>`client/app/src/main/res/drawable/bg_my_profile_plate.xml` *(신설)* | • 중앙 대결 독, 상·하단 HUD 캡슐(내부 `<padding>` 미포함), 하단 내 격리소 대시보드 트레이, 좌하단 내 프로필 플레이트용 픽셀/사이버 HUD Drawable |

---

## 3. 5대 시각 개편 상세 명세

### 3.1 [축 1] 전 카드 앞면의 '3단 TCG 내부 프레임화' + 전 종목 픽셀 아트워크 완성 (`CardView.java`, `CardPixelArt.java`)

#### ① 3단 TCG 카드 앞면 레이아웃 (`CardView.onDraw` & `drawExploit`)
기존에는 `inner` 사각형 전체를 `card.virus.color` 단색 하나로만 칠했으나, 이제 모든 앞면 카드(기본 바이러스 8종 + 익스플로잇 6종)를 **실물 TCG 카드의 3단 내부 구조**로 그립니다 (좌측 상단 모서리 `code`와 `×count`는 부채꼴 손패에서 오른쪽 카드에 가려지지 않도록 반드시 **좌측 영역**에 유지합니다):

1. **카드 베이스 바탕 (`inner`) 및 밝기 보간 헬퍼 (`blend`)**:
   - 픽셀 팩이 없는 빌드(`!pixel`)에서도 `inner`를 `rect` 기준 `dp(1.5f)` 인셋으로 반드시 초기화합니다.
   - `CardView`에는 현재 `darker()`만 있으므로 흰색 방향 선형 보간 헬퍼(`lighter(color, ratio) = blend(color, 0xFFFFFFFF, ratio)`)를 추가합니다 (`NO_ESCAPE` `#37474F`처럼 저명도 슬레이트 카드도 상단 헤더·테두리 구분이 선명하도록 최소 명도 보정 `#546E7A` / 네온 테두리 `#90A4AE` 적용).
   - 단색 원색 대신 깊이감 있는 어두운 톤(`darker(face, 0.72f)`)으로 베이스를 채웁니다.
   - **예외 (`YOU_ARE_AN_IDIOT`, `ID`, `#FBC02D`)**: 노란 바탕 위에 검정 글씨(`"you are an idiot!"`) + 스마일 도트가 그려지므로, 어두운 황토색(`0.72f`)으로 낮추지 않고 **밝은 원색 바탕(`darker(face, 0.94f)`)을 보존**합니다.
2. **상단 헤더 밴드 (Top Header Strip — `inner.top` ~ `inner.top + inner.height() * 0.24f`)**:
   - 선명한 원색 `face`(`card.virus.color` 또는 `exploit.color`; `NO_ESCAPE`는 보정 슬레이트 `#546E7A`)로 상단 헤더 바를 채우고, 하단 경계에 `1dp` 다크 구분선(`0xAA060D14`)과 밝은 하이라이트 선(`0x44FFFFFF`)을 긋습니다.
   - 좌측 상단(`rect.left + rect.width() * 0.10f`)에 `code`(`LV`, `MZ`, `BN`, `ID`, `WC`, `BZ`, `CH`, `NE` 또는 `FQ`~`FW`)를 **`rect.width() * 0.24f`** 크기로 헤더 밴드 세로 중앙에 맞춰 굵게 표시합니다 (`ID`는 검정 텍스트 `card.virus.textColor()`, 익스플로잇은 우상단에 작은 `"EX"` 태그 병기).
3. **중앙 음각 일러스트 액자 창 (Center Art Window — `inner.height()`의 `25% ~ 76%` 구간, 좌우 여백 `inner.width() * 0.055f`)**:
   - 단, **`YOU_ARE_AN_IDIOT`(`card_art_idiot.png`, `137×100`)**: 문구 자체가 하단 이름 자리까지 차지하므로 불투명 다크 액자 창(`0.28f`)과 하단 다크 리본을 생략하고, 기존 비율(`0.62f` 중심)을 유지한 채 은은한 내부 테두리(`0x558D6E00`)와 하단 악센트 라인만 두어 검은 텍스트 대비를 보존합니다.
   - 그 외 7종 바이러스와 6종 익스플로잇은 중앙 액자 창(`windowRect`) 내부를 어두운 사이버 슬레이트(`darker(face, 0.28f)`, `NO_ESCAPE`는 `#161E24`)로 채우고, `1dp` 액자 테두리(`lighter(face, 0.35f)` 알파 `0x99`)와 네 모서리 도트 장식을 그린 뒤 그 안에 아트워크를 렌더링합니다:
     - `ILOVEYOU`, `MEMZ` (`48×48` 픽셀아트): 3겹 묶음(`44dp`)이나 `ClaimPickerView`(`52×72dp`)에서 `windowRect` 폭/높이가 `96px` 미만으로 내려갈 때 정수 나눗셈 클램프로 `48px(1x)` 반토막 축소가 발생하지 않도록, **`size = Math.round(Math.min(win.width(), win.height()) * 0.88f)`** 비례 맞춤 + `FilterBitmap=false`/`AntiAlias=false`로 중앙 정렬 렌더링합니다.
     - **PNG가 없는 5종 바이러스(`BEN_DROWNED`, `WANNACRY`, `BONZI_BUDDY`, `CIH`, `NO_ESCAPE`)**: 신설 `CardPixelArt.drawVirusEmblem(canvas, paint, windowRect, virus)`를 호출하여 아래 **②항의 `14×14` 멀티컬러 픽셀 엠블럼**을 선명한 도트 블록으로 그립니다.
     - **익스플로잇 6종(`FORCE_QUIT` ~ `FIREWALL`)**: 기존 회색 `"EX"` 글자만 찍던 것을 폐기하고, 신설 `CardPixelArt.drawExploitEmblem(canvas, paint, windowRect, exploit)`를 호출하여 **③항의 익스플로잇 전용 픽셀 해킹 아이콘**을 중앙 액자에 그립니다.
   - **`count > 1` 장수 알약 배지 (`×N`) 배치**: 기존 `0.30f` 코드 아래에 `×N`을 두면 `windowRect` 상단과 엠블럼 윗부분을 가립니다(`01_tut_3p_1x.png` 참고). 따라서 `count > 1`일 때는 손패 부채꼴에서 가려지지 않는 **`windowRect` 좌상단 모서리 안쪽 여백(`win.left + dp(1.5f), win.top + dp(1.5f)`)** 에 콤팩트한 반투명 알약 배지(`0xCC07101A` 채움, `0x88FFFFFF` 테두리, `textSize = rect.width() * 0.17f`, 패딩 좌우 `dp(2.5f)`·상하 `dp(1f)`)를 그려 상단 코드 및 중앙 엠블럼(`windowRect` 내 `80~84%` 영역)과 겹치지 않게 표시합니다.
4. **하단 이름 리본 배너 (Bottom Nameplate Ribbon — `inner.bottom - inner.height() * 0.23f` ~ `inner.bottom`, `ID` 제외)**:
   - 카드 하단 `23%` 영역에 어두운 리본 배너(`0xCC08111C`)와 상단 `1dp` 네온 구분선(`lighter(face, 0.30f)`)을 그리고, 배너 정중앙에 `virus.shortName`(또는 `exploit.displayName`)을 고대비 흰색(`0xFFFFFFFF`)으로 **`ribbonRect.centerY() - (ascent + descent) * 0.5f`** 수직 중앙 정렬로 또렷하게 출력합니다.

#### ② 미구현 바이러스 5종 전용 픽셀 엠블럼 명세 (`CardPixelArt.drawVirusEmblem`)
각 엠블럼은 중앙 액자 창(`windowRect`) 안에 `14×14` 정수 픽셀 그리드(`cell = Math.max(1f, Math.floor(Math.min(w, h) * 0.84f / 14f))`)로 렌더링하여 기존 `48×48` 도트와 이질감 없이 어우러지게 합니다. `CardPixelArt`는 렌더링 로직과 순수 Java `14×14` 도트 그리드/팔레트 정의(`gridFor(Virus)`, `gridFor(Exploit)`)를 분리·공개하여 `CardPixelArtTest`가 `Canvas`/`Bitmap` 스텁 환경의 JVM에서도 `14×14` 크기·비공백 픽셀 수·전 종목 커버리지를 결정론적으로 검증할 수 있게 합니다:

| 바이러스 (`Virus`) | 픽셀 엠블럼 콘셉트 | 주요 도트 컬러 구성 |
|---|---|---|
| `WANNACRY` (`WC`, `#D32F2F`) | **랜섬웨어 자물쇠 & 해골 키홀 (Ransom Padlock)** | 은백색 자물쇠 고리(`#ECEFF1`), 골드/앰버 몸통(`#FFD54F` / `#FFB300`), 중앙 다크 해골 열쇠구멍(`#1A0909`), 좌우 적색 경고 스트라이프(`#FF5252`) |
| `BEN_DROWNED` (`BN`, `#00897B`) | **저주받은 글리치 가면 & 붉은 눈 (Glitch Cursed Mask)** | 다크 틸 후드 실루엣(`#061B18`), 청록 외곽 글리치(`#26A69A` / `#80CBC4`), 좌우 대칭 붉은 안광(`#FF1744`)과 노란 동공(`#FFEE58`), 하단 기괴한 미소 도트 |
| `BONZI_BUDDY` (`BZ`, `#1E88E5`) | **보라색 트로이 마스코트 & 사이버 선글라스 (Trojan Mascot)** | 퍼플 고릴라/봇 헤드(`#9C27B0` / `#CE93D8`), 네온 시안 바이저 선글라스(`#00E5FF` / `#E0F7FA`), 익살스러운 화이트/골드 입매(`#FFFFFF`) |
| `CIH` (`CH`, `#F57C00`) | **체르노빌 방사능 코어 칩셋 (Bio-Radiation Microchip)** | 사방 금속 IC 핀(`#B0BEC5`), 다크 해저드 칩 본체(`#1C1208`), 네온 옐로우·오렌지 3엽 방사능 마크(`#FFEA00` / `#FF9100`), 중앙 적색 코어(`#FF1744`) |
| `NO_ESCAPE` (`NE`, `#37474F`) | **페이탈 에러 픽셀 해골 (Fatal Skull & Cross-Glitch)** | 아이스 화이트 픽셀 두개골(`#ECEFF1` / `#B0BEC5`), 붉게 빛나는 눈구멍(`#FF5252`), 하단 X자 크로스 본/에러 바(`#FF8A80`) |

#### ③ 익스플로잇 6종 전용 픽셀 엠블럼 명세 (`CardPixelArt.drawExploitEmblem`)
- `FORCE_QUIT` (`FQ`, `#EF5350`): 네온 레드 전원 차단 심볼(`⏻`) + 번개 스파크 도트
- `CAPTCHA` (`CP`, `#26A69A`): 시안 보안 그리드 + 중앙 로봇 스캔 아이(Eye) 도트
- `HOTFIX` (`HF`, `#FFA726`): 앰버 화염 렌치 / 패치 이동 화살표(`↗`) 도트
- `SYSTEM_RESTORE` (`SR`, `#42A5F5`): 사이버 블루 순환 복구 화살표 + 중앙 코어 십자(`+`) 도트
- `P2P_SHARE` (`P2`, `#AB47BC`): 퍼플 3노드 네트워크 허브 + 양방향 교차 링크 도트
- `FIREWALL` (`FW`, `#66BB6A`): 에메랄드 이지스 방패(Shield) + 중앙 성벽 격자 도트

---

### 3.2 [축 2] 테이블 보드 매트(`TableMatDrawable.java`)의 상용 보드판 입체화

기존의 흐릿한 단색 배경을 **외곽 좌석 레일(Outer Rail)과 안쪽 게임 보드(Inner Tabletop Arena)가 명확히 구분되는 입체 사이버 테이블**로 개편합니다 (`safeArea`의 배경 `Drawable`로 작동하므로 `ConstraintSet`과 100% 호환):

1. **외곽 메탈 레일 바탕 (Outer Rail)**:
   - 화면 바깥쪽(상대 좌석들과 내 하단 HUD가 놓이는 테두리 구역)은 깊이감 있는 다크 네이비 메탈(`#080E16`)로 칠합니다.
2. **내부 팔각 보드 상판 + 방사형 스포트라이트 (`outerOct`, 중심 `cx = w * 0.5f, cy = h * 0.42f` — `@id/center`의 `vertical_bias="0.42"` 일치, 반경 `rx = w * 0.435f, ry = h * 0.355f`)**:
   - 안쪽 팔각형 보드 상판 내부에 **`RadialGradient` 스포트라이트 조명**을 채웁니다:
     - 중심부(`0.0f`): `#1D364D` (은은하게 조명 받은 사이버 틸 보드면)
     - 중간부(`0.62f`): `#122334` (차분한 전술 슬레이트 블루)
     - 외곽부(`1.0f`): `#0B1622` (레일 경계 비네팅)
   - 팔각형 내부에만 클리핑(`canvas.save(); canvas.clipPath(outerOct);`)하여 `22dp` 간격의 정밀 그리드(`0x1826C6DA`)와 대각선 코너 해칭을 그립니다.
3. **두꺼운 이중 베젤 레일 & 8꼭짓점 리벳**:
   - `outerOct`를 따라 두께 `4dp`의 다크 메탈 몰딩(`0xFF1A3144`)과 두께 `1.6dp`의 네온 시안 외곽 트랙(`0x7826C6DA`), 그리고 안쪽 `5dp` 간격의 보조 트랙(`0x3840E0FF`)을 그립니다.
   - 팔각형의 8개 꼭짓점마다 `3dp × 3dp` 크기의 시안 네온 리벳 도트(`0xAA40E0FF`)를 찍어 하드웨어 보드판의 디테일을 살립니다.
4. **중앙 대결 아레나 링 (`drawArenaRing`)**:
   - `(cx, cy)` 주변에 중앙 대결 구역(`centerPanel`)을 감싸는 가로형 팔각/타원 아레나 링(`rx = 168dp, ry = 50dp`, 선 색상 `0x3240E0FF`)과 좌우 조준 브래킷(`[  ]`)을 그려 중앙 스테이지의 존재감을 완성합니다.

---

### 3.3 [축 3] 상대방 좌석(`OpponentView`, `SeatProfileView`)의 2단 입체 캐릭터 스테이션 개편

`SeatLayout.SPECS`의 좌석 폭(`172dp` ~ `126dp`)과 세로 높이를 **단 1px도 늘리지 않으면서**, 단조로운 상대 좌석 박스를 **NPC 테마 컬러가 살아 있는 2단 입체 스테이션**으로 탈바꿈시킵니다.

1. **`SeatProfileView` 아바타 액자 프레임 및 테마 컬러 연동 (`SeatProfileView.java`)**:
   - `portrait`(`24dp × 24dp`)와 `avatar`(`24dp × 24dp`)에 픽셀 액자 프레임(바탕 `#0E1924`, 반경 `4dp`, 테두리 `1.25dp`)을 입힙니다:
     - **NPC 좌석 (`ai != null`)**: 테두리 색상을 `npc.accentColor`(사이퍼 `#CE93D8`, 레이븐 `#EF5350`, 루크 `#4FC3F7`, 바이트 `#FFD54F`, 제트 `#69F0AE`, 모카 `#FF8A65`)로 설정합니다. 이때 `portrait` 내부 패딩을 `1.5dp`까지 키워 `32×32px` 도트가 `21dp`로 찌그러지지 않도록, **`View.setForeground` 테두리(`dp(1.25f)`) 또는 최소 `dp(1)` 인셋**으로 `24dp` 도트 면적을 보존합니다.
     - **인간 플레이어 좌석 (`ai == null`)**: 테두리 색상을 시안 블루(`#4FC3F7`), 바탕을 `#0E2233`으로 설정하고, 텍스트 아바타를 `"◈"`(`U+25C8` — `galmuri11.ttf` 및 `galmuri11_bold.ttf` 양쪽 지원 검증 완료, 색상 `#80D8FF`)로 표시해 내 프로필(`myProfile`)과 인간 상대 좌석도 세련된 배지 형태를 갖추게 합니다.
   - `subtitle`(성향 텍스트, 예: `집착형`) 색상을 획일적인 회색(`#B0BEC5`) 대신, NPC일 때는 `npc.accentColor`와 흰색을 6:4로 블렌딩한 밝은 테마 파스텔 톤으로 칠해 각 캐릭터의 개성을 드러냅니다.
2. **`OpponentView` 테마 포인트 라인 & 2행(`tableRow`) 음각 카드 홈 렌더링 (`OpponentView.java`)**:
   - `OpponentView`는 `LinearLayout`(`ViewGroup`)이므로 생성자에서 반드시 **`setWillNotDraw(false)`** 를 호출해 `onDraw(Canvas)`가 배경(`PixelUi.seat` 프레임 `pixel_seat_frame*`) 위·자식 아래에서 실행되도록 보장합니다.
   - 또한 `OpponentView`는 `Glow(this, 5, 6)`가 `setForeground`로 외곽 안쪽 `dp(5)` 두께의 상태 네온 테두리를 덧그리므로, `onDraw` 장식이 `PixelFrame` 외곽 및 `Glow` `dp(5)` 링 아래에 가려지지 않게 좌표를 배치합니다:
     - **상단 & 트레이 헤더 포인트 라인**: 좌석 상단 안쪽(`left + dp(8)` ~ `right - dp(8)`, `top + dp(3.5f)` 두께 `1.5dp`)과 **`tableRow` 상단 구분선(`tableRow.getTop() - dp(2)`, 좌우 `dp(6)` ~ `getWidth() - dp(6)`, 두께 `1.5dp`)** 에 해당 좌석의 `accentColor`(알파 `0xAA`; `active`/`holding`/`selectable` 시 상태 강조색 `#40E0FF` / `#FFD54F` / `#69F0AE`) 라인을 그려 `Glow`가 켜져도 트레이 상단 테마 포인트가 선명히 유지되게 합니다.
     - **2행 카드 구역 음각 트레이 (Recessed Card Bay)**: `tableRow`(`[OpponentHandFanView | QuarantineChips]`)가 위치한 세로 구간(`tableRow.getTop() - dp(1f)` ~ `tableRow.getBottom() + dp(1.5f)`, 가로 `dp(6)` ~ `getWidth() - dp(6)`)에 어두운 음각 슬롯 바탕(`#B8060D14`, 반경 `5dp`)과 `1dp` 인셋 테두리(`#4426C6DA`)를 깔아 줍니다.
   - **효과**: 레이아웃 크기 변화가 **0px**이므로 `SeatLayoutTest` 11건과 `1.15x` 충돌 방지 계산이 100% 그대로 유지되면서, 시각적으로는 **[상단 캐릭터 헤더] → [중단 음각 카드 트레이] → [하단 상태 푸터]**의 3층 입체 구조가 선명하게 살아납니다.
3. **`QuarantineChips` (`MiniQuarantineCardView`) 패밀리 룩 통일**:
   - 미니 격리 카드 상단 `28%` 헤더 밴드·하단 다크 배너 톤을 가미하되, `count >= LocalGame.SAME_VIRUS_LIMIT - 1`(`3장`)일 때의 **적색(`#FF1744`) 경고 테두리와 코너 경고 도트는 그대로 최우선 보존**합니다.

---

### 3.4 [축 4] 중앙 대결 구역(`centerPanel`)의 '홀로그램 심문 독(Clash Dock)' 개편 & 중복 문구 제거

화면 정중앙에서 이루어지는 카드 제시·판정·검역 결과 연출을 상용 게임의 메인 스테이지답게 개편하되, `1.15x` 6인전(`0°` 말풍선)과 관전 공개(`thoughtScroll`) 세로/가로 충돌이 나지 않도록 크기 예산을 고정합니다.

1. **`centerPanel` 홀로그램 대결 독 배경 (`bg_center_clash_dock.xml`, `activity_game.xml`, `GameActivity.renderCenter`)**:
   - `activity_game.xml`의 `centerPanel` 내부 `transferSlot`에 있던 `android:layout_marginEnd="8dp"`를 제거하고, 우측 수직 레이아웃에 `android:id="@+id/centerInfoCol"`과 **`android:layout_marginStart="8dp"`** 를 부여합니다 (기존처럼 `transferSlot`에 `marginEnd`가 남아 있으면 `centerInfoCol`이 `GONE`일 때도 `LinearLayout`이 여백을 계산해 `transferSlot`이 화면 중심에서 `4dp` 왼쪽으로 치우칩니다).
   - **대기 상태 (`t == null && lastRevealed == null`)**:
     - `centerInfoCol.setVisibility(View.GONE)`, `centerPanel.setBackground(null)`, `centerPanel.setPadding(0, 0, 0, 0)`으로 설정합니다.
     - 이때 `@+id/transferSlot`(`56×78dp`, `bg_transfer_slot.xml`)은 **항상 `View.VISIBLE`을 유지**하여 테이블 정중앙 아레나 링 레티클 정중앙에 오차 없이 음각 카드 슬롯만 보이게 합니다 (`CARD_QUARANTINED` 비행 출발 좌표도 100% 보존).
   - **카드 제시 중 또는 검역 결과 공개 중 (`t != null || lastRevealed != null`)**:
     - `centerInfoCol.setVisibility(View.VISIBLE)`로 켜고, `centerPanel`에 **`bg_center_clash_dock.xml`**(반투명 다크 사이버 글래스 `#E008131F`, `1.5dp` 네온 보더 `#6626C6DA`, 모서리 반경 `10dp`, 패딩 좌우 `6dp`·상하 `2dp`)을 적용합니다.
     - `transferLabel`의 불필요한 고정폭 `236dp`를 **`wrap_content` (`maxWidth="220dp"`, `11.5sp`, `maxLines="1"`)** 로 줄여 `6인 1.15x` 좌우 날개 좌석(`270°`/`90°`) 사이의 불필요한 빈 박스 확장을 막습니다.
2. **바이러스 컬러 네온 주장 배지 (`claimBadge`) 및 세로 높이 예산(`<= 78~82dp`) 고정**:
   - `t != null`일 때 기존의 밋밋한 2줄 평문(`루크 → 나 \n "MEMZ"`) 대신:
     - **1줄(송수신 헤더, `transferLabel`)**: `루크  ▶  나` (`▶` `U+25B6` 사용 — regular/bold `galmuri11` 양쪽 지원 검증 완료; 받는 사람이 `나`이면 금색 `#FFD54F` 강조)
     - **2줄(주장 바이러스 홀로그램 캡슐, `@+id/claimBadge`)**: **`주장 · MZ MEMZ`**(예: `주장 · WC WannaCry`)를 `11.5sp` 캡슐(`paddingHorizontal="6dp"`, `paddingVertical="1dp"`, `marginTop="2dp"`)에 넣고, 배경을 **주장된 바이러스의 고유 색상(`t.claim.color`) 기반 네온 캡슐(`darker(t.claim.color, 0.65f)` 채우기 + `1.5dp` `t.claim.color` 밝은 테두리 + 반경 `6dp`, `.mutate()` 또는 전용 `GradientDrawable`)** 로 동적 스타일링합니다 (`NO_ESCAPE` 테두리는 `#90A4AE` 보정).
     - **세로 높이 불변 설계**: `transferLabel`(1줄 `~15dp`) + `claimBadge`(`~19dp`) + `actionPanel`(`marginTop=3dp`, `ActionButton minHeight=36~38dp`) = `~75dp <= transferSlot(78dp)`이므로 `actionPanel` 표시 시에도 `centerPanel` 높이가 늘어나지 않고 `1.15x` `0°` 상단 좌석 말풍선을 밀어 올리지 않습니다. 관전 전체 공개(`t != null && isSpectator() && reveal`) 시에도 `actionPanel`은 `GONE`이므로 `transferLabel + claimBadge + resultText` 3단이 `~58dp < 78dp` 안에 여유롭게 수납되어 아래 `thoughtScroll`을 침범하지 않습니다.
   - `lastRevealed != null`(검역 결과 공개 중)일 때는 `transferLabel`에 `revealTitle`(`검역 결과` / `방화벽 차단!`)을, `claimBadge`는 `View.GONE`으로 숨기고 `resultText`(`선언 적중` / `선언 빗나감`)를 표시합니다.
3. **하단 노란 안내줄(`hintText`)의 중복 문구 제거 및 `13sp` 캡슐화 (`GameActivity.hint`)**:
   - 기존에는 `v.canRespond()`일 때 `hint(v)`가 `루크: "이건 MEMZ야" — 진짜 / 가짜 / 넘기기`를 반환하여, 바로 위 중앙 독의 내용과 100% 중복되고 `1.15x`에서 끝이 잘렸습니다.
   - 이제 중앙 대결 독에 발신자, 컬러 주장 배지, `[진짜] [가짜] [넘기기]` 버튼이 모두 직관적으로 표시되므로, `v.canRespond()`일 때 `hint(v)`는 중복 대사를 읊지 않고 간결한 행동 지시만 반환합니다:
     - `v.transfer.canPass == true`: **`"진위를 판정하거나 다른 상대에게 넘기세요"`**
     - `v.transfer.canPass == false`: **`"캡차 적용 · 진짜 또는 가짜로 판정하세요"`**
   - `hintText` 글자 크기를 `14sp → 13sp`로 조정하고, **`bg_hud_pill.xml`에는 XML `<padding>`을 넣지 않은 채** 비관전 모드에서는 고정 패딩(`좌우 10dp · 상하 2dp`)을 유지하며 텍스트가 있을 때만 `bg_hud_pill` 배경을 입힙니다 (`빈 문자열일 때는 null` 또는 `INVISIBLE`로 높이 점프 0px 보장). **`isSpectator()` 진입 시에는 반드시 `hintText.setBackground(null)`과 `hintText.setPadding(0, 0, 0, 0)`을 적용**해 기존 `thoughtScroll` 2줄 높이 측정(`compoundPaddingTop/Bottom`)을 완벽히 보존합니다.

---

### 3.5 [축 5] 하단 '내 조종석(Player Cockpit)' 및 상하단 4대 코너 HUD 캡슐 마감

화면 네 모서리와 하단에 쌩글자로 떠 있던 요소들을 사이버 HUD 컴포넌트들로 마감하되, `1.15x` 익스플로잇/관전/6인전 최악 폭·높이 조건에서도 잘림이나 좌석 겹침이 없도록 수치를 고정합니다:

1. **좌상단 턴·상태 캡슐 (`@+id/statusText` + `bg_hud_pill.xml`)**:
   - `statusText`에 `bg_hud_pill.xml`(반투명 `#D008121C` 바탕 + `1dp` `#4426C6DA` 테두리 + 반경 `6dp`, 내부 `<padding>` 없음)을 입히고 뷰 패딩을 좌우 `8dp`·상하 `2dp`로 설정합니다.
   - 앞에 상태 도트(`"◈ 턴 " + view.turn + " · ..."`, `U+25C8` 양 폰트 지원 검증 완료)를 붙이고, 내 차례(`mine == true`)일 때는 반드시 **`((GradientDrawable) statusText.getBackground().mutate()).setStroke(...)`** 로 `.mutate()` 후 금색(`GameColors.TURN`) 테두리를 적용해 `hintText` 등 같은 리소스 참조 뷰로 색상이 번지지 않게 합니다.
   - `GameActivity.renderStatus()`에서 `mine ? PixelUi.bold(this) : null` 대신 **`PixelUi.regular(this)`** 를 써서 내 차례가 아닐 때도 갈무리11 픽셀 폰트가 풀리지 않도록 보완하고, 온라인 타이머·관전 문구가 길어져 `315°` 좌석을 침범하지 않도록 `singleLine="true"` · `ellipsize="end"` · `maxWidth="250dp"`를 적용합니다.
2. **좌하단 내 프로필 플레이트 (`@+id/myProfile` + `bg_my_profile_plate.xml`)**:
   - 좌하단 `myProfile`에 `bg_my_profile_plate.xml`(반투명 `#DC0B1622` 바탕 + `1.5dp` `#3A607E` 테두리 + 반경 `8dp`, 패딩 좌우 `6dp`·상하 `2dp`)을 적용합니다 (`1.15x` 5~6인전에서 위쪽 `myTurnBadge`가 `270°` 좌석 하단에 바짝 붙지 않도록 상하 패딩을 `2dp`로 억제).
   - `SeatProfileView`의 시안 오퍼레이터 배지(`◈`, `24dp`)와 결합되어 좌하단 **'내 플레이어 콘솔 카드'**로 마감됩니다.
3. **하단 중앙 '내 격리소·위험도 대시보드 바' (`@+id/myStatusTray` + `bg_my_status_tray.xml`)**:
   - `myArea` 내부의 `[myInfo | myQuarantine | "위험" | myDanger]` 가로 행(`LinearLayout`)에 `android:id="@+id/myStatusTray"`와 `@drawable/bg_my_status_tray`(다크 `#DC09131E` 바탕 + `1dp` `#355670` 테두리 + 반경 `8dp`, 패딩 좌우 `6dp`·상하 `1dp`)를 부여합니다.
   - **`1.15x` + `exploitSlot` 활성 + 관전/8종 격리소 최악 가로 폭 방어 (`safeArea ~636dp` 중 `myArea` 순폭 `~246~254dp`)**: `myArea` 좌우 패딩을 `8dp → 4dp`로 조정하고, `GameActivity.renderMe`의 `QuarantineChips.bind(myQuarantine, me, 20, 28, ...)` `maxRowWidthDp` 상한을 **`96dp → 84dp`**(`myInfo` `maxWidth="112dp"`, `marginEnd="5dp"`, `"위험"` `marginStart="6dp"`)로 맞춰 8종 격리소·방화벽·익스플로잇 동시 표시 시에도 `myDanger` 게이지나 `myInfo`가 우측으로 잘리지 않게 합니다.
4. **우하단 익스플로잇 슬롯 & 진행 기록 티커 (`@+id/exploitSlot`, `@+id/logText`)**:
   - `logText`에는 이미 `GameActivity.applyPixelUi`가 `PixelUi.panel(PanelTone.BLACK)` 프레임을 적용하고 있으며, `EventText` 일부 이벤트(`TURN_STARTED`)가 이미 `"▶ "`로 시작하므로(`01_tut_3p_1x.png` 실측 `"▶ 나 차례"`), `logText` 갱신 시 문자열이 `▶`/`▸`/`◆`로 이미 시작하지 않을 때만 **`"▶ "`**(regular/bold `galmuri11` 공통 지원)를 붙여 `"▸ ▶ ..."` 이중 화살표 출력을 방지합니다.

---

## 4. 코드 대조 검증 결과

1. **`SeatLayoutTest` 및 `1.15x` 세로·가로 예산 검증**:
   - `SeatLayout.SPECS`(`outerWidthDp`, `innerWidthDp`, `fanViewWidthDp`, `chipsMaxRowWidthDp`)를 변경하지 않으며, `OpponentView`의 2행 음각 카드 홈은 `setWillNotDraw(false)` + `onDraw()`로 처리해 레이아웃 측정 크기 변화가 **0px**입니다.
   - `centerPanel`은 `bg_center_clash_dock` 상하 `2dp` 패딩과 `transferLabel`(1줄)+`claimBadge` 컴팩트 조합으로 `78~82dp` 높이를 유지해 `1.15x` `0°` 말풍선과 겹치지 않으며, `myArea` 좌우 `4dp`·`myStatusTray` 좌우 `6dp`·`myQuarantine` `84dp` 상한으로 `1.15x` 익스플로잇+8종 동시 표시에서도 가로 오버플로가 발생하지 않습니다.
2. **관전 모드(`SpectatorActivity`) `thoughtScroll` 교체 호환성**:
   - `hintText`는 `myArea`의 직계 자식으로 유지되며, `isSpectator()` 진입 시 `setBackground(null)`과 `setPadding(0, 0, 0, 0)`을 적용해 기존 2줄 클리핑 `thoughtScroll` 동작을 100% 보존합니다.
3. **튜토리얼(`TutorialScript.Host`) 스포트라이트 및 클릭 타깃 호환성**:
   - `handView`, `handView.cardViewFor(Virus)`, `seats.get(id)`, `claimPicker.optionFor(Virus)`, `myQuarantine`, `myDanger`, `btnDoubt`, `btnPass`, `exploitCard` 등 모든 호스트 참조 뷰의 ID와 계층이 그대로 유지됩니다.
4. **`CARD_QUARANTINED` 등 `TableFx` 비행 연출 & 폰트 글리프 검증**:
   - 대기 중(`t == null && lastRevealed == null`)에도 `transferSlot`이 `View.VISIBLE`·정중앙(`centerInfoCol` `marginStart="8dp"`)을 유지하므로 `CARD_QUARANTINED` 출발 좌표 오차가 0px입니다.
   - `galmuri11.ttf`/`galmuri11_bold.ttf` 글리프 검수 결과 `◈`(`U+25C8`)와 `▶`(`U+25B6`)는 양 폰트 모두 지원하며, `▸`(`U+25B8`)는 `galmuri11_bold.ttf`에 없어 UI 기호를 `◈`/`▶`로 통일했습니다.

---

## 5. 완료 확인 기준 (Acceptance Criteria)

1. **8종 바이러스 + 6종 익스플로잇 카드 앞면 전수 검수**: 단색 빈 사각형으로 보이던 `BN`, `WC`, `BZ`, `CH`, `NE` 5종과 익스플로잇 6종 모두 3단 TCG 프레임 + `14×14` 픽셀 엠블럼 + 하단 리본 타이틀이 선명하게 렌더링되고, `ILOVEYOU`/`MEMZ`(`48×48`)의 `1x` 축소나 `ID` 노란 카드 대비 저하 없이 `×N` 배지·모서리 코드가 겹치지 않을 것.
2. **테이블 보드 매트 & 중앙 대결 스테이지 검수**: `TableMatDrawable`의 외곽 메탈 레일(`#080E16`)과 내부 방사형 스포트라이트 보드면(`cy = 0.42f`)이 뚜렷이 구분되고, 대기 중 `transferSlot` 정중앙 정렬 및 제시/공개 중 `centerPanel` 홀로그램 독(`<= 82dp`) + 컬러 주장 배지(`주장 · MZ MEMZ`) 표시·하단 `hintText` 중복 대사 제거가 확인될 것.
3. **상대 좌석 2단 스테이션 & 하단 내 조종석 HUD 검수**: `OpponentView`에 NPC 테마 컬러 초상 액자·테마 포인트 바(활성 `Glow` 아래에서도 가려지지 않음)·2행 음각 카드 트레이가 표시되고, 좌상단 `statusText`·좌하단 `myProfile`·하단 중앙 `myStatusTray`·우하단 `logText`가 `1.15x` 포함 전 조건에서 잘림/중복 기호 없이 마감될 것.
4. **2~6인 × `1.0x`/`1.15x` + 튜토리얼 + 관전 실화면 캡처 및 전체 테스트 통과**: 서버 292개 및 Android 단위 테스트(`SeatLayoutTest` 및 신규 `CardPixelArtTest` 포함) 전원 통과, `lintDebug` 오류 0건.
