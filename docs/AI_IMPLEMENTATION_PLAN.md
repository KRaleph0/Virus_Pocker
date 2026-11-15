# 바이러스 포커 — AI · NPC 참가자 기능 구현 계획

> [!IMPORTANT]
> **v0.7 (고정 6인 NPC 대전 상대 체제 전환) 구현 로드맵 안내**
> - 기존 1~4단계(이중 키 계정 지갑, 4대 공급자 어댑터 및 Vertex 라우팅, 공통 관전, 기본 대기실/인게임 연동)는 모두 구현 및 검증 완료되었습니다.
> - 현재 진행 중인 **6인 고정 NPC 시스템 전환(`블록 1` ~ `블록 12`)의 상세 명세와 완료 기준은 `docs/NPC_OPPONENT_DESIGN.md` (4~5장) 및 `docs/requests/012-npc-system-and-room-ui.md`, `docs/requests/013-ingame-card-table-visual-overhaul.md`, `docs/requests/014-ingame-commercial-polish-and-card-art.md`를 최우선 기준으로 따릅니다.**

- 작성: semplicevita
- 명세: `docs/NPC_OPPONENT_DESIGN.md`, `docs/AI_FEATURE_SPEC.md`
- 원칙
  - 한 블록 = 독립 검증 가능한 구현 단위. 블록마다 완료 조건과 자동 테스트 통과를 확인한 뒤 다음 블록으로 간다.
  - 테스트는 외부 API를 호출하지 않는다 (`FakeProvider` 사용).

## v0.7 NPC 체제 전환 진행 현황 (현재 활성 로드맵)

| 블록 | 내용 | 관련 문서 | 상태 |
|---|---|---|---|
| 블록 0 | 문서 정합성 정리 및 요청서 012 작성 | `docs/NPC_OPPONENT_DESIGN.md`, `012` | 완료 |
| 블록 1 | 서버 NPC 6인 카탈로그 · 지갑 기본 연결 · 자체 호출 제한 제거 | `docs/NPC_OPPONENT_DESIGN.md` 2, 4장 | 완료 |
| 블록 2 | 서버 NPC 행동 엔진(`npc_bot.py`) · 대국 상태 · 프롬프트 통합 | `docs/NPC_OPPONENT_DESIGN.md` 2, 3장 | 완료 |
| 블록 3 | Android 지갑 간소화 · `AI 연결 현황` · 대기실 인라인 연결 칩 | `docs/NPC_OPPONENT_DESIGN.md` 4장 | 완료 |
| 블록 3.5 | NPC 예외 판정과 연결 상태 정합성 보완 · 배율별 화면 검증 | `docs/NPC_OPPONENT_DESIGN.md` 2, 4장, `012` | 완료 |
| 블록 4-1 | 대기실 좌석 가로 탐색 · `NPC 설정` 패널 · 전역 문구/정렬 정비 | `docs/NPC_OPPONENT_DESIGN.md` 4.3절 | 완료 |
| 블록 4-2 | 클라이언트 NPC 6인 카탈로그 · 임시 초상 · 프로토콜 모델 전환 · 튜토리얼 연동 | `docs/NPC_OPPONENT_DESIGN.md` 4.4절 | 완료 |
| 블록 4-3 | 대기실 NPC 선택 통합 캐러셀(`AiSeatSheet`) · 좌석 카드 초상 적용 | `docs/NPC_OPPONENT_DESIGN.md` 4.3절 | 완료 |
| 블록 5 | Android 인게임 NPC 좌석 프로필 · 상세창 · 말풍선 몰입도 정비 | `docs/NPC_OPPONENT_DESIGN.md` 3.2, 4.5절 | 완료 |
| 블록 6 | 판 종료 `NPC 대국 결산` 전면 개편 · 소유자 AI 사용량 은닉/분리 | `docs/NPC_OPPONENT_DESIGN.md` 4.6절 | 완료 |
| 블록 7 | 대기실 NPC 캐러셀(`AiSeatSheet`) 인터랙티브 스와이프 · 전환 애니메이션 고도화 | `docs/NPC_OPPONENT_DESIGN.md` 4.3절 | 완료 |
| 블록 8 | 메인 화면 `NPC 도감` 메뉴 추가 및 전용 도감 액티비티(`NpcCodexActivity`) 신설 | `docs/NPC_OPPONENT_DESIGN.md` 4.2, 5장 | 완료 |
| 블록 9 | 인게임 2~6인 적응형 사이버 테이블탑 · 손패 부채꼴 · 격리소 미니 카드화 개편 | `docs/NPC_OPPONENT_DESIGN.md` 4.7절, `013` | 완료 |
| 블록 10 | 인게임 전체 화면 상용 카드게임급 아트워크 · 테이블 보드 · 중앙 대결 스테이지 · HUD 콘솔 전면 폴리싱 | `docs/NPC_OPPONENT_DESIGN.md` 4.8절, `014` | 진행 예정 |
| 블록 11 | 최종 NPC 6인 초상 에셋 교체 및 전 화면 시각 정합성 검수 (AI 에이전트) | `docs/NPC_OPPONENT_DESIGN.md` 4.4, 5장 | 대기 (원화 수령 시) |
| 블록 12 | 사용자 직접 실플레이 검수 · 피드백 반영 및 최종 마감 | `docs/NPC_OPPONENT_DESIGN.md` 5장 | 대기 |

### 블록 4-2 ~ 블록 12 세부 구현 명세

#### 블록 4-2: 클라이언트 NPC 6인 카탈로그 · 임시 초상 · 프로토콜 모델 전환 · 튜토리얼 연동
- **대상 파일:**
  - `client/app/src/main/java/com/viruspoker/ai/model/NpcProfile.java` (신설)
  - `client/app/src/main/res/drawable*/npc_portrait_*.png` (또는 픽셀 Drawable 신설: `cipher`, `raven`, `luke`, `byte`, `jet`, `mocha`)
  - `client/app/src/main/java/com/viruspoker/ai/model/AiSeatInfo.java`, `AiProtocolMessages.java`, `UsageSummary.java`
  - `client/app/src/main/java/com/viruspoker/ai/result/AiMatchResult.java`
  - `client/app/src/main/java/com/viruspoker/game/TutorialScript.java`
- **구현 내용:**
  1. 서버 `npc.py`의 `NPC_CATALOG`와 1:1 대응하는 불변 `NpcProfile` enum/카탈로그 신설 (`npcId`, `name`, `trait`, `intro`, `accentColor`, `portraitRes`).
  2. 기존 범용 도트 사이버 마스크(`20×25` ~ `32×32 px`)를 기반으로 6인 고유 테마 컬러(`#CE93D8`, `#EF5350`, `#4FC3F7`, `#FFD54F`, `#69F0AE`, `#FF8A65`)를 입힌 임시 도트 초상 6종 등록 (`FilterBitmap=false` 도트 유지, 추후 아티스트 원화 1:1 교체 가능 구조).
  3. `AiSeatInfo`에서 `npc_id`, `npc_name`, `npc_trait`를 파싱하고(`npcProfile()` 헬퍼 제공), `AiProtocolMessages.addAiSeat`/`updateAiSeat`에 `npc_id` 전송 오버로드를 추가하며, `UsageSummary.SeatUsage`와 `AiMatchResult.Detail`에도 `npcId`, `npcTrait`를 보존한다.
  4. `TutorialScript.java`의 `LUKE_SAYS`, `BYTE_SAYS` 생성자에 `NpcProfile.LUKE.portraitRes`, `NpcProfile.BYTE.portraitRes`를 연결한다.
- **완료 조건:** Android JUnit(`AiSeatInfo`, `AiProtocolMessages`, `UsageSummary`, `NpcProfile` 테스트) 통과 + AVD 튜토리얼 진입 시 루크·바이트 코치마크 초상 표시 캡처 확인.

#### 블록 4-3: 대기실 NPC 선택 통합 캐러셀(`AiSeatSheet`) · 좌석 카드 초상 적용
- **대상 파일:**
  - `client/app/src/main/java/com/viruspoker/ai/lobby/AiSeatSheet.java`, `AiSeatSelection.java`
  - `client/app/src/main/java/com/viruspoker/menu/MenuUi.java`, `RoomActivity.java`
- **구현 내용:**
  1. `AiSeatSheet`에서 구 4성향(`정석파/승부사/탐정/교란꾼`) 라디오 버튼과 AI 모델/키 연결 상태 안내를 완전히 제거하고, **6인 무한 순환(`1→2→3→4→5→6→1`) 카드 캐러셀**로 교체한다.
  2. 중앙 포커스 카드는 `NPC 초상(56~64dp) + 고정 이름 + 성향 태그 + 한 줄 소개`로 압축하고, 좌우에는 이전·다음 NPC 카드(축소·감광된 초상 + 이름)가 일부 노출(Peek)되도록 배치한다. `<` `>` 버튼, 좌우 카드 탭, 좌우 스와이프로 순환한다.
  3. **통합 캐러셀(방안 A):**
     - 빈 좌석(`+ NPC 추가`) 탭 시: 아직 방에 없는 첫 번째 NPC에 포커스하여 열고 하단 `[NPC 추가]`(`add_ai_seat` + `npc_id`) 제공. 이미 방에 있는 NPC로 넘기면 `참가 중` 배지를 표시하고 주 버튼을 비활성화한다.
     - 이미 배치된 내 NPC 좌석 탭 시: 해당 NPC에 포커스된 채로 캐러셀을 열어, 현재 NPC에서는 `[좌석에서 제외]`(`remove_ai_seat`), 다른 가용 NPC로 넘기면 `[이 NPC로 변경]`(`update_ai_seat` + `npc_id`)으로 동작한다 (방장이 타인 소유 NPC 좌석을 탭한 경우에는 제외만 가능).
  4. `MenuUi.seatCard`에 선택적 초상 리소스 슬롯(`36~40dp`)을 추가하고, `RoomActivity.renderSeats()`에서 배치된 NPC 좌석 카드에 초상·고정 이름·성향(`npcTrait`)·상태(`눌러서 변경` / `참가 중`)를 표시한다.
- **완료 조건:** `AiSeatSelectionTest` 등 JUnit 통과 + AVD `1.0x`/`1.15x`에서 캐러셀 순환·추가·변경·제외·중복 방지 및 대기실 좌석 카드 초상 잘림 없음 캡처 확인.

#### 블록 5: Android 인게임 NPC 좌석 프로필 · 상세창 · 말풍선 몰입도 정비
- **대상 파일:**
  - `client/app/src/main/java/com/viruspoker/ai/game/SeatProfileView.java`, `InGamePresentation.java`
  - `client/app/src/main/java/com/viruspoker/game/GameActivity.java`
  - `client/app/src/main/res/values/ai_game_strings.xml`
