# 바이러스 포커 — 통신 프로토콜 (v0.4)

클라이언트(Android)와 서버(FastAPI)가 주고받는 메시지 명세. **서버 권위형**: 클라이언트는 행동 의도만 보내고, 서버가 검증·판정한 뒤 결과를 보낸다.

- 서버 구현: `app.py` (전송), `virus_poker/lobby.py` (방/세션), `virus_poker/game.py` (규칙)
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
| `hello` | `nickname`, `token?` | 접속. `token`이 유효하면 기존 세션으로 **재접속** (게임 중이면 자리 복귀) |
| `set_nickname` | `nickname` | 닉네임 변경 (게임 중 불가) |
| `list_rooms` | — | 로비 목록 요청 (공개 + 대기 중 + 빈자리 있는 방만) |
| `create_room` | `name?`, `public?`, `max_players?`, `exploits?` | 방 생성. 기본값: 비공개, 6인, 익스플로잇 끔. 이름 생략 시 "<닉네임>의 방" |
| `join_room` | `code` | 코드로 입장 (대소문자·앞뒤 공백 무시). 로비 목록에서 고른 방도 이걸로 입장 |
| `leave_room` | — | 방 나가기. **게임 중이면 그 자리는 판이 끝날 때까지 AI가 대신 둔다** (판은 계속) |
| `update_room` | `name?`, `public?`, `max_players?`, `exploits?` | 방 설정 변경. 방장만, 대기 중에만. 하나라도 잘못되면 아무것도 안 바뀜 |
| `start_game` | — | 게임 시작. 방장만, 2명 이상 |

### 게임 행동
좌석 번호(`target`)는 **게임 안의 플레이어 번호(0부터)**. 세션 id가 아니다.

| type | 필드 | 설명 |
|---|---|---|
| `play` | `card_id`, `target`, `claim` | 내 턴에 손패 1장을 주장과 함께 줌 |
| `declare` | `says_true` (bool) | 받은 카드에 신뢰(`true`) / 의심(`false`) |
| `peek` | — | 우회 1단계: 받은 카드 몰래 확인. 이후 신뢰/의심 불가 |
| `pass` | `target`, `claim` | 우회 2단계: 새 주장으로 넘김 (`peek` 후에만) |
| `use_exploit` | `target?`, `card_id?` | 익스플로잇 사용 (종류에 따라 필요한 필드가 다름) |
| `choose_exploit` | `keep_id` | 보유 한도 초과 시 남길 익스플로잇 선택 |

`claim`은 바이러스 이름 문자열: `ILOVEYOU`, `MEMZ`, `BEN_DROWNED`, `YOU_ARE_AN_IDIOT`, `WANNACRY`, `BONZI_BUDDY`, `CIH`, `NO_ESCAPE`

## 3. 서버 → 클라이언트

| type | 받는 사람 | 내용 |
|---|---|---|
| `welcome` | 본인 | `id`, `nickname`, `token` |
| `room_list` | 요청자 | `rooms: [{code, name, players, max_players, host}]` (`host`는 닉네임) |
| `room` | 방의 접속 중인 전원 | 방 정보 전체 (아래). 방에 변화가 있을 때마다 |
| `left_room` | 나간 본인 | 방에서 나감 |
| `game_event` | 볼 수 있는 사람만 | `kind`, `data` — 연출·로그용 (5장) |
| `game_state` | 좌석별로 각각 | `seats`, `view` — 화면은 **항상 이것 기준으로** 다시 그린다 |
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
  "members": [{"id": "a1b2c3d4", "nickname": "철수", "connected": true, "reconnect_seconds": null}],
  "last_result": {"loser": "e5f6a7b8", "nickname": "영희", "bot": false, "reason": "SAME_VIRUS"}
}
```
- `host`, `members[].id`, `last_result.loser`는 **세션 id**.
- `state`: `WAITING`(대기실) / `PLAYING`(게임 중). 판이 끝나면 자동으로 `WAITING`으로 돌아오고 `last_result`에 결과가 남는다.
- `connected: false` = 연결이 끊긴 사람 (재접속 대기 중, 5장 참고).
- `reconnect_seconds`: 이 메시지 시점에 남은 재접속 대기 시간(초). 이 시간이 지나면 방에서 빠진다. `null`이면 기한 없음 (접속 중이거나, 게임 중이라 판 끝까지 자리 유지). 클라이언트가 직접 카운트다운.
- `last_result.bot: true` = 진 자리가 게임 도중 나가서 AI가 맡던 자리. 그 사람은 이미 방에 없을 수 있으므로 `nickname`으로 표시.

### `game_state`
```json
{
  "type": "game_state",
  "seats": [{"id": "a1b2c3d4", "nickname": "철수", "connected": true, "bot": false}, ...],
  "view": { ... },
  "timer": {"seat": 1, "seconds_left": 110, "reason": "TIMEOUT", "base_left": 20, "reserve_left": 90}
}
```
`seats[i]`가 게임 안의 플레이어 `i`. 좌석 표시는 세 가지:

| `connected` | `bot` | 의미 | 화면 표시 예 |
|---|---|---|---|
| `true` | `false` | 사람이 직접 조작 | 평소대로 |
| `false` | `false` | 연결 끊김 — 차례가 오면 잠시 뒤 AI가 대신 둠, 돌아오면 다시 직접 조작 | "연결 끊김" |
| `false` | `true` | 방을 나감 — 판 끝까지 AI | "AI" |

`timer`: 지금 행동할 좌석(`seat`)과, 그 좌석이 움직이지 않으면 AI가 대신 두기까지 남은 시간(`seconds_left`). 행동할 사람이 없으면(게임 종료) `null`. 클라이언트가 직접 카운트다운한다.

| `reason` | 상황 | `seconds_left` | `base_left` / `reserve_left` |
|---|---|---|---|
| `TIMEOUT` | 접속 중인 사람의 차례 | 기본 + 예비 남은 시간 | 기본 30초 중 남은 시간 / 그 좌석의 예비 시간 중 남은 시간 |
| `DISCONNECTED` | 끊긴 사람의 차례 | 8초 대기 중 남은 시간 | `null` |
| `LEFT` | 나간 자리(AI) | 1.5초 대기 중 남은 시간 | `null` |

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
| `players` | `[{id, hand_count, quarantine: [{id, virus}], has_exploit, firewall}]` — 격리소는 공개 정보 |
| `transfer` | 전달 중인 카드 `{sender, receiver, claim, can_pass, seen_by, card}` 또는 `null`. **`card`는 내가 그 카드를 봤을 때만** 채워짐 |
| `pass_targets` | 내가 받은 카드를 넘길 수 있는 좌석 목록 |
| `pending_exploit` | 익스플로잇 2장 중 고를 때 `[기존, 새것]`, 아니면 `null` |
| `loser`, `loss_reason` | 게임 종료 시 좌석 번호와 사유 |

## 4. 흐름

```
hello → welcome
create_room / join_room → room (전원)
start_game → room(PLAYING) + game_event… + game_state (좌석별)
  행동 1건마다 → game_event… + game_state (좌석별)
  GAME_OVER → room(WAITING, last_result) — 같은 방에서 다시 start_game 가능
