# 작업 요청서 021 — 블록 15 최종 폴리싱: 알림 자동 소멸 전수 정비 · 도감 단일 화면 통합/대기실 진입/배율 고정 · 사운드 보완

| 항목 | 내용 |
|---|---|
| 번호 | 021 |
| 요청 | semplicevita |
| 담당 | semplicevita, KRaleph0 |
| 상태 | 완료 |
| 기준 문서 | `docs/requests/019-block14-spectator-settings-thinking-sync-and-pov.md`, `docs/requests/020-codex-npc-tab.md` |

---

## 1. 배경 및 목적

릴리스 직전 실기·코드 종합 점검에서 발견된 UI/UX 결함과 사운드·배율·도감 접근성 마무리 사항을 일괄 정비한다.

1. **일시 알림 영구 잔존 문제:** 최초 구글 계정 생성 후 메인 하단에 뜨는 노란 안내 문구(`"구글 계정을 만들었습니다..."`)가 프로필에서 닉네임을 변경하고 돌아와도 사라지지 않는다. 전체 액티비티 전수조사 결과 `RoomActivity`를 제외한 6개 화면에서 일시 알림·오류 배너가 자동 소멸되지 않고 영구 잔존하고 있었다.
2. **카드 도감 선택 카드 상단 잘림 및 좁은 폭 겹침 위험:** `CardCodexActivity`에서 상단 줄 카드를 선택하면 위로 `8dp` 들어 올리며 `1.06배` 확대되는데, 부모 행(`row`)과 `grid`의 기본 클리핑(`clipChildren=true`) 때문에 카드 상단 테두리와 코드 글자가 잘린다. 또한 `크게(1.15x)` 배율에서 좁은 화면의 헤더 제목·탭 및 4열 카드 폭 여유가 부족하며, 이미 선택된 탭을 다시 눌렀을 때 선택 카드가 첫 카드로 초기화되는 작은 불편이 있다.
3. **도감 `[NPC]` 탭 전환 시 검은 화면 깜빡임 및 대기실 도감 접근성:** `[바이러스] ↔ [익스플로잇]`은 같은 화면 안에서 즉시 바뀌지만, `[NPC]` 탭은 별도 액티비티를 실행하면서 전역 `ScreenCurtain`이 개입해 약 `0.36초` 동안 화면이 검게 덮였다 열린다. 아울러 게임 시작 전 대기실(온라인·혼자 하기)에서도 카드·NPC 도감을 바로 열람할 수 있도록 상단 여유 공간에 `[도감]` 버튼을 추가한다.
4. **고정 화면별 최적 배율 불일치:** 톱니바퀴 설정이 없는 도감 화면은 텍스트와 카드 가독성을 위해 항상 `크게(1.15x)`가 가장 보기 좋고, 2단 밀도 구조인 `내 AI 지갑`·`AI 연결 현황`은 `크게`에서 비율이 무너져 항상 `보통(1.0x)`이 적합하다.
5. **사운드 미세 결함:** 메인 화면에서 게임 진입 전 `효과음` 슬라이더를 처음 조절하면 `Sfx.preload()`가 아직 실행되지 않아 첫 미리듣기가 무음으로 누락되고, `Bgm`은 오디오 세션 ID를 `0`으로 고정 전달해 일부 안드로이드 기기에서 무음이 될 위험이 있다.

---

## 2. 세부 변경 설계

### 2.1 전 화면 일시 알림 자동 소멸 전수 정비 (`NoticeBanner` 공통 헬퍼)

전 액티비티의 알림/상태 메시지 표시 경로를 전수조사한 결과와 정비 계획은 아래와 같다.