- **구현 내용:**
  1. `SeatProfileView`에서 `AiBrandIcon`과 `modelLabel`을 제거하고, NPC 좌석일 때 `NPC 소형 초상(24dp) + 고정 이름 + 성향 부제(집착형 / 대리 시 집착형 · 자동 대리)`를 표시한다.
  2. `InGamePresentation.hint()`에서 `"규칙 봇이 대신 진행 중"` 및 `"AI 생각 중…"` 메타 문구를 제거하고, `"수를 읽는 중…"` 또는 서버가 보낸 단계별 행동 힌트만 표시한다.
  3. `GameActivity.showPlayerDetail(id)`에서 `ai.modelLabel` 출력과 인게임 구 `페르소나 변경`(`canEditPersona`, `showPersonaPicker`)을 완전히 제거하고, NPC의 `성향: <npcTrait>\n"<한 줄 소개>"`를 표시한다.
  4. `GameActivity.onBack()`의 나가기 안내 문구를 `"나가면 이 판이 끝날 때까지 자동으로 대리 진행됩니다"`로 정비한다.
- **완료 조건:** `InGamePresentationTest` 등 JUnit 통과 + AVD `1.0x`/`1.15x` 인게임 2인/6인 좌석 프로필·말풍선·좌석 상세창 캡처 확인.

#### 블록 6: 판 종료 `NPC 대국 결산` 전면 개편 · 소유자 AI 사용량 은닉/분리
- **대상 파일:**
  - `server/virus_poker/ai/runner.py`, `hooks.py` 및 서버 테스트(`test_ai_*.py`)
  - `client/app/src/main/java/com/viruspoker/ai/result/AiResultActivity.java`, `AiMatchResult.java`
  - `client/app/src/main/res/values/ai_result_strings.xml`, `room_npc_strings.xml`
- **구현 내용:**
  1. **서버 개편:**
     - `runner.py` `compute_post_game_awards()`에서 `SPEED_DEMON`(`번개 두뇌`, `평균 응답 Nms`) 칭호를 제거하고, `SHARP_DETECTIVE`의 칭호명을 `"인간 거짓말 탐지기"`에서 **`"거짓말 탐지기"`**로 변경한다.
     - `hooks.py` `on_game_finish()`의 기본 하이라이트 라벨을 `"마지막 AI 판단"`에서 **`"마지막 속마음"`**으로 변경한다 (`AiMatchResult.Detail` 기본값도 `"결정적 속마음"`으로 변경).
  2. **클라이언트 문구·헤더·카드 개편:**
     - `room_result_ai_link` → `· NPC 결산 보기`, `ai_result_open` → `NPC 결산 보기`, `ai_result_title` → `NPC 대국 결산`, `ai_result_records` → `NPC별 대국 기록`, `ai_result_no_ai` → `이 판에는 참가한 NPC가 없었습니다.`, `ai_result_no_awards` → `이번 판에는 칭호를 획득한 NPC가 없습니다.`, `ai_result_no_thought` → `남겨진 속마음 기록이 없습니다.`로 전면 교체한다.
     - `AiResultActivity.addSeat()`에서 `AiBrandIcon` 대신 **`NPC 초상(36dp)`**을 부착하고, 헤더는 `modelLabel`을 제외한 **`<고정 이름> · <성향 라벨>`**(예: `사이퍼 · 집착형`)만 표시한다.
     - NPC 카드 본문에서는 호출 횟수·평균 응답 시간·토큰 줄을 제거하고, **`블러핑 성공률 · 의심 적중률`**과 **`속마음(highlight_label + highlight_reason)`**만 표시한다.
  3. **소유자 전용 AI 사용량 하단 접이식 은닉:**
     - 본인에게 수신된 `store.usage()`에 내가 추가한 NPC 항목이 존재할 때만, 화면 최하단에 **`[내 AI 사용량 상세 보기 ▾]`** 토글 버튼과 접이식 컨테이너(초기 `View.GONE`)를 둔다.
     - 펼쳤을 때만 내 소유 NPC별 `닉네임 · 모델명 · 호출 N회 · 평균 응답 N.N초 · 입력/출력/합계 토큰`과 추정치 안내 문구를 보여 준다.
- **완료 조건:** 서버 `unittest` 및 Android JUnit 통과 + AVD `1.0x`/`1.15x` 결산 화면(접힘 기본 상태 및 소유자 사용량 펼침 상태) 캡처 확인.

#### 블록 7: 대기실 NPC 캐러셀(`AiSeatSheet`) 인터랙티브 스와이프 · 전환 애니메이션 고도화 (A안)
- **대상 파일:**
  - `client/app/src/main/java/com/viruspoker/ai/lobby/AiSeatSheet.java`, `AiSeatSelection.java`
  - `client/app/src/test/java/com/viruspoker/ai/lobby/AiSeatSelectionTest.java`
- **구현 내용:**
  1. `AiSeatSheet`의 정적 3카드 교체 구조를 **`FrameLayout` 기반 5슬롯(`k ∈ {-2, -1, 0, +1, +2}`) 연속 2D 스케일 슬라이드 스테이지(`CarouselStageView`)**로 전환한다 (`stageWidth` 실측 폭 비율로 `cardWidth`/`stepX` 동적 계산, 슬롯 내부 `minLines = 2` 및 `noticeView` 1줄 자리 유지로 드래그 중 높이 출렁임 방지).
  2. **실시간 드래그 추적 (`ACTION_MOVE`):** 손가락 이동 거리(`progress = dx / stepX`)에 맞춰 각 슬롯의 상대 위치 `pos = k + progress`를 기준으로 가로 이동(`translationX`), 크기(`scaleX`/`scaleY`: 중앙 `1.0` ↔ 좌우 미리보기 `0.64`), 투명도(`alpha`), 상세 문구(`badge`·`trait`·`intro`) 페이드가 매 프레임 가볍게 보간(인덱스 확정 시에만 이미지/배경 바인딩, `|pos| < 0.5f` 경계 교차 시에만 톤 교체)된다. 한 칸 이상(`|progress| ≥ 1.0`) 계속 끌면 포커스를 즉시 한 칸 시프트해 연속 넘김을 지원하며, 도중 `"room"` 브로드캐스트가 와도 드래그/애니메이션을 끊지 않는다.
  3. **탄성 복귀(Snap-back) vs 넘김 확정(Snap-to-card) (`ACTION_UP`):**
     - `|progress| < 0.30`이고 Fling 속도가 낮으면 `progress → 0.0`(`180~220ms`, `DecelerateInterpolator`)으로 원래 자리에 부드럽게 복귀한다.
     - `|progress| ≥ 0.30`이거나 `VelocityTracker` Fling 속도(`≥ dp(500)/s`, 진행 방향 일치)가 충분하면 남은 거리 비례(`140~230ms`)로 `progress → ±1.0`까지 슬라이드한 뒤 `selection.movePrev/Next()` 및 `progress = 0`으로 점프 없이 안착한다.
  4. **`◀` / `▶` 화살표 버튼 및 좌우 미리보기 탭 연동:** 버튼 클릭이나 미리보기 카드 탭 시에도 즉시 텍스트만 바꾸지 않고 동일한 `220ms` 슬라이드 애니메이션(`0.0 → ±1.0`)을 재생한다 (`CardView.isAnimated(context)` 꺼짐 시에만 즉시 전환).
- **완료 조건:** 순수 보간/임계치 계산 단위 테스트 포함 Android JUnit 통과 + `lintDebug` + AVD `1.0x`/`1.15x`에서 드래그 중간 프레임(`progress ≈ ±0.40`) 및 전환 완료 화면 캡처 검수 통과.

#### 블록 8: 메인 화면 `NPC 도감` 메뉴 추가 및 전용 도감 액티비티(`NpcCodexActivity`) 신설
- **대상 파일:**
  - `client/app/src/main/java/com/viruspoker/menu/MainActivity.java`, `MenuUi.java`, `res/layout/activity_main.xml`, `res/values/ai_menu_strings.xml`
  - `client/app/src/main/java/com/viruspoker/ai/model/NpcProfile.java`
  - `client/app/src/main/java/com/viruspoker/ai/codex/NpcCodexActivity.java` (신설) 및 `AndroidManifest.xml`
- **구현 내용:**
  1. `MainActivity`의 왼쪽 메뉴 순서를 `게임하기` → `튜토리얼` → **`NPC 도감`** → `AI 등록 · 연결 현황` 4줄로 개편하고(`24sp`, `paddingVertical=5dp`, `marginTop=6dp`), `NPC 도감` 탭 시 즉시 `NpcCodexActivity`를 실행한다 (`MenuUi.fullscreen` 공용 공개).
  2. `NpcProfile`에 영문 코드네임(`codeName`), 핵심 키워드 3종(`keywords`), 실제 `npc_bot.py` 규칙과 예외 조건에 맞춘 전술 프로파일(`tacticalProfile`), 대표 대사 3종(`signatureQuotes`)을 확장한다.
  3. `NpcCodexActivity`는 `16:9 safeArea`(`@drawable/lobby_pattern`) 위에 ① 상단 헤더(`◀ 로비`, `NPC 도감`, `NO. 01 / 06 · CIPHER`), ② 중앙 가로 2단 쇼케이스 패널(좌측 `68~72dp` 대형 도트 초상·이름·성향 배지·소개 / 우측 자동 줄바꿈 키워드 캡슐 칩·전술 프로파일·탭 순환형 대표 대사 인용 박스 + `ScrollView` + 가로 스와이프/`◀`/`▶` 전환, `CardView.isAnimated` 반영), ③ 하단 6인 콤팩트 로스터 독(`24dp` 초상 + `11sp` 이름)으로 구성해 `1.15x` 배율에서도 세로 잘림 없이 동작하게 한다.
- **완료 조건:** `NpcProfileTest` JUnit 통과 + `lintDebug` + AVD `1.0x`/`1.15x`에서 메인 화면 4줄 메뉴 및 `NpcCodexActivity` 전환 캡처 검수 통과.

#### 블록 9: 인게임 2~6인 적응형 사이버 테이블탑 · 손패 부채꼴 · 격리소 미니 카드화 개편 (요청서 `013`)
- **대상 파일:**
  - `client/app/src/main/java/com/viruspoker/game/CardView.java`
  - `client/app/src/main/java/com/viruspoker/game/OpponentHandFanView.java` (신설)
  - `client/app/src/main/java/com/viruspoker/game/QuarantineChips.java`
  - `client/app/src/main/java/com/viruspoker/game/FirewallBadge.java`
  - `client/app/src/main/java/com/viruspoker/game/OpponentView.java`
  - `client/app/src/main/java/com/viruspoker/game/HandView.java`
  - `client/app/src/main/java/com/viruspoker/game/SeatLayout.java` (순수 지오메트리·충돌 보정 헬퍼)
  - `client/app/src/main/java/com/viruspoker/game/TableMatDrawable.java` (신설)
  - `client/app/src/main/java/com/viruspoker/game/GameActivity.java`
  - `client/app/src/main/java/com/viruspoker/ai/game/SeatProfileView.java`
  - `client/app/src/main/res/layout/activity_game.xml`
  - `client/app/src/main/res/drawable/bg_transfer_slot.xml` (신설)
  - `client/app/src/main/res/values/themes.xml`
  - `client/app/src/test/java/com/viruspoker/game/SeatLayoutTest.java`
