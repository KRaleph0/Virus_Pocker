"""방/세션 관리 — 네트워크와 무관한 순수 로직.

app.py(WebSocket)는 받은 메시지를 handle()에 넘기고, 반환된 Outbox((받을 세션 id, 메시지) 목록)를
그대로 전송만 한다. 시간에 따른 처리(재접속 유예 만료, AI 대리 행동)는 tick()을 주기적으로 불러 진행한다.
메시지 형식은 PROTOCOL.md 참고.

게임 중 이탈 처리:
- 방을 나가면 그 좌석은 판이 끝날 때까지 AI가 맡는다 (판은 계속 진행).
- 연결이 끊기면 자리는 판이 끝날 때까지 유지되고, 그 사람 차례가 오면 잠시 기다린 뒤 AI가 대신 둔다.
  다시 접속하면 그때부터 직접 조작한다.
- 판이 끝난 뒤에도 끊겨 있으면 대기실 유예 시간이 지나면 방에서 빠진다.

차례 제한 시간 (기본 + 예비, 온라인 마작 방식): 행동할 차례마다 기본 TURN_BASE_S가 새로 주어지고,
그걸 넘기면 판 전체에서 한 번 받는 예비 TURN_RESERVE_S가 줄어든다. 둘 다 다 쓰면 AI가 그 행동
1번만 대신 둔다 (다음 차례는 다시 본인, 이후로는 기본 시간만 남음). 채팅 등 게임 외 행동은 상관없다.
"""
from __future__ import annotations

import math
import random
import secrets
import time
from dataclasses import dataclass, field
from enum import Enum
from typing import Any, Callable

from . import bot
from .ai.hooks import NullHooks
from .cards import Virus
from .accounts import AccountStore, guest_profile
from .game import Event, Game, IllegalAction, Phase, Rules

CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"  # 헷갈리는 O/0, I/1 제외
CODE_LENGTH = 6
NICKNAME_MAX = 12
ROOM_NAME_MAX = 20
MIN_PLAYERS, MAX_PLAYERS = 2, 6
ROOM_GRACE_S = 30.0       # 대기실·로비에서 끊긴 사람을 기다리는 시간 — 넘기면 방에서 빠지고 세션 만료
AUTO_PLAY_DELAY_S = 8.0   # 끊긴 사람 차례에 AI가 대신 두기 전 기다리는 시간 (금방 돌아올 수도 있으므로)
BOT_DELAY_S = 1.5         # 나간 사람 자리의 AI가 두기 전 간격 (사람이 흐름을 따라갈 수 있게)
TURN_BASE_S = 30.0        # 행동할 차례마다 새로 주어지는 기본 시간
TURN_RESERVE_S = 90.0     # 판마다 1번 주어지고 다시 채워지지 않는 예비 시간 (기본 시간을 넘긴 만큼 줄어듦)

Message = dict[str, Any]
Outbox = list[tuple[str, Message]]


class ProtocolError(Exception):
    pass


class RoomState(Enum):
    WAITING = "WAITING"
    PLAYING = "PLAYING"


@dataclass
class Session:
    id: str        # 다른 플레이어에게 공개되는 식별자
    token: str     # 재접속용 비밀값 — 본인에게만 보낸다
    nickname: str
    room: str | None = None
    connected: bool = True
    deadline: float | None = None  # 끊긴 채 이 시각(clock 기준)이 지나면 만료. 게임 중에는 None (판 끝까지 유지)
    disconnected_at: float = 0.0   # 마지막으로 끊긴 시각 — 끊긴 사람 대리 행동 대기 시작점
    account_id: str | None = None  # 구글 로그인 계정. 게스트면 None (전적이 남지 않음)
    login_token_hash: str | None = field(default=None, repr=False)


@dataclass
class Room:
    code: str
    name: str
    host: str
    public: bool = False
    max_players: int = MAX_PLAYERS
    exploits: bool = True
    members: list[str] = field(default_factory=list)  # 입장 순서
    state: RoomState = RoomState.WAITING
    game: Game | None = None
    seats: list[str] = field(default_factory=list)       # 게임 중 좌석 번호 → 세션 id
    seat_names: list[str] = field(default_factory=list)  # 좌석 닉네임 (나간 사람 자리도 표시용으로 유지)
    bots: set[int] = field(default_factory=set)          # 나간 사람 자리 — 판 끝까지 AI
    acted_at: float = 0.0                                # 마지막으로 게임 상태가 바뀐 시각 = 지금 행동 차례의 시작
    started_at: float = 0.0                              # 현재 판이 시작된 시각 (clock 기준, 플레이 시간 산출용)
    reserve: list[float] = field(default_factory=list)   # 좌석별 남은 예비 시간
    action_seq: int = 0                                  # 행동이 적용될 때마다 1씩 단조 증가하는 순번
    last_result: dict | None = None