| 화면 | 기존 문제 | 블록 15 개선 동작 |
|---|---|---|
| `MainActivity` | `EXTRA_NEW_ACCOUNT` 안내(`"구글 계정을 만들었습니다..."`), 세션 만료 안내, 서버 `error`가 닉네임 변경·화면 이동·`recreate()` 이후에도 영구 잔존 | 최초 1회 표시 시 `Intent`에서 `EXTRA_NEW_ACCOUNT` 즉시 제거(재생성 재등장 방지), **`4.5초` 후 부드러운 페이드아웃(`280ms`)으로 자동 소멸**, 다른 화면 다녀온 뒤(`onStart`) 잔여 일시 알림 즉시 정리 |
| `ProfileActivity` | `"닉네임을 변경했습니다"`, `"닉네임을 입력하세요"`, `"서버에 접속되어 있지 않습니다"`, 서버 `error`가 영구 잔존 | **`3.5초` 후 페이드아웃 자동 소멸**, 화면 이탈(`onStop`) 시 정리 |
| `OnlineActivity` | `"방 코드는 6자리입니다"`, `"방 목록을 읽지 못했습니다"`, `"서버에 접속되어 있지 않습니다"`, 서버 `error`가 영구 잔존 | **`3.5초` 후 페이드아웃 자동 소멸**, 화면 복귀(`onStart`) 시 정리 |
| `SoloRoomActivity` | `"NPC 대전은 서버 연결이 필요합니다"`, `"서버 응답이 없습니다..."`, 서버 `error`가 영구 잔존 | 일시 오류는 **`3.5초` 후 페이드아웃 자동 소멸** 후, `bots == 0` 조건 안내(`"봇을 1명 이상 추가하면 시작할 수 있습니다"`)만 상시 복원 |
| `TitleActivity` | 로그인 취소/실패/만료 안내가 영구 잔존 | 일시 오류·만료 안내는 **`4.0초` 후 페이드아웃 자동 소멸** (게스트 입력 중 안내 `"게스트는 전적이 저장되지 않습니다"`는 게스트 입력창 표시 동안 상시 유지) |
| `AiSettingsActivity` | 상단 `statusBannerView`(`"AI 지갑 연결됨"`, 등록/삭제 성공, `"오류: ..."`)가 한 번 뜨면 닫히지 않고 영구 잔존 | 성공/안내 배너는 **`4.0초`**, 오류 배너는 **`5.5초`** 후 페이드아웃 후 `GONE` 처리 (새 작업 시작 시 이전 타이머 취소) |
| `RoomActivity` | 기존 `FEEDBACK_DURATION_MS` 자동 소멸 보유(즉시 지움) | 기존 조건 안내(비호스트 대기·2명 미만·연결 끊김)는 유지하되 일시 피드백 소멸에 동일한 부드러운 페이드아웃 적용 |

- **공통 헬퍼 (`client/app/src/main/java/com/viruspoker/menu/NoticeBanner.java`):**
  - `show(String text, long durationMs)` / `showPersistent(String text)` / `clear()` / `destroy()`를 제공한다.
  - 새 메시지가 오면 이전 예약 타이머와 진행 중인 페이드 애니메이션을 즉시 취소하고 `alpha = 1f`로 표시한다.
  - 만료 시 `CardView.isAnimated(context)`가 켜져 있으면 `280ms` 페이드아웃 후 텍스트 비움(`onExpire` 콜백으로 조건 안내 복원 가능), 꺼져 있으면 즉시 정리한다.
  - `onStop()`/`onDestroy()`에서 `destroy()`로 핸들러 콜백 누수를 원천 차단한다.

---

### 2.2 카드 · NPC 도감 단일 화면 통합 · 선택 카드 잘림 수정 · 레이아웃 보정

1. **`[바이러스] · [익스플로잇] · [NPC]` 완전 단일 화면 통합 (`NpcCodexPanel` 추출):**
   - `NpcCodexActivity`의 본문(중앙 쇼케이스 `◀ [2단 Dossier 패널] ▶` + 하단 6인 로스터 독)을 재사용 가능한 독립 뷰 `com.viruspoker.ai.codex.NpcCodexPanel`로 분리한다.
   - `CardCodexActivity`는 상단 헤더(`◀ 로비` · `카드 · NPC 도감` · `CodexTabs`)를 고정 유지한 채, 아래 `FrameLayout` 본문 영역 안에서 **카드 본문(`cardBody`)**과 **`NpcCodexPanel`**의 가시성만 즉시 전환한다.
   - 효과:
     - `[NPC]` 탭 전환 시 별도 액티비티 실행과 `ScreenCurtain` 검은 막 깜빡임이 **완전히 사라지고 0ms 즉시 전환**된다.
     - 상단 헤더가 흔들리지 않고, `[NPC]` 탭에서 보던 캐릭터·대사 선택 상태도 다른 탭을 다녀와도 유지된다.
     - 이미 선택된 탭을 다시 눌러도 불필요하게 첫 카드로 초기화되지 않도록 `if (currentTab == tab) return;` 가드를 둔다.
   - **이미 고른 탭 재탭 시 선택 초기화 방지:** `CardCodexActivity`에서 현재 활성 탭(`currentTab`)과 같은 탭을 다시 탭하면 즉시 반환(`if (tab == currentTab) return;`)해, 보고 있던 바이러스·익스플로잇 카드나 스크롤 위치가 첫 카드로 초기화되지 않게 한다.
   - 기존 `NpcCodexActivity`는 `NpcCodexPanel`을 감싸는 경량 래퍼로 유지해 직접 진입 호환성을 보존한다.

