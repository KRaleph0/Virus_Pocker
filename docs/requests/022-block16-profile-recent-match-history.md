# 작업 요청서 022 — 블록 16: 프로필 최근 5판 전적 카드 · 경기 상세 창 · 보조 화면 `UiScale` 고정

| 항목 | 내용 |
|---|---|
| 번호 | 022 |
| 요청 | semplicevita |
| 담당 | semplicevita, KRaleph0 (실서버 반영 시 서버 재시작) |
| 상태 | 요청 |
| 기준 문서 | `server/PROTOCOL.md`, `docs/requests/021-block15-final-polish-codex-sound-and-notices.md` |

---

## 1. 배경 및 목적

1. **프로필 전적 가시성 확장:** 현재 `ProfileActivity`는 누적 숫자(`판 수 · 패배 · 패배율 · 패배 사유`)만 좁은 중앙 패널 하나에 보여 주어 16:9 가로 화면 양옆 여백이 크고, 방금 치른 대국을 되돌아볼 수 없다.
2. **OP.GG · FOW.kr 스타일의 최근 5판 전적 카드 + 별도 상세 창 도입:**
   - 최근 5판의 온라인 대국(※ "혼자 하기 → NPC와 대전" 포함)을 **승리(사이버 시안) / 패배(크림슨 레드)** 색 대비가 뚜렷한 전적 카드로 표시해 참가자(사람·NPC)·승패·결판 사유를 한눈에 파악할 수 있게 한다.
   - 각 전적 카드를 탭하면 **별도 경기 상세 창**이 열려 참가자 전원의 **최종 격리소 미니 바이러스 카드, 남은 손패, NPC 초상화·칭호, 턴 수·플레이 시간**을 모바일 캐주얼 감성으로 깔끔하게 복기할 수 있게 한다.
3. **프로필 확대 잘림 해결 및 전 화면 `UiScale` 정책 확정:**
   - `ProfileActivity`에 `크게(1.15x)` 배율이 적용되면 하단 통계 문구와 박스 텍스트가 잘리는 문제가 확인되었다.
   - `UiScale`은 핵심 플레이 흐름(타이틀·메인·온라인·대기실·인게임/관전)에만 유지하고, 설정 톱니바퀴가 없고 밀도가 고정된 보조 화면(`ProfileActivity`, 도감, AI 지갑/현황/결산, 크레딧)은 각 화면의 최적 배율로 완전 고정한다.

---

## 2. 화면 크기(`UiScale`) 전 액티비티 고정 정책 확정

블록 15의 배율 고정 정책을 전 액티비티로 확대·확정해 어떤 화면 크기 설정에서도 레이아웃 잘림이 없도록 한다.

| 구분 | 대상 액티비티 | 적용 배율 | 사유 |
|---|---|---|---|
| **사용자 설정 추종 (일반)** | `TitleActivity`, `MainActivity`, `OnlineActivity`, `RoomActivity`, `SoloRoomActivity` | 사용자 설정 (`작게 0.85x` / `보통 1.0x` / `크게 1.15x`) | 핵심 진입·방·대기실 흐름 및 설정 톱니바퀴 보유 화면 |
| **사용자 설정 추종 (인게임)** | `GameActivity`, `SpectatorActivity` | 사용자 설정 (`작게 0.85x` / `보통 1.0x` / `크게 1.09x`) | 기존 인게임 전용 배율 유지 |
| **항상 `크게` 고정** | `CardCodexActivity`, `NpcCodexActivity` | **`1.15x` 고정** | 카드·NPC 도감 텍스트 및 카드 가독성 최적화 |
| **항상 `보통` 고정** | **`ProfileActivity`**, `AiSettingsActivity`, `AiCodexActivity`, `AiResultActivity`, `CreditsActivity` | **`1.0x` 고정** | 톱니바퀴 미보유 · 2분할/목록/카드 고밀도 화면 비율 보호 및 잘림 원천 방지 |

---

## 3. 서버 데이터 저장 및 프로토콜 확장 (`accounts.py`, `lobby.py`, `PROTOCOL.md`)

### 3.1 SQLite 스키마 무손실 자동 확장 (`server/virus_poker/accounts.py`)

기존 `accounts.db`를 초기화하지 않고 `CREATE TABLE IF NOT EXISTS`로 테이블 2개를 추가한다. 기존 계정·로그인 토큰·누적 `stats` 데이터는 100% 보존된다.

