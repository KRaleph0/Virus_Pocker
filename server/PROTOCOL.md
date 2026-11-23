# 바이러스 포커 — 통신 프로토콜 (v0.4)

클라이언트(Android)와 서버(FastAPI)가 주고받는 메시지 명세. **서버 권위형**: 클라이언트는 행동 의도만 보내고, 서버가 검증·판정한 뒤 결과를 보낸다.

- 서버 구현: `app.py` (전송), `virus_poker/lobby.py` (방/세션), `virus_poker/game.py` (규칙), `virus_poker/ai/` (AI 참가자·관전자)
- 경로는 서버 폴더 기준 (main 브랜치의 `server/`, server 브랜치의 최상위)
- 클라이언트 대응 (main 브랜치): `client/.../net/GameClient.java`, `model/` 패키지

## 1. 연결

| 항목 | 값 |
|---|---|
| 주소 | 운영: `wss://<Cloudflare 도메인>/ws` (Cloudflare Tunnel, 포트 표기 없음) · 개발: `ws://<서버>:8000/ws` (에뮬레이터에서 PC의 로컬 서버는 `ws://10.0.2.2:8000/ws`) |
| 형식 | 텍스트 프레임 1개 = JSON 객체 1개 |
| 공통 필드 | 모든 메시지에 `"type"` |
| 상태 확인 | `GET /health` → `{"ok": true, "rooms": 0, "sessions": 0}` |

서버 실행 (서버 폴더에서):
```bash
pip install -r requirements.txt
uvicorn app:app --host 0.0.0.0 --port 8000
```

**첫 메시지는 반드시 `hello`.** 10초 안에 오지 않거나 다른 메시지가 오면 서버가 연결을 끊는다.

## 2. 클라이언트 → 서버

### 접속 / 로비
| type | 필드 | 설명 |
|---|---|---|
| `hello` | `nickname`, `token?`, `google_id_token?`, `account_token?`, `logout_token?` | 접속. 계정 세션 재접속에는 그 세션의 유효한 `account_token`도 필요하다. `logout_token`은 오프라인 중 폐기한 로그인 토큰이며 인증 복원보다 먼저 폐기한다 (7장) |
| `set_nickname` | `nickname` | 닉네임 변경 (게임 중 불가). 로그인 중이면 계정에도 저장 |
| `logout` | 없음 | 현재 세션에 묶인 로그인 토큰을 폐기하고 방·AI 지갑에서 나간 뒤 게스트로 전환 (`welcome` 다시 옴). 구형 요청의 `account_token` 필드는 무시 |
| `get_profile` | — | 내 프로필·전적 요청 → `profile` |
| `list_rooms` | — | 로비 목록 요청 (공개 + 대기 중 + 빈자리 있는 방만) |
| `create_room` | `name?`, `public?`, `max_players?`, `exploits?`, `reveal_to_spectators?` | 방 생성. 기본값: 비공개, 6인, 익스플로잇 켬. 이름 생략 시 "<닉네임>의 방" |
| `join_room` | `code`, `role?` | 코드로 입장 (대소문자·앞뒤 공백 무시). 로비 목록에서 고른 방도 이걸로 입장 |
| `leave_room` | — | 방 나가기. **게임 중이면 그 자리는 판이 끝날 때까지 AI가 대신 둔다** (판은 계속) |
| `update_room` | `name?`, `public?`, `max_players?`, `exploits?`, `reveal_to_spectators?` | 방 설정 변경. 방장만, 대기 중에만. 하나라도 잘못되면 아무것도 안 바뀜 |
| `start_game` | — | 게임 시작. 방장만, 2명 이상 |

### 게임 행동
좌석 번호(`target`)는 **게임 안의 플레이어 번호(0부터)**. 세션 id가 아니다.

| type | 필드 | 설명 |
|---|---|---|
| `play` | `card_id`, `target`, `claim`, `preset_id?` | 내 턴에 손패 1장을 주장과 함께 줌 |
| `declare` | `says_true` (bool), `preset_id?` | 받은 카드에 "진짜"(`true`) / "가짜"(`false`) 선언 |
| `peek` | — | 넘기기 1단계: 받은 카드 몰래 확인. 이후 진짜/가짜 선언 불가 |
| `pass` | `target`, `claim`, `preset_id?` | 넘기기 2단계: 새 주장으로 넘김 (`peek` 후에만) |
| `use_exploit` | `target?`, `card_id?` | 익스플로잇 사용 (종류에 따라 필요한 필드가 다름) |
| `choose_exploit` | `keep_id` | 보유 한도 초과 시 남길 익스플로잇 선택 |
| `surrender` | — | 항복. 차례와 무관하게 즉시 해당 좌석 패배(`SURRENDER`)로 게임 종료 |
| `talk` | `preset_id`, `claim?`, `target?` | 인게임 대사 프리셋 발신 (`acted_at`·`seq`는 바뀌지 않음) |