- **구현 내용:**
  1. **픽셀 사이버 카드 뒷면 (`CardView.java`):** 회색 단색 + `?` 뒷면을 제거하고 픽셀 프레임(`frameNormal`) + 다크 네이비(`#121C26`) + 사이버 청록 내곽선(`#2B4C62`)·코너 도트 + 중앙 마름모/육각 코어 엠블럼을 렌더링한다. `width >= 28dp`에서는 `PixelFrame.draw` + 풀 디테일 및 뒷면 묶음(`count > 1`, 일반 관전 `hiddenHand`) 스택 두께·`×N` 배지를 그리고, `width < 28dp`에서는 **`PixelFrame.draw`를 호출하지 않고** Canvas 직접 1~1.5dp 외곽 보더 + 네이비 바탕 + 중앙 청록 마름모 코어만 그리는 경량 LOD 헬퍼를 공용 제공한다. 앞면 묶음(`count >= 4`) 3겹 확장 시 `48×48` 아트가 `2x→1x`로 축소되지 않게 스택 오프셋을 `2dp`(총 `<= 6dp`, 유효 폭 `>= 44dp`)로 제한한다.
  2. **상대 미니 손패 부채꼴 (`OpponentHandFanView.java`, `OpponentView.java`, `FirewallBadge.java`):** `"손패 10"` 텍스트 줄을 제거하고, 좌석 중단 좌측에 미니 카드 뒷면을 부채꼴(`-18° ~ +18°`)로 펼친 `OpponentHandFanView` + 장수 알약 배지(`10`, `32` 등)를 배치한다(`OpponentHandFanView`·`tableRow`·`OpponentView` `clipChildren=false` 유지). `1 <= handCount <= maxFanCards`는 실제 장수만큼 부채꼴을 그리고, `handCount >= 15`(2~4인전 초반)는 부채꼴 하단에 덱 두께 그림자(1~2겹)를 추가한다. `OpponentView`는 **① 상단 `SeatProfileView`(`MATCH_PARENT` · 가로 중앙 정렬 · 좌석 폭 비례 `name.maxWidth`) → ② 중단 `[OpponentHandFanView | QuarantineChips]` → ③ 하단 `[인라인 상태 배지(차례/고민/EX/방화벽) | DangerMeter]`(고정 높이 `13dp`)** 3단 구조로 설계해 높이 점프를 `0px`로 유지하고, `FirewallBadge.append`가 빈 버퍼에 `" · "`를 선행 삽입하던 버그(`sb.length() > 0` 조건 추가)를 수정한다.
  3. **격리소 미니 바이러스 카드 스택 (`QuarantineChips.java`):** `16dp`/`22dp` 정사각형 숫자 칩을 `5:7` 비율 미니 픽셀 카드(상대 `15×21dp ~ 18×25dp`, 내 격리소 `20×28dp`)로 교체한다. 픽셀 테두리 + 바이러스 색상 + 상단 약자(`LV`, `MZ` 등) + 2~3장 중첩 시 우하단 두께 레이어(`1.5dp`) 및 `×2`/`×3` + 3장 적색 경고 테두리를 표시한다. 1장/다장 높이 점프(`3dp`)를 막기 위해 균일 외곽 슬롯 높이(`cardH + stackReserveDp`, `myQuarantine` 약 `30~31dp`)를 고정하고, 0장 반투명 점선 빈 슬롯을 유지하며, 다종(4~7종) 수집 시 상대와 **내 격리소(`myQuarantine`, `maxRowWidthDp` 약 `92~104dp`)** 모두에 가로 음수 마진(오버랩)을 자동 적용한다.
  4. **2인 ~ 6인 인원수별 반응형 배치 · 충돌 방지 · `TableFx` 앵커 (`GameActivity.java`, `SeatLayout.java`, `HandView.java`, `SeatProfileView.java`):**
     - `OpponentView` 좌우 패딩(`8dp×2`)을 포함한 **고정 외곽 좌석 폭** 기준으로 인원수별 규격을 분리한다 (`2인[0°]`: 외곽 `172dp`/내부 `156dp`/부채꼴 7장/말풍선 `204dp`, `3인[315°,45°]` 튜토리얼 포함: 외곽 `148dp`/내부 `132dp`/부채꼴 6장/`0.72a`/말풍선 `184dp`, `4인[270°,0°,90°]`: 외곽 `138dp`/내부 `122dp`/부채꼴 5장/좌우 날개 `profileTop + height * 0.85f + dp(18)`/말풍선 `204dp`, `5인[270°,315°,45°,90°]`: 외곽 `130dp`/내부 `114dp`/부채꼴 5장/`0.78a`/말풍선 `184dp`, `6인`: 외곽 `126dp`/내부 `110dp`/부채꼴 5장/말풍선 `176dp`).
     - `1.15x`/소형 화면에서 `0°` 좌석과 `actionPanel` 표시 시 `centerPanel`이 겹치지 않도록 `profileTop` 기준치를 `50~54dp`로 하향 + 단축 화면 동적 클램핑을 적용하고, `HandView` 세로 여백(`~84~86dp`)·`myWarning`(`15~16dp`)·`actionPanel` 버튼(`minHeight 38~40dp`)을 컴팩트화한다.
     - `OpponentView.handAnchor()`와 `quarantineAnchor()`를 `GameActivity.planFx()`에 연결(`SYSTEM_RESTORED` 상대 `endScale = 0.45f`, `P2P_SHARED` `handAnchor`)하고, 항상 `VISIBLE`인 **`@+id/transferSlot` Pedestal**을 `CARD_QUARANTINED` 비행 출발 앵커로 사용해 기존 `transferCard INVISIBLE`로 인한 애니메이션 스킵 버그를 함께 수정한다 (`TutorialScript.Host.seat(id)`와 `fx.pulse(seatView(id))`는 기존처럼 `OpponentView` 전체를 유지).
  5. **사이버 테이블 보드 매트 & 중앙 스테이지 · 하단 대시보드 정돈 (`TableMatDrawable.java`, `activity_game.xml`):** `safeArea` 배경에 `TableMatDrawable`(다크 사이버 격자 + `@id/center`의 `vertical_bias="0.42"`에 맞춘 `height * 0.42f` 중심 타원/팔각 트랙 라인, `ConstraintSet` 호환을 위해 배경 `Drawable`로 적용)을 씌우고, 중앙 `transferCard`를 항상 `VISIBLE`인 **`@+id/transferSlot`** 음각 카드 슬롯 안에 배치한다. 하단 `myArea`의 `hintText`·`myWarning`을 가로 중앙 정렬(관전 `thoughtScroll` 교체 완벽 호환)하고 `myInfo`를 `"손패 N"` + 방화벽(관전 `"관전 · 손패 N"`)으로 간결화해 `myQuarantine`(`maxRowWidthDp` 캡)·위험 게이지와 `1.15x` 익스플로잇 활성 폭(`~270dp`) 안에서도 1줄 대시보드 트레이를 유지한다.
- **완료 조건:** 테이블/부채꼴/격리소/충돌 보정 JUnit 통과 + `lintDebug` + AVD `1.0x`/`1.15x`에서 **2인 · 3인(튜토리얼 포함) · 4인 · 5인 · 6인** 전 인원 테이블 및 관전 화면 캡처 검수 통과.

#### 블록 10: 인게임 전체 화면 상용 카드게임급 아트워크 · 테이블 보드 · 중앙 대결 스테이지 · HUD 콘솔 전면 폴리싱 (요청서 `014`)
- **대상 파일:**
  - `client/app/src/main/java/com/viruspoker/game/CardView.java`
  - `client/app/src/main/java/com/viruspoker/game/CardPixelArt.java` (신설)
  - `client/app/src/main/java/com/viruspoker/game/TableMatDrawable.java`
  - `client/app/src/main/java/com/viruspoker/ai/game/SeatProfileView.java`
  - `client/app/src/main/java/com/viruspoker/game/OpponentView.java`
  - `client/app/src/main/java/com/viruspoker/game/QuarantineChips.java`
  - `client/app/src/main/java/com/viruspoker/game/GameActivity.java`
  - `client/app/src/main/res/layout/activity_game.xml`
  - `client/app/src/main/res/drawable/bg_center_clash_dock.xml`, `bg_hud_pill.xml`, `bg_my_status_tray.xml`, `bg_my_profile_plate.xml` (신설)
  - `client/app/src/test/java/com/viruspoker/game/CardPixelArtTest.java` (신설)