```sql
CREATE TABLE IF NOT EXISTS matches (
    id                TEXT PRIMARY KEY,
    played_at         INTEGER NOT NULL,
    duration_s        INTEGER NOT NULL DEFAULT 0,
    room_name         TEXT NOT NULL DEFAULT '',
    num_players       INTEGER NOT NULL,
    turns             INTEGER NOT NULL DEFAULT 0,
    exploits_enabled  INTEGER NOT NULL DEFAULT 1,
    loser_seat        INTEGER NOT NULL,
    loss_reason       TEXT NOT NULL,
    participants_json TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS account_matches (
    account_id  TEXT NOT NULL REFERENCES accounts(id) ON DELETE CASCADE,
    match_id    TEXT NOT NULL REFERENCES matches(id) ON DELETE CASCADE,
    seat        INTEGER NOT NULL,
    lost        INTEGER NOT NULL,
    played_at   INTEGER NOT NULL,
    PRIMARY KEY (account_id, match_id)
);

CREATE INDEX IF NOT EXISTS idx_account_matches_recent
    ON account_matches (account_id, played_at DESC, match_id DESC);
```

- **계정당 최근 5판 유지 (`RECENT_MATCH_LIMIT = 5`):**
  - 새 경기 저장 직후 참가한 각 계정의 `account_matches`에서 최신 5건을 초과한 오래된 행을 삭제한다.
  - 어떤 계정에도 참조되지 않는 `matches` 행은 자동 정리(`DELETE FROM matches WHERE id NOT IN (SELECT DISTINCT match_id FROM account_matches)`)해 DB 비대화를 방지한다.
- **기존 호출 하위 호환:**
  - `AccountStore.record_game(account_ids, loser_id, reason, match=None)` 형태로 `match` 매개변수를 선택값으로 추가해 기존 단위 테스트와 호출부 호환을 유지한다.
- **시각 분리:**
  - 플레이 시간(`duration_s`)은 `Lobby.clock`(monotonic) 기반 `room.started_at` 차이로 산출하고, 경기 종료 시각(`played_at`)은 `AccountStore.clock`(wall-clock UNIX 초)으로 기록한다.

### 3.2 경기 스냅샷 수집 (`server/virus_poker/lobby.py`)

- `Room`에 `started_at: float = 0.0`을 추가하고 `_start_game()`에서 `self.clock()`으로 기록한다.
- `_finish()`에서 `self.hooks.on_game_finish(room, game)` 직후 실행되는 `_record_result(room, game)`가 `room.last_result["ai_stats"]`와 `game.players`를 조합해 참가자 전원 스냅샷을 구성한다.
- **기록 대상 범위:** 기존 누적 전적 정책과 동일하게 **Google 로그인 계정이 1명 이상 참가한 온라인 대국**을 기록한다.
  - "혼자 하기 → NPC와 대전"은 내부적으로 서버 비공개 방에서 진행되므로 자동 기록된다.
  - 게스트 계정과 완전 오프라인 기기 내 규칙 봇 연습(`SoloRoomActivity`)은 기존대로 미기록.
- **개인정보 준수 (`AGENTS.md` §1):**
  - 참가자의 경기 당시 `nickname` 스냅샷·`kind`(`human`/`npc`)·`npc_id`·`npc_trait`·카드/턴 결과만 저장하며, 이메일·실명·`google_sub`·타인의 계정 ID는 저장하거나 응답에 포함하지 않는다.

### 3.3 통신 프로토콜 확장 (`server/PROTOCOL.md`) — 100% 하위 호환

별도 메시지 타입을 늘리지 않고 기존 `welcome.account`와 `profile` 응답에 선택 필드 `recent_matches`(최신순 최대 5건)를 추가한다.