`claim`은 바이러스 이름 문자열: `ILOVEYOU`, `MEMZ`, `BEN_DROWNED`, `YOU_ARE_AN_IDIOT`, `WANNACRY`, `BONZI_BUDDY`, `CIH`, `NO_ESCAPE`

## 3. 서버 → 클라이언트

| type | 받는 사람 | 내용 |
|---|---|---|
| `welcome` | 본인 | `id`, `nickname`, `token`, `account`(프로필, 7장), `ai_requires_account`, `ai_wallet_scope` (`account`/`device`). 구글 로그인 직후에는 `account_token`·`new_account`, 저장된 로그인이 무효면 `account_expired: true`. 권한 해제 시 `identity_reset: true`, `hello.logout_token` 폐기 확인 시 `logout_ack: true` |
| `profile` | 본인 | `get_profile` 응답, 그리고 판이 끝날 때 로그인한 참가자에게 (전적 갱신). 형식은 `welcome.account`와 같음 |
| `room_list` | 요청자 | `rooms: [{code, name, players, max_players, host}]` (`host`는 닉네임) |
| `room` | 방의 접속 중인 전원 | 방 정보 전체 (아래). 방에 변화가 있을 때마다 |
| `left_room` | 나간 본인 | 방에서 나감 |
| `game_event` | 볼 수 있는 사람만 | `kind`, `data` — 연출·로그용 (6장) |
| `game_state` | 좌석별로 각각 | `seq`, `seats`, `view`, `timer` — 화면은 **항상 이것 기준으로** 다시 그린다 |
| `spectator_state` | 관전자 전원 | `seq`, `seats`, `view`, `timer`, `reveal` (8장) |
| `error` | 요청자 | `request`(실패한 요청의 type), `message`(사용자에게 보여 줄 한국어 문장). 상태는 바뀌지 않음 |

### `room`
```json
{
  "type": "room",
  "code": "K7M2QX",
  "name": "철수의 방",
  "public": false,
  "host": "a1b2c3d4",
  "max_players": 6,
  "exploits": false,
  "state": "WAITING",
  "members": [{"id": "a1b2c3d4", "nickname": "철수", "connected": true, "reconnect_seconds": null, "role": "player"}],
  "ai_seats": [],
  "reveal_to_spectators": true,
  "estimated_wait_s": 0.0,
  "last_result": {"loser": "e5f6a7b8", "nickname": "영희", "bot": false, "reason": "SAME_VIRUS"}
}
```
- `host`, `members[].id`, `last_result.loser`는 **세션 id** (AI 좌석이 패배한 경우 `ai:<ai_id>`).
- `state`: `WAITING`(대기실) / `PLAYING`(게임 중). 판이 끝나면 자동으로 `WAITING`으로 돌아오고 `last_result`에 결과가 남는다.
- `connected: false` = 연결이 끊긴 사람 (재접속 대기 중, 5장 참고).
- `reconnect_seconds`: 이 메시지 시점에 남은 재접속 대기 시간(초). 이 시간이 지나면 방에서 빠진다. `null`이면 기한 없음 (접속 중이거나, 게임 중이라 판 끝까지 자리 유지). 클라이언트가 직접 카운트다운.
- `last_result.bot: true` = 진 자리가 게임 도중 나가서 AI가 맡던 자리. 그 사람은 이미 방에 없을 수 있으므로 `nickname`으로 표시.

### `game_state`
```json
{
  "type": "game_state",
  "seq": 1,
  "seats": [{"id": "a1b2c3d4", "nickname": "철수", "connected": true, "bot": false, "ai": null}, ...],
  "view": { ... },
  "timer": {"seat": 1, "seconds_left": 110, "reason": "TIMEOUT", "base_left": 20, "reserve_left": 90}
}
```
- `seq`: 방에서 `_start_game` 및 행동 적용(`_act`)마다 1씩 단조 증가하는 행동 순번.
- `seats[i]`가 게임 안의 플레이어 `i`. 좌석 표시는 아래 표 참고:

| `connected` | `bot` | `ai` | 의미 | 화면 표시 예 |
|---|---|---|---|---|
| `true` | `false` | `null` | 사람이 직접 조작 | 평소대로 |
| `false` | `false` | `null` | 연결 끊김 — 차례가 오면 잠시 뒤 AI가 대신 둠, 돌아오면 다시 직접 조작 | "연결 끊김" |
| `false` | `true` | `null` | 방을 나감 — 판 끝까지 규칙 봇 | "AI" |
| `true` | `false` | 객체 | LLM AI 참가자 좌석 (`8.2` 참고) | 닉네임 + 모델·추론 수준·페르소나 |
| `false` | `true` | 객체 | 소유자가 나간 AI 참가자 좌석 — 판 끝까지 규칙 봇 | 닉네임 + 규칙 봇 |