- **구현 내용:**
  1. **전 카드 앞면 3단 TCG 레이아웃 + 전 종목 픽셀 아트워크 완성 (`CardView.java`, `CardPixelArt.java`):** 모든 앞면 카드에 `[상단 원색 헤더 바] + [중앙 다크 음각 일러스트 액자 창(좌상단 반투명 알약 ×N 배지 포함)] + [하단 다크 리본 타이틀 배너]` 구조를 적용하고(`!pixel` `inner` 초기화·`blend` 밝기 헬퍼·`ID` 노란 대비 보존·`NE` 밝은 슬레이트 보정·`48×48` 비례 맞춤 포함), 일러스트가 없던 바이러스 5종(`BN`, `WC`, `BZ`, `CH`, `NE`)과 익스플로잇 6종(`FQ`, `CP`, `HF`, `SR`, `P2`, `FW`)에 `14×14` 정수 그리드 기반 멀티컬러 픽셀 엠블럼을 렌더링한다.
  2. **테이블 보드 매트(`TableMatDrawable.java`) 입체화:** 외곽 메탈 레일(`#080E16`)과 안쪽 팔각 보드 상판(`RadialGradient` 중앙 스포트라이트 `#1D364D → #122334 → #0B1622`, `cy = h * 0.42f` 일치)의 명암을 분리하고, 두꺼운 이중 메탈/시안 베젤 레일 + 8꼭짓점 네온 리벳 + 중앙 대결 아레나 링을 그린다.
  3. **상대 좌석 2단 입체 캐릭터 스테이션 (`SeatProfileView.java`, `OpponentView.java`, `QuarantineChips.java`):** `SeatProfileView`의 `24dp` 초상에 NPC 고유 `accentColor` 픽셀 액자 테두리(`dp(1)` 인셋/`foreground` 보더로 `32×32` 도트 보존, 인간은 시안 오퍼레이터 배지 `◈`)와 테마 파스텔 성향 부제를 적용하고, `OpponentView`에서 `setWillNotDraw(false)` + `onDraw()`로 0px 레이아웃 오버헤드로 `Glow`(`dp(5)`) 아래에 가려지지 않는 상단·트레이 헤더 포인트 라인과 2행(`tableRow`) 음각 카드 홈(`#B8060D14` + `#4426C6DA` 인셋 보더)을 렌더링한다. `MiniQuarantineCardView`에도 상단 헤더/하단 다크 배너 톤(`3장` 적색 경고 유지)을 가미해 본 카드와 패밀리 룩을 맞춘다.
  4. **중앙 홀로그램 대결 독 & 바이러스 컬러 주장 배지 & 중복 안내문 제거 (`activity_game.xml`, `GameActivity.java`):** 카드 제시/공개 중 `centerPanel`에 `bg_center_clash_dock`(높이 `<= 78~82dp`)을 켜고(대기 중에는 `centerInfoCol`만 `GONE`으로 접고 `@+id/transferSlot`은 `VISIBLE` + `centerInfoCol` `marginStart="8dp"`로 정중앙 정렬 유지), 주장 바이러스를 `t.claim.color` 기반 네온 캡슐 배지(`주장 · MZ MEMZ`)로 표시한다. 응답 차례에 하단 `hintText`가 중앙 대사를 중복 반복하지 않도록 전술 지시 문구(`13sp` + `bg_hud_pill`, 관전 시 `null`/패딩 0 초기화)로 교체한다.
  5. **하단 내 조종석 & 4대 코너 HUD 캡슐 마감:** 좌상단 `statusText`(`bg_hud_pill` `.mutate()` + `maxWidth` + `PixelUi.regular`), 좌하단 `myProfile`(`bg_my_profile_plate` 상하 `2dp`), 하단 중앙 `myStatusTray`(`bg_my_status_tray` + `myQuarantine` `84dp` 상한으로 `1.15x` 방어), 우하단 `logText`(`▶ ` 중복 프롬프트 방지)를 마감한다.
- **완료 조건:** `SeatLayoutTest`·`CardPixelArtTest` 등 Android JUnit 전원 통과 + `lintDebug` + AVD `1.0x`/`1.15x`에서 2~6인 테이블 · 8종 바이러스/익스플로잇 카드 앞면 · 중앙 대결 독 · 관전 · 튜토리얼 실화면 캡처 검수 통과.

#### 블록 11: 최종 NPC 6인 초상 에셋 교체 및 전 화면·관전 E2E 검수 (AI 에이전트)
- **대상 파일:**
  - `client/app/src/main/res/drawable-nodpi/npc_portrait_*.png`
- **구현 내용:**
  1. 팀원으로부터 최종 6인 초상 PNG 수령 시 `npc_portrait_cipher` ~ `npc_portrait_mocha` 리소스를 1:1 교체하고, 필요 시 슬롯별 여백/크기 비율을 미세 보정한다.
  2. 튜토리얼(`72dp`) · 대기실 좌석 카드(`36dp`) · 캐러셀(`56dp`) · `NPC 도감`(`68~72dp`/`24dp`) · 인게임/관전 좌석 프로필(`24dp`) · `NPC 대국 결산`(`36dp`) 전 화면 및 `SpectatorActivity` 관전 E2E 흐름(관전 진입 → 대사/속마음 → 판 종료 `NPC 결산 보기` → 대기실 복귀)을 AVD `1.0x`/`1.15x`에서 캡처 검수한다.

#### 블록 12: 사용자 직접 실플레이 검수 · 피드백 반영 및 최종 마감
- **대상 파일:**
  - 사용자 실플레이 피드백 대상 파일 및 `docs/NPC_OPPONENT_DESIGN.md`, `docs/AI_IMPLEMENTATION_PLAN.md`, `private_docs/WORK_HANDOFF.md`
- **구현 내용:**
  1. 사용자가 직접 로컬 서버 및 실제 AI 모델을 연결해 대기실·캐러셀·`NPC 도감`·대국·관전·결산을 플레이하며 조작감·대사·연출을 최종 점검한다.
  2. 피드백 수정 사항을 반영하고 전체 테스트 통과 및 최신 `app-debug.apk` 빌드·문서 정합화로 최종 마감한다.

## 이전 기반 인프라 진행 현황 (v0.1 ~ v0.5 완료 이력)
| 단계 | 내용 | 선행 조건 | 상태 |
|---|---|---|---|
| 0 | 개발 환경, 기준 테스트 | — | 로컬 검증 완료 |
| 1-1 ~ 1-12 | 서버 독립 모듈·페르소나 확장 | 0 | 구현·자동 테스트 완료 |
| 2-1 ~ 2-9 | 로비 연동 | 요청 001 합의 | 구현·가짜 공급자 통합 테스트 완료 |
| 3-1 ~ 3-6 | 실제 공급자 연결 | 1단계 | 어댑터·검증 CLI 구현, 실제 공급자 통합 검증은 5단계에서 확인 |
| 4-0 ~ 4-3 | Android 모델·지갑·AI 설정 | 클라이언트 WebSocket | 구현, 4-4에서 실제 연결·백업 제외 보완 |
| 4-4 | 대기실 AI 좌석·역할 전환 | 요청 004 합의 | 구현·로컬 AVD 검증 완료 |
| 4-5 | 인게임 좌석 프로필·상태·대사 | 4-4 | 구현·로컬 AVD 검증 완료 |
| 4-6 | 읽기 전용 관전·공개 판정·좌석 따라가기 | 4-5 | 구현·로컬 AVD 검증 완료 |
| 4-7 | 공급자 아이콘·판 종료 결산 | 4-6 | 구현·로컬 AVD 검증 완료 |
| 인증 보완 | 계정 세션·로그아웃·Vertex 입력 검증 | 요청 007 | 구현·자동 테스트 및 AVD 저장/재접속 검증 완료 |
| 계정 지갑 | 계정별 암호화 저장·기기 지갑 이전 | 요청 008 | 구현·자동 테스트 및 합성 계정 AVD 흐름 검증 완료 |
| 4-8a | AI 모델 도감·페르소나 안내 화면 | 요청 009 | 구현·검증 완료 (커밋 48a13d6) |
| 4-8b | 기기 AI 전적·블러핑 통계 | 4-8a, 요청 010 | 구현·자동 테스트 완료 |
| 모델 연결 보완 | Vertex 호출 방식 분리 | 요청 010 | 라우팅 기반 구현·자동 테스트 완료, 신규 후보 연동 검증 대기 |
| 5 | E2E 통합 검증 및 프로덕션 안정화 | 2, 3, 4 | 통합 검증 대기 |

### 계정 세션·Vertex 보완 (2026-10-30)

- 로그인 유지 토큰은 발급 후30일 유효하며 계정 세션 재접속에도 검증한다. 로그아웃·만료 시 방 이탈, AI 호출 취소와 지갑 정리를 수행한다.
- Android 인증 정보는 별도 Keystore 키로 암호화하고 백업에서 제외한다. 오프라인 로그아웃 폐기 요청은 서버 확인까지 암호화 보관한다.
- Vertex OAuth 주소를 고정하고 리전·프로젝트·모델 경로를 검증하며 인증/생성 요청의 리다이렉트를 차단한다.
- 서버234개·Android107개 테스트, debug/release 빌드·lint 통과. API37 AVD에서 게스트 접속·암호문 저장·앱 재실행을 확인했다.
- 이 블록의 변경 범위는 요청서007을 따른다. 후속 계정 지갑 전환 결과는 아래 기록을 따른다. 실제 Google/공급자 인증 검증은 미완료다.

### 계정별 AI 지갑 (2026-10-30)

- 요청서008: 로그인 계정 기반 SQLite 암호화 저장소, 명시적 기기 지갑 이전, 다중 기기 목록 동기화와 사용 중인 키 삭제 차단.
- 서버247개·Android112개 테스트 통과. debug/release 빌드 및 lint 오류0. 기존 테스트 파일은 유지했다.
- API37 AVD의 로컬 합성 계정으로 이전 확인·취소·완료, 가짜 키 등록·입력 소거, A/B 계정 목록 분리·재접속 복원·로그아웃 후 게스트 차단을 확인했다. 캡처 차단도 유지한다.
- 실제 Google 인증과 외부 공급자 호출을 사용한 기기 간 검증은5단계에서 별도로 수행한다.

### 4-4 검증 기록 (2026-10-28)

- 기준: `e076ad7`에 포함된 공통 WebSocket·대기실 및 요청서 003의 비동기 요청 수정.
- 기존 WebSocket에 AI 지갑 세션을 연결하고 설정 화면 진입, 재접속 동기화, 지갑 백업·기기 전송 제외를 반영했다.
- AI 추가·모델/페르소나 변경·삭제, 소유자/방장 권한, 관전자 정원 제외, 전체 공개 설정, 예상 대기 시간을 연결했다. 서버 응답이 확인되어야 변경을 완료한다.
- 서버 188개·클라이언트 57개 테스트 통과. debug/release 빌드 및 Android lint 통과(오류 0, 경고 57). 경고에는 문자열 리소스 분리, 로케일 변환, 가로 화면 정책 등이 남아 있다.
- Android API 37 에뮬레이터와 비동기 가짜 공급자로 인증 정보 등록 → 모델 선택 → 좌석 추가·수정·삭제 → 역할 전환 → 앱 재시작 후 지갑·좌석 복원을 확인했다. 실제 공급자 과금 호출과 전체 관전 화면의 판 완주는 후속 검증 범위다.
- 로컬 검증은 `-PvpServerUrl=ws://10.0.2.2:8765/ws`로 별도 앱 ID(`.local`)를 사용한다. debug APK는 `adb install -r -g`로 설치하여 Android 17의 로컬 네트워크 권한을 허용한다. release는 운영 주소와 기본 네트워크 정책을 사용한다.

### 4-5 검증 기록 (2026-10-28)