```json
{
  "guest": false,
  "nickname": "semplicevita",
  "games": 12,
  "losses": 3,
  "loss_reasons": {
    "SAME_VIRUS": 2,
    "HIGHLANDER": 1,
    "NO_CARDS": 0
  },
  "recent_matches": [
    {
      "match_id": "a1b2c3d4e5f6",
      "played_at": 1795353600,
      "duration_s": 200,
      "room_name": "semplicevita의 방",
      "num_players": 4,
      "turns": 14,
      "exploits": true,
      "my_seat": 0,
      "won": true,
      "loser_seat": 2,
      "loss_reason": "SAME_VIRUS",
      "participants": [
        {
          "seat": 0,
          "nickname": "semplicevita",
          "kind": "human",
          "npc_id": null,
          "npc_trait": null,
          "left_bot": false,
          "hand_count": 4,
          "quarantine": {"WANNACRY": 1, "BEN_DROWNED": 2},
          "awards": []
        },
        {
          "seat": 2,
          "nickname": "바이트",
          "kind": "npc",
          "npc_id": "byte",
          "npc_trait": "허풍쟁이",
          "left_bot": false,
          "hand_count": 2,
          "quarantine": {"ILOVEYOU": 4, "BONZI_BUDDY": 1},
          "awards": ["오늘의 사기꾼"]
        }
      ]
    }
  ]
}
```

- **구버전 서버·클라이언트 상호 호환:**
  - 구버전 서버(`recent_matches` 미포함)에 신규 앱이 접속해도 빈 목록으로 안전하게 동작한다.
  - 신규 서버에 구버전 앱이 접속해도 알 수 없는 필드를 무시하고 정상 동작한다.
- **패배 사유 전체 지원:** `SAME_VIRUS`, `HIGHLANDER`, `NO_CARDS`, `SURRENDER` 모두 `loss_reason`에 원문 그대로 저장해 클라이언트 `EventText.lossReason()`으로 일관 표시한다.

---

## 4. 클라이언트 UI/UX 디자인 명세 (OP.GG 다크모드 × 바이러스 포커 사이버 픽셀)

### 4.1 프로필 화면 전면 개편 (`ProfileActivity`, `activity_profile.xml`, `보통 1.0x` 고정)

16:9 안전 영역(`safeArea`)을 좌·우 2분할로 채워 도감(`CardCodexActivity`)과 통일된 화면 비율을 구성한다.

```text
┌─────────────────────────────────────────────────────────────────────────┐
│ ◀ 로비                          프로필                                  │
├─────────────────────────────┬───────────────────────────────────────────┤
│ [내 프로필 · BLUE 패널 40%] │ [최근 전적 · BLACK 패널 60%]              │
│                             │  최근 5판 전적             5전 3승 2패    │
│  [S] semplicevita [로그아웃]│ ┌─┃ NPC 대전·4인 │ 패배: 바이트  │ [S]나  │▸│
│      Google 계정            │ │ ┃ 5분 전       │ [WC][BN×2]    │ [사]사 │ │
│                             │ │ ┃ ──────────── │ [EX] [무감염] │ [바]바✕│ │
│  닉네임                     │ │ ┃ 승리 · 14턴  │               │ [K]KR  │ │
│  [semplicevita    ] [변경]  │ ├─┃ 온라인·3인   │ 내 패배       │ [S]나✕ │▸│
│                             │ │ ┃ 1시간 전     │ [LV][WC][BN]+5│ [루]루 │ │
│  누적 전적                  │ │ ┃ ──────────── │ [하이랜더]    │ [제]제 │ │
│  [12판]  [75% 승률] [3패]   │ │ ┃ 패배 · 19턴  │               │        │ │
│   4장 2 · 8종 1 · 없음 0    │ └─ (최대 5판 세로 스크롤)                 │
├─────────────────────────────┴───────────────────────────────────────────┤
│                         (일시 알림 — NoticeBanner)                      │
└─────────────────────────────────────────────────────────────────────────┘
```

- **좌측 칼럼 (`weight = 0.40`, `PixelUi.PanelTone.BLUE`):**
  - 아바타(`44dp`) + 닉네임 + 계정 안내 + `[로그아웃]` / `[Google 로그인]`
  - 닉네임 입력창 + `[변경]` (일시 알림은 블록 15 `NoticeBanner`로 자동 소멸)
  - 누적 전적 타일 3칸: **`판 수`** · **`승률`**(계산: `(games - losses) / games`, 0판이면 `-`) · **`패배`** + 하단 `패배 사유` 요약(컴팩트 1~2줄 자동 줄바꿈, 잘림 없음)
- **우측 칼럼 (`weight = 0.60`, `PixelUi.PanelTone.BLACK`):**
  - 헤더: `최근 5판 전적` + 우측 요약 칩(예: `5전 3승 2패` — 승수는 `#4FC3F7`, 패수는 `#FF6E6E`)
  - 세로 `ScrollView` 안에 최대 5장의 **전적 요약 카드(`MatchHistoryCard`)** 배치 (간격 `6dp`)
  - 빈 상태 분기:
    - 게스트: `"Google 계정으로 로그인하면 최근 5판의 전적과 상세 기록이 저장됩니다"`
    - 로그인(0판): `"아직 기록된 최근 경기가 없습니다. 온라인 대국 또는 NPC 대전을 마치면 최근 5판이 여기에 쌓입니다"`