`timer`: 지금 행동할 좌석(`seat`)과, 그 좌석이 움직이지 않으면 AI가 대신 두기까지 남은 시간(`seconds_left`). 행동할 사람이 없으면(게임 종료) `null`. 클라이언트가 직접 카운트다운한다.

| `reason` | 상황 | `seconds_left` | `base_left` / `reserve_left` |
|---|---|---|---|
| `TIMEOUT` | 접속 중인 사람의 차례 | 기본 + 예비 남은 시간 | 기본 30초 중 남은 시간 / 그 좌석의 예비 시간 중 남은 시간 |
| `DISCONNECTED` | 끊긴 사람의 차례 | 8초 대기 중 남은 시간 | `null` |
| `LEFT` | 나간 자리(규칙 봇) | 1.5초 대기 중 남은 시간 | `null` |
| `AI_TIMEOUT` | LLM AI 참가자 차례 | 45초 마감 중 남은 시간 | `null` |

**기본 + 예비 시간 (온라인 마작 방식)**: 행동할 차례마다 기본 30초가 새로 주어진다. 기본을 다 쓰면 예비 시간이 줄어든다. 예비 시간은 판마다 좌석별로 90초를 1번 받고 다시 채워지지 않는다. 화면에는 `base_left`가 0이 될 때까지 기본을, 그다음 `reserve_left`를 줄여 보여 주면 된다 (예: `20 + 90` → `0 + 85`).
- 둘 다 0이 되면 AI가 그 행동 1번만 대신 두고(`AUTO_PLAYED`, `TIMEOUT`), 그 좌석의 예비 시간은 0이 된다. 이후 그 사람은 매 차례 기본 30초만 쓸 수 있다.
- 끊김으로 AI가 대신 둔 경우(`DISCONNECTED`)에는 예비 시간을 깎지 않는다.
- 끊겼다 다시 접속해도 기본 시간은 새로 시작되지 않는다 (차례가 시작된 시각 기준).

`view`는 서버 `Game.view(i)` 그대로:

| 필드 | 설명 |
|---|---|
| `you` | 내 좌석 번호 |
| `phase` | `PLAY` / `RESPOND` / `CHOOSE_EXPLOIT` / `GAME_OVER` |
| `turn`, `active` | 턴 번호, 턴을 가진 좌석 |
| `hand` | 내 손패 `[{id, virus}]` |
| `exploit` | 내 익스플로잇 `{id, kind}` 또는 `null` |
| `exploit_used` | 이번 턴에 익스플로잇을 이미 썼는지 (1턴 1장) |
| `captcha_armed` | 턴 플레이어가 캡차를 써서, 이번에 내는 카드는 받는 사람이 넘길 수 없음 |
| `exploit_kinds`, `banned_exploits` | 이번 판에 쓰는 익스플로잇 종류 / 로테이션으로 빠진 종류 (익스플로잇을 끈 방이면 둘 다 `[]`) |
| `players` | `[{id, hand_count, quarantine: [{id, virus}], has_exploit, firewall, firewall_turns}]` — 격리소는 공개 정보. `firewall_turns`는 방화벽이 앞으로 지켜 주는 턴 수 (설치한 턴에는 전체 턴 수, 없으면 0) |
| `transfer` | 전달 중인 카드 `{sender, receiver, claim, can_pass, seen_by, card}` 또는 `null`. **`card`는 내가 그 카드를 봤을 때만** 채워짐 |
| `pass_targets` | 내가 받은 카드를 넘길 수 있는 좌석 목록 |
| `pending_exploit` | 익스플로잇 2장 중 고를 때 `[기존, 새것]`, 아니면 `null` |
| `loser`, `loss_reason` | 게임 종료 시 좌석 번호와 사유 |

## 4. 흐름

```
hello → welcome (→ ai_wallet_open → ai_wallet)
create_room / join_room → room (전원)
start_game → room(PLAYING) + game_event… + game_state (좌석별) + spectator_state (관전자)
  행동 1건마다 → game_event… + game_state (좌석별) + spectator_state (관전자)
  GAME_OVER → room(WAITING, last_result) + ai_usage (AI 소유자별) — 같은 방에서 다시 start_game 가능
```

- **한 행동의 결과는 항상 `game_event`(0개 이상) → `game_state` 순서**로 온다. 이벤트는 연출용이고, 화면의 정답은 `game_state`.
- 내가 보낸 행동이 거부되면 `error`만 오고 상태는 그대로.

## 5. 끊김과 재접속

서버는 연결이 끊겨도 바로 내보내지 않는다. 모바일 네트워크가 잠깐 끊기거나, 서버 쪽 회선이 순간 끊겨 **전원이 동시에** 끊겨도 판이 유지된다.