GAME_ACTIONS = {"play", "declare", "peek", "pass", "use_exploit", "choose_exploit", "surrender"}


class Lobby:
    def __init__(self, rng: random.Random | None = None, clock: Callable[[], float] = time.monotonic,
                 room_grace: float = ROOM_GRACE_S, auto_play_delay: float = AUTO_PLAY_DELAY_S,
                 bot_delay: float = BOT_DELAY_S, turn_base: float = TURN_BASE_S,
                 turn_reserve: float = TURN_RESERVE_S, hooks: Any = None,
                 accounts: AccountStore | None = None):
        self.rng = rng or random.Random()
        self.clock = clock
        self.room_grace = room_grace
        self.auto_play_delay = auto_play_delay
        self.bot_delay = bot_delay
        self.turn_base = turn_base
        self.turn_reserve = turn_reserve
        self.sessions: dict[str, Session] = {}
        self.tokens: dict[str, str] = {}
        self.rooms: dict[str, Room] = {}
        self.accounts = accounts  # None이면 계정 기능 없음 (전원 게스트)
        self.hooks = hooks if hooks is not None else NullHooks()
        self.hooks.bind(self)
        self._handlers: dict[str, Callable[[Session, Message], Outbox]] = {
            "set_nickname": self._set_nickname,
            "list_rooms": self._list_rooms,
            "create_room": self._create_room,
            "join_room": self._join_room,
            "leave_room": self._leave_room,
            "update_room": self._update_room,
            "start_game": self._start_game,
            "logout": self._logout,
            "get_profile": self._get_profile,
            **{kind: self._game_message for kind in GAME_ACTIONS},
            **self.hooks.handlers(),
        }

    # ---- 연결 ----

    def hello(self, nickname: Any, token: Any = None, account_token: Any = None,
              google_sub: str | None = None, logout_token: Any = None) -> tuple[str, Outbox]:
        """접속 첫 메시지. 유효한 token이면 기존 세션으로 재접속 (게임 중이면 자리 복귀).

        새 세션이면 계정을 붙인다: google_sub(전송 계층이 구글 ID 토큰을 검증한 결과)가 있으면 그 계정으로
        로그인(처음이면 nickname으로 계정 생성, 로그인 유지 토큰 발급), 아니면 account_token으로 이전 로그인 복원.
        둘 다 없으면 게스트.
        """
        revoked: Outbox = []
        ack = {}
        if isinstance(logout_token, str) and logout_token and self.accounts is not None:
            token_hash = self.accounts.token_hash(logout_token)
            self.accounts.revoke_hash(token_hash)
            for old in list(self.sessions.values()):
                if old.login_token_hash == token_hash:
                    revoked += self._clear_account(old)
            ack = {"logout_ack": True}

        sid = self.tokens.get(token) if isinstance(token, str) else None
        if sid is not None:
            old = self.sessions[sid]
            if google_sub is not None:
                sid = None  # 명시적인 구글 로그인은 새 세션으로 처리한다.
            elif old.account_id is not None:
                restored = self.accounts.by_login_token(account_token) if (
                    self.accounts and isinstance(account_token, str)
                ) else None
                if (restored is None or restored.id != old.account_id
                        or self.accounts.token_hash(account_token) != old.login_token_hash):
                    sid = None  # 자리 복귀 토큰만으로 계정 권한을 복원하지 않는다.
        if sid is not None:
            s = self.sessions[sid]
            s.connected = True
            s.deadline = None
            out: Outbox = revoked + [(s.id, self._welcome(s) | ack)]
            room = self.rooms.get(s.room) if s.room else None
            if room:
                out += self._room_update(room)
                if room.game:
                    out += self._states(room)  # 다른 사람 화면의 좌석 연결 표시도 갱신
            return s.id, out

        account, extra, login_token = None, {}, None
        if google_sub is not None:
            if self.accounts is None:
                raise ProtocolError("이 서버는 계정 기능을 쓰지 않습니다")
            account, created, login_token = self.accounts.login_google(google_sub, _nickname(nickname))
            extra = {"account_token": login_token, "new_account": created}
        elif isinstance(account_token, str) and self.accounts is not None:
            account = self.accounts.by_login_token(account_token)
            login_token = account_token
            if account is None:
                extra = {"account_expired": True}  # 로그아웃됐거나 지워진 토큰 — 앱은 보관한 토큰을 버린다

        s = Session(secrets.token_hex(4), secrets.token_urlsafe(16),
                    account.nickname if account else _nickname(nickname))
        s.account_id = account.id if account else None
        s.login_token_hash = self.accounts.token_hash(login_token) if account else None
        while s.id in self.sessions:
            s.id = secrets.token_hex(4)
        self.sessions[s.id] = s
        self.tokens[s.token] = s.id
        return s.id, revoked + [(s.id, self._welcome(s) | extra | ack)]

    def disconnect(self, sid: str) -> Outbox:
        """연결 끊김. 바로 내보내지 않는다 — 게임 중이면 판 끝까지, 아니면 유예 시간 동안 자리를 지킨다."""
        s = self.sessions.get(sid)
        if s is None or not s.connected:
            return []
        s.connected = False
        s.disconnected_at = self.clock()
        room = self.rooms.get(s.room) if s.room else None
        if room is None or room.game is None:
            s.deadline = s.disconnected_at + self.room_grace
            return self._room_update(room) if room else []
        return self._room_update(room) + self._states(room)

    def tick(self) -> Outbox:
        """주기적으로(1초 미만 간격) 호출: 대기 시간이 지난 AI 대리 행동, 재접속 유예가 끝난 세션 정리."""
        now = self.clock()
        out: Outbox = []
        for s in list(self.sessions.values()):
            if self._account_expired(s):
                out += self._clear_account(s, expired=True)
        for room in list(self.rooms.values()):
            if room.game is not None:
                out += self._auto_play(room, now)
        for s in list(self.sessions.values()):
            if not s.connected and s.deadline is not None and s.deadline <= now:
                out += self._expire(s)
        return out

    def handle(self, sid: str, msg: Message) -> Outbox:
        """클라이언트 메시지 1건 처리. 규칙 위반은 요청한 사람에게 error로 돌려준다."""
        s = self.sessions[sid]
        kind = msg.get("type")
        if self._account_expired(s):
            return self._clear_account(s, expired=True) + [
                (sid, {"type": "error", "request": kind, "message": "로그인이 만료되었습니다. 다시 로그인하세요."})
            ]
        try:
            handler = self._handlers.get(kind)
            if handler is None:
                raise ProtocolError(f"알 수 없는 메시지: {kind}")
            return handler(s, msg)
        except (ProtocolError, IllegalAction) as e:
            return [(sid, {"type": "error", "request": kind, "message": str(e)})]

    def submit_ai_action(self, ai_sid: str, seq: int, msg: Message, notice: Any = None) -> Outbox:
        """AI 실행기가 선택한 행동을 제출한다."""
        return self.hooks.submit_ai_action(ai_sid, seq, msg, notice)

    # ---- 로비 ----

    def _set_nickname(self, s: Session, msg: Message) -> Outbox:
        room = self._room_of(s, required=False)
        if room and room.state is RoomState.PLAYING:
            raise ProtocolError("게임 중에는 닉네임을 변경할 수 없습니다")
        s.nickname = _nickname(msg.get("nickname"))
        if s.account_id is not None and self.accounts is not None:
            self.accounts.set_nickname(s.account_id, s.nickname)
        out: Outbox = [(s.id, self._welcome(s))]
        return out + (self._room_update(room) if room else [])

    def _logout(self, s: Session, msg: Message) -> Outbox:
        """현재 세션에 묶인 토큰만 폐기한다. 요청 본문의 다른 계정 토큰은 사용하지 않는다."""
        if self.accounts is not None and s.login_token_hash:
            self.accounts.revoke_hash(s.login_token_hash)
        return self._clear_account(s)

    def _account_expired(self, s: Session) -> bool:
        return bool(s.account_id is not None and self.accounts is not None
                    and (not s.login_token_hash or self.accounts.by_token_hash(s.login_token_hash) is None))

    def _clear_account(self, s: Session, expired: bool = False) -> Outbox:
        """방 이탈 정책으로 AI 호출을 중지하고 이전 재접속 토큰도 폐기한다."""
        out = self._leave(s) if s.room in self.rooms else []
        self.hooks.on_session_expire(s)
        s.account_id = None
        s.login_token_hash = None
        if not s.connected:
            s.deadline = self.clock() + self.room_grace
        self.tokens.pop(s.token, None)
        s.token = secrets.token_urlsafe(16)
        self.tokens[s.token] = s.id
        out.append((s.id, self._welcome(s) | {"account_expired": expired, "identity_reset": True}))
        return out

    def _get_profile(self, s: Session, msg: Message) -> Outbox:
        return [(s.id, {"type": "profile", **self._profile(s)})]

    def _list_rooms(self, s: Session, msg: Message) -> Outbox:
        rooms = [
            {
                "code": r.code,
                "name": r.name,
                "players": self.hooks.occupied_count(r),
                "max_players": r.max_players,
                "host": self.sessions[r.host].nickname,
            }
            for r in self.rooms.values()
            if r.public and r.state is RoomState.WAITING and self.hooks.occupied_count(r) < r.max_players
        ]
        return [(s.id, {"type": "room_list", "rooms": rooms})]

    def _create_room(self, s: Session, msg: Message) -> Outbox:
        if s.room:
            raise ProtocolError("이미 방에 있습니다")
        code = self._new_code()
        name = _text(msg.get("name"), ROOM_NAME_MAX) or f"{s.nickname}의 방"
        room = Room(code, name, host=s.id, members=[s.id])
        self._apply_options(room, msg)
        self.rooms[code] = room
        s.room = code
        return self._room_update(room)

    def _join_room(self, s: Session, msg: Message) -> Outbox:
        if s.room:
            raise ProtocolError("이미 방에 있습니다")
        code = msg.get("code")
        room = self.rooms.get(code.strip().upper()) if isinstance(code, str) else None
        if room is None:
            raise ProtocolError("방을 찾을 수 없습니다")
        if room.state is not RoomState.WAITING:
            raise ProtocolError("이미 게임이 진행 중인 방입니다")
        if not self.hooks.can_join(room, s, msg):
            raise ProtocolError("방이 가득 찼습니다")
        self.hooks.on_member_join(room, s, msg)
        room.members.append(s.id)
        s.room = room.code
        return self._room_update(room)

    def _leave_room(self, s: Session, msg: Message) -> Outbox:
        self._room_of(s)
        return self._leave(s)

    def _update_room(self, s: Session, msg: Message) -> Outbox:
        room = self._room_of(s)
        self._require_host(room, s)
        if room.state is not RoomState.WAITING:
            raise ProtocolError("게임 중에는 방 설정을 바꿀 수 없습니다")
        self._apply_options(room, msg)
        if "name" in msg:
            room.name = _text(msg["name"], ROOM_NAME_MAX) or room.name
        return self._room_update(room)

    def _start_game(self, s: Session, msg: Message) -> Outbox:
        room = self._room_of(s)
        self._require_host(room, s)
        if room.state is not RoomState.WAITING:
            raise ProtocolError("이미 게임이 진행 중입니다")
        seats, seat_names = self.hooks.prepare_game_seats(room)
        if len(seats) < MIN_PLAYERS:
            raise ProtocolError(f"{MIN_PLAYERS}명 이상이어야 시작할 수 있습니다")
        if len(seats) > room.max_players:
            raise ProtocolError("최대 인원을 초과하여 시작할 수 없습니다")
        room.seats = seats
        room.seat_names = seat_names
        room.bots = set()
        room.action_seq += 1
        room.game = Game(len(room.seats), Rules(exploits_enabled=room.exploits),
                         random.Random(self.rng.getrandbits(64)))
        room.state = RoomState.PLAYING
        room.last_result = None
        now = self.clock()
        room.acted_at = now
        room.started_at = now
        room.reserve = [self.turn_reserve] * len(room.seats)
        for sid in room.seats:
            # 대기실에서 끊긴 채 시작된 사람도 자리에 앉힌다 — 이제부터는 게임 중 규칙(판 끝까지 자리 유지,
            # 차례가 오면 AI 대리)을 따르므로 대기실 퇴출 기한을 지운다
            if sid in self.sessions:
                self.sessions[sid].deadline = None
        self.hooks.on_game_started(room)
        return self._room_update(room) + self._broadcast(room, room.game.initial_events)

    # ---- 게임 행동 ----

    def _game_message(self, s: Session, msg: Message) -> Outbox:
        room = self._room_of(s)
        if room.game is None:
            raise ProtocolError("게임이 진행 중이 아닙니다")
        if s.id not in room.seats:
            raise ProtocolError("관전자는 행동할 수 없습니다")
        return self._act(room, room.seats.index(s.id), msg)

    def _act(self, room: Room, seat: int, msg: Message, notice: Event | None = None) -> Outbox:
        """좌석 seat의 행동 1건 적용 — 사람이 보낸 것이든 AI가 정한 것이든 같은 경로.
        notice: AI가 대신 둔 경우 그 사실을 알리는 이벤트 (행동이 성공했을 때만 앞에 붙인다)."""
        ctx = self.hooks.before_apply_action(room, seat, msg)
        events = self._apply(room.game, seat, msg)
        self.hooks.after_apply_action(room, seat, msg, events, ctx)
        now = self.clock()
        if (notice is None and not self.hooks.is_ai_seat(room.seats[seat])) or (
            notice is not None and notice.data.get("reason") == "TIMEOUT"
        ):
            # 기본 시간을 넘겨 쓴 만큼 예비 시간에서 뺀다 (시간 초과로 AI가 둔 경우 = 예비 소진)
            used = now - room.acted_at - self.turn_base
            room.reserve[seat] = max(0.0, room.reserve[seat] - max(0.0, used))
        if notice is not None:
            events = [notice, *events]
        room.acted_at = now
        room.action_seq += 1
        out = self._broadcast(room, events)
        if room.game.phase is Phase.GAME_OVER:
            out += self._finish(room)
        return out

    @staticmethod
    def _apply(game: Game, seat: int, msg: Message) -> list[Event]:
        kind = msg.get("type")
        if kind == "play":
            return game.play(seat, _int(msg, "card_id"), _int(msg, "target"), _virus(msg, "claim"))
        if kind == "declare":
            return game.declare(seat, _bool(msg, "says_true"))
        if kind == "peek":
            return game.peek(seat)
        if kind == "pass":
            return game.pass_card(seat, _int(msg, "target"), _virus(msg, "claim"))
        if kind == "use_exploit":
            return game.use_exploit(seat, _int(msg, "target", optional=True), _int(msg, "card_id", optional=True))
        if kind == "choose_exploit":
            return game.choose_exploit(seat, _int(msg, "keep_id"))
        if kind == "surrender":
            return game.surrender(seat)
        raise ProtocolError(f"알 수 없는 행동: {kind}")

    def _ai_due(self, room: Room, seat: int) -> tuple[str, float]:
        """좌석 seat 차례에 AI가 대신 두게 되는 사유와 그 시각."""
        if seat in room.bots:
            return "LEFT", room.acted_at + self.bot_delay
        if self.hooks.is_ai_seat(room.seats[seat]):
            return self.hooks.ai_due(room, seat)
        s = self.sessions[room.seats[seat]]
        if not s.connected:
            # 끊긴 사람은 짧게 기다린다 — 차례가 끊긴 뒤에 왔으면 그때부터
            return "DISCONNECTED", max(room.acted_at, s.disconnected_at) + self.auto_play_delay
        return "TIMEOUT", room.acted_at + self.turn_base + room.reserve[seat]

    def _auto_play(self, room: Room, now: float) -> Outbox:
        """행동할 차례인 좌석이 정해진 시간 동안 움직이지 않으면 AI가 1수 둔다."""
        seat = _actor(room.game)
        if seat < 0:
            return []
        reason, due = self._ai_due(room, seat)
        if now < due:
            return []
        # 나간 사람 자리는 늘 AI이므로 알릴 필요 없음 — 사람 자리를 대신 둔 경우만 알린다
        if reason == "LEFT":
            notice = None
        elif self.hooks.is_ai_seat(room.seats[seat]):
            notice = self.hooks.auto_play_notice(room, seat, reason)
        else:
            notice = Event("AUTO_PLAYED", {"player": seat, "reason": reason})
        try:
            return self._act(room, seat, self.hooks.decide_auto_play(room, seat), notice)
        except (ProtocolError, IllegalAction):
            # AI 버그로 판이 멈추지 않게 — 다음 tick에 다시 시도 (상태는 바뀌지 않았다)
            room.acted_at = now
            return []

    # ---- 진행 ----

    def _leave(self, s: Session) -> Outbox:
        room = self.rooms[s.room]
        out: Outbox = []
        if room.game is not None and s.id in room.seats:
            # 게임 도중 나가면 그 자리는 판이 끝날 때까지 AI가 맡는다 (관전자는 제외)
            room.bots.add(room.seats.index(s.id))
        room.members.remove(s.id)
        s.room = None
        out.append((s.id, {"type": "left_room"}))
        closing = not room.members
        self.hooks.on_member_leave(room, s, closing=closing)
        if closing:
            self.rooms.pop(room.code, None)  # 사람이 아무도 없으면 판도 같이 끝
            return out
        if room.host == s.id:
            # 접속 중인 사람에게 우선 넘긴다 (끊긴 사람이 방장이면 아무도 시작할 수 없으므로)
            room.host = next((m for m in room.members if self.sessions[m].connected), room.members[0])
        out += self._room_update(room)
        if room.game is not None:
            out += self._states(room)
        return out

    def _expire(self, s: Session) -> Outbox:
        out = self._leave(s) if s.room in self.rooms else []
        self.hooks.on_session_expire(s)
        self._forget(s)
        return [(to, msg) for to, msg in out if to != s.id]

    def _finish(self, room: Room) -> Outbox:
        """판 종료 → 대기실로 복귀. 끊긴 사람은 이때부터 대기실 유예 시간을 센다."""
        game = room.game
        room.last_result = {
            "loser": room.seats[game.loser],
            "nickname": room.seat_names[game.loser],
            "bot": game.loser in room.bots,
            "reason": game.loss_reason,
        }
        extra_out = self.hooks.on_game_finish(room, game)
        self._ensure_basic_player_stats(room, game)
        extra_out = extra_out + self._record_result(room, game)
        room.game = None
        room.started_at = 0.0
        room.seats, room.seat_names, room.bots, room.reserve = [], [], set(), []
        room.state = RoomState.WAITING
        now = self.clock()
        for mid in room.members:
            m = self.sessions[mid]
            if not m.connected:
                m.deadline = now + self.room_grace
        return self._room_update(room) + extra_out

    @staticmethod
    def _ensure_basic_player_stats(room: Room, game: Game) -> None:
        """AI Hook이 연결되지 않은 기본 로비에서도 게임 결산에 전 좌석 기록·철벽 방어 칭호를 채운다."""
        lr = room.last_result
        if lr is None or lr.get("player_stats"):
            return
        lr.setdefault("result_id", secrets.token_hex(12))
        entries: list[dict[str, Any]] = []
        any_quarantine = any(len(p.quarantine) > 0 for p in game.players)
        awards_out: list[dict[str, Any]] = []
        for idx, sid in enumerate(room.seats):
            p = game.players[idx]
            q_counts: dict[str, int] = {}
            for card in p.quarantine:
                k = card.virus.value
                q_counts[k] = q_counts.get(k, 0) + 1
            is_loser = idx == game.loser
            seat_awards: list[dict[str, str]] = []
            if any_quarantine and len(p.quarantine) == 0 and not is_loser:
                badge = {"code": "IRON_DEFENSE", "title": "철벽 방어", "detail": "격리소 0장 무감염 생존"}
                seat_awards.append(badge)
                awards_out.append({
                    "seat": idx,
                    "kind": "human",
                    "ai_id": "",
                    "nickname": room.seat_names[idx],
                    **badge,
                })
            entries.append({
                "seat": idx,
                "kind": "human",
                "ai_id": "",
                "nickname": room.seat_names[idx],
                "left_bot": idx in room.bots,
                "loser": is_loser,
                "hand_count": len(p.hand),
                "quarantine_count": len(p.quarantine),
                "quarantine": q_counts,
                "bluff_attempts": 0,
                "bluff_successes": 0,
                "challenge_attempts": 0,
                "challenge_hits": 0,
                "mindgame_attempts": 0,
                "mindgame_successes": 0,
                "declare_attempts": 0,
                "declare_hits": 0,
                "awards": seat_awards,
            })
        lr["player_stats"] = entries
        lr.setdefault("awards", awards_out)
        lr.setdefault("ai_awards", awards_out)

    def _record_result(self, room: Room, game: Game) -> Outbox:
        """로그인한 참가자의 전적·최근 5판 상세 기록 저장 (중간에 나가 AI가 대신 둔 자리도 그 사람 판으로 센다) → 새 프로필 전송."""
        if self.accounts is None:
            return []
        players = [(seat, self.sessions.get(sid)) for seat, sid in enumerate(room.seats)]
        players = [(seat, m) for seat, m in players if m is not None and m.account_id is not None]
        if not players:
            return []
        loser = next((m.account_id for seat, m in players if seat == game.loser), None)
        raw_stats = (room.last_result or {}).get("player_stats") or (room.last_result or {}).get("ai_stats") or []
        stats_by_seat = {
            item.get("seat"): item
            for item in raw_stats
            if isinstance(item, dict)
        }
        participants: list[dict[str, Any]] = []
        seat_awards: dict[int, list[dict[str, str]]] = {}
        for seat, sid in enumerate(room.seats):
            p = game.players[seat]
            quarantine: dict[str, int] = {}
            for card in p.quarantine:
                key = card.virus.value
                quarantine[key] = quarantine.get(key, 0) + 1
            seat_stat = stats_by_seat.get(seat)
            is_ai = (
                (seat_stat is not None and seat_stat.get("kind") == "npc")
                or self.hooks.is_ai_seat(sid)
            )
            npc_id = None
            npc_trait = None
            awards: list[str] = []
            bluff_attempts = 0
            bluff_successes = 0
            challenge_attempts = 0
            challenge_hits = 0
            mindgame_attempts = 0
            mindgame_successes = 0
            declare_attempts = 0
            declare_hits = 0
            if seat_stat is not None:
                if is_ai:
                    npc_id = seat_stat.get("npc_id")
                    npc_trait = seat_stat.get("npc_trait")
                bluff_attempts = int(seat_stat.get("bluff_attempts", 0))
                bluff_successes = int(seat_stat.get("bluff_successes", 0))
                challenge_attempts = int(seat_stat.get("challenge_attempts", 0))
                challenge_hits = int(seat_stat.get("challenge_hits", 0))
                mindgame_attempts = int(seat_stat.get("mindgame_attempts", bluff_attempts))
                mindgame_successes = int(seat_stat.get("mindgame_successes", bluff_successes))
                declare_attempts = int(seat_stat.get("declare_attempts", challenge_attempts))
                declare_hits = int(seat_stat.get("declare_hits", challenge_hits))
                award_entries: list[dict[str, str]] = []
                for a in (seat_stat.get("awards") or []):
                    if isinstance(a, dict) and a.get("title"):
                        title = str(a["title"])
                        code = str(a.get("code") or title)
                        awards.append(title)
                        award_entries.append({"code": code, "title": title})
                if award_entries:
                    seat_awards[seat] = award_entries
            if is_ai and not npc_id:
                sd = self.hooks.seat_dict(room, seat)
                ai_info = sd.get("ai") if isinstance(sd, dict) else None
                if isinstance(ai_info, dict):
                    npc_id = ai_info.get("npc_id")
                    npc_trait = ai_info.get("npc_trait")
            participants.append({
                "seat": seat,
                "nickname": room.seat_names[seat],
                "kind": "npc" if is_ai else "human",
                "npc_id": npc_id,
                "npc_trait": npc_trait,
                "left_bot": seat in room.bots,
                "hand_count": len(p.hand),
                "quarantine": quarantine,
                "awards": awards,
                "bluff_attempts": bluff_attempts,
                "bluff_successes": bluff_successes,
                "challenge_attempts": challenge_attempts,
                "challenge_hits": challenge_hits,
                "mindgame_attempts": mindgame_attempts,
                "mindgame_successes": mindgame_successes,
                "declare_attempts": declare_attempts,
                "declare_hits": declare_hits,
            })
        duration_s = max(0, int(round(self.clock() - room.started_at))) if room.started_at > 0 else 0
        match_snapshot = {
            "seat_accounts": {seat: m.account_id for seat, m in players},
            "seat_awards": seat_awards,
            "duration_s": duration_s,
            "room_name": room.name,
            "num_players": len(room.seats),
            "turns": game.turn,
            "exploits": bool(game.rules.exploits_enabled),
            "loser_seat": game.loser,
            "loss_reason": game.loss_reason or "",
            "participants": participants,
        }
        self.accounts.record_game([m.account_id for _, m in players], loser, game.loss_reason, match=match_snapshot)
        return [(m.id, {"type": "profile", **self._profile(m)}) for _, m in players if m.connected]

    def _profile(self, s: Session) -> Message:
        account = self.accounts.get(s.account_id) if s.account_id and self.accounts else None
        return account.profile() if account else guest_profile(s.nickname)

    def _forget(self, s: Session) -> None:
        self.sessions.pop(s.id, None)
        self.tokens.pop(s.token, None)

    # ---- 메시지 ----

    def _welcome(self, s: Session) -> Message:
        return {"type": "welcome", "id": s.id, "nickname": s.nickname, "token": s.token,
                "account": self._profile(s), "ai_requires_account": self.accounts is not None,
                "ai_wallet_scope": self.hooks.wallet_scope()}

    def _member(self, mid: str) -> Message:
        m = self.sessions[mid]
        wait = None if m.deadline is None else max(0, math.ceil(m.deadline - self.clock()))
        return {"id": m.id, "nickname": m.nickname, "connected": m.connected, "reconnect_seconds": wait}

    def _seat(self, room: Room, seat: int) -> Message:
        sid = room.seats[seat]
        if self.hooks.is_ai_seat(sid):
            return self.hooks.seat_dict(room, seat)
        s = self.sessions.get(sid)
        data = {
            "id": sid,
            "nickname": room.seat_names[seat],
            "connected": seat not in room.bots and s is not None and s.connected,
            "bot": seat in room.bots,
        }
        return self.hooks.decorate_human_seat(room, seat, data)

    def _room_update(self, room: Room) -> Outbox:
        msg = {
            "type": "room",
            "code": room.code,
            "name": room.name,
            "public": room.public,
            "host": room.host,
            "max_players": room.max_players,
            "exploits": room.exploits,
            "state": room.state.value,
            "members": [self._member(m) for m in room.members],
            "last_result": room.last_result,
        }
        self.hooks.decorate_room(room, msg)
        return [(m, msg) for m in room.members if self.sessions[m].connected]

    def _state_msg(self, room: Room, seat: int) -> Message:
        return {
            "type": "game_state",
            "seq": room.action_seq,
            "seats": [self._seat(room, i) for i in range(len(room.seats))],
            "view": room.game.view(seat),
            "timer": self._timer(room),
        }

    def _timer(self, room: Room) -> Message | None:
        """지금 행동할 좌석과 AI가 대신 두기까지 남은 시간 (클라이언트 카운트다운용).
        사람 차례(TIMEOUT)면 기본 시간과 예비 시간을 나눠 준다 — 기본을 다 쓰면 예비가 줄어드는 순서."""
        seat = _actor(room.game)
        if seat < 0:
            return None
        now = self.clock()
        reason, due = self._ai_due(room, seat)
        timer = {"seat": seat, "seconds_left": max(0, math.ceil(due - now)), "reason": reason,
                 "base_left": None, "reserve_left": None}
        if reason == "TIMEOUT":
            elapsed = now - room.acted_at
            timer["base_left"] = max(0, math.ceil(self.turn_base - elapsed))
            timer["reserve_left"] = math.ceil(max(0.0, room.reserve[seat] - max(0.0, elapsed - self.turn_base)))
        return timer

    def _receivers(self, room: Room) -> list[tuple[int, str]]:
        """게임 정보를 받을 (좌석, 세션 id) — 아직 방에 있고 접속 중인 사람 및 AI 좌석."""
        return [(seat, sid) for seat, sid in enumerate(room.seats)
                if seat not in room.bots and (
                    (sid in self.sessions and self.sessions[sid].connected)
                    or self.hooks.is_ai_seat(sid)
                )]

    def _states(self, room: Room) -> Outbox:
        return [(sid, self._state_msg(room, seat)) for seat, sid in self._receivers(room)] + self.hooks.spectator_states(room)

    def _broadcast(self, room: Room, events: list[Event]) -> Outbox:
        """각 좌석에 볼 수 있는 이벤트만 보낸 뒤, 그 사람 시점의 상태를 보낸다."""
        out: Outbox = []
        for seat, sid in self._receivers(room):
            for e in events:
                if e.visible(seat):
                    out.append((sid, {"type": "game_event", "kind": e.kind, "data": e.data}))
            out.append((sid, self._state_msg(room, seat)))
        return out + self.hooks.spectator_broadcast(room, events)

    # ---- 검증 헬퍼 ----

    def _room_of(self, s: Session, required: bool = True) -> Room | None:
        room = self.rooms.get(s.room) if s.room else None
        if room is None and required:
            raise ProtocolError("방에 들어가 있지 않습니다")
        return room

    @staticmethod
    def _require_host(room: Room, s: Session) -> None:
        if room.host != s.id:
            raise ProtocolError("방장만 할 수 있습니다")

    def _apply_options(self, room: Room, msg: Message) -> None:
        """전부 검증한 뒤에 반영 — 하나라도 잘못되면 아무것도 바꾸지 않는다."""
        public = _bool(msg, "public") if "public" in msg else room.public
        exploits = _bool(msg, "exploits") if "exploits" in msg else room.exploits
        max_players = room.max_players
        if "max_players" in msg:
            max_players = _int(msg, "max_players")
            if not MIN_PLAYERS <= max_players <= MAX_PLAYERS:
                raise ProtocolError(f"최대 인원은 {MIN_PLAYERS}~{MAX_PLAYERS}명입니다")
            if max_players < self.hooks.occupied_count(room):
                raise ProtocolError("현재 인원보다 적게 설정할 수 없습니다")
        self.hooks.apply_room_options(room, msg)
        room.public, room.exploits, room.max_players = public, exploits, max_players

    def _new_code(self) -> str:
        while True:
            code = "".join(self.rng.choice(CODE_ALPHABET) for _ in range(CODE_LENGTH))
            if code not in self.rooms:
                return code


