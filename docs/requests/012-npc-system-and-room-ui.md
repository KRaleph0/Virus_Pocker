# 012. 고정 6인 NPC 대전 상대 전환 및 대기실·인게임 UI 개편

| 항목 | 내용 |
|---|---|
| 요청 | semplicevita |
| 담당 | semplicevita, KRaleph0 |
| 상태 | 진행 중 (블록 1~9 구현 완료 · 블록 10~12 예정) |
| 관련 명세 | `docs/NPC_OPPONENT_DESIGN.md` |

## 1. 배경 및 목적

기존의 모델·추론 단계·4종 페르소나 선택 방식과 모델 도감/전적 화면을 개편하여, 사용자가 대기실에서 고유한 이름·초상·성격을 가진 **6명의 고정 NPC(`사이퍼`, `레이븐`, `루크`, `바이트`, `제트`, `모카`)**를 선택해 대국할 수 있도록 전환한다.
동시에 LLM 호출 실패나 소유자 이탈 시에도 동일한 NPC 성향과 대사를 유지하는 `npc_bot` 대리 진행 경로를 연결하고, 대기실 연결 선택과 캐릭터 추가 UX를 간소화한다.

## 2. 공통 및 연관 파일 변경 범위

1. **서버 로비 및 AI 훅 (`server/virus_poker/lobby.py`, `server/virus_poker/ai/*`)**:
   - `lobby.py`의 `_auto_play()`에서 `bot.decide(room.game.view(seat), self.rng)`를 직접 호출하던 부분을 `self.hooks.decide_auto_play(room, seat)`로 위임한다 (`NullHooks`는 기존 `bot.decide` 그대로 호출하여 인간 이탈 봇 동작을 100% 보존하고, `AiLobbyHooks`는 NPC 좌석일 때 `npc_bot.decide`와 NPC 대사 이벤트를 적용).
   - `seat.py`, `hooks.py`에 `npc_id` 필드를 도입하고 한 방 내 동일 `npc_id` 중복 추가를 차단하며, 고정 NPC 이름을 그대로 사용한다.
   - 애플리케이션 자체의 `RPM`, `RPD`, `per_game` 누적 호출 제한과 `LIMIT` 전환을 제거한다.
2. **메인 화면 메뉴 및 전용 `NPC 도감` (`client/.../menu/MainActivity.java`, `MenuUi.java`, `res/layout/activity_main.xml`, `res/values/ai_menu_strings.xml`, `ai/codex/NpcCodexActivity.java`, `AndroidManifest.xml`)**:
   - 기존 `AI 등록 · 도감` 메뉴 및 팝업 버튼 명칭을 **`AI 등록 · 연결 현황`**(`내 AI 지갑` / `AI 연결 현황`)으로 변경한다 (`블록 3`).
   - `블록 8`에서 왼쪽 메뉴 순서를 `게임하기` → `튜토리얼` → **`NPC 도감`** → `AI 등록 · 연결 현황` 4줄로 개편(`24sp`, `1.15x` 배율 대응)하고 `NpcCodexActivity`를 신설·등록하며, `MenuUi.fullscreen(Activity)`를 타 패키지에서도 재사용할 수 있도록 공개 메서드로 연다.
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

## 4. 블록 3.5 — 연결 상태 확정 및 NPC 예외 판단 보완

- `RoomActivity`, 대기실 레이아웃, 메인 메뉴 및 지갑·연결 현황 화면을 블록 3 범위로 갱신한다. 캐릭터 캐러셀·초상은 블록 4에 남긴다.
- 대기실 칩은 `set_room_ai_connection`만 전송한다. 지갑 기본 연결은 지갑에서 명시적으로 변경하며 방 선택과 분리한다.
- 서버는 `get_room_ai_connection`과 변경 요청의 응답으로 소유자에게만 `ai_room_connection`을 보낸다. 공유 `room`에는 인증 정보 ID를 추가하지 않는다. 연결 표시·실패·재진입 복원은 이 응답을 기준으로 한다. 상세 계약은 `server/PROTOCOL.md`를 따른다.
- 기본·방 연결 지정은 고정 노출 6종과 해당 지갑의 활성 인증 정보만 허용한다. 지원 모델이 없는 경우 전체 목록으로 대체하지 않는다. 삭제된 방 연결이나 기존의 무효 기본 연결을 다른 유료 연결로 자동 변경하지 않는다.
- `npc_bot.py`, `prompt.py`에서 실제 카드와 무관한 격리소 위험을 성향 유예 사유로 사용하지 않는다. 일반 전달의 탈락 압박과 HOTFIX의 직접 탈락, 행동별 방화벽 적용 범위를 구분한다. 게임 규칙 엔진은 변경하지 않는다.
- `client/app/build.gradle.kts`에 명시적 QA 촬영 옵션 `vpQaWalletCapture`를 추가한다. 기본 debug와 release는 지갑 화면 캡처 차단을 유지하고, 가짜 인증 정보만 사용하는 별도 QA debug 빌드에서만 옵션을 켠다. Intent로는 보호를 해제할 수 없다.