| 상황 | 서버 동작 | 돌아오지 않으면 |
|---|---|---|
| 로비·대기실에서 끊김 | 30초 동안 자리·세션 유지 (`reconnect_seconds` 카운트다운). 열린 `OpenWallet`도 세션 만료 전까지 메모리에 유지 | 방에서 빠지고 토큰 무효, 지갑 키 메모리 삭제 |
| 게임 중 접속한 채 행동 없음 | **기본 30초 + 예비 시간(판당 90초)을 다 쓰면 AI가 그 행동 1번만 대신 둔다** (온라인 마작의 시간 초과 자동 처리처럼). 다음 차례는 다시 본인 | — |
| 게임 중 끊김 | 판 끝까지 자리 유지. **그 사람 차례가 오면 8초 기다린 뒤 AI가 대신 둔다** — 흐름이 멈추지 않음. 그 사람의 AI 좌석도 열린 지갑으로 계속 정상 호출됨 | 판이 끝나면 그때부터 30초 대기 후 방에서 빠짐 |
| 게임 중 `leave_room` | 즉시 방에서 빠지고 그 자리는 판 끝까지 규칙 봇 (1.5초 간격으로 둠). 그 사람이 추가한 AI 좌석도 판 끝까지 규칙 봇으로 전환 | — |
| 방에 사람이 아무도 안 남음 (전원 `leave_room`) | 방 삭제 (진행 중이던 판 및 AI 호출 태스크도 즉시 취소) | — |

- 끊긴 사람이 있어도 판 시작은 막지 않는다. 대기실 유예 30초 안에 시작되면 그 사람도 자리에 앉고, 이후 게임 중 끊김 규칙(판 끝까지 자리 유지, 차례가 오면 AI 대리)을 따른다.
- 서버가 끊김을 알아차리는 데는 시간이 걸린다 (ping 20초 + 응답 대기 20초, 최대 약 40초). 그동안은 서버도 그 사람이 접속 중이라고 본다.

### 클라이언트가 할 일
1. `welcome.token`을 기기에 저장한다 (앱을 껐다 켜도 유지).
2. 연결이 끊기면 **자동으로 재접속**한다: `hello`에 `token`을 넣고, 실패하면 1 → 2 → 4 → 8초 간격(최대 10초)으로 재시도. 화면에는 "재연결 중" 표시.
3. 재접속에 성공하면 `welcome` → `room` → (게임 중이면) `game_state`가 온다. **화면은 받은 `game_state`로 통째로 다시 그린다.** 끊긴 동안의 `game_event`는 다시 오지 않는다 (연출만 놓칠 뿐 상태는 정확).
4. 끊긴 동안 보내지 못한 행동은 **다시 보내지 않는다**. 그사이 AI가 대신 뒀을 수 있으므로, 새 `game_state`를 보고 사용자가 다시 고르게 한다. (잘못 보내도 서버가 `error`로 거부하므로 상태가 꼬이지는 않는다.)
5. 앱이 백그라운드로 가서 연결이 끊긴 경우에도, 다시 앞으로 오면 같은 방법으로 재접속한다.
6. 같은 토큰으로 다른 곳에서 접속하면 이전 연결은 코드 `4000`으로 끊긴다. 이때는 자동 재접속하지 않는다 (두 기기가 서로 밀어내는 것 방지).

## 6. 게임 이벤트 (`game_event.kind`)

`data`의 플레이어 번호는 모두 **좌석 번호**. 별도 표시가 없으면 전원 공개.

| kind | data | 비고 |
|---|---|---|
| `TURN_STARTED` | `player`, `turn` | |
| `CARD_GIVEN` | `sender`, `receiver`, `claim`, `can_pass` | |
| `CARD_PEEKED` | `card` | **확인한 본인만** (전체 공개 관전에서는 관전자에게도 공개) |
| `CARD_PASSED` | `sender`, `receiver`, `claim` | |
| `CARD_REVEALED` | `player`, `card`, `claim`, `says_true`, `correct` | 검역 판정 |
| `CARD_QUARANTINED` | `player`, `card` | |
| `GAME_OVER` | `loser`, `reason` | `SAME_VIRUS` / `HIGHLANDER` / `NO_CARDS` / `SURRENDER` |
| `AUTO_PLAYED` | `player`, `reason` | 사람 자리를 AI가 대신 둠 — `TIMEOUT`(시간 초과) / `DISCONNECTED`(끊김). 바로 뒤에 실제 행동 이벤트가 이어진다. 나간 자리(AI)의 행동에는 붙지 않음 |
| `AI_FALLBACK` | `player`, `reason` | LLM AI 참가자를 규칙 봇이 대신 둠 — `AUTH` / `LIMIT` / `MODEL` / `TEMPORARY` / `OUTPUT` / `AI_TIMEOUT` |
| `AI_REASONING_CHANGED` | `player`, `reasoning`, `persona?`, `persona_label?`, `subtitle?` | 인게임 추론 수준·페르소나 변경 또는 추론 미지원 폴백(`default`) 알림 |
| `AI_STATUS` | `player`, `ai_id`, `status`, `hint_code`, `hint_text` | AI 턴 대기 중 단계별 마이크로 행동 상태 힌트 (`SCANNING_HAND`, `EVALUATING_CLAIM`, `PEEKED_PLOTTING`, `WAITING_LIMIT` 등) |
| `TALK` | `player`, `preset_id`, `text` | 사람·AI 좌석 프로필 카드 상단 말풍선 표시용 (맥락 템플릿 및 페르소나 전용 말투 치환 완료 문자열) |
| `EXPLOIT_ROTATION` | `kinds`, `banned` | 판 시작 시 1번 (익스플로잇을 켠 방만). 이번 판에 쓰는 종류와 빠진 종류 |
| `EXPLOIT_DRAWN` | `player` | 누가 뽑았는지만 공개 |
| `EXPLOIT_RECEIVED` | `exploit` | **뽑은 본인만** (전체 공개 관전에서는 관전자에게도 공개) |
| `EXPLOIT_USED` | `player`, `exploit` | |
| `FIREWALL_INSTALLED` / `FIREWALL_EXPIRED` | `player` | |
| `FIREWALL_TRIGGERED` | `player`, `sender`, `card`, `claim` | 카드 전원 공개 후 반송 |
| `HOTFIX_MOVED` | `sender`, `receiver`, `card` | |
| `SYSTEM_RESTORED` | `player`, `card` | |
| `P2P_SHARED` | `player` | |