2. **대기실(온라인 · 혼자 하기) `[도감]` 바로가기 버튼 추가 (`activity_room.xml`, `RoomActivity`, `SoloRoomActivity`, `CardCodexActivity`):**
   - `activity_room.xml` 상단 옵션 줄(`[코드 복사]` · `[비공개방]` · `[익스플로잇 켬]` 오른쪽 여백)에 `[도감]` 버튼(`@+id/btnCodex`, `PixelUi.Tone.TEAL`)을 추가한다.
   - 온라인 대기실(`RoomActivity`)과 혼자 하기 대기실(`SoloRoomActivity`) 모두에서 `[도감]`을 누르면 `CardCodexActivity`를 `EXTRA_FROM_ROOM = true`로 연다.
   - 대기실에서 열린 도감은:
     - 왼쪽 위 복귀 버튼을 `"◀ 로비"` 대신 **`"◀ 대기실"`**로 표시하고, 버튼 및 시스템 뒤로 가기 시 도감만 닫아 대기실로 즉시 복귀한다.
     - `[바이러스] · [익스플로잇] · [NPC]` 3개 탭이 모두 단일 화면 안에서 전환되므로 어느 탭에서 돌아가든 대기실로 일관되게 복귀한다.
     - 온라인 대기실(`RoomActivity`)에서 도감을 보고 있는 도중 방장이 게임을 시작해 방 상태가 `PLAYING`으로 바뀌면, `ServerConnection` 리스너를 통해 도감을 자동으로 닫아 참가자·관전자가 게임 시작을 놓치지 않고 즉시 인게임으로 합류하게 한다.

3. **선택 카드 상단 잘림 수정 (`CardCodexActivity.java`):**
   - `body`, `grid`, 그리고 카드 행(`row`) 전체에 `setClipChildren(false)`와 `setClipToPadding(false)`를 적용한다.
   - `grid`에 상하 여유 패딩(`top 12dp`, `bottom 8dp`)을 주고, 행 간격(`rowLp.topMargin`)을 `10dp → 14dp`로 넓혀 윗줄·아랫줄 어느 카드를 선택해 `-8dp` 띄우고 `1.06배` 확대해도 테두리와 코드 글자가 전혀 잘리지 않게 한다.

4. **고정 `크게(1.15x)` 배율 기준 좁은 화면 겹침 방지 (`CardCodexActivity.java`, `CodexTabs.java`):**
   - 헤더를 겹침 가능한 `FrameLayout` 대신 3영역 `LinearLayout`(`◀ 로비` · 가운데 `weight=1` 자동 말줄임 제목 `17sp` · 오른쪽 `CodexTabs`)으로 정돈하고, `CodexTabs` 버튼 가로 패딩(`8dp`)·최소 폭(`54dp`)을 다듬어 좁은 `360dp` 기기의 `1.15x`에서도 제목과 탭이 절대 겹치지 않게 한다.
   - 왼쪽 카드 그리드 폭은 실제 측정된 `grid` 가용 폭에 맞춰 반응형 상한(`Math.min(dp(60), (availW - dp(8) - columns * dp(8)) / columns)`, 높이 `1.4배`)으로 계산해 4열 바이러스 카드가 어떤 가로 폭에서도 잘리지 않게 한다.

---

### 2.3 화면 성격별 최적 배율 고정 (`UiScale.java`)

설정 톱니바퀴가 없고 콘텐츠 밀도가 고정된 화면은 사용자 설정과 무관하게 가장 읽기 좋은 배율로 고정한다. 메인·인게임·대기실 등 일반 화면은 기존대로 사용자 설정(`작게`/`보통`/`크게`)을 따른다.

