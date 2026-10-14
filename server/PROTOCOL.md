# 바이러스 포커 — 통신 프로토콜 (v0.1)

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
| `leave_room` | — | 방 나가기. **게임 중이면 기권패** (`reason: "LEFT"`) |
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
  "members": [{"id": "a1b2c3d4", "nickname": "철수", "connected": true}],
  "last_result": {"loser": "e5f6a7b8", "reason": "SAME_VIRUS"}
}
```
- `host`, `members[].id`, `last_result.loser`는 **세션 id**.
- `state`: `WAITING`(대기실) / `PLAYING`(게임 중). 판이 끝나면 자동으로 `WAITING`으로 돌아오고 `last_result`에 결과가 남는다.
- `connected: false` = 게임 중 연결이 끊긴 사람 (재접속 대기).

### `game_state`
```json
{
  "type": "game_state",
  "seats": [{"id": "a1b2c3d4", "nickname": "철수", "connected": true}, ...],
  "view": { ... }
}
```
`seats[i]`가 게임 안의 플레이어 `i`. `view`는 서버 `Game.view(i)` 그대로:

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

### 재접속
- `welcome.token`을 기기에 저장해 두고, 연결이 끊기면 `hello`에 `token`을 넣어 다시 접속한다.
- 게임 중이면 자리가 유지되고, 재접속 즉시 `welcome` → `room` → `game_state`를 받는다.
- 대기실에서 끊기면 방에서 바로 빠진다 (토큰도 무효).
- 게임이 끝날 때까지 돌아오지 않으면 그때 방에서 빠진다. 전원이 끊기면 방이 사라진다.
- 같은 토큰으로 다른 곳에서 접속하면 이전 연결은 코드 `4000`으로 끊긴다.

## 5. 게임 이벤트 (`game_event.kind`)

`data`의 플레이어 번호는 모두 **좌석 번호**. 별도 표시가 없으면 전원 공개.

| kind | data | 비고 |
|---|---|---|
| `TURN_STARTED` | `player`, `turn` | |
| `CARD_GIVEN` | `sender`, `receiver`, `claim`, `can_pass` | |
| `CARD_PEEKED` | `card` | **확인한 본인만** |
| `CARD_PASSED` | `sender`, `receiver`, `claim` | |
| `CARD_REVEALED` | `player`, `card`, `claim`, `says_true`, `correct` | 검역 판정 |
| `CARD_QUARANTINED` | `player`, `card` | |
| `GAME_OVER` | `loser`, `reason` | `SAME_VIRUS` / `HIGHLANDER` / `NO_CARDS` / `LEFT` |
| `EXPLOIT_DRAWN` | `player` | 누가 뽑았는지만 공개 |
| `EXPLOIT_RECEIVED` | `exploit` | **뽑은 본인만** |
| `EXPLOIT_USED` | `player`, `exploit` | |
| `FIREWALL_INSTALLED` / `FIREWALL_EXPIRED` | `player` | |
| `FIREWALL_TRIGGERED` | `player`, `sender`, `card`, `claim` | 카드 전원 공개 후 반송 |
| `HOTFIX_MOVED` | `sender`, `receiver`, `card` | |
| `SYSTEM_RESTORED` | `player`, `card` | |
| `P2P_SHARED` | `player` | |

`card` = `{id, virus}`, `exploit` = `{id, kind}`

## 6. 아직 정하지 않은 것
- 게임 중 끊긴 사람을 얼마나 기다릴지 (지금은 판이 끝날 때까지 무기한 대기 — 그 사람 차례면 게임이 멈춤)
- 로비 목록 자동 갱신 (지금은 클라이언트가 `list_rooms`로 직접 새로고침)
- 계정/전적 저장 (지금 세션은 서버 메모리에만 있음 — 서버 재시작 시 사라짐)
- 익스플로잇 판 시작 시 밴(로테이션) — 서버 규칙 미구현
