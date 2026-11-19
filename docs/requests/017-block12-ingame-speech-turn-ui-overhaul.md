# 작업 요청서 017: 블록 12 인게임 대사·턴 상태 UI 전면 개편

| 항목 | 내용 |
|---|---|
| 번호 | 017 |
| 제목 | 블록 12 인게임 대사·턴 상태 UI 전면 개편 |
| 요청 | semplicevita |
| 담당 | semplicevita, KRaleph0 |
| 상태 | 완료 |

---

## 1. 배경 및 목적

인게임에서 NPC 대사·AI 생각 힌트·상단 턴 표시·대사 입력 버튼의 시각 언어와 배치가 서로 충돌하던 문제를 구조적으로 정비한다.

1. **말풍선과 AI 생각 힌트 역할 분리:**
   - 기존에는 AI 시스템 생각 문구(`"카드를 몰래 확인하고 표정을 숨기는 중…"`)와 캐릭터 대사가 동일한 대형 말풍선으로 떠서 화면이 복잡하고, 두 좌석의 말풍선이 동시에 노출되거나 상단 `0°` 좌석의 초상화를 가리는 현상이 있었다.
   - 말풍선은 **오직 실제 캐릭터 대사(`TALK`)만** 표시하고, AI 생각 힌트는 중앙 `hintText`(`"<이름> · <생각 힌트>"`) 및 좌석 하단 `footerRow`의 점 애니메이션(`고민 중.` → `..` → `...`)으로 통합한다.
2. **테이블 명패와 조화되는 전용 말풍선 스타일 (`SpeechBubbleDrawable`):**
   - 과도하게 굵은 네온 프레임(`pixel_panel_digital_blue.png`) 대신 `SeatPlateDrawable`과 톤을 맞춘 다크 슬레이트 글래스 배경(`#F5182838→#F50C151F`), 화자 고유 `accentColor` 좌측 포인트 바·절제된 테두리, 방향성 꼬리(`BOTTOM` / `LEFT` / `RIGHT`)를 그리는 전용 드로어블을 도입한다.
3. **방향성 스마트 배치 (`SpeechBubblePlacement`):**
   - `safeArea` 좌표계 기준으로 좌석 명패(`OpponentView.plate` / `myProfile`)와 상단 HUD(`statusText`, `btnTalk`, `btnGameSettings`)의 실제 영역을 계산해 **초상화·이름·형제 좌석 침범 0%** 배치를 보장한다.
   - 2·4인 상단 중앙(`0°`)은 우측(부족 시 좌측) 빈 공간에 배치하고, 3·5인 대각(`315°`/`45°`)은 형제 좌석 간 중앙 여유 폭에 따라 안쪽 또는 바깥쪽을 자동 선택하며, 6인 상단은 `315°` 외측 좌·`45°` 외측 우·`0°` 슬림 상단, 측면(`270°`/`90°`)과 내 명패(`-1`)는 상단(`Tail.BOTTOM`) 배치 + 천장 충돌 시 자동 측면 회피를 적용한다.
4. **단일 포커스 대사 수명주기 (`InGamePresentation`):**
   - 대사 노출 시간을 `3.5초~5.2초`로 정돈하고, 새 화자가 말하면 이전 좌석 대사를 즉시 정리하되 인간 플레이어 대사는 최소 `2.5초` 보호한다.
5. **대사 버튼 위치 재설계 및 좌상단 턴 HUD 정확도 개선:**
   - 온라인 일반 대국에서 우상단 텍스트 `[대사]` 버튼을 제거(우상단은 톱니 설정만 유지, 관전 모드에서만 `[관전 메뉴]` 노출)하고, 좌하단 `myProfile`(`148dp`) 바로 오른쪽에 픽셀 말풍선 아이콘 버튼(`btnPlayerTalk`, `36dp × 36dp`)을 배치한다.
   - 좌상단 `statusText`는 현재 행동 단계(`RESPOND` → `"<행동자> 응답 중"`, `CHOOSE_EXPLOIT` → `"<행동자> 익스플로잇 선택"`, `PLAY` → `"<행동자> 차례"`)를 중복 이름 없이 표시하고, 실제 내 행동 차례일 때만 금색(`PLAY`)/주황(`RESPOND`)으로 강조한다.

---

## 2. 변경 범위

### 2.1 클라이언트 신규 파일 (`client/`)
- `client/app/src/main/java/com/viruspoker/ai/game/SpeechBubbleDrawable.java`: 다크 슬레이트 글래스 + 화자 `accentColor` 포인트 바·테두리 + 방향성 꼬리(`BOTTOM`/`LEFT`/`RIGHT`/`NONE`) 커스텀 `Drawable`.
- `client/app/src/main/java/com/viruspoker/ai/game/SpeechBubblePlacement.java`: `safeArea` 좌표 기준 2~6인·전 각도·HUD 회피·천장 자동 회피 순수 기하 배치 헬퍼.
- `client/app/src/main/res/drawable/ic_pixel_talk.xml`: 톱니 아이콘(`ic_pixel_gear.xml`)과 화풍을 통일한 `16×16` 픽셀 말풍선 아이콘.
- `client/app/src/test/java/com/viruspoker/ai/game/SpeechBubblePlacementTest.java`: 2~6인·전 각도·`1.0x`/`1.15x`·일반/관전 HUD·형제 좌석 비침범·천장 회피 단위 테스트.

### 2.2 클라이언트 수정 파일 (`client/`)
- `client/app/src/main/java/com/viruspoker/ai/game/InGamePresentation.java` & `InGamePresentationTest.java`: 대사 수명주기 `3.5~5.2초`, 단일 포커스 정리 및 인간 대사 `2.5초` 보호.
- `client/app/src/main/java/com/viruspoker/ai/game/SeatProfileView.java`: `SpeechBubbleDrawable` + `SpeechBubblePlacement` 통합, `TALK` 전용 말풍선 표시, 화자별 테마 색 연동, 꼬리 기준 `160ms` 팝인 / `200ms` 페이드아웃(`CardView.isAnimated` 존중).
- `client/app/src/main/java/com/viruspoker/game/OpponentView.java`: `setThinkingState(thinking, dotStep)` 하단 `footerRow` 점 애니메이션(`고민 중.`~`...` / `차례.`~`...`), 말풍선 `translationZ`를 실제 대사 기준으로 정리.
- `client/app/src/main/res/layout/activity_game.xml`: `myProfile` `148dp`, 좌하단 `@+id/btnPlayerTalk`(`36dp × 36dp`) 신설, 우상단 `btnTalk` 관전 전용화, `statusText` `goneMarginEnd="48dp"`.
- `client/app/src/main/java/com/viruspoker/game/GameActivity.java`: `btnPlayerTalk` 연결 및 쿨다운 표시, `renderStatus()` 단계별 정확 표기·행동자 일치 강조, `renderHint()` 중앙 AI 생각 힌트 통합(`12sp` 차분한 슬레이트 / 내 행동 `13sp` 골드 볼드), `renderProfiles()` 현재 행동자(`id == view.actor()`) 기준 생각 애니메이션 가드, 상단 좌석 여백(`minSeatTop`/`preferredSeatTop`) 최적화.

### 2.3 서버 변경 없음
- 기존 `TALK`, `AI_STATUS`, `game_state`, `spectator_state` 프로토콜을 그대로 활용하며 서버 프로토콜 변경 없음.