| 화면 | 적용 배율 | 사유 |
|---|---|---|
| **카드 · NPC 도감 (`CardCodexActivity`, `NpcCodexActivity`)** | **항상 `크게 (1.15x)` 고정** | 카드 일러스트와 배경 이야기·규칙·NPC 프로파일 텍스트가 많아 `크게` 비율이 가장 가독성이 좋음 |
| **내 AI 지갑 (`AiSettingsActivity`)** | **항상 `보통 (1.0x)` 고정** | 좌우 2단 폼·키 카드 구조라 `크게` 적용 시 비율이 틀어지고 스크롤 압박이 커짐 |
| **AI 연결 현황 (`AiCodexActivity`)** | **항상 `보통 (1.0x)` 고정** | 3×2 공급자 모델 카드 그리드 비율 유지 |
| 메인 · 타이틀 · 온라인 · 대기실 · 프로필 · 결과 · 크레딧 | 사용자 설정(`작게 0.85x` / `보통 1.0x` / `크게 1.15x`) | 개인 취향 반영 |
| 인게임 · 관전 (`GameActivity`, `SpectatorActivity`) | 사용자 설정(`작게 0.85x` / `보통 1.0x` / `크게 1.09x`) | 기존 인게임 전용 배율 유지 |

- `UiScale.factorForClass(Class<?> activityClass, Size size)` 정적 메서드를 분리해 `UiScaleTest`에서 전 화면 고정 규칙을 단위 테스트로 검증한다.

---

### 2.4 사운드 안정성 보완 (`Sfx.java`, `Bgm.java`, `MainActivity.java`)

1. **메인 화면 진입 시 효과음 비동기 선로딩 (`MainActivity.onCreate()`):**
   - `MainActivity.onCreate()`에서 `Sfx.preload(this)`를 호출한다.
   - `SoundPool.load()`는 백그라운드 스레드에서 비동기 디코딩되며 11개 WAV 총합이 약 `600 KB`라 화면 진입 지연을 유발하지 않는다.
   - 게임 진입 전 메인 설정에서 `효과음` 슬라이더를 처음 조절해 손을 떼도 미리듣기 소리가 100% 즉시 재생된다.
2. **배경음 오디오 세션 ID 안전 발급 (`Bgm.java`):**
   - `MediaPlayer.create(..., 0)` 하드코딩 대신 `AudioManager.generateAudioSessionId()`로 유효한 세션 ID를 발급해 전달하고, 예외·`null` 반환 시 `MediaPlayer.create(app, res)` 안전 폴백을 거쳐 모든 안드로이드 기기(API 24~37)에서 배경음이 안정적으로 재생되도록 한다.
3. **비수정 유지 항목:**
   - 설정에서 화면 크기 변경(`recreate()`) 시 배경음이 처음부터 다시 재생되는 동작은 빈도가 낮고 자연스러우므로 유지한다.

---

### 2.5 작업 요청서 020 확인 완료 처리

- `docs/requests/020-codex-npc-tab.md`의 두 확인 항목에 대해 확인 완료(`완료` 상태)로 정리한다:
  1. 상단 `NO. 01 / 06` 순번 배지 숨김 유지 확정.
  2. 대기실에서의 도감 바로가기 진입은 본 요청서 021(§2.2)의 단일 화면 도감 통합 + `EXTRA_FROM_ROOM` 분기로 반영.

---

## 3. 수정 대상 파일 목록