## 5. 블록 4-1 — 대기실 연결 설정의 선택적 노출

- 상시 연결 칩 대신 기존 지갑 버튼 자리에 `NPC 설정` 진입을 둔다. 중앙 패널 안에서 연결을 선택하고 적용하며, 지갑 관리는 보조 링크로 제공한다.
- `RoomActivity`와 대기실 레이아웃을 함께 재구성하여 전체 세로 스크롤을 제거한다. 참가 좌석 가로 스와이프는 유지하며 헤더·좌석·하단 버튼의 높이를 실제 화면과 배율에 맞춰 배정한다. 긴 관전자/직전 결과는 요약과 상세 패널로 분리한다.
- 블록 3.5의 소유자 전용 확인 응답, 기본값/방 선택 분리, 게임 중 잠금 계약을 재사용한다. 새 모델 선택 절차를 NPC 추가의 필수 단계로 만들지 않는다.
- `RoomNpcDialog`에서 선택 후 적용·취소를 처리하며, 등록된 연결이 있으면 `AiSeatSheet`에서 바로 성향을 선택한다. 같은 레이아웃을 쓰는 `SoloRoomActivity`는 기기 내 규칙 봇 대전과 비공개 NPC 대전 진입을 제공한다. 여섯 캐릭터의 초상과 프로토콜 연결은 블록 4-2, 통합 캐러셀은 블록 4-3 범위다.
- 사용자 요청에 따른 후속 다듬기에서는 모듈 경계를 구분하지 않고 클라이언트 UI/문구(`SoloRoomActivity`, `OnlineActivity`, `GameActivity`, `GameOverlay`, `MainActivity`, `TitleActivity`, `ProfileActivity`, `GoogleLogin`, `RemoteGameClient`, `AiSession`, `AiSettingsController`, `AiSettingsActivity`, `AiCodexActivity`, `AiResultActivity`, `TableTalkDialog`, 레이아웃·문자열 리소스)와 서버 사용자 응답(`lobby.py`, `google_auth.py`, `ai/` 모듈)의 한국어 표현·정렬을 비기능 범위로 함께 정비했고, 이에 맞춰 `test_ai_lobby.py` 단언 1건을 갱신했다.

## 6. 블록 4-2 ~ 블록 7 — NPC 초상 · 통합 캐러셀 · 인게임 · `NPC 대국 결산` 세부 범위

- **블록 4-2 (클라이언트 NPC 6인 카탈로그 · 임시 초상 · 프로토콜 모델 전환 · 튜토리얼 연동):**
  - `NpcProfile` 6인 정적 카탈로그 및 `32×32 px`(또는 `24×24 px`) 도트 기반 6인 임시 초상(`npc_portrait_cipher` ~ `npc_portrait_mocha`)을 추가하고, `AiSeatInfo`, `AiProtocolMessages`, `UsageSummary`, `AiMatchResult`에 `npc_id` / `npc_trait` 필드를 연결한다.
  - `TutorialScript.java`(`LUKE_SAYS`, `BYTE_SAYS`)의 `portraitRes`에 루크·바이트 초상을 연결하고 `CoachMarkView`에 Nearest-Neighbor 렌더링(`setFilterBitmap(false)`)을 적용한다.
- **블록 4-3 (대기실 NPC 선택 통합 캐러셀 및 좌석 카드 초상 적용) — 구현 완료:**
  - `AiSeatSheet`를 AI 모델/연결 상태 노출이 없는 6인 무한 순환 캐러셀(중앙 포커스 카드: 초상·이름·성향·한 줄 소개 압축, 좌우 카드 일부 노출)로 교체한다.
  - 빈 좌석 탭 시 `[NPC 추가]`, 이미 배치된 내 NPC 좌석 탭 시 같은 캐러셀에서 다른 가용 NPC로 `[이 NPC로 변경]`(`update_ai_seat`) 또는 현재 NPC `[좌석에서 제외]`(`remove_ai_seat`)를 통합 제공한다.
  - `MenuUi.seatCard`에 선택적 초상 슬롯을 추가해 `RoomActivity`의 NPC 좌석 카드에 초상을 표시한다.
- **블록 5 (인게임 좌석 프로필 · 상세창 · 말풍선 몰입도 정비) — 구현 완료:**
  - `SeatProfileView`·`OpponentView`에서 브랜드 아이콘·모델명을 제거하고 `24dp` 도트 초상·고정 이름(상대 카드 가로 중앙 정렬)·성향 부제(`집착형` / 대리 시 `집착형 · 자동 대리`)를 표시한다.
  - `InGamePresentation`·`AiSeatInfo`·`SpectatorPlayback`의 `"AI 생각 중…"` / `"호출 간격 조절 중…"` / `"규칙 봇이 대신 진행 중"` 문구를 제거(`"수를 읽는 중…"` / 빈 힌트)하고, `GameActivity.showPlayerDetail()`에서 `modelLabel` 및 인게임 구 `페르소나 변경`(`showPersonaPicker`)을 제거한 뒤 NPC 성향·한 줄 소개·관전 `"최근 속마음"`과 `"자동으로 대리 진행됩니다"` 나가기 안내를 표시한다.