```

- **한 행동의 결과는 항상 `game_event`(0개 이상) → `game_state` 순서**로 온다. 이벤트는 연출용이고, 화면의 정답은 `game_state`.
- 내가 보낸 행동이 거부되면 `error`만 오고 상태는 그대로.

## 5. 끊김과 재접속

서버는 연결이 끊겨도 바로 내보내지 않는다. 모바일 네트워크가 잠깐 끊기거나, 서버 쪽 회선이 순간 끊겨 **전원이 동시에** 끊겨도 판이 유지된다.

| 상황 | 서버 동작 | 돌아오지 않으면 |
|---|---|---|
| 로비·대기실에서 끊김 | 30초 동안 자리·세션 유지 (`reconnect_seconds` 카운트다운) | 방에서 빠지고 토큰 무효 |
| 게임 중 접속한 채 행동 없음 | **기본 30초 + 예비 시간(판당 90초)을 다 쓰면 AI가 그 행동 1번만 대신 둔다** (온라인 마작의 시간 초과 자동 처리처럼). 다음 차례는 다시 본인 | — |
| 게임 중 끊김 | 판 끝까지 자리 유지. **그 사람 차례가 오면 8초 기다린 뒤 AI가 대신 둔다** — 흐름이 멈추지 않음 | 판이 끝나면 그때부터 30초 대기 후 방에서 빠짐 |
| 게임 중 `leave_room` | 즉시 방에서 빠지고 그 자리는 판 끝까지 AI (1.5초 간격으로 둠) | — |
| 방에 사람이 아무도 안 남음 (전원 `leave_room`) | 방 삭제 (진행 중이던 판도 끝) | — |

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
| `CARD_PEEKED` | `card` | **확인한 본인만** |
| `CARD_PASSED` | `sender`, `receiver`, `claim` | |
| `CARD_REVEALED` | `player`, `card`, `claim`, `says_true`, `correct` | 검역 판정 |
| `CARD_QUARANTINED` | `player`, `card` | |
| `GAME_OVER` | `loser`, `reason` | `SAME_VIRUS` / `HIGHLANDER` / `NO_CARDS` |
| `AUTO_PLAYED` | `player`, `reason` | 사람 자리를 AI가 대신 둠 — `TIMEOUT`(시간 초과) / `DISCONNECTED`(끊김). 바로 뒤에 실제 행동 이벤트가 이어진다. 나간 자리(AI)의 행동에는 붙지 않음 |
| `EXPLOIT_DRAWN` | `player` | 누가 뽑았는지만 공개 |
| `EXPLOIT_RECEIVED` | `exploit` | **뽑은 본인만** |
| `EXPLOIT_USED` | `player`, `exploit` | |
| `FIREWALL_INSTALLED` / `FIREWALL_EXPIRED` | `player` | |
| `FIREWALL_TRIGGERED` | `player`, `sender`, `card`, `claim` | 카드 전원 공개 후 반송 |
| `HOTFIX_MOVED` | `sender`, `receiver`, `card` | |
| `SYSTEM_RESTORED` | `player`, `card` | |
| `P2P_SHARED` | `player` | |

`card` = `{id, virus}`, `exploit` = `{id, kind}`

## 7. 아직 정하지 않은 것
- 시간 초과가 반복되는 사람(잠수)을 판 끝까지 AI로 넘길지 — 지금은 매번 그 행동 1번만 대신 둔다
- 로비 목록 자동 갱신 (지금은 클라이언트가 `list_rooms`로 직접 새로고침)
- 계정/전적 저장 (지금 세션은 서버 메모리에만 있음 — 서버 재시작 시 사라짐)
- 익스플로잇 판 시작 시 밴(로테이션) — 서버 규칙 미구현