def _actor(game: Game) -> int:
    """지금 행동해야 하는 좌석. 없으면 -1."""
    if game.phase is Phase.PLAY:
        return game.active
    if game.phase is Phase.RESPOND:
        return game.transfer.receiver
    if game.phase is Phase.CHOOSE_EXPLOIT:
        return game.pending_exploit[0]
    return -1


def _text(value: Any, limit: int) -> str:
    return value.strip()[:limit] if isinstance(value, str) else ""


def _nickname(value: Any) -> str:
    nick = _text(value, NICKNAME_MAX)
    if not nick:
        raise ProtocolError("닉네임을 입력하세요")
    return nick


def _int(msg: Message, key: str, optional: bool = False) -> int | None:
    value = msg.get(key)
    if value is None and optional:
        return None
    if not isinstance(value, int) or isinstance(value, bool):
        raise ProtocolError(f"{key}는 정수여야 합니다")
    return value


def _bool(msg: Message, key: str) -> bool:
    value = msg.get(key)
    if not isinstance(value, bool):
        raise ProtocolError(f"{key}는 true/false여야 합니다")
    return value


def _virus(msg: Message, key: str) -> Virus:
    try:
        return Virus(msg.get(key))
    except ValueError:
        raise ProtocolError(f"알 수 없는 바이러스: {msg.get(key)}") from None