- `SeatInfo`/`Protocol`이 선택적 AI 프로필을 보존하고, `ai/game/SeatProfileView`를 사람·AI 좌석에 공통 적용한다. 모델·페르소나·연결 상태와 `AI_STATUS` 힌트를 표시하며 생각 중에는 AI 표식을 점멸한다. 공급자별 아이콘은 4-7에서 연결한다.
- `InGamePresentation`은 `TALK`와 `AI_STATUS`를 후속 `game_state` 없이 즉시 반영한다. 2026-11-02 보완 기준으로 대사는 기본 8초(긴 문장 최대 12초) 동안 카드 연출 중에도 표시하고, 새 대사는 이전 대사를 교체한다. 말풍선은 본문 전체를 줄바꿈하며, 화면 중단·연결 끊김·판 종료 시 일시적 표시와 애니메이션을 종료한다.
- 온라인 플레이어에게 8종 프리셋을 2열 메뉴로 제공한다. 공개 주장만 발신에 사용하고, 1.5초 연속 입력 제한과 턴·응답 대상 변경 시 메뉴 닫기를 적용한다. 서버가 돌려준 대사만 말풍선에 표시한다.
- 내 AI 프로필에서 페르소나를 변경할 수 있다. 서버 소유권을 재확인하고 페르소나 필드만 보내며, 모델·키·추론 설정은 유지한다. 카드·익스플로잇 대상 선택은 프로필 편집보다 우선한다.
- 서버 188개·클라이언트 67개 테스트 통과. 신규 회귀 테스트 10개는 선택적 AI 해석, 이벤트 즉시 반영·만료, 잘못된 좌석 식별, 소유권과 발신 정보 범위를 검증한다.
- debug/release 빌드와 Android lint를 통과했다. lint 오류 0, 경고 57개로 4-4 검증과 동일하다.
- API 37 AVD와 가짜 공급자로 2인·6인 테이블의 카드 전달·응답, 상태 힌트·페르소나 대사, 사람 대사, 인게임 페르소나 변경, 앱 재실행 복원과 백그라운드 복귀를 확인했다. 실제 공급자 호출·장시간 단절·관전 판 완주는 5단계 검증 범위다.

### 4-6 검증 기록 (2026-10-28)

- 관전자는 `ai/spectator/SpectatorActivity`로 진입한다. 통신·화면 수명 관리, `SpectatorPlayback`의 장면 재생, `SpectatorTableView`의 표시를 분리했다. 게임 행동·대사·페르소나 변경 입력은 제공하지 않는다.
- 테이블에 전달 방향, 주장, 응답 결과와 격리소 귀속을 표시한다. 좌석을 누르면 해당 참가자를 하단에 배치하고 손패·최근 판단 근거를 따라간다. 상세 창에서 모델·페르소나·격리소와 공개 가능한 정보를 확인한다.
- 서버 `reveal`이 참일 때만 전체 손패·전달 카드·`verdict_badge`·`ai_reasons`를 표시한다. 일반 관전에서는 모델 단계에서도 비공개 필드를 제거하고, 공개된 판정 결과 카드만 이벤트로 표시한다.
- 장면 사이 최소 2.5초 읽기 시간을 두며 서버 진행은 지연시키지 않는다. 대기 장면은 최대 12개다. 큐 초과·최신으로 이동·재접속·공개 모드 변경 시 이전 장면을 폐기한다. 독립 대사·상태 이벤트는 해당 장면에 반영하고 후속 행동으로 복사하지 않는다.
- 화면 중단·연결 단절 시 손패·판단 근거·상세 창을 정리한다. 복귀 시 마지막 스냅샷으로 복원하며, 판 종료는 대기 장면을 재생한 뒤 패배 사유와 대기실 복귀를 제공한다.
- 서버 188개·클라이언트 81개 테스트 통과. 신규 14개는 공개 경계, 장면 순서·중복·읽기 시간, 이벤트 귀속·만료, 상태 식별, 큐 제한·복원·판 종료를 검증한다. debug/release 빌드 및 Android lint 성공(오류 0, 경고 55).
- API 37 AVD와 가짜 공급자로 전체 공개 AI 3명 판의 종료·대기실 복귀, 좌석 따라가기·상세, 백그라운드 복귀, 연결 단절 시 정보 정리·재접속을 확인했다. 사람 1명+AI 3명 판에서는 방의 전체 공개 설정이 켜져 있어도 손패·속마음·사전 판정이 숨겨짐을 확인했다. 최종 APK 재설치 후 진행 중 관전 복원도 확인했다.
- 실제 공급자 호출·장시간 반복 운용은 5단계에서 검증한다. 공급자 아이콘·하이라이트 칭호·사용량 결과창은 4-7 범위이며, 좌석 간 카드 이동·뒤집기 연출은 후속 화면 개선 범위다.

### 4-7 검증 기록 (2026-10-29)

- `gemini`·`claude`·`gpt`·`grok`·`deepseek`·`glm`·`llama`·`generic` 아이콘을 대기실·플레이어·관전·결산 화면에 연결했다. 알 수 없는 키는 기본 로봇으로 표시한다. 리소스 출처와 라이선스는 `client/licenses/AI-BRAND-ASSETS.md`에 기록했다.
- `AiResultActivity`에 칭호, AI별 블러핑·의심 성공률, 응답 횟수·평균 시간과 대표 판단 근거를 표시한다. 성공 장면의 근거를 우선하고, 없으면 ‘마지막 AI 판단’으로 구분한다. 근거가 없으면 만들어 표시하지 않는다.
- 서버는 판 종료에만 대표 근거를 공개하며, 대리 진행·무효 행동에 과거 AI 근거를 잘못 연결하지 않는다. 공개 결과와 소유자 전용 토큰은 판 ID·방 코드를 대조한다. 새 판·방 변경·세션 변경 시 이전 사용량을 폐기한다. 토큰은 배분 추정치이며 결제 금액이 아니다.
- `22eeb50`·`88efb75`의 용어와 플레이어 연출을 유지했다. 6인 AI 말풍선 여백, 연출 중 후속 턴 힌트·타이머, 종료 연출보다 먼저 도착하는 대기실 상태 처리를 보완했다. 하단 위험 경고는 별도 한 줄로 제한한다.
- 서버 193개·Android 90개 테스트 통과. 기존 테스트는 유지하고 종료 근거·공개 경계·판 식별·캐시 정리·아이콘 매핑 회귀 테스트를 추가했다. debug/release 빌드와 lint 성공(오류 0, 경고 55). 실제 공급자 호출·장시간 반복은 5단계 범위다.
- API 37 AVD와 가짜 공급자로 사람 1명+AI 5명 판 종료·결산·대기실 재진입, 본인 토큰만 표시되는 흐름을 확인했다. 최종 서버·APK에서는 전원 AI 4명 관전 판이 37턴에 종료됐으며, 관전 결산 진입과 다른 소유자 토큰 미표시, 결산 중 새 판 시작 시 관전 화면 전환을 확인했다. 별도 합성 6인 상태에서 7종 격리·동종 3장 위험 경고가 한 줄을 유지하고 중앙 영역을 밀어 올리지 않는 배치를 확인했다.
- 관전 화면의 카드 이동·뒤집기 연출 통합은 별도 개선 항목이며, 이번 결산 연결로 자동 적용되지는 않는다.

### 공통 인게임 관전 통합 (2026-10-29)

- 요청서 006에 따라 `SpectatorActivity`를 `GameActivity`의 관전 진입점으로 통합했다. 별도 `SpectatorTableView`는 제거하고 플레이어와 같은 레이아웃·손패·좌석·카드 이동·뒤집기·격리소 귀속·종료 화면을 사용한다. 위 4-6 기록은 최초 구현 당시 구조다.
- `SpectatorSnapshot`이 서버 공개 정책을 적용한 뒤 선택 좌석의 읽기 전용 `GameView`를 만든다. 관전 입력은 화면·모델·클라이언트 발신 경로에서 차단하며, 좌석 터치는 시점만 변경한다. 기존 `SpectatorPlayback`은 기존 테스트와 함께 보존하지만 현재 화면 경로에서는 사용하지 않는다.
- 일반 관전은 뒷면·장수·공개 격리소를 표시하고 전체 공개 관전에서만 손패·속마음·사전 진실/블러핑 배지를 표시한다. 읽기 시간·대기 장면 제한과 공개 해제·중단·재접속 시 정보 정리를 유지한다.
- 입장 시 플레이어·관전자 역할을 선택할 수 있다. 기존 서버의 `join_room.role`을 사용하며 좌석이 찬 대기실에도 관전 입장이 가능하다. 게임 진행 중 신규 입장 제한은 기존 서버 규칙을 따른다.
- 공통 화면의 후속 연출 변경은 두 모드에 함께 적용한다. 신규 행동·프로토콜을 추가할 때의 수정 위치와 검증 경계는 요청서 006에 정리했다. AI 도감·누적 전적(4-8)과 실제 공급자·장시간 안정성 검증(5단계)은 후속 범위다.
- 서버 195개·Android 99개 테스트 통과. debug/release 빌드 및 lint 성공(오류 0, 경고 55). 기존 테스트 파일은 수정하지 않았다.
- API 37 AVD와 가짜 공급자에서 전체 공개 AI 6명 판이 46턴에 같은 바이러스 4장으로 종료되고, 공통 종료 안내 → AI 결산 → 대기실 복귀가 정상 동작했다. 사람 1명+AI 5명 판에서는 전체 공개 설정이 켜져 있어도 손패·속마음·사전 판정이 숨겨짐을 확인했다.
- 좌석 전환, 긴 상세창 스크롤·닫기, 백그라운드 복귀, 연결 단절 시 정보 정리와 선택 좌석 복원, 게임 행동 미전송을 확인했다. 2인 연습의 카드 선택·상대 지정·주장 제출·판정 후 다음 턴 진행도 유지된다.

```mermaid
flowchart LR
    S0["0 환경"] --> S1["1 독립 모듈"]
    S1 --> S3["3 실제 공급자"]
    S1 --> S2["2 로비 연동"]
    R1["요청 001 합의"] --> S2
    S2 --> S4["4 Android"]
    C["클라이언트 WebSocket·대기실"] --> S4
    S3 --> S5["5 통합 검증 및 안정화"]
    S4 --> S5
```

## 공통 규칙

- 테스트 실행 (서버 폴더에서): `python -m unittest discover -s tests -v`
- 새 테스트 파일 이름: `server/tests/test_ai_<모듈>.py`
- 모든 단계의 공통 완료 조건: **기존 테스트 포함 전체 테스트 통과**
- 커밋 메시지: 기존 형식을 따라 `AI: <내용>` (예: `AI: 모델 카탈로그와 추론 수준 추가`)

---

## 0. 개발 환경과 기준 테스트

- 작업
  1. Python 3.12 설치, `server/.venv` 가상환경 생성
  2. `pip install -r requirements-dev.txt`
  3. 테스트 실행
- 완료 조건: 기존 테스트 전부 통과 (실패하면 AI 작업 전에 원인을 기록하고 KRaleph0님께 공유)

---

## 1. 서버 독립 모듈 (기존 파일 수정 없음)