`card` = `{id, virus}`, `exploit` = `{id, kind}`

### 익스플로잇 (`use_exploit`)
자기 턴(`PLAY`)에 본인만, 1턴에 1장. 격리소에 카드가 2장 쌓일 때마다 1장 드로우하고, 보유 한도는 1장(넘치면 `CHOOSE_EXPLOIT`로 1장 선택). 판마다 1~2종을 랜덤으로 빼고 진행한다 (로테이션, 2인 판은 방화벽 항상 제외).

| kind | 이름 | 필요한 필드 | 효과 |
|---|---|---|---|
| `FORCE_QUIT` | 강제종료 | `target` | 카드를 내지 않고 턴 종료, `target`에게 턴을 넘김 |
| `CAPTCHA` | 캡차 | — | 이번에 내는 카드는 받는 사람이 넘기기 불가 (사용 후 그대로 카드를 낸다) |
| `HOTFIX` | 핫픽스 | `target`, `card_id`(내 격리소 카드) | 내 격리소 카드 1장을 `target` 격리소로 (상대가 그걸로 패배할 수 있음) |
| `SYSTEM_RESTORE` | 시스템복원 | — | 내 격리소 카드 1장을 랜덤으로 손패로 회수 (격리소가 비면 사용 불가) |
| `P2P_SHARE` | P2P공유 | — | 모든 손패를 모아 섞은 뒤 각자 원래 매수만큼 재분배 |
| `FIREWALL` | 방화벽업그레이드 | — | 설치(전원에게 표시). 나에게 카드가 오면 전원에게 공개하고 낸 사람 손패로 반송, 낸 사람이 다시 진행. 1회 발동 또는 전체 3턴 경과 시 소멸 |

익스플로잇을 쓴 뒤에도(강제종료 제외) 턴은 계속되므로 카드를 내야 한다.

## 7. 계정 (구글 로그인 · 게스트)

- **게스트**: 지금처럼 닉네임만으로 접속. 전적이 남지 않는다. `account = {"guest": true, "nickname"}`
- **구글 로그인**: 앱이 Credential Manager로 받은 구글 ID 토큰을 `hello.google_id_token`에 담는다. 서버는 구글 공개키로 서명·발급처·앱(웹 클라이언트 ID)·만료를 검증하고, 사용자 고유 번호(`sub`)만 쓴다 — **이메일·이름은 읽지도 저장하지도 않는다.**
  - 처음 로그인이면 `hello.nickname`으로 계정을 만들고 `new_account: true` (앱은 닉네임을 정하게 안내).
  - 성공하면 `welcome.account_token`(로그인 유지 토큰)을 준다. **발급 후 30일**간 유효하며 앱은 Keystore 기반 암호문으로 저장하고 백업에서 제외한다. 서버 DB에는 해시만 저장한다. 서버 재시작 후에도 원래 만료 시각은 유지된다.
  - 계정 세션의 자리 복귀에는 `token`과 해당 세션에 묶인 유효한 `account_token`이 모두 필요하다. 만료·폐기는 활성 연결의 요청 처리와 ticker에서도 확인한다.
  - 로그아웃·만료 시 방을 나가고 지갑 및 진행 중 AI 요청을 정리한다. 다른 참가자가 남은 판의 좌석은 기존 이탈 정책에 따라 규칙 봇이 맡는다. 이전 재접속 토큰은 즉시 교체한다.
  - 오프라인 로그아웃은 앱에서 계정·자리 복귀 토큰과 화면 캐시를 즉시 비운다. 폐기할 로그인 토큰만 암호화하여 다음 `hello.logout_token`에 싣고 `logout_ack: true` 확인 후 삭제한다. 네트워크 단절 중에는 서버에 즉시 전달할 수 없으므로 연결 복구 시 처리한다.
  - `ai_requires_account: true`인 서버에서는 게스트의 AI 지갑 열기를 거부한다. 게스트 게임·관전·공개 모델 목록은 유지한다. 같은 서버의 같은 계정은 여러 기기에서 지갑 목록을 공유한다.
  - 서버에 `VP_GOOGLE_CLIENT_ID`가 없으면 구글 로그인은 `error`로 거부된다 (게스트는 그대로 가능).