### 4.2 전적 요약 카드 디자인 (`MatchHistoryCard`) — 4구역 구성

OP.GG 다크모드 전적 카드의 직관적인 색 대비와 정보 구조를 가로 16:9 모바일 픽셀 테마에 맞게 경량화한다.

- **승/패 시그니처 팔레트:**
  - **승리 (`won == true`)**: 좌측 `4dp` 세로 바 `#4FC3F7`(사이버 시안) · 카드 배경 `#EB132733` · 외곽 테두리 `1dp #664FC3F7` · 우측 상세 바 `#D919384A` · 주 강조색 `#4FC3F7`
  - **패배 (`won == false`)**: 좌측 `4dp` 세로 바 `#FF5252`(크림슨 레드) · 카드 배경 `#EB2E151B` · 외곽 테두리 `1dp #66FF5252` · 우측 상세 바 `#D9461E27` · 주 강조색 `#FF6E6E`
- **4구역 배치 (카드 높이 약 `74~78dp`, 카드 전체 클릭 가능 + 터치 피드백):**
  1. **좌측 메타 구역 (`~24%`):**
     - 모드 표기: 사람 1명 + NPC만이면 `NPC 대전 · N인`, 사람 2명 이상이면 `온라인 · N인` (승리 시안 / 패배 코랄레드, 굵게)
     - 경과 시각: `방금 전` / `N분 전` / `N시간 전` / `어제` / `M/d`
     - `1dp` 얇은 가로 구분선
     - 굵은 **`승리`** 또는 **`패배`** + `N턴 · M분 S초`
  2. **중앙 하이라이트 구역 (`~38%`):**
     - 1행(결판 요약): 승리 시 `패배: <패배자 닉네임>`, 패배 시 `내 패배` + 사유 태그(`4장` / `하이랜더` / `카드없음` / `항복`)
     - 2행(내 최종 격리소): 기존 `QuarantineChips`의 초소형 미니 바이러스 카드 스택(폭 `16dp`)으로 내 최종 격리소 상태를 시각화 (0장이면 `격리소 클린` 민트 표시)
     - 3행(캐주얼 필 배지, 최대 2~3개):
       - `EX` (익스플로잇 켬, 보라 필 `#7E57C2`)
       - `무감염` (승리 + 내 최종 격리소 0장, 민트 필 `#00897B`)
       - `아슬아슬` (승리 + 내 최종 격리소 같은 바이러스 3장 또는 6종 이상, 골드 필 `#B9955B`)
       - `항복` (`loss_reason == "SURRENDER"`, 회색/빨강 필)
  3. **우측 참가자 로스터 구역 (`~33%`):**
     - 참가자 2~6명을 2~3인은 1열, 4~6인은 **2열 × 최대 3행**으로 깔끔하게 배치
     - 각 항목: `14dp` 미니 아이콘(**NPC는 `NpcProfile.fromId(npc_id)`의 선명한 도트 초상화**, **사람은 닉네임 색상 이니셜 사각 칩**) + 1줄 말줄임 닉네임 (`나`는 밝은 흰색 굵게, `패배자`는 연빨강 + `✕`, 나머지 생존자는 연회색)
  4. **맨 우측 액션 바 (`20dp` 고정폭):**
     - 승/패 전용 색 띠 중앙에 `▸` 아이콘 배치 → "탭하면 상세 창이 열린다"는 명확한 어포던스 제공

### 4.3 경기 상세 창 (`MatchDetailDialog`) — 별도 팝업 창

전적 카드를 누르면 별도 액티비티 전환(`ScreenCurtain` 검은 깜빡임) 없이 `ProfileActivity`의 16:9 `safeArea` 위에 **전용 픽셀 모달 상세 창(`MatchDetailDialog`)**을 부드러운 팝업 애니메이션(`160ms`)으로 띄운다.