### 1-1. 추론 수준과 모델 카탈로그
- 파일: `ai/__init__.py`, `ai/levels.py`, `ai/catalog.py`, `ai/models.json`
- 작업
  - `ReasoningLevel` enum: `LOW`, `MEDIUM`, `HIGH` (값 `low`/`medium`/`high`), 화면 표기 `낮음/중간/높음`
  - `ModelSpec` dataclass (명세 12장 필드, `supports_reasoning: bool = True`, `is_dynamic: bool = False` 포함), `load_catalog(path)`, `get(key)`, `by_provider(provider)`
  - **동적 모델 스펙 합성 (`DynamicModelSpec`)**:
    - `synthesize_dynamic_model(model_id, provider, display_name=None) -> ModelSpec`
    - 공식 `display_name`이 있으면 우선 사용하고, 없을 때만 정규식 기반 표시 라벨 정제 (예: `gemini-4.0-argon-preview` → `Gemini 4.0 Argon`, 일괄적인 `(최신)` 접미사는 붙이지 않고 `is_dynamic=True`로 구분)
    - 공급자/모델명 기반 `icon_key` 자동 결정 (`gemini`, `claude`, `gpt`, `generic`)
    - 공급자별 기본 추론 파라미터 매핑 (Gemini: `thinking_level`, Claude/OpenAI: `effort`)
  - 검증: 키 중복 금지, 정적 카탈로그 모델은 `reasoning`에 3단계가 모두 있어야 함, `provider`·`endpoint` 허용 값 확인, `icon_key` 허용 값(`gemini`/`claude`/`gpt`/`generic`)
  - `models.json`은 예시 항목 몇 개로 시작 (실제 목록은 3-6에서 확정)
  - `ai/__init__.py`: AI 패키지 import 실패 시 `AI_AVAILABLE = False` (명세 N4)
- 완료 조건 / 테스트 (`test_ai_catalog.py`)
  - 정상 카탈로그 로드
  - 3단계 중 하나라도 없으면 로드 실패
  - 키 중복이면 로드 실패
  - 모르는 `icon_key`면 로드 실패
  - 동적 모델 합성: 공식 `display_name` 우선 적용 검증, 미제공 시 정규식 라벨 정제·`is_dynamic=True`·`icon_key` 자동 판별 검증

### 1-2. 가능한 행동 목록
- 파일: `ai/legal.py`
- 작업: `legal_actions(view) -> LegalActions`
  - `PLAY`: 손패 카드 id 목록, 대상 좌석 목록(나 제외), 주장 후보 8종
  - `RESPOND` (확인 전): `declare true/false`, 그리고 `can_pass`이고 `pass_targets`가 있으면 `peek`
  - `RESPOND` (확인 후, `transfer.card`가 있음): `pass`만 — 대상은 `pass_targets`, 주장 8종
  - `EXPLOIT`: 방 설정이 `exploits: true`이고 조건 충족 시 `use_exploit` 후보 목록 포함 (`CHOOSE_EXPLOIT` 보유 한도 초과는 `llm=False`로 규칙 봇 위임)
  - 내 차례가 아니면 빈 목록
- 완료 조건 / 테스트 (`test_ai_legal.py`, 실제 `Game`으로 상태를 만들어 검사)
  - 각 단계별 목록이 정확함
  - 캡차(`can_pass=False`)면 `peek` 없음
  - 넘길 대상이 없으면 `peek` 없음
  - 확인 후에는 `declare`, `peek`이 없음

### 1-3. 프롬프트 생성
- 파일: `ai/prompt.py`
- 작업: `build_prompt(view, history, seat_names) -> PromptParts(system, user)`
  - 시스템: 규칙 요약(확정 결정사항 기준), 출력 JSON 형식 (행동 필드 + 하스스톤 스타일 대사 `preset_id` 및 1문장 판단 근거 `reason` 선택 필드 포함), "목록에 있는 값만 사용"
  - 사용자: 내 좌석, 손패, 각 플레이어 손패 수·격리소, 전달 중 카드, 종류별로 확인 가능한 장수, 최근 공개 기록(최대 30개), 가능한 행동 목록 및 사용 가능한 대사 프리셋 목록
  - 입력은 `view`와 그 좌석이 받은 이벤트뿐 (`Game` 객체를 받지 않음)
- 완료 조건 / 테스트 (`test_ai_prompt.py`)
  - 같은 입력이면 같은 출력
  - 가능한 행동 목록의 카드 id·좌석이 모두 들어 있음
  - 다른 플레이어의 손패 카드 id가 들어가지 않음 (실제 `Game`으로 확인)

### 1-4. 응답 해석
- 파일: `ai/parse.py`
- 작업: `parse_action(text, legal) -> dict` (클라이언트 메시지와 같은 형식, 선택 필드 `preset_id`·맥락 치환 대사 텍스트 및 `reason` 판단 근거 요약 포함) 또는 `ParseError`
  - 코드 블록·앞뒤 잡문 제거 후 첫 JSON 객체
  - `action` → `type` 변환, 필드 타입 검사, `legal`에 없는 값이면 오류
  - `preset_id` 검증 및 맥락 템플릿(`{claim}` 등) 치환 대사 생성, `reason` 문자열 길이 정리 (`preset_id`나 `reason`만 잘못된 경우 행동은 유지하고 해당 부가 필드만 무시)
- 완료 조건 / 테스트 (`test_ai_parse.py`)
  - 정상 행동(`play`, `declare`, `peek`, `pass`, `use_exploit`) 및 `preset_id`·`reason` 정상 파싱/템플릿 치환
  - 코드 블록으로 감싼 응답
  - JSON 아님 / 필드 누락 / 목록에 없는 카드 → `ParseError`
  - 확인 전 `pass`, 확인 후 `declare` → `ParseError`

### 1-5. 오류 분류
- 파일: `ai/errors.py`
- 작업: `AiErrorKind` (`AUTH`, `LIMIT`, `MODEL`, `TEMPORARY`, `OUTPUT`), `AiError(kind, user_message, is_reasoning_param_error=False)`, 종류별 정책(재시도 여부, 판 끝까지 규칙 봇 여부, 알림 대상) — 명세 8장 표
- 완료 조건 / 테스트 (`test_ai_errors.py`): 종류별 정책 값 및 추론 파라미터 비호환 400 구분 확인

### 1-6. Provider 인터페이스와 가짜 Provider
- 파일: `ai/providers/__init__.py`, `ai/providers/base.py`, `ai/providers/fake.py`
- 작업
  - `ProviderRequest(model: ModelSpec, reasoning, system, user, timeout_s)`
  - `ProviderResult(text, model_id, input_tokens, output_tokens)`
  - `DiscoveredModel(model_id: str, display_name: str | None = None, supports_reasoning: bool = True)`
  - `class Provider(Protocol): async def complete(self, req, secret) -> ProviderResult` — 실패 시 `AiError`
  - `async def list_models(self, secret, meta) -> list[DiscoveredModel]`
  - `async def probe_model(self, model_id, secret, meta) -> DiscoveredModel` — 공급자별 최소 출력 제약과 사고 토큰 예산을 고려한 단답 요청으로 모델 호출 가능 여부 및 정상 종료(`finish_reason`) 검증
  - `FakeProvider`: 미리 넣은 응답·`AiError`·지연을 차례로 돌려주고, 받은 요청을 기록
- 완료 조건 / 테스트 (`test_ai_fake_provider.py`): 응답 순서, 오류, 지연(짧은 값), 요청 기록, 단건 `probe_model` 검증

### 1-7. 이중 키 암호화와 AI 지갑
- 파일: `ai/credentials.py`, `requirements-ai.txt`(`cryptography`)
- 작업 (명세 6.3~6.5)
  - `derive_wallet_key(master_key, device_key, wallet_id)` — HKDF-SHA256 (`ikm = master_key + device_key (64B)`, `salt = wallet_id.encode("utf-8")`, 도메인 분리 `info=b"vp-wallet-enc-v1"` / 확인용 토큰은 `info=b"vp-wallet-auth-v1"`)
  - `compute_key_fingerprint(master_key, secret)` — `HMAC-SHA256(master_key, b"vp-key-fp-v1", secret)`으로 동일 지갑 내 중복 키 등록 식별
  - `encrypt(wallet_key, plaintext, aad)`, `decrypt(...)` — AES-256-GCM, 96비트 무작위 nonce
  - 지갑 확인값: 도메인 분리된 확인 키 해시를 저장, 열 때 상수 시간(`hmac.compare_digest`) 비교
  - `OpenWallet` (메모리 전용, `repr`에 키 노출 금지)
  - `CredentialStore` 인터페이스, `JsonFileCredentialStore` (`server/data/ai_wallets.json`, 암호문만 저장)
  - `mask_hint(secret)` → `…a1B2`
- 완료 조건 / 테스트 (`test_ai_credentials.py`)
  - 암호화 → 복호화 왕복
  - 다른 기기 키, 다른 마스터 키, 다른 `wallet_id`, 다른 credential id(AAD)로는 복호화 실패
  - 동일 지갑 내 같은 비밀 값 중복 등록 거부 (`key_fingerprint` 검사)
  - 저장 파일 내용에 비밀 문자열이 없음
  - `repr(OpenWallet)`, `repr(credential)`에 비밀·키가 없음
  - 다른 지갑의 인증 정보는 조회·삭제 불가

### 1-8. 사용 한도 및 일일 집계 영속화
- 파일: `ai/limits.py`, `ai/presets.json`
- 작업 (명세 7장)
  - 프리셋 로드 (`gemini_free`, `gemini_paid`, `openai_default`, `anthropic_default`, `custom`)
  - `UsageLimiter`: 인증 정보별 비동기 Lock 직렬화, 분당 호출(슬라이딩 윈도), 하루 호출(프리셋의 초기화 시각 기준), 판별 호출 집계
  - **호출 전 선차감(Pre-increment) 및 즉시 영속화**: `acquire()` 승인 즉시 호출 카운터를 `+1` 차감하고 디스크(`server/data/ai_usage.json`)에 플러시하여 서버 비정상 종료 시 한도 우회 방지 (호출 완료 후 입출력 토큰 수 추가 기록)
  - 우회 2번째 호출(`pass`)·재시도는 분당/하루/판 한도에 모두 반영, 연결 확인·`probe_ai_model`은 분당/하루 한도에 반영
  - `async acquire(credential_id, game_id, deadline) -> Allowed | LimitReached(kind, reset_at)` — 분당 한도면 마감 안에서 기다림
  - `estimate_wait(rpm, ai_count)` — 대기실 안내용
  - 시계 주입 가능 (테스트용)
- 완료 조건 / 테스트 (`test_ai_limits.py`)
  - 분당 한도 안에서는 바로 허용, 넘으면 대기 후 허용
  - 대기가 마감을 넘으면 `LimitReached`
  - 하루 한도·판 한도 도달 (우회 2번째 호출 및 재시도 포함 검증)
  - 초기화 시각이 지나면 하루 집계가 다시 0
  - `acquire` 직후 프로세스 재시작을 가정해 새 `UsageLimiter` 인스턴스로 재로드해도 선차감된 당일 누적치 유지