- **프로필** (`welcome.account`, `profile`): `{"guest": false, "nickname", "games", "losses", "loss_reasons": {"SAME_VIRUS", "HIGHLANDER", "NO_CARDS"}, "recent_matches": [...]}`
  - `recent_matches` *(최신순 최대 5건, 구버전 서버에서는 생략 가능)*: 각 원소는 `{"match_id", "played_at", "duration_s", "room_name", "num_players", "turns", "exploits", "my_seat", "won", "loser_seat", "loss_reason", "participants"}`.
  - `participants`: 각 좌석의 `{"seat", "nickname", "kind" ("human"|"npc"), "npc_id", "npc_trait", "left_bot", "hand_count", "quarantine": {<Virus>: 장수}, "awards": [<칭호 제목>]}` 스냅샷 (이메일·계정 ID 미포함).
- **전적**: 판이 끝나면 로그인한 참가자 전원 `games +1`, 진 사람 `losses +1`(사유별), 그리고 참가한 로그인 계정마다 최근 5판 상세 전적을 저장한다. 중간에 나가 AI가 대신 둔 자리도 그 사람 판으로 센다. 게스트·AI 좌석은 계정 전적으로 기록하지 않는다.

| 서버 환경 변수 | 설명 |
|---|---|
| `VP_GOOGLE_CLIENT_ID` | 구글 OAuth **웹** 클라이언트 ID (ID 토큰의 `aud`). 앱의 `google.webClientId`와 같은 값 |
| `VP_DB_PATH` | 계정 DB 경로. 기본 `data/accounts.db` (git 제외) |

## 8. AI 참가자 · 관전자 · AI 지갑 (확장 명세)

상세 설계는 `docs/AI_FEATURE_SPEC.md` 참고. 비밀 값(API 키, 서비스 계정 JSON, 지갑 키)은 어떠한 서버→클라이언트 메시지에도 포함되지 않는다.

### 8.1 클라이언트 → 서버 추가 메시지

| type | 필드 | 설명 |
|---|---|---|
| `ai_wallet_open` | 계정 방식: 없음. 기기 방식: `wallet_id?`, `device_key` | `welcome.ai_wallet_scope=account`이면 서버가 인증한 계정 지갑을 연다(클라이언트 ID·기기 키 무시). `device`이면 기존32B 기기 키 방식 유지 |
| `ai_wallet_migrate` | 기존 `wallet_id`, `device_key` | 로그인한 계정의 열린 지갑으로 기존 기기 키를 가져온다. 다른 계정에 이전된 지갑은 거부. 같은 계정 재시도는 중복 반영하지 않음 |
| `list_ai_models` | — | 카탈로그 모델 목록(`models`) 및 사용 한도 프리셋(`presets`) 조회 |
| `detect_ai_provider` | `secret` | 붙여넣은 키 패턴으로 공급자 자동 감지 및 원탭 추천 설정(`recommended_model_key`, `recommended_limits` 등) 조회 |
| `add_credential` | `provider?`, `alias`, `secret`, `location?`, `limits?` | 인증 정보 등록 (`provider` 생략/auto 시 자동 감지) → 연결 확인·모델 탐색 후 `ai_wallet` 반환 |
| `probe_ai_model` | `credential_id`, `model_id`, `location?` | 카탈로그·목록 외 모델(또는 Vertex 파트너 모델) 단건 검증 호출 후 사용 가능 모델에 추가 |
| `update_credential` | `id`, `alias?`, `limits?` | 인증 정보 별칭·한도 변경 |
| `remove_credential` | `id` | 인증 정보 삭제 |
| `check_credential` | `id` | 연결 다시 확인 및 모델 목록 갱신 |
| `add_ai_seat` | `npc_id?`, `model_key?`, `credential_id?`, `reasoning?`, `persona?` | 대기실에서 빈자리에 NPC 참가자 추가 (`npc_id`: `cipher`/`raven`/`luke`/`byte`/`jet`/`mocha`, 생략 시 아직 방에 없는 첫 NPC 자동 배정. 한 방 내 동일 `npc_id` 중복 불가. `credential_id`/`model_key` 생략 시 현재 방 연결 또는 지갑 기본 연결 사용) |
| `update_ai_seat` | `ai_id`, `npc_id?`, `reasoning?`, `persona?`, `model_key?`, `credential_id?` | 대기실에서 소유자가 배치된 NPC를 다른 가용 `npc_id`로 변경하거나 연결 설정을 수정 |
| `remove_ai_seat` | `ai_id` | 대기실에서 AI 좌석 삭제 (소유자 또는 방장) |
| `set_role` | `role` (`player` / `spectator`) | 대기실에서 본인 역할 전환 (관전자는 정원에 포함되지 않음) |