| 파일 | 담당 영역 | 변경 요약 |
|---|---|---|
| `client/app/src/main/java/com/viruspoker/menu/NoticeBanner.java` *(신규)* | semplicevita | 일시 알림 자동 소멸 + 부드러운 페이드아웃 + 만료 복원 공통 헬퍼 |
| `client/app/src/main/java/com/viruspoker/ai/codex/NpcCodexPanel.java` *(신규)* | semplicevita | `NpcCodexActivity` 본문(쇼케이스·로스터 독)을 단일 화면 탭 임베드용 뷰로 추출 |
| `client/app/src/main/java/com/viruspoker/ai/codex/NpcCodexActivity.java` | semplicevita | `NpcCodexPanel` 경량 래퍼로 정리 |
| `client/app/src/main/java/com/viruspoker/menu/CardCodexActivity.java` | KRaleph0 (협업) | `[NPC]` 탭 단일 화면 통합(`NpcCodexPanel`), 선택 카드 클리핑 해제·여백 보정, 반응형 헤더·카드 폭 계산, 이미 고른 탭 재탭 시 초기화 방지, `EXTRA_FROM_ROOM` 대기실 복귀·게임 시작 시 자동 닫기 |
| `client/app/src/main/java/com/viruspoker/menu/CodexTabs.java` | KRaleph0 (협업) | 좁은 화면 `1.15x` 대응 패딩·최소 폭 미세 조정 |
| `client/app/src/main/res/layout/activity_room.xml` | KRaleph0 (협업) | 상단 옵션 줄 오른쪽에 `[도감]` 버튼(`btnCodex`) 추가 |
| `client/app/src/main/java/com/viruspoker/menu/UiScale.java` | KRaleph0 (협업) | 도감 `LARGE(1.15x)` 고정, `AiSettingsActivity`/`AiCodexActivity` `NORMAL(1.0x)` 고정 + `factorForClass` 분리 |
| `client/app/src/main/java/com/viruspoker/menu/MainActivity.java` | KRaleph0 (협업) | `Sfx.preload(this)` 추가, `NoticeBanner` 자동 소멸 + `EXTRA_NEW_ACCOUNT` 1회 소비 + `onStart` 잔여 알림 정리 |
| `client/app/src/main/java/com/viruspoker/menu/RoomActivity.java`, `SoloRoomActivity.java` | KRaleph0 (협업) | `[도감]` 버튼 연결(`EXTRA_FROM_ROOM = true`), 일시 알림 `NoticeBanner` 자동 소멸·페이드아웃 적용 |
| `client/app/src/main/java/com/viruspoker/menu/TitleActivity.java`, `ProfileActivity.java`, `OnlineActivity.java` | KRaleph0 (협업) | 일시 알림 `NoticeBanner` 자동 소멸·페이드아웃 통일 (상시 조건 안내는 유지) |
| `client/app/src/main/java/com/viruspoker/ai/settings/AiSettingsActivity.java` | semplicevita | `statusBannerView` 성공 `4.0초` / 오류 `5.5초` 자동 페이드아웃 소멸 적용 |
| `client/app/src/main/java/com/viruspoker/game/Bgm.java` | KRaleph0 (협업) | `AudioManager.generateAudioSessionId()` 적용 + `MediaPlayer.create(app, res)` 안전 폴백 |
| `client/app/src/test/java/com/viruspoker/menu/UiScaleTest.java` | semplicevita | 도감 `1.15x` 고정 · AI 설정/현황 `1.0x` 고정 · 일반/인게임 사용자 설정 추종 단위 테스트 추가 |
| `docs/requests/020-codex-npc-tab.md`, `021-block15-...md`, `README.md` | semplicevita | 020 확인 완료 반영 및 021 상태 관리 |

---

## 4. 검증 계획

1. **자동화 검증:**
   - Android 단위 테스트 + 정적 검사: `gradlew.bat testDebugUnitTest lintDebug` (`UiScaleTest` 신규 케이스 포함, Lint 오류 0건)
   - 서버 회귀 테스트: `python -m unittest discover -s tests -q` (297건 전체 통과 유지)
2. **AVD 실화면 검수:**
   - **일시 알림 자동 소멸:** 메인 신규 계정 안내·프로필 닉네임 변경·온라인 잘못된 코드 입력·내 AI 지갑 상태 배너가 지정 시간 후 부드럽게 사라지고 화면 재진입 시 남지 않는지 확인.
   - **도감 단일 화면·클리핑·재탭·대기실 진입:** `작게`/`보통`/`크게` 어느 설정에서도 도감이 `크게(1.15x)`로 고정 표시되고, 선택된 상단/하단 카드 테두리·글자가 잘리지 않으며, `[바이러스] ↔ [익스플로잇] ↔ [NPC]` 전환 시 검은 화면 깜빡임이 0인지, 이미 고른 탭 재탭 시 선택 카드가 유지되는지, 온라인·혼자 하기 대기실 `[도감]` 진입 시 `"◀ 대기실"`로 복귀하고 게임 시작 시 자동 닫히는지 확인.
   - **AI 화면 보통 고정:** 사용자 설정을 `크게(1.15x)`로 둔 상태에서 `내 AI 지갑`·`AI 연결 현황`을 열었을 때 `보통(1.0x)` 비율로 깔끔하게 유지되는지 확인.
   - **사운드:** 앱 첫 실행 직후 메인 설정에서 `효과음` 슬라이더 첫 조작 시 미리듣기 즉시 재생, 로비/인게임 `Bgm` 정상 재생 확인.
