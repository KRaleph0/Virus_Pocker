"""방/세션 관리 — 네트워크와 무관한 순수 로직.

app.py(WebSocket)는 받은 메시지를 handle()에 넘기고, 반환된 Outbox((받을 세션 id, 메시지) 목록)를
그대로 전송만 한다. 메시지 형식은 PROTOCOL.md 참고.
"""
from __future__ import annotations

import random
import secrets
from dataclasses import dataclass, field
from enum import Enum
from typing import Any, Callable

from .cards import Virus
from .game import Event, Game, IllegalAction, Phase, Rules

CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"  # 헷갈리는 O/0, I/1 제외
CODE_LENGTH = 6
NICKNAME_MAX = 12
ROOM_NAME_MAX = 20
MIN_PLAYERS, MAX_PLAYERS = 2, 6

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


@dataclass
class Room:
    code: str
    name: str
    host: str
    public: bool = False
    max_players: int = MAX_PLAYERS
    exploits: bool = False
    members: list[str] = field(default_factory=list)  # 입장 순서
    state: RoomState = RoomState.WAITING
    game: Game | None = None
    seats: list[str] = field(default_factory=list)    # 게임 중 좌석 번호 → 세션 id
    last_result: dict | None = None


class Lobby:
    def __init__(self, rng: random.Random | None = None):
        self.rng = rng or random.Random()
        self.sessions: dict[str, Session] = {}
        self.tokens: dict[str, str] = {}
        self.rooms: dict[str, Room] = {}
        self._handlers: dict[str, Callable[[Session, Message], Outbox]] = {
            "set_nickname": self._set_nickname,
            "list_rooms": self._list_rooms,
            "create_room": self._create_room,
            "join_room": self._join_room,
            "leave_room": self._leave_room,
            "update_room": self._update_room,
            "start_game": self._start_game,
            "play": self._play,
            "declare": self._declare,
            "peek": self._peek,
            "pass": self._pass,
            "use_exploit": self._use_exploit,
            "choose_exploit": self._choose_exploit,
        }

    # ---- 연결 ----

    def hello(self, nickname: Any, token: Any = None) -> tuple[str, Outbox]:
        """접속 첫 메시지. 유효한 token이면 기존 세션으로 재접속 (게임 중이면 자리 복귀)."""
        sid = self.tokens.get(token) if isinstance(token, str) else None
        if sid is not None:
            s = self.sessions[sid]
            s.connected = True
            out: Outbox = [(s.id, self._welcome(s))]
            room = self.rooms.get(s.room) if s.room else None
            if room:
                out += self._room_update(room)
                if room.game:
                    out.append((s.id, self._state_msg(room, s.id)))
            return s.id, out

        s = Session(secrets.token_hex(4), secrets.token_urlsafe(16), _nickname(nickname))
        while s.id in self.sessions:
            s.id = secrets.token_hex(4)
        self.sessions[s.id] = s
        self.tokens[s.token] = s.id
        return s.id, [(s.id, self._welcome(s))]

    def disconnect(self, sid: str) -> Outbox:
        """연결 끊김. 게임 중이면 자리를 남겨 두고(재접속 대기), 아니면 방에서 내보낸다."""
        s = self.sessions.get(sid)
        if s is None:
            return []
        room = self.rooms.get(s.room) if s.room else None
        if room and room.state is RoomState.PLAYING:
            s.connected = False
            if not any(self.sessions[m].connected for m in room.members):
                self._close_room(room)  # 전원 끊김 — 기다릴 사람이 없다
                return []
            return self._room_update(room)
        out = self._leave(s) if room else []
        self._forget(s)
        return [(to, msg) for to, msg in out if to != sid]

    def handle(self, sid: str, msg: Message) -> Outbox:
        """클라이언트 메시지 1건 처리. 규칙 위반은 요청한 사람에게 error로 돌려준다."""
        s = self.sessions[sid]
        kind = msg.get("type")
        try:
            handler = self._handlers.get(kind)
            if handler is None:
                raise ProtocolError(f"알 수 없는 메시지: {kind}")
            return handler(s, msg)
        except (ProtocolError, IllegalAction) as e:
            return [(sid, {"type": "error", "request": kind, "message": str(e)})]

    # ---- 로비 ----

    def _set_nickname(self, s: Session, msg: Message) -> Outbox:
        room = self._room_of(s, required=False)
        if room and room.state is RoomState.PLAYING:
            raise ProtocolError("게임 중에는 닉네임을 바꿀 수 없습니다")
        s.nickname = _nickname(msg.get("nickname"))
        out: Outbox = [(s.id, self._welcome(s))]
        return out + (self._room_update(room) if room else [])

    def _list_rooms(self, s: Session, msg: Message) -> Outbox:
        rooms = [
            {
                "code": r.code,
                "name": r.name,
                "players": len(r.members),
                "max_players": r.max_players,
                "host": self.sessions[r.host].nickname,
            }
            for r in self.rooms.values()
            if r.public and r.state is RoomState.WAITING and len(r.members) < r.max_players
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
        if len(room.members) >= room.max_players:
            raise ProtocolError("방이 가득 찼습니다")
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
        if len(room.members) < MIN_PLAYERS:
            raise ProtocolError(f"{MIN_PLAYERS}명 이상이어야 시작할 수 있습니다")
        room.seats = list(room.members)
        room.game = Game(len(room.seats), Rules(exploits_enabled=room.exploits),
                         random.Random(self.rng.getrandbits(64)))
        room.state = RoomState.PLAYING
        room.last_result = None
        return self._room_update(room) + self._broadcast(room, room.game.initial_events)

    # ---- 게임 행동 ----

    def _play(self, s: Session, msg: Message) -> Outbox:
        return self._game_action(s, lambda g, seat: g.play(
            seat, _int(msg, "card_id"), _int(msg, "target"), _virus(msg, "claim")))

    def _declare(self, s: Session, msg: Message) -> Outbox:
        says_true = msg.get("says_true")
        if not isinstance(says_true, bool):
            raise ProtocolError("says_true는 true/false여야 합니다")
        return self._game_action(s, lambda g, seat: g.declare(seat, says_true))

    def _peek(self, s: Session, msg: Message) -> Outbox:
        return self._game_action(s, lambda g, seat: g.peek(seat))

    def _pass(self, s: Session, msg: Message) -> Outbox:
        return self._game_action(s, lambda g, seat: g.pass_card(
            seat, _int(msg, "target"), _virus(msg, "claim")))

    def _use_exploit(self, s: Session, msg: Message) -> Outbox:
        return self._game_action(s, lambda g, seat: g.use_exploit(
            seat, _int(msg, "target", optional=True), _int(msg, "card_id", optional=True)))

    def _choose_exploit(self, s: Session, msg: Message) -> Outbox:
        return self._game_action(s, lambda g, seat: g.choose_exploit(seat, _int(msg, "keep_id")))

    def _game_action(self, s: Session, act: Callable[[Game, int], list[Event]]) -> Outbox:
        room = self._room_of(s)
        if room.game is None:
            raise ProtocolError("게임이 진행 중이 아닙니다")
        events = act(room.game, room.seats.index(s.id))
        out = self._broadcast(room, events)
        if room.game.phase is Phase.GAME_OVER:
            out += self._finish(room)
        return out

    # ---- 진행 ----

    def _leave(self, s: Session) -> Outbox:
        room = self.rooms[s.room]
        out: Outbox = []
        if room.game is not None:
            # 게임 도중 나가면 기권패 — 남은 사람들은 결과를 보고 대기실로 돌아간다
            out += self._broadcast(room, room.game.forfeit(room.seats.index(s.id)))
            out += self._finish(room, announce=False)
        room.members.remove(s.id)
        s.room = None
        out.append((s.id, {"type": "left_room"}))
        if not room.members:
            self._close_room(room)
            return out
        if room.host == s.id:
            room.host = room.members[0]
        return out + self._room_update(room)

    def _finish(self, room: Room, announce: bool = True) -> Outbox:
        """판 종료 → 대기실로 복귀. 게임 중 끊긴 채 돌아오지 않은 사람은 이때 내보낸다."""
        game = room.game
        room.last_result = {"loser": room.seats[game.loser], "reason": game.loss_reason}
        room.game = None
        room.seats = []
        room.state = RoomState.WAITING
        for mid in list(room.members):
            m = self.sessions[mid]
            if not m.connected:
                room.members.remove(mid)
                self._forget(m)
        if not room.members:
            self._close_room(room)
            return []
        if room.host not in room.members:
            room.host = room.members[0]
        return self._room_update(room) if announce else []

    def _close_room(self, room: Room) -> None:
        for mid in room.members:
            m = self.sessions.get(mid)
            if m is None:
                continue
            m.room = None
            if not m.connected:
                self._forget(m)
        self.rooms.pop(room.code, None)

    def _forget(self, s: Session) -> None:
        self.sessions.pop(s.id, None)
        self.tokens.pop(s.token, None)

    # ---- 메시지 ----

    def _welcome(self, s: Session) -> Message:
        return {"type": "welcome", "id": s.id, "nickname": s.nickname, "token": s.token}

    def _member(self, mid: str) -> Message:
        m = self.sessions[mid]
        return {"id": m.id, "nickname": m.nickname, "connected": m.connected}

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
        return [(m, msg) for m in room.members if self.sessions[m].connected]

    def _state_msg(self, room: Room, sid: str) -> Message:
        return {
            "type": "game_state",
            "seats": [self._member(m) for m in room.seats],
            "view": room.game.view(room.seats.index(sid)),
        }

    def _broadcast(self, room: Room, events: list[Event]) -> Outbox:
        """각 좌석에 볼 수 있는 이벤트만 보낸 뒤, 그 사람 시점의 상태를 보낸다."""
        out: Outbox = []
        for seat, mid in enumerate(room.seats):
            if not self.sessions[mid].connected:
                continue
            for e in events:
                if e.visible(seat):
                    out.append((mid, {"type": "game_event", "kind": e.kind, "data": e.data}))
            out.append((mid, self._state_msg(room, mid)))
        return out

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
            if max_players < len(room.members):
                raise ProtocolError("현재 인원보다 적게 설정할 수 없습니다")
        room.public, room.exploits, room.max_players = public, exploits, max_players

    def _new_code(self) -> str:
        while True:
            code = "".join(self.rng.choice(CODE_ALPHABET) for _ in range(CODE_LENGTH))
            if code not in self.rooms:
                return code


def _text(value: Any, limit: int) -> str:
    return value.strip()[:limit] if isinstance(value, str) else ""


def _nickname(value: Any) -> str:
    nick = _text(value, NICKNAME_MAX)
    if not nick:
        raise ProtocolError("닉네임을 입력해 주세요")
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