### 8.2 서버 → 클라이언트 추가 메시지 및 필드

| type / 필드 | 받는 사람 | 내용 |
|---|---|---|
| `ai_wallet` | 같은 지갑을 연 세션 | `scope` (`account`/`device`), `wallet_id`, `credentials: [{id, alias, provider, hint, public_meta, models, limits, usage_today, status}]`, 등록 직후 요청자에게는 `added_credential_id` 및 `quick_setup`, 이전 완료 요청자에게는 `migration_complete: true` 및 `imported_count` 포함 |
| `ai_models` | 요청자 | `models: [{key, label, provider, icon_key, supports_reasoning, is_dynamic, tier}]`, `presets: [...]` |
| `ai_provider_detected` | 요청자 | `provider`, `recommended_model_key`, `recommended_model_label`, `recommended_reasoning`, `recommended_persona`, `recommended_limits` |
| `ai_model_probed` | 요청자 | `credential_id`, `model: {key, label, provider, icon_key, supports_reasoning, is_dynamic, tier}` |
| `room.members[].role` | 방 전원 | `"player"` / `"spectator"` |
| `room.ai_seats` | 방 전원 | `[{ai_id, nickname, npc_id, npc_name, npc_trait, model_key, model_label, icon_key, reasoning, supports_reasoning, persona, persona_label, owner, owner_nickname}]` |
| `room.reveal_to_spectators` | 방 전원 | `bool` — 하위 호환용 필드(블록 11부터 항상 `true`, 모든 관전은 전체 공개로 동작) |
| `room.estimated_wait_s` | 방 전원 | 같은 자격 증명·키를 공유하는 AI 수와 순차 호출 대기 기반 1수당 예상 대기 시간(초) |
| `room.last_result.ai` | 방 전원 | 패배한 좌석이 AI 참가자인지 여부 (`bool`) |
| `room.last_result.player_stats` | 방 전원 | 판 종료 시 전 참가자(사람·NPC 동등) 좌석별 통계: `[{seat, kind("human"/"npc"), ai_id, nickname, left_bot, loser, hand_count, quarantine_count, quarantine, bluff_attempts, bluff_successes, challenge_attempts, challenge_hits, mindgame_attempts, mindgame_successes, declare_attempts, declare_hits, finisher, awards, npc_id?, npc_trait?}]` |
| `room.last_result.awards` | 방 전원 | 판 종료 전 참가자(사람·NPC 동등) 5종 칭호 배지 목록 (`BEST_BLUFFER`[오늘의 사기꾼], `SHARP_DETECTIVE`[거짓말 탐지기], `POKER_FACE`[무결점 포커페이스], `IRON_DEFENSE`[철벽 방어], `FINISHER`[결정타]) |
| `room.last_result.ai_stats` | 방 전원 | 하위 호환용 NPC 좌석별 통계 부분집합 (`player_stats` 중 NPC 항목) |
| `room.last_result.ai_awards` | 방 전원 | 하위 호환용 칭호 배지 목록 (`awards`와 동일) |
| `welcome.account.awards`, `profile.awards` | 본인 | 로그인 계정이 누적 획득한 칭호별 횟수 목록: `[{code, title, count}]` |
| `room.last_result.result_id` | 방 전원 | 종료된 판의 식별 문자열. 같은 판의 `ai_usage.result_id`와 일치하며 새 판마다 달라짐 |
| `room.last_result.ai_stats[].model_key`, `icon_key` | 방 전원 | 종료 당시의 모델·브랜드 식별값. 현재 대기실 설정과 별개로 보관 |
| `room.last_result.ai_stats[].highlight_reason`, `highlight_label` | 방 전원 | 선택적 대표 속마음(판단 근거)과 장면 설명. 블러핑 성공·가짜 선언 적중을 우선하며 없으면 `마지막 속마음`(블록 6 반영). 판 종료 후에만 공개, 한 줄 최대 240자, 근거 없는 대리 행동은 이전 근거 재사용 안 함 |
| `game_state.seats[i].ai` | 좌석별 / 관전자 | NPC 좌석이면 `{ai_id, nickname, npc_id, npc_name, npc_trait, model_key, model_label, icon_key, reasoning, supports_reasoning, persona, persona_label, owner_nickname, status, subtitle, thinking_hint?}`, 사람이면 `null` |
| `spectator_state` | 관전자 | `seq`, `seats`, `view`, `timer`, `reveal` (항상 `true` — 블록 11에서 비공개 관전 옵션 및 `ai_reasons` 노출 폐지). 모든 손패, `transfer.card`, 진실/블러핑 배지(`is_bluff`, `verdict_badge`, `verdict_label`) 포함 |
| `spectator_state.view.exploit_kinds`, `banned_exploits`, `captcha_armed` | 관전자 | 공개 로테이션 종류·제외 종류·현재 캡차 적용 여부. 보유 익스플로잇의 종류·카드 ID까지 함께 제공. 이전 서버에서 이 필드가 없으면 빈 목록·`false`로 해석 |
| `ai_notice` | 소유자 본인 | `ai_id`, `kind`, `message` — 오류·한도 도달 상세 안내 |
| `ai_usage` | 소유자 본인 | 판 종료 시 소유자별 AI 사용량 요약: `items: [{ai_id, seat, npc_id, npc_trait, nickname, model_label, calls, input_tokens, output_tokens, total_tokens, avg_latency_ms, bluff_attempts, bluff_successes, challenge_attempts, challenge_hits, awards}]`, `awards` |