### 1-9. 관전자 view
- 파일: `ai/spectate.py`
- 작업: `spectator_view(game, reveal: bool, ai_reasons: dict[int, str] | None = None) -> dict` (명세 10.1), `event_visible_to_spectator(event, reveal)`
- 완료 조건 / 테스트 (`test_ai_spectate.py`)
  - 일반(`reveal=False`): `hand`·`transfer.card`·`exploit`·`ai_reasons` 없음, 비공개 이벤트 차단
  - 공개(`reveal=True`): 모두 포함 (`ai_reasons` 포함)
  - `peek` 직후 상태에서도 일반 관전에 카드가 없음

### 1-10. AI 좌석과 닉네임
- 파일: `ai/seat.py`, `ai/nicknames.py`
- 작업
  - `AiSeat` dataclass (명세 5.1)
  - `validate_new_seat(model_key, credential, reasoning)`: 카탈로그 또는 해당 인증 정보에서 확인된 동적 모델, 3단계 중 하나
  - `assign_nicknames(ai_seats, taken_names, rng)`: 목록에서 겹치지 않게 배정 (목록이 모자라면 `이름2`)
  - `display_subtitle(seat)` → `"Gemini 3.8 Flash · 높음"` (추론 미지원 폴백 시 `"모델명 · 기본"`)
- 완료 조건 / 테스트 (`test_ai_seat.py`)
  - 잘못된 모델·인증 정보·추론 수준 거부
  - 닉네임이 서로, 그리고 사람 닉네임과 겹치지 않음
  - 보조 설명 문자열

### 1-11. AiRunner
- 파일: `ai/runner.py`
- 작업 (명세 5.2~5.3). 로비에 직접 의존하지 않고 콜백을 주입받는다.
  - `AiRunner(submit, provider_for, open_secret, limiter, catalog, clock, bot_delay_s=1.5, deadline_s=45.0)`
  - `feed(ai_sid, msg)`: `game_event`는 좌석별 기록에 추가, `game_state`는 내 차례이고 **아직 처리하지 않은 새 `seq`**일 때만 비동기 태스크(`asyncio.create_task`)로 호출 시작 (타 플레이어 재접속/끊김으로 인한 동일 `seq` 중복 `game_state` 무시)
  - **마감 안전 마진**: 작업 마감 시각은 `now + min(timer.seconds_left, deadline_s) - 3.0`으로 설정해 로비 `_auto_play`와의 동시 제출 경합 방지
  - **비동기 동시성 및 최소 표시 간격 보장**: 정상 LLM 응답, `FALLBACK` 상태의 규칙 봇 대체 응답, `CHOOSE_EXPLOIT` 모두 비동기 태스크 분리 + 시작 후 최소 `bot_delay_s`(1.5초) 경과 후 `submit(ai_sid, seq, action, notice)` 호출
  - **추론 파라미터 400 폴백 및 상태 캐싱**: 추론 파라미터가 포함된 호출이 추론 파라미터 비호환 400 오류(`is_reasoning_param_error=True`)를 반환하면 추론 파라미터를 제거해 1회 자동 재시도하고, 그 재시도가 `200 OK`로 성공한 경우에만 해당 모델 스펙에 `supports_reasoning = False`를 캐싱하여 다음 턴부터는 즉시 일반 호출 수행
  - 실패 시 `bot.decide(view)`로 대체 행동 + `AI_FALLBACK` 알림
  - 더 큰 `seq`가 오거나 방이 종료되면 진행 중 태스크 취소(`cancel`)
  - 연속 실패 3회·`AUTH`·`LIMIT`(하루/판)·`MODEL`이면 판 끝까지 규칙 봇
- 완료 조건 / 테스트 (`test_ai_runner.py`, `IsolatedAsyncioTestCase` + `FakeProvider`)
  - 정상 응답이 제출됨 (빠른 응답이어도 최소 `bot_delay_s` 이후 비동기 제출 확인)
  - 동일 `(ai_sid, seq)`의 중복 `game_state`가 들어와도 진행 중인 호출이 재시작되지 않음
  - 잘못된 응답·오류·타임아웃 → 규칙 봇 행동 + `AI_FALLBACK`
  - 추론 파라미터 비호환 400 오류 시 파라미터 제거 후 1회 재시도 성공 및 다음 턴 캐싱 확인 (일반 400 오류는 캐싱하지 않음 확인)
  - 응답 도중 `seq`가 바뀌면 제출하지 않음
  - 우회: `peek` 제출 → 다음 `game_state`(카드 보임, 새 `seq`)에서 두 번째 호출 → `pass` 제출
  - 호출 중 추론 수준을 바꾸면 그 호출은 이전 값, 다음 호출은 새 값 (FakeProvider 요청 기록으로 확인)
  - 연속 3회 실패 후에는 provider를 부르지 않고 `bot_delay_s` 간격으로 규칙 봇 행동 제출

### 1-12. 페르소나·상태 힌트·관전 배지·통계 칭호·빠른 설정 백엔드 확장
- 파일: `ai/seat.py`, `ai/prompt.py`, `ai/spectate.py`, `ai/runner.py`, `ai/credentials.py`, `ai/providers/discovery.py`
- 작업:
  1. **AI 페르소나/플레이스타일 태그 (`AiPersona`)**:
     - `balanced`(정석형), `bluffer`(타짜 블러퍼), `detective`(냉철한 탐정), `trickster`(교란 트릭스터) 4종 정의.
     - `AiSeat.persona` 추가 및 `display_subtitle` 반영, `build_prompt`에서 페르소나별 전략 지침 및 선호 대사 톤 주입.
  2. **턴 대기 중 단계별 마이크로 행동 상태 연출 (`compute_thinking_hint`)**:
     - 게임 단계(`PLAY`, `RESPOND` 확인 전, `RESPOND` `peek` 직후 우회 2단계) 및 한도 대기(`WAITING_LIMIT`) 상황에 맞춘 생동감 있는 상태 코드·한국어 연출 문구 생성 및 `AiRunner`의 `on_status_change` 콜백 통지.
  3. **전체 공개 관전 전용 '진실/블러핑 판정 배지' (`spectator_view` 확장)**:
     - `reveal=True`(사람 0명 AI 전용 판)에서 카드가 전달 중일 때 실제 카드와 주장(`claim`)을 대조해 `is_bluff`(`True`/`False`)와 `verdict_badge`(`"TRUTH"` / `"BLUFF"`)를 자동 부착하고, 일반 관전(`reveal=False`)에서는 완전 제거.
  4. **판 종료 결과창 'AI 하이라이트 칭호 배지' (`compute_post_game_awards`)**:
     - 판 종료 시 좌석별 통계(`AiSeatStats`)를 비교해 `오늘의 사기꾼(BEST_BLUFFER)`, `인간 거짓말 탐지기(SHARP_DETECTIVE)`, `번개 두뇌(SPEED_DEMON)`, `무결점 포커페이스(POKER_FACE)` 등 하이라이트 칭호 배지를 자동 산출.
  5. **모바일 원탭 빠른 시작 도우미 (`detect_provider_from_secret` & `recommend_quick_setup`)**:
     - 붙여넣은 키 문자열 패턴(`AIza...`, `sk-ant-...`, `sk-...`, 서비스 계정 JSON)만으로 공급자를 자동 판별하고, 대표 추천 모델(예: `gemini/gemini-3.8-flash`)과 안전 한도 프리셋을 즉시 추천.
- 완료 조건 / 테스트 (`test_ai_enhancements.py`)
  - 페르소나별 프롬프트 지침 주입 및 보조 설명 표시 확인
  - 단계별(`PLAY` / `RESPOND` / `peek` 이후 / 한도 대기) 마이크로 상태 문구 및 콜백 호출 확인
  - 전체 공개 관전에서 진실/블러핑 배지 정확성 및 일반 관전에서 비노출 보장 확인
  - 판 종료 통계 기반 하이라이트 칭호 배지 부여 확인
  - 비밀 값 패턴별 공급자 자동 감지 및 원탭 추천 설정 반환 확인

---

## 2. 로비 연동 (요청 001 합의 후)

### 2-1. 로비 hook 지점
- 파일: `virus_poker/lobby.py` (요청 001에서 합의한 줄만), `ai/hooks.py`의 `NullHooks`
- 작업: 요청 001 목록대로 hook 호출, `Room.action_seq` 단조 증가 및 `_state_msg`의 `seq` 포함, `ai:` 가상 좌석 분기(`_start_game`, `_ai_due`, `_receivers`), 관전자 예외 방어(`_leave`, `_game_message`의 `s.id in room.seats` 검사), `submit_ai_action`의 `seat not in room.bots` 검사 추가. 기본값 `NullHooks`는 지금과 똑같이 동작
- 완료 조건: 기존 테스트가 **한 줄도 고치지 않고** 통과. KRaleph0님 리뷰 완료

### 2-2. AI 좌석 추가·수정·삭제, 페르소나 설정, 역할 변경, 대사 프리셋
- 파일: `ai/hooks.py`
- 작업: `add_ai_seat`(`persona` 포함), `update_ai_seat`, `remove_ai_seat`, `set_role`, `talk` 핸들러(`talk`는 `acted_at`·`action_seq` 미변경), `room` 메시지에 `ai_seats`·`role` 추가, 행동 및 `talk` 시 `TALK` 이벤트 브로드캐스트
- 완료 조건 / 테스트 (`test_ai_lobby.py`)
  - 플레이어·관전자 모두 추가 가능(페르소나 지정 포함), 정원 초과 거부
  - 소유자만 수정, 방장은 남의 AI 삭제 가능·수정 불가
  - 다른 사람 인증 정보 id로 추가 거부
  - 대기실에서 소유자가 나가면 그 사람의 AI 삭제
  - 관전자는 정원에 포함되지 않음, 게임 중 관전자가 나가도 `ValueError` 없이 정상 퇴장

### 2-3. AI 포함 게임 시작
- 작업: 좌석 = 플레이어 + AI 좌석(`ai:<id>`), 닉네임 배정, `game_state.seats[i].ai`, `_start_game` 시 `action_seq` 증가
- 완료 조건 / 테스트
  - 사람 0명(방장 관전) + AI 2명 시작 가능
  - 좌석 수 = 플레이어 + AI, 6 초과 불가
  - AI 좌석 표시 정보(닉네임, 모델, 추론 수준, 페르소나, 추가한 사람)

### 2-4. AI 행동 제출, 마이크로 상태 브로드캐스트와 안전망
- 작업: `submit_ai_action(ai_sid, seq, msg, notice)` (진행 중 게임 여부·`action_seq == seq`·현재 차례 좌석·`seat not in room.bots` 검사), AI 생각 시작·우회 확인 후 고민·분당 한도 대기 시 `AI_STATUS`(마이크로 행동 힌트) 이벤트 브로드캐스트, `_ai_due`의 AI 분기(`AI_DEADLINE_S = 45.0`), `AI_FALLBACK` 이벤트