```text
┌─────────────────────────── 경기 상세 기록 ────────────────────────── [✕] ┐
│  [ ═══ 승리 ═══ ]   NPC 대전 4인 · 익스플로잇 켬 · 14턴 · 3분 20초       │
│                     2026.11.22 21:40 · semplicevita의 방                 │
├──────────────────────────────────────────────────────────────────────────┤
│  결판  바이트 (NPC · 허풍쟁이) 패배 — 같은 바이러스 4장 (ILOVEYOU)       │
├──────────────────────────────────────────────────────────────────────────┤
│ ┌ [S]  semplicevita  [나]        │ 격리소 [WC][BN×2]       │ 손패 4 │승리│
│ ├ [초] 사이퍼        NPC·집착형  │ 격리소 [ID][CH]         │ 손패 5 │승리│
│ ├ [초] 바이트        NPC·허풍쟁이│ 격리소 [LV×4!][BZ]      │ 손패 2 │패배│
│ │      ★ 오늘의 사기꾼           │                         │        │    │
│ └ [K]  KRaleph0      사람        │ 격리소 비어 있음        │ 손패 6 │승리│
└──────────────────────────────────────────────────────────────────────────┘
```

- **창 프레임:** `PixelUi.PanelTone.BLUE` (승리 시) / 빨강 강조 테두리(패배 시) 또는 통일된 `PixelUi.PanelTone.BLUE` 디지털 프레임 + 어두운 반투명 백드롭(`#CC060A0D`), 창 폭 약 `90%` / 높이 약 `90%` (16:9 안전 영역 내).
- **상단 배너 헤더:**
  - `PixelUi.banner(res, !won)`로 **`승리`**(초록 배너) / **`패배`**(빨강 배너) 표시
  - 2줄 메타: 모드·인원·익스플로잇·총 턴·소요 시간 / 종료 시각(`yyyy.MM.dd HH:mm`)·방 이름
  - 우측 `[✕]` 닫기 버튼 (백드롭 탭 및 시스템 뒤로 가기로도 즉시 닫힘)
- **결판 하이라이트 스트립:**
  - 패배자 이름·역할과 패배 사유를 1줄로 요약. `SAME_VIRUS` 패배이고 패배자 격리소에 4장 이상인 바이러스가 확인되면 치명 바이러스 이름(예: `ILOVEYOU`)까지 함께 표시.
- **전원 참가자 스코어보드 (2~6행, 스크롤 지원):**
  - 정렬: 좌석 순(또는 본인 맨 위? → **본인을 맨 위 고정, 이어서 생존자, 마지막(또는 별도 강조) 패배자**가 아니라 OP.GG처럼 **좌석 순서 유지 + 본인 시안 테두리 + 패배자 빨강 테두리/배경 틴트**가 테이블 흐름 파악에 자연스러움).
  - 각 행 구성:
    1. **인물 정보:** `30dp` 도트 초상화(NPC, `PixelUi.pixelDrawable`) 또는 컬러 이니셜 아바타(사람) + 닉네임 + 역할 태그(`나` 골드 / `사람` 시안 / `NPC · 성향` NPC 고유색 / `이탈 대리봇` 주황) + NPC 칭호(`awards`)가 있으면 골드 미니 칩(`★ ...`) 표시.
    2. **최종 격리소 미니 카드:** `QuarantineChips`에 `Map<Virus, Integer>` 오버로드를 추가해 인게임과 **완전히 동일한 5:7 미니 바이러스 카드 그래픽**으로 렌더링(4장 패배 스택은 `DANGER_COLOR` 빨강 테두리 자동 강조, 0장이면 `격리소 비어 있음`).
    3. **남은 손패 & 결과 배지:** `손패 N장` + 우측 끝 `승리`(시안) / `패배`(빨강) 굵은 배지.

---

## 5. 수정 대상 파일 목록