`ai_usage`의 `result_id`, `room_code`가 현재 방의 종료 결과와 일치할 때만 토큰 사용량을 결합한다. 공개 `ai_stats`에는 토큰을 추가하지 않는다. 같은 키를 공유하는 AI 좌석의 토큰은 호출 수 비율로 배분한 추정치다. 종료 메시지를 받지 못한 소유자에게 과거 `ai_usage`를 재전송하는 기능은 없으므로, 재접속 후 미수신 토큰은 0으로 간주하지 않고 미제공으로 표시한다. 기존 클라이언트는 추가 필드를 무시할 수 있다.

## 9. 아직 정하지 않은 것
- 시간 초과가 반복되는 사람(잠수)을 판 끝까지 AI로 넘길지 — 지금은 매번 그 행동 1번만 대신 둔다
- 로비 목록 자동 갱신 (지금은 클라이언트가 `list_rooms`로 직접 새로고침)

계정 지갑의 등록·수정·삭제는 같은 지갑을 연 다른 세션에도 목록을 전달한다. 비밀 원문은 포함하지 않는다. 다른 기기의 게임에서 사용 중인 키 삭제는 거부하며 대기실에서 쓰던 키를 삭제하면 해당 AI 좌석을 제거한다.

## NPC 실행 연결 (블록 3.5)

지갑의 기본 연결과 현재 방의 연결은 독립적이다. 두 값 모두 `credential_id`와 `model_key`의 복합 키이며, 모델명만으로 인증 정보를 추정하면 안 된다.

| 클라이언트 요청 | 필드 | 처리 및 응답 |
|---|---|---|
| `set_default_connection` | `credential_id`, `model_key` | 본인 지갑의 활성·지원 연결을 기본값으로 저장하고 `ai_wallet` 갱신. 현재 방 선택은 변경하지 않음 |
| `get_room_ai_connection` | 없음 | 참가 중인 방의 본인 실행 연결을 `ai_room_connection`으로 조회 |
| `set_room_ai_connection` | `credential_id`, `model_key` | 대기 중인 방에서 본인 소유 NPC의 연결을 일괄 변경. 지갑 기본값은 유지. 공유 `room` 갱신과 소유자 전용 확인 응답 전송 |

소유자 전용 응답 예시:

```json
{
  "type": "ai_room_connection",
  "room_code": "ABC123",
  "request": "set_room_ai_connection",
  "connection": {"credential_id": "credential-example", "model_key": "openai/gpt-6-luna"}
}
```

- `request`는 `get_room_ai_connection` 또는 `set_room_ai_connection`이다. 서버 확인 전에 클라이언트가 성공 표시나 선택 확정을 하지 않는다.
- 방에서 아직 선택하지 않았다면 유효한 지갑 기본값을 반환한다. 사용할 연결이 없거나 명시적으로 선택했던 연결이 삭제·무효화되었다면 `connection: null`을 반환한다. 후자는 다른 기본 키로 자동 전환하지 않는다.
- 새 인증 정보 등록 시 기본값이 아예 없을 때만 지원 6종의 우선순위로 최초 기본 연결을 지정한다. 기존의 무효 기본 연결을 새 유료 키로 자동 교체하지 않는다.
- 연결 지정은 `ai/model_policy.py`의 `EXPOSED_MODEL_KEYS` 6종과 해당 인증 정보의 모델 목록 교집합으로 제한한다. 내부 카탈로그·기존 명시적 AI 좌석 요청의 호환 경로와 구분한다.
- 다른 사용자의 공유 `room` 응답에는 `credential_id`를 포함하지 않는다. 게임 시작 후 변경은 거부하며 기존 연결을 유지한다.
- 실패 시 기존 `error` 형식에 요청 종류(`request`)를 포함한다. 클라이언트는 대기 상태를 풀고 서버 상태를 다시 조회한다. 방 재진입·화면 복귀에도 조회하여 복원하며 모델명으로 복원하지 않는다.