- 완료 조건 / 테스트 (`FakeClock` 사용)
  - 순번이 다르면 무시
  - 규칙상 불가 행동은 상태 변화 없음
  - 마감이 지나면 규칙 봇이 두고 `AI_FALLBACK {reason: AI_TIMEOUT}`
  - 사람 좌석의 기존 대리 진행 동작은 그대로 (기존 테스트)

### 2-5. 관전자 메시지와 전체 공개 (진실/블러핑 배지 + 속마음 중계)
- 작업: 관전자에게 `spectator_state`와 볼 수 있는 이벤트 전송, `reveal_to_spectators`, 판 시작 시 공개 여부 확정, 전체 공개 시 전달 카드의 진실/블러핑 판정 배지(`verdict_badge`) 및 AI 최근 판단 근거(`ai_reasons`) 포함
- 완료 조건 / 테스트
  - 사람이 있는 판: 관전자 메시지 전체를 검사해 손패·`transfer.card`·`verdict_badge`·비공개 이벤트·`ai_reasons`가 없음
  - AI만 있는 판 + 설정 켬: 모두 보임 (`verdict_badge`, `ai_reasons` 포함)
  - 사람 1명이라도 있으면 설정을 켜도 일반 관전
  - 관전자의 게임 행동은 `ValueError`가 아닌 `error`(`ProtocolError`) 반환

### 2-6. 게임 중 추론 수준 변경과 소유자 이탈
- 작업: 게임 중 `update_ai_seat`는 `reasoning`(및 `persona`) 변경 허용, `AI_REASONING_CHANGED` 이벤트, 소유자 명시적 이탈(`leave_room`) 시 그 AI는 규칙 봇, 방의 모든 사람이 나가 방이 닫히면 진행 중 AI 태스크 취소
- 완료 조건 / 테스트
  - 소유자가 아니면 거부
  - 게임 중 모델·인증 정보 변경 거부
  - 소유자가 `leave_room`으로 나가면 이후 그 좌석은 provider 호출 없이 규칙 봇

### 2-7. 지갑·인증 정보·원탭 추천·한도·판 종료 통계(하이라이트 칭호 포함) 및 세션 수명 유지
- 작업: `ai_wallet_open`, `add_credential`(공급자 자동 감지·확인·모델 조회·원탭 추천 설정 포함), `probe_ai_model`(단건 모델 검증 등록), `update_credential`, `remove_credential`, `check_credential`, `list_ai_models`, `ai_notice`, 판 종료 시 `ai_usage` 및 `last_result.ai_stats`(호출 수, 토큰 수, 평균 응답 시간, 블러핑 시도/성공, 의심 시도/적중, 하이라이트 칭호 `awards` 집계)
- 완료 조건 / 테스트
  - **가짜 비밀 문자열을 등록한 뒤 테스트 중 나온 모든 Outbox를 JSON 직렬화해 그 문자열이 없음**
  - 지갑을 열지 않은 세션은 인증 정보 요청 거부
  - 다른 세션의 지갑 인증 정보 접근 불가
  - 판 종료 시 AI별 호출·토큰·블러핑·의심·응답 시간 통계 및 하이라이트 칭호(`awards`)가 정확히 집계됨
  - **일시적 연결 끊김(`disconnect`) 후 재접속 유예 기간 동안에는 세션의 `OpenWallet`이 유지되어 AI 호출이 계속 동작하고, 세션 최종 만료(`_expire`) 시 메모리에서 지갑 키가 삭제됨**

### 2-8. app.py 연결
- 파일: `server/app.py` (요청 001 합의 범위), `ai/hooks.py`
- 작업: `AI_AVAILABLE`이고 `VP_CREDENTIAL_KEY`가 있으면 hook·`AiRunner` 생성, dispatch에서 `ai:` 주소는 `AiRunner.feed`로
- 완료 조건 / 테스트
  - AI 패키지·마스터 키가 없으면 기존과 똑같이 동작 (기존 `test_app.py` 통과)
  - `FakeProvider`로 AI 3명 + 관전자 1명 판이 WebSocket 테스트에서 `GAME_OVER`까지 진행

### 2-9. 프로토콜 문서
- 작업: 명세 9장을 `PROTOCOL.md`에 반영 (요청 001에서 정한 방식대로)
- 완료 조건: KRaleph0님 확인

---

## 3. 실제 공급자 연결

각 어댑터는 HTTP 목(mock)으로 요청 형식과 오류 분류만 테스트하고, 실제 호출은 3-6 스크립트로 확인한다. 주요 공급자 연동 우선순위에 따라 순차적으로 진행한다.

| 단계 | 내용 | 완료 조건 / 테스트 |
|---|---|---|
| 3-1 | Gemini — AI Studio (`gemini_provider.py`) | `thinking_level`/`thinking_budget` 대응, JSON 출력 설정, 429→`LIMIT`, 401/403→`AUTH`, 404→`MODEL`, 타임아웃→`TEMPORARY` |
| 3-2 | Vertex AI — 서비스 계정 토큰(`vertex_auth.py`, `asyncio.to_thread`로 갱신), Vertex Gemini, Vertex Claude | 토큰 캐시·만료 전 갱신, 리전 반영, 오류 분류 |
| 3-3 | OpenAI (`openai_provider.py`) | `reasoning.effort` 대응, `max_output_tokens >= 16` 준수, 오류 분류 |
| 3-4 | Anthropic (`anthropic_provider.py`) | `thinking` (`temperature` 제외, `max_tokens > budget_tokens`) + `effort` 대응, 오류 분류 |
| 3-5 | 하이브리드 모델 탐색 (`list_models` & `probe_model`) | • AI Studio / Anthropic: 공식 `display_name` 우선 채택 및 비텍스트/구버전 스냅샷 필터링<br>• OpenAI: 허용 접두사 화이트리스트 + 비호환 변종(`realtime`, `audio`, `search`, 날짜 스냅샷) 차단<br>• Vertex AI 및 신규 모델: 공급자별 최소 출력 제약과 추론 토큰 예산을 반영한 단건 요청(`probe_model`) 및 정상 종료 확인 후 `DynamicModelSpec` 합성 등록 |
| 3-6 | `scripts/ai_probe.py` + 카탈로그 확정 | 실제 키로 카탈로그 모델 × 3단계 호출 성공, 단건 Probe 및 400 Fallback 상태 캐싱 동작 확인, `models.json`의 `verified_at` 기록, `presets.json` 값 확인 |

---

## 4. Android 화면 (클라이언트 WebSocket·대기실 이후)

| 단계 | 내용 | 완료 조건 / 테스트 |
|---|---|---|
| 4-0 | Android Studio 설치, 프로젝트 빌드 | `gradlew test` 통과, 에뮬레이터 실행 |
| 4-1 | 모델 클래스와 JSON 해석 (`AiSeatInfo`, `ModelInfo`, `CredentialSummary`, `UsageSummary`) | JUnit 해석 테스트 |
| 4-2 | 기기 키·지갑 (`SecureRandom` 32B `device_key`를 생성해 Android Keystore `AES/GCM/NoPadding` 키로 Envelope Wrapping 보관, 지갑 `SharedPreferences`는 `backup_rules.xml`/`data_extraction_rules.xml`에서 백업 제외, 복호화 실패 시 재생성, `welcome` 수신 시마다 `ai_wallet_open` 자동 전송) | 앱 재시작 후에도 같은 지갑 복원, Keystore 유실 시 안전한 초기화 복구, 키가 로그에 안 나옴 |
| 4-3 | 설정 > AI 연결 화면 (키 붙여넣기 시 공급자 자동 감지 + 대표 모델/무료 한도 원탭 빠른 시작, 목록, 파일 선택기, 고급 모델 ID 직접 검증 추가, `FLAG_SECURE`) | 원탭 등록·수정·삭제·연결 확인·단건 모델 검증 동작 |
| 4-4 | 대기실 AI 좌석 UI (추가, 4종 페르소나[`정석파`/`승부사`/`탐정`/`교란꾼`] 선택 칩 — 추론 조건은 단일 최적값 자동 적용, 카드 표시, 소유자·방장 권한, 역할 전환, 예상 대기 안내) | 권한별 버튼 및 페르소나 태그 표시가 맞음 |
| 4-5 | 인게임 좌석 프로필 카드 UI (사람/AI 공통 규격, 닉네임·모델·페르소나·아이콘, 단계별 'AI 생각 중…' 마이크로 행동 연출 애니메이션, 하스스톤식 대사 휠 프리셋 메뉴, 말풍선 렌더링, 내 AI 페르소나 변경) | 좌석별 프로필, 마이크로 행동 상태 연출 및 대사 말풍선 렌더링 확인 |
| 4-6 | 관전 화면 (읽기 전용, 전체 공개 시 손패 앞면 + 전달 카드의 `[🟢 진실 / 🔴 블러핑!]` 실시간 배지 + AI 속마음(`ai_reason`) 말풍선 표시, 대사·속마음 가독성을 위한 **턴 전환 최소 2.5초 리딩 템포 버퍼**, 좌석 터치 시 관전 따라가기) | 입력 불가, 공개 여부별 배지·속마음 표시, 리딩 버퍼 및 뷰포트 전환 |
| 4-7 | AI 아이콘 리소스와 `icon_key` 매핑, 판 종료 결과창 'AI 하이라이트 칭호 배지(`오늘의 사기꾼`, `인간 거짓말 탐지기` 등)' + **'결정적 순간의 AI 속마음 1줄 공개'** + 사용량 요약 | 모르는 키는 `generic` 기본 아이콘, 하이라이트 칭호 배지·속마음 1줄·요약 통계 정상 출력 |
| 4-8a | AI 모델 도감 & 페르소나 안내 화면 (`AiCodexActivity` — 2열/1열 반응형 모델 카드 그리드, 공식 브랜드 아이콘, 상태 배지, 터치 상세창 팝업, 4종 페르소나 가이드 및 대표 대사, 몰입형 전체화면 및 48dp 터치 타겟) | 요청 009 합의 | 구현·검증 완료 (커밋 48a13d6) |
| 4-8b | 로컬 기기 누적 AI 매치 전적 & 블러핑 통계 화면 | 요청 010 | 구현·자동 테스트 완료 |

---

## 5. E2E 통합 검증 및 프로덕션 안정화

- 전원 AI 대전 통합 시나리오 테스트 (관전 + 전체 공개 모드)
- 실제 공급자 API 연동 부하 및 토큰/비용 레이트 리밋 모니터링 검증
- 네트워크 불안정 환경에서의 자동 복구 및 Graceful Fallback 검증
- 장시간 세션 유지 및 리소스 누수(Memory leak, WebSocket connection leak) 점검