| 파일 | 담당 영역 | 변경 요약 |
|---|---|---|
| `server/virus_poker/accounts.py` | KRaleph0 (협업) | `matches`·`account_matches` 테이블 자동 생성, `RECENT_MATCH_LIMIT=5` 유지·고아 정리, `Account.recent_matches` 조회·직렬화, `record_game(..., match=None)` 확장 |
| `server/virus_poker/lobby.py` | KRaleph0 (협업) | `Room.started_at` 추가, `_record_result()`에서 참가자 전원·격리소·손패·턴·소요시간·NPC 메타/칭호 스냅샷을 `AccountStore.record_game()`에 전달 |
| `server/PROTOCOL.md` | KRaleph0 (협업) | `welcome.account`·`profile`의 `recent_matches` 스키마 및 하위 호환 명시 |
| `server/tests/test_accounts.py` | KRaleph0 (협업) | 최근 5판 저장·6판째 오래된 기록 자동 정리·다중 로그인 계정 각자 시점(`my_seat`/`won`)·NPC 메타/칭호·재시작 영속성 테스트 추가 |
| `client/app/src/main/java/com/viruspoker/menu/MatchHistory.java` *(신규)* | semplicevita | `recent_matches` JSON 파싱 모델, 상대 시각·플레이 시간 포맷터, 캐주얼 필 배지(`무감염`/`아슬아슬`/`EX`) 및 치명 바이러스 추론 순수 로직 |
| `client/app/src/main/java/com/viruspoker/menu/MatchDetailDialog.java` *(신규)* | semplicevita | 카드 탭 시 열리는 픽셀 모달 경기 상세 창 (결과 배너·결판 스트립·전원 스코어보드·`QuarantineChips` 미니 바이러스 카드·NPC 초상화/칭호) |
| `client/app/src/main/java/com/viruspoker/game/QuarantineChips.java` | KRaleph0 (협업) | `Map<Virus, Integer>`(종류별 매수 맵)으로 미니 바이러스 카드 스택을 바인딩하는 공용 오버로드 추가 |
| `client/app/src/main/java/com/viruspoker/menu/ProfileActivity.java` | KRaleph0 (협업) | 좌·우 2분할 프로필 + 최근 5판 전적 카드 렌더링 + 카드 탭 시 `MatchDetailDialog` 호출 |
| `client/app/src/main/res/layout/activity_profile.xml` | KRaleph0 (협업) | 16:9 2분할 레이아웃(좌: 프로필·닉네임·누적 전적 / 우: 최근 5판 전적 카드 목록) |
| `client/app/src/main/java/com/viruspoker/menu/UiScale.java` | KRaleph0 (협업) | `ProfileActivity`, `AiResultActivity`, `CreditsActivity`를 `NORMAL(1.0x)` 고정 대상에 포함 (보조 화면 고정 완성) |
| `client/app/src/test/java/com/viruspoker/menu/MatchHistoryTest.java` *(신규)* | semplicevita | `MatchHistory` JSON 파싱·누락/구버전 방어·상대 시각·치명 바이러스·캐주얼 배지 단위 테스트 |
| `client/app/src/test/java/com/viruspoker/menu/UiScaleTest.java` | semplicevita | 전 액티비티 `UiScale` 고정 규칙 단위 테스트 갱신 |
| `docs/requests/022-block16-profile-recent-match-history.md`, `README.md` | semplicevita | 요청서 022 작성 및 목록 등록 |

---

## 6. 검증 및 실서버 반영 계획

1. **서버 자동화 검증:**
   - `python -m unittest discover -s tests -v` 전체 통과 (신규 `AccountStore`·`Lobby` 최근 5판 전적 테스트 포함).
2. **클라이언트 자동화 검증:**
   - `gradlew.bat testDebugUnitTest lintDebug` 전체 통과 (`MatchHistoryTest`, `UiScaleTest` 포함, Lint 오류 0건).
3. **로컬 서버 + AVD 실화면 검수:**
   - 사용자 설정을 `작게(0.85x)` / `보통(1.0x)` / `크게(1.15x)`로 바꿔도 프로필 화면이 항상 `보통(1.0x)` 비율로 잘림 없이 출력되는지 확인.
   - 게스트 / 0판 / 승리·패배 혼합(2인~6인, 사람+NPC 혼합, 익스플로잇 켬/끔, 항복 포함) 전적 카드 5장 및 6판째 자동 갱신 확인.
   - 전적 카드 탭 → `MatchDetailDialog`에서 결과 배너, NPC 도트 초상화, `QuarantineChips` 미니 바이러스 카드(4장 빨강 강조 포함), 칭호 칩, 닫기/뒤로가기 동작 확인.
4. **실서버 반영 안내 (로컬 100% 검증 완료 후):**
   - `main` 푸시 및 로컬 검증 완료 후 `KRaleph0`에게 서버 업데이트(`server` 브랜치 병합 및 프로세스 재시작)를 요청한다.
   - 기존 `accounts.db`는 서버 재시작 시 `CREATE TABLE IF NOT EXISTS`로 무손실 자동 업그레이드되며, 별도 DB 초기화나 수동 마이그레이션이 필요 없다.