- **블록 6 (`NPC 대국 결산` 전면 개편 및 소유자 AI 사용량 은닉) — 구현 완료:**
  - 서버 `runner.py`에서 `SPEED_DEMON`(`번개 두뇌`) 칭호를 제거하고 `SHARP_DETECTIVE`를 `"거짓말 탐지기"`로 순화하며, `hooks.py`의 기본 판단 라벨을 `"마지막 속마음"`으로 변경한다.
  - 클라이언트 결산 진입/화면 명칭을 `"NPC 결산 보기"` / `"NPC 대국 결산"` / `"NPC별 대국 기록"`으로 개편하고, `AiResultActivity` 좌석 카드 본문에는 `NPC 초상 + 고정 이름 · 성향 + 블러핑/의심 성적 + 속마음`만 표시한다.
  - 소유자 전용 AI 통계(호출 횟수·평균 응답 시간·토큰 사용량)는 결산 화면 하단 접이식 `[내 AI 사용량 상세 보기 ▾]`(기본 접힘) 영역으로 분리해 은닉한다.
- **블록 7 (대기실 NPC 캐러셀 `AiSeatSheet` 인터랙티브 스와이프 · 전환 애니메이션 고도화) — 구현 완료:**
  - `AiSeatSheet`를 `stageWidth` 기반 5슬롯(`-2..+2`) 연속 2D 스케일 슬라이드 트랙(`CarouselStageView`)으로 개편해 드래그 추적, 탄성 복귀(Snap-back), 슬라이드 안착(Snap-to-card) 및 `◀`/`▶` 애니메이션(`CardView.isAnimated` 존중)을 제공한다.
- **블록 8 (메인 화면 `NPC 도감` 메뉴 추가 및 전용 `NpcCodexActivity` 신설) — 구현 완료:**
  - `MainActivity`, `activity_main.xml`, `ai_menu_strings.xml`, `MenuUi.fullscreen`을 갱신해 4줄 메뉴(`NPC 도감` 3번째 배치)를 구성하고, `NpcProfile` 확장(`codeName`, `keywords`, `tacticalProfile`, `signatureQuotes`)과 `NpcCodexActivity`(`AndroidManifest.xml` 등록)를 신설했다.
- **블록 9 (인게임 2~6인 적응형 사이버 테이블탑 · 손패 부채꼴 · 격리소 미니 카드화 개편) — 구현 완료:**
  - 인게임 카드 뒷면(`CardView`), 상대 미니 손패 부채꼴(`OpponentHandFanView`), 미니 카드 스택형 격리소(`QuarantineChips`), 2~6인 반응형 좌석 배치(`GameActivity.positionSeats`), 사이버 테이블 매트(`TableMatDrawable`) 개편 명세는 `docs/requests/013-ingame-card-table-visual-overhaul.md`를 따른다.
- **블록 10 (인게임 1인칭 원근 테이블탑 공간 통합 · 카드 아트워크 가독성 정렬 · 중앙/HUD 정돈) — 진행 예정:**
  - `TableMatDrawable` 1인칭 원근 사다리꼴 테이블(`0.082h` 북쪽 레일 ~ `0.775h` 내측 펠트 ~ `0.985h` 남쪽 전면 레일) 및 `SeatLayout` 좌석·`centerPanel` 동심 정렬(`setArenaCenterY`), 블록 9 원색 가독성을 보존한 카드 앞면·미니 격리소 + `1px` 다크 아웃라인 `CardPixelArt` 엠블럼 직접 배치, `OpponentView`/`SeatProfileView` 과잉 내부 장식 제거 및 말풍선 클램핑·인간 `◈` 표식 유지, 중앙 대결 독·컬러 `claimBadge`·비중복 `hintText`(박스 제거)·경량 남쪽/코너 HUD 정돈 명세는 `docs/requests/014-ingame-commercial-polish-and-card-art.md`를 따른다.
- **블록 11 (최종 NPC 6인 초상 에셋 교체 및 전 화면 · 관전 E2E 검수) — 대기 (원화 수령 시):**
  - 팀원으로부터 최종 초상 에셋 수령 시 1:1 리소스 교체를 수행하고, `SpectatorActivity` / `GameActivity` 관전 전체 흐름의 NPC 초상·성향 일관성 및 AI 메타 정보 비노출을 포함한 전 화면을 최종 검증한다.
- **블록 12 (사용자 직접 실플레이 검수 · 피드백 반영 및 최종 마감) — 대기:**
  - 실플레이 피드백 반영 및 전체 테스트 통과 후 프로젝트를 최종 마감한다.
