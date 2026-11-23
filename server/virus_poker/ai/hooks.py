"""로비(Lobby)와 AI 참가자·관전자 기능을 연결하는 Hook 모듈.

설계 원칙 (명세 4.2, 5~10장, 요청서 001):
- `NullHooks`는 AI 패키지가 없거나 hook을 지정하지 않은 기본 `Lobby()`에서 기존 동작과
  100% 동일하게 동작한다.
- `AiLobbyHooks`는 대기실 AI 좌석 추가·수정·삭제, 페르소나 설정, 역할(`player`/`spectator`) 전환,
  전체 공개 관전(`reveal_to_spectators`), 하스스톤식 대사 프리셋(`talk` 및 행동 내 `preset_id`),
  이중 키 암호화 지갑·인증 정보 관리, 3-Track 모델 탐색/단건 검증(`probe_ai_model`),
  게임 중 추론 수준·페르소나 변경, 소유자 이탈 처리, 판 종료 통계·하이라이트 칭호 배지 집계를 담당한다.
- AI 좌석은 고정 NPC(`npc_id`)로 식별한다. 한 방에서 같은 NPC는 한 번만 배치하며 이름은 NPC 고정 이름을 쓴다.
  지갑 기본 실행 연결(`default_connection`)과 방 단위 내 NPC 연결 일괄 변경(`set_room_ai_connection`)을 제공한다.
- 애플리케이션 자체 호출 횟수 제한은 두지 않으며, 사용량은 판 종료 요약용으로만 집계한다.
- 비밀 값(API 키, 서비스 계정 JSON, 지갑 키)은 어떠한 경우에도 Outbox 메시지, 예외 문자열,
  로그, repr에 노출되지 않는다.
"""
from __future__ import annotations

import asyncio
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass, field
import secrets
from typing import TYPE_CHECKING, Any, Callable, Coroutine

from ..game import Event, Game, IllegalAction
from .model_policy import MODEL_NOT_ALLOWED_MESSAGE, filter_model_keys, model_allowed, exposed_model_keys

if TYPE_CHECKING:
    from ..lobby import Lobby, Message, Outbox, Room, Session


class NullHooks:
    """AI 기능을 사용하지 않을 때의 기본 무동작(No-op) Hook."""

    def __init__(self) -> None:
        self.lobby: Any = None

    def bind(self, lobby: Any) -> None:
        self.lobby = lobby

    def wallet_scope(self) -> str:
        return "device"

    def handlers(self) -> dict[str, Callable[[Any, dict[str, Any]], list[tuple[str, dict[str, Any]]]]]:
        return {}

    def occupied_count(self, room: Any) -> int:
        return len(room.members)

    def can_join(self, room: Any, session: Any, msg: dict[str, Any]) -> bool:
        return len(room.members) < room.max_players

    def on_member_join(self, room: Any, session: Any, msg: dict[str, Any]) -> None:
        pass

    def apply_room_options(self, room: Any, msg: dict[str, Any]) -> None:
        pass

    def prepare_game_seats(self, room: Any) -> tuple[list[str], list[str]]:
        return (
            list(room.members),
            [self.lobby.sessions[m].nickname for m in room.members],
        )

    def on_game_started(self, room: Any) -> None:
        pass

    def is_ai_seat(self, sid: str) -> bool:
        return False

    def ai_due(self, room: Any, seat: int) -> tuple[str, float]:
        return "AI_TIMEOUT", room.acted_at + 45.0

    def auto_play_notice(self, room: Any, seat: int, reason: str) -> Event | None:
        return Event("AUTO_PLAYED", {"player": seat, "reason": reason})

    def decide_auto_play(self, room: Any, seat: int) -> dict[str, Any]:
        from .. import bot

        return bot.decide(room.game.view(seat), self.lobby.rng)

    def spectator_states(self, room: Any) -> list[tuple[str, dict[str, Any]]]:
        return []

    def spectator_broadcast(
        self,
        room: Any,
        events: list[Event],
    ) -> list[tuple[str, dict[str, Any]]]:
        return []

    def seat_dict(self, room: Any, seat: int) -> dict[str, Any]:
        return {}

    def decorate_human_seat(
        self,
        room: Any,
        seat: int,
        data: dict[str, Any],
    ) -> dict[str, Any]:
        return data

    def decorate_room(self, room: Any, msg: dict[str, Any]) -> None:
        pass

    def on_member_leave(
        self,
        room: Any,
        session: Any,
        closing: bool = False,
    ) -> None:
        pass

    def before_apply_action(
        self,
        room: Any,
        seat: int,
        msg: dict[str, Any],
    ) -> Any:
        return None

    def after_apply_action(
        self,
        room: Any,
        seat: int,
        msg: dict[str, Any],
        events: list[Event],
        ctx: Any = None,
    ) -> None:
        pass

    def on_game_finish(
        self,
        room: Any,
        game: Game,
    ) -> list[tuple[str, dict[str, Any]]]:
        return []

    def on_session_expire(self, session: Any) -> None:
        pass

    def submit_ai_action(
        self,
        ai_sid: str,
        seq: int,
        msg: dict[str, Any],
        notice: Any = None,
    ) -> list[tuple[str, dict[str, Any]]]:
        return []


@dataclass
class _RoomGameTracker:
    """판 진행 중 전 좌석 통계(심리전/판정/막타), NPC 대국 상태, 최근 판단 근거를 추적한다."""
    game_id: str
    reveal: bool = True
    ai_reasons: dict[int, str] = field(default_factory=dict)
    highlights: dict[int, dict[str, str]] = field(default_factory=dict)
    action_reason_seat: int | None = None
    stats: dict[int, Any] = field(default_factory=dict)       # seat_idx -> AiSeatStats
    npc_states: dict[int, Any] = field(default_factory=dict)  # seat_idx -> NpcGameState
    active_claim: tuple[int, bool] | None = None              # (sender_seat, is_bluff)
    finisher_seat: int | None = None                          # 정상 결판 시 마지막 치명타를 가한 좌석


def _sanitize_error_message(message: str, *secrets_to_redact: str | None) -> str:
    """예외 메시지에 비밀 문자열이 섞여 들어가지 않도록 마스킹한다."""
    out = str(message or "요청을 처리할 수 없습니다.")
    for sec in secrets_to_redact:
        if isinstance(sec, str) and sec.strip():
            trimmed = sec.strip()
            out = out.replace(trimmed, "[REDACTED]")
            if len(trimmed) >= 8:
                out = out.replace(trimmed[:8], "[REDACTED]")
    return out


class AiLobbyHooks(NullHooks):
    """AI 참가자, 관전자 모드, 지갑·인증 정보 관리 기능을 제공하는 Lobby Hook 구현."""

    def __init__(
        self,
        credential_store: Any = None,
        master_key: bytes | str | None = None,
        usage_tracker: Any = None,
        catalog: Any = None,
        provider_for: Callable[[str], Any] | None = None,
        registry: Any = None,
        runner: Any = None,
        ai_deadline_s: float = 45.0,
        async_dispatch: Callable[[list[tuple[str, dict[str, Any]]]], Any] | None = None,
        limiter: Any = None,
    ) -> None:
        super().__init__()
        from .catalog import load_catalog
        from .credentials import (
            JsonFileCredentialStore,
            decode_key_bytes,
            load_master_key_from_env,
        )
        from .providers.discovery import ProviderRegistry
        from .runner import DEFAULT_DEADLINE_S
        from .usage import UsageTracker

        self.catalog = catalog if catalog is not None else load_catalog()
        resolved_usage = usage_tracker if usage_tracker is not None else limiter
        self.usage = resolved_usage if resolved_usage is not None else UsageTracker()
        self.limiter = self.usage
        self.ai_deadline_s = float(ai_deadline_s if ai_deadline_s is not None else DEFAULT_DEADLINE_S)
        self._async_dispatch = async_dispatch
        self._bg_tasks: set[asyncio.Task[None]] = set()  # _run_coro가 서버 루프에 띄운 요청 태스크
        self._session_tasks: dict[str, set[asyncio.Task[None]]] = {}

        if credential_store is not None:
            self.credential_store = credential_store
        else:
            mk = (
                decode_key_bytes(master_key, name="master_key")
                if master_key is not None
                else load_master_key_from_env()
            )
            if mk is not None:
                self.credential_store = JsonFileCredentialStore(master_key=mk)
            else:
                self.credential_store = None

        self._custom_provider_for = provider_for
        self.registry = (
            registry
            if registry is not None
            else ProviderRegistry(catalog=self.catalog)
        )
        self.runner = runner

        # 세션별 열린 지갑 (Session.id -> OpenWallet)
        # disconnect() 시에는 유지되고 _expire() 시에만 닫히고 제거됨 (명세 6.5)
        self._session_wallets: dict[str, Any] = {}

        # 방별 상태 관리
        self._room_ai_seats: dict[str, list[Any]] = {}          # room_code -> list[AiSeat]
        self._room_roles: dict[str, dict[str, str]] = {}        # room_code -> {sid: "player" | "spectator"}
        self._room_reveal: dict[str, bool] = {}                 # room_code -> 대기실 전체 공개 설정값
        self._room_trackers: dict[str, _RoomGameTracker] = {}   # room_code -> 진행 중 판 추적기
        # room_code -> {owner_sid: (credential_id, model_key)} : 대기실 인라인 칩으로 고른 방 단위 실행 연결
        self._room_connections: dict[str, dict[str, tuple[str, str]]] = {}

        if self.runner is not None:
            self.attach_runner(self.runner)

    def bind(self, lobby: Lobby) -> None:
        self.lobby = lobby
        from .credentials import JsonFileCredentialStore
        if lobby.accounts is not None and isinstance(self.credential_store, JsonFileCredentialStore):
            self.credential_store = self.credential_store.for_accounts()

    def wallet_scope(self) -> str:
        return "account" if self.lobby is not None and self.lobby.accounts is not None else "device"

    def _sync_wallets(self, out: Outbox) -> Outbox:
        """같은 지갑을 연 다른 기기에 최신 목록만 전달한다. 등록 완료 알림은 요청자에게만 보낸다."""
        result = list(out)
        delivered = {sid for sid, msg in out if msg.get("type") == "ai_wallet"}
        for _, msg in out:
            if msg.get("type") != "ai_wallet":
                continue
            for sid, wallet in self._session_wallets.items():
                if sid not in delivered and not wallet.is_closed and wallet.wallet_id == msg["wallet_id"]:
                    result.append(self._wallet_msg(sid, wallet))
                    delivered.add(sid)
        return result

    def set_async_dispatch(
        self,
        dispatch_fn: Callable[[list[tuple[str, dict[str, Any]]]], Any] | None,
    ) -> None:
        self._async_dispatch = dispatch_fn

    def attach_runner(self, runner: Any) -> None:
        """AiRunner를 Hook과 연결한다."""
        self.runner = runner
        if getattr(runner, "_on_status_change", None) is None:
            runner._on_status_change = self._on_runner_status_change

    def build_runner(self, **kwargs: Any) -> Any:
        """이 Hook 및 Lobby와 연동된 AiRunner 인스턴스를 생성하고 연결한다."""
        from ..lobby import BOT_DELAY_S
        from .runner import AiRunner

        clock_fn = kwargs.pop("clock", None) or (self.lobby.clock if self.lobby else None)
        rng_obj = kwargs.pop("rng", None) or (self.lobby.rng if self.lobby else None)
        bot_delay_explicit = "bot_delay_s" in kwargs
        bot_delay = kwargs.pop("bot_delay_s", None)
        if (
            not bot_delay_explicit
            and "bot_delay_min_s" not in kwargs
            and "bot_delay_max_s" not in kwargs
            and self.lobby is not None
            and self.lobby.bot_delay != BOT_DELAY_S
        ):
            bot_delay = self.lobby.bot_delay

        runner_kwargs: dict[str, Any] = {
            "submit": self._runner_submit_callback,
            "provider_for": self.provider_for,
            "open_secret": self.open_secret,
            "usage": self.usage,
            "catalog": self.catalog,
            "deadline_s": self.ai_deadline_s,
            "on_status_change": self._on_runner_status_change,
            **kwargs,
        }
        if bot_delay is not None:
            runner_kwargs["bot_delay_s"] = bot_delay
        if clock_fn is not None:
            runner_kwargs["clock"] = clock_fn
        if rng_obj is not None:
            runner_kwargs["rng"] = rng_obj

        runner = AiRunner(**runner_kwargs)
        self.runner = runner
        return runner

    def _runner_submit_callback(
        self,
        ai_sid: str,
        seq: int,
        action: dict[str, Any],
        notice: Any = None,
    ) -> list[tuple[str, dict[str, Any]]]:
        if self.lobby is None:
            return []
        out = self.lobby.submit_ai_action(ai_sid, seq, action, notice)
        if out and self._async_dispatch is not None:
            self._async_dispatch(self._sync_wallets(out))
        return out

    def _on_runner_status_change(self, ai_sid: str, hint: dict[str, Any]) -> None:
        out = self.on_ai_status_change(ai_sid, hint)
        if out and self._async_dispatch is not None:
            self._async_dispatch(self._sync_wallets(out))

    def on_ai_status_change(
        self,
        ai_sid: str,
        hint: dict[str, Any],
    ) -> list[tuple[str, dict[str, Any]]]:
        """AiRunner가 마이크로 행동 상태(THINKING, FALLBACK 등)를 바꿀 때 브로드캐스트한다."""
        if self.lobby is None:
            return []
        found = self._find_playing_room_and_seat(ai_sid)
        if found is None:
            return []
        room, seat_idx, ai_seat = found
        from .seat import AiSeatStatus

        status_str = str(hint.get("status") or ai_seat.status.value)
        try:
            ai_seat.status = AiSeatStatus(status_str)
        except ValueError:
            pass

        ev_msg = {
            "type": "game_event",
            "kind": "AI_STATUS",
            "data": {
                "player": seat_idx,
                "ai_id": ai_seat.ai_id,
                "status": ai_seat.status.value,
                "hint_code": str(hint.get("hint_code") or ""),
                "hint_text": str(hint.get("hint_text") or ""),
            },
        }
        out: list[tuple[str, dict[str, Any]]] = []
        for _, r_sid in self.lobby._receivers(room):
            if not self.is_ai_seat(r_sid):
                out.append((r_sid, ev_msg))
        for spec_sid in self._connected_spectators(room):
            out.append((spec_sid, ev_msg))
        return out

    def provider_for(self, provider_or_model_key: str) -> Any:
        if self._custom_provider_for is not None:
            return self._custom_provider_for(provider_or_model_key)
        return self.registry.provider_for(provider_or_model_key)

    def open_secret(self, wallet_id: str, credential_id: str | None = None) -> str:
        """열려 있는 세션 지갑에서 호출 직전에만 비밀 값을 복호화해 반환한다."""
        from .errors import AiError, AiErrorKind

        if self.credential_store is None:
            raise AiError(AiErrorKind.AUTH, "AI 인증 정보 저장소가 활성화되지 않았습니다.")

        if credential_id is None:
            # 단일 인자(credential_id)로 호출된 경우 모든 열린 지갑에서 탐색
            cid = wallet_id
            for wallet in self._session_wallets.values():
                if not wallet.is_closed:
                    try:
                        if self.credential_store.get(wallet, cid) is not None:
                            return self.credential_store.open_secret(wallet, cid)
                    except Exception:
                        continue
            raise AiError(AiErrorKind.AUTH, "소유자의 열린 AI 지갑에서 인증 정보를 찾을 수 없습니다.")

        for wallet in self._session_wallets.values():
            if wallet.wallet_id == wallet_id and not wallet.is_closed:
                try:
                    return self.credential_store.open_secret(wallet, credential_id)
                except Exception as exc:
                    raise AiError(
                        AiErrorKind.AUTH,
                        "인증 정보를 복호화할 수 없습니다.",
                    ) from exc

        raise AiError(
            AiErrorKind.AUTH,
            "소유자의 AI 지갑이 열려 있지 않거나 세션이 만료되었습니다.",
        )

    def get_open_wallet(self, sid: str) -> Any | None:
        wallet = self._session_wallets.get(sid)
        if wallet is not None and not wallet.is_closed:
            return wallet
        return None

    def handlers(self) -> dict[str, Callable[[Session, Message], Outbox]]:
        handlers = {
            "ai_wallet_open": self._handle_wallet_open,
            "ai_wallet_migrate": self._handle_wallet_migrate,
            "list_ai_models": self._handle_list_models,
            "detect_ai_provider": self._handle_detect_provider,
            "add_credential": self._handle_add_credential,
            "probe_ai_model": self._handle_probe_model,
            "update_credential": self._handle_update_credential,
            "remove_credential": self._handle_remove_credential,
            "check_credential": self._handle_check_credential,
            "set_default_connection": self._handle_set_default_connection,
            "add_ai_seat": self._handle_add_ai_seat,
            "update_ai_seat": self._handle_update_ai_seat,
            "remove_ai_seat": self._handle_remove_ai_seat,
            "set_room_ai_connection": self._handle_set_room_ai_connection,
            "get_room_ai_connection": self._handle_get_room_ai_connection,
            "set_role": self._handle_set_role,
            "talk": self._handle_talk,
        }
        def wrap(handler):
            return lambda session, message: self._sync_wallets(handler(session, message))
        return {name: wrap(handler) for name, handler in handlers.items()}

    # ---- 비동기 코루틴 브리지 (동기 단위 테스트 및 비동기 이벤트 루프 양립) ----

    def _run_coro(
        self,
        sid: str,
        req_type: str,
        coro: Coroutine[Any, Any, list[tuple[str, dict[str, Any]]]],
    ) -> list[tuple[str, dict[str, Any]]]:
        """루프 밖(동기 테스트)이면 끝까지 실행해 결과를 돌려주고, 서버 루프 안이면 태스크로 실행해
        결과(또는 error 메시지)를 async_dispatch로 보낸 뒤 빈 Outbox를 돌려준다.

        코루틴을 coro.send(None)로 직접 한 단계 진행하면 안 된다 — 첫 await가 기다리던 Future가
        루프에 등록되지 않은 채 버려져, 이어서 await할 때 "coroutine is being awaited already"로 깨진다
        (실제 네트워크 대기가 있는 add_credential / probe_ai_model / check_credential에서 발생).
        """
        try:
            loop = asyncio.get_running_loop()
        except RuntimeError:
            loop = None

        if loop is None:
            return asyncio.run(coro)

        if self._async_dispatch is not None:
            async def _bg() -> None:
                from ..lobby import ProtocolError
                try:
                    out = await coro
                except (ProtocolError, IllegalAction) as exc:
                    out = [(sid, {"type": "error", "request": req_type, "message": str(exc)})]
                except Exception as exc:
                    out = [(sid, {"type": "error", "request": req_type, "message": _sanitize_error_message(str(exc))})]
                if out and self._async_dispatch is not None:
                    self._async_dispatch(self._sync_wallets(out))

            # 실행 중 태스크가 가비지 컬렉션되지 않도록 끝날 때까지 참조를 쥐고 있는다
            task = loop.create_task(_bg())
            self._bg_tasks.add(task)
            task.add_done_callback(self._bg_tasks.discard)
            owned = self._session_tasks.setdefault(sid, set())
            owned.add(task)
            def completed(done: asyncio.Task[None]) -> None:
                owned.discard(done)
                if done.cancelled():
                    coro.close()  # 시작 전 취소된 요청도 비밀 값을 쥔 코루틴 프레임을 닫는다.
                if not owned and self._session_tasks.get(sid) is owned:
                    self._session_tasks.pop(sid, None)
            task.add_done_callback(completed)
            return []

        with ThreadPoolExecutor(max_workers=1) as pool:
            fut = pool.submit(asyncio.run, coro)
            return fut.result(timeout=30.0)

    # ---- 역할·정원·방 설정 보조 ----

    def get_role(self, room_code: str, sid: str) -> str:
        return self._room_roles.get(room_code, {}).get(sid, "player")

    def get_ai_seats(self, room_code: str) -> list[Any]:
        return list(self._room_ai_seats.get(room_code, []))

    def occupied_count(self, room: Room) -> int:
        human_players = sum(
            1 for m in room.members if self.get_role(room.code, m) == "player"
        )
        ai_count = len(self._room_ai_seats.get(room.code, []))
        return human_players + ai_count

    def can_join(self, room: Room, session: Session, msg: Message) -> bool:
        req_role = msg.get("role", "player")
        if req_role == "spectator":
            return True
        return self.occupied_count(room) < room.max_players

    def on_member_join(self, room: Room, session: Session, msg: Message) -> None:
        from ..lobby import ProtocolError

        role = msg.get("role", "player")
        if role not in ("player", "spectator"):
            raise ProtocolError("역할은 player 또는 spectator여야 합니다")
        self._room_roles.setdefault(room.code, {})[session.id] = role

    def apply_room_options(self, room: Room, msg: Message) -> None:
        from ..lobby import ProtocolError

        if "reveal_to_spectators" in msg:
            val = msg.get("reveal_to_spectators")
            if not isinstance(val, bool):
                raise ProtocolError("reveal_to_spectators는 true/false여야 합니다")
            self._room_reveal[room.code] = val

    # ---- 지갑 및 인증 정보 핸들러 (2-7) ----

    def _require_store(self) -> Any:
        from ..lobby import ProtocolError

        if self.credential_store is None:
            raise ProtocolError("서버에 AI 인증 정보 암호화 키가 설정되지 않았습니다")
        return self.credential_store

    def _require_wallet(self, sid: str) -> Any:
        from ..lobby import ProtocolError

        self._require_store()
        wallet = self._session_wallets.get(sid)
        if wallet is None or wallet.is_closed:
            raise ProtocolError("먼저 AI 지갑을 열어야 합니다")
        if self.wallet_scope() == "account":
            session = self.lobby.sessions.get(sid)
            if session is None or not session.account_id or getattr(wallet, "account_id", None) != session.account_id:
                raise ProtocolError("로그인 계정의 AI 지갑이 필요합니다")
        return wallet

    def _wallet_msg(
        self,
        sid: str,
        wallet: Any,
        extra: dict[str, Any] | None = None,
    ) -> tuple[str, dict[str, Any]]:
        creds = self.credential_store.list(wallet)
        cred_list: list[dict[str, Any]] = []
        for c in creds:
            cred_list.append(
                {
                    "id": c.id,
                    "alias": c.alias,
                    "provider": c.provider,
                    "hint": c.public_meta.get("hint", "…****"),
                    "public_meta": dict(c.public_meta),
                    "models": filter_model_keys(c.provider, list(c.models)),
                    "status": c.last_status,
                }
            )
        payload: dict[str, Any] = {
            "type": "ai_wallet",
            "scope": self.wallet_scope(),
            "wallet_id": wallet.wallet_id,
            "credentials": cred_list,
            "default_connection": self._valid_default_connection(wallet, creds),
        }
        if extra:
            payload.update(extra)
        return sid, payload

    def _valid_default_connection(self, wallet: Any, creds: list[Any] | None = None) -> dict[str, str] | None:
        """저장된 기본 연결이 지금도 사용 가능한 (인증 정보 × 모델)일 때만 반환한다."""
        conn = self.credential_store.get_default_connection(wallet)
        if conn is None:
            return None
        if creds is None:
            creds = self.credential_store.list(wallet)
        cred = next((c for c in creds if c.id == conn["credential_id"]), None)
        if (cred is None or cred.last_status not in ("ok", "ready", "")
                or conn["model_key"] not in exposed_model_keys(cred.provider, list(cred.models))):
            return None
        return dict(conn)

    def _handle_wallet_open(self, s: Session, msg: Message) -> Outbox:
        from ..lobby import ProtocolError
        if self.lobby is not None and self.lobby.accounts is not None and s.account_id is None:
            raise ProtocolError("내 AI 지갑을 사용하려면 구글 로그인이 필요합니다")
        from .credentials import CredentialError, decode_key_bytes

        store = self._require_store()
        raw_dk = msg.get("device_key")
        try:
            if self.wallet_scope() == "account":
                from .account_credentials import AccountCredentialStore
                if not isinstance(store, AccountCredentialStore):
                    raise ProtocolError("계정 AI 지갑 저장소가 설정되지 않았습니다")
                wallet = store.open_account_wallet(s.account_id)
            else:
                wallet_id = msg.get("wallet_id")
                if wallet_id is not None and not isinstance(wallet_id, str):
                    raise ProtocolError("wallet_id는 문자열이어야 합니다")
                dk_bytes = decode_key_bytes(raw_dk, name="device_key")
                wallet = store.open_wallet(device_key=dk_bytes, wallet_id=wallet_id)
        except CredentialError as exc:
            raise ProtocolError(_sanitize_error_message(str(exc), str(raw_dk))) from None

        prev = self._session_wallets.get(s.id)
        if prev is not None and prev is not wallet:
            prev.close()
        self._session_wallets[s.id] = wallet
        return [self._wallet_msg(s.id, wallet)]

    def _handle_wallet_migrate(self, s: Session, msg: Message) -> Outbox:
        from ..lobby import ProtocolError
        from .credentials import CredentialError, decode_key_bytes
        if self.wallet_scope() != "account":
            raise ProtocolError("계정 지갑에서만 기존 키를 가져올 수 있습니다")
        wallet = self._require_wallet(s.id)
        try:
            key = decode_key_bytes(msg.get("device_key"), name="device_key")
            count = self.credential_store.migrate(wallet, msg.get("wallet_id"), key)
        except CredentialError:
            raise ProtocolError("기존 지갑을 가져오지 못했습니다. 기기 키 또는 이전 여부를 확인하세요.") from None
        return [self._wallet_msg(s.id, wallet, {"migration_complete": True, "imported_count": count})]

    def _handle_list_models(self, s: Session, msg: Message) -> Outbox:
        models = [spec.to_dict() for spec in self.catalog.all()]
        return [(s.id, {"type": "ai_models", "models": models})]

    def _handle_detect_provider(self, s: Session, msg: Message) -> Outbox:
        from ..lobby import ProtocolError
        from .credentials import detect_provider_from_secret
        from .providers.discovery import recommend_quick_setup

        raw_secret = msg.get("secret")
        provider = detect_provider_from_secret(raw_secret if isinstance(raw_secret, str) else None)
        if provider is None:
            raise ProtocolError("키 형식에서 공급자를 자동으로 판별할 수 없습니다. 공급자를 직접 선택하세요.")
        quick = recommend_quick_setup(provider, catalog=self.catalog)
        return [(s.id, {"type": "ai_provider_detected", **quick})]

    async def _discover_models_for_credential(
        self,
        provider: str,
        secret: str,
        meta: dict[str, Any] | None,
    ) -> list[Any]:
        from .catalog import synthesize_dynamic_model

        if self._custom_provider_for is not None:
            adapter = self._custom_provider_for(provider)
            discovered = await adapter.list_models(secret, meta=meta)
            static_specs = self.registry._static_models_for_provider(provider)
            merged = list(static_specs)
            seen_ids = {sp.model_id.lower() for sp in static_specs}
            seen_keys = {sp.key.lower() for sp in static_specs}
            for dm in discovered:
                mid = dm.model_id.strip()
                if not mid:
                    continue
                dyn_key = f"{provider}/{mid}".lower()
                if mid.lower() in seen_ids or dyn_key in seen_keys:
                    continue
                seen_ids.add(mid.lower())
                seen_keys.add(dyn_key)
                dyn_spec = synthesize_dynamic_model(
                    model_id=mid,
                    provider=provider,
                    display_name=dm.display_name,
                )
                dyn_spec.supports_reasoning = dm.supports_reasoning
                self.catalog.add(dyn_spec)
                merged.append(dyn_spec)
            return merged
        return await self.registry.discover_models(provider, secret, meta=meta)

    async def _probe_model_for_credential(
        self,
        provider: str,
        model_id: str,
        secret: str,
        meta: dict[str, Any] | None,
    ) -> Any:
        from .catalog import synthesize_dynamic_model
        from .errors import AiError, AiErrorKind

        clean_mid = (model_id or "").strip()
        if not clean_mid:
            raise AiError(AiErrorKind.MODEL, "검증할 모델 ID를 입력하세요.")
        if clean_mid.startswith(f"{provider}/"):
            clean_mid = clean_mid[len(provider) + 1 :]
        if clean_mid.startswith("models/"):
            clean_mid = clean_mid[len("models/") :]

        if self._custom_provider_for is not None:
            adapter = self._custom_provider_for(f"{provider}/{clean_mid}")
            probed = await adapter.probe_model(clean_mid, secret, meta=meta)
            cand_key = f"{provider}/{probed.model_id}"
            existing = self.catalog.get(cand_key)
            if existing is not None and not existing.is_dynamic:
                existing.supports_reasoning = probed.supports_reasoning
                return existing
            dyn_spec = synthesize_dynamic_model(
                model_id=probed.model_id,
                provider=provider,
                display_name=probed.display_name,
            )
            dyn_spec.supports_reasoning = probed.supports_reasoning
            self.catalog.add(dyn_spec)
            return dyn_spec

        return await self.registry.probe_and_register_model(
            provider=provider,
            model_id=clean_mid,
            secret=secret,
            meta=meta,
        )

    def _handle_add_credential(self, s: Session, msg: Message) -> Outbox:
        from ..lobby import ProtocolError
        from .credentials import (
            CredentialError,
            detect_provider_from_secret,
            validate_and_extract_meta,
        )
        from .errors import AiError
        from .providers.discovery import recommend_quick_setup

        wallet = self._require_wallet(s.id)
        raw_secret = msg.get("secret")
        if not isinstance(raw_secret, str) or not raw_secret.strip():
            raise ProtocolError("API 키 또는 서비스 계정 JSON을 입력하세요")

        provider = msg.get("provider")
        if not isinstance(provider, str) or not provider.strip() or provider.strip().lower() == "auto":
            detected = detect_provider_from_secret(raw_secret)
            if detected is None:
                raise ProtocolError("공급자를 선택하거나 올바른 형식의 키를 입력하세요")
            provider = detected
        else:
            provider = provider.strip().lower()

        alias = msg.get("alias")
        if not isinstance(alias, str) or not alias.strip():
            raise ProtocolError("AI 키 별칭을 입력하세요")

        location = msg.get("location")
        meta_in = {"location": location.strip()} if isinstance(location, str) and location.strip() else None

        try:
            public_meta = validate_and_extract_meta(provider, raw_secret, meta_in)
        except (CredentialError, ValueError) as exc:
            raise ProtocolError(_sanitize_error_message(str(exc), raw_secret)) from None

        async def _do_add() -> Outbox:
            try:
                specs = await self._discover_models_for_credential(
                    provider=provider,
                    secret=raw_secret.strip(),
                    meta=public_meta,
                )
                specs = [sp for sp in specs if model_allowed(provider, sp.key)]
                model_keys = [sp.key for sp in specs]
                summary = self.credential_store.add(
                    wallet=wallet,
                    alias=alias,
                    provider=provider,
                    secret=raw_secret.strip(),
                    public_meta=public_meta,
                    models=model_keys,
                )
                quick = recommend_quick_setup(
                    provider=provider,
                    discovered_models=specs,
                    catalog=self.catalog,
                )
                # 사용 가능한 기본 연결이 없으면 새 인증 정보의 첫 모델을 기본 연결로 지정한다.
                supported = exposed_model_keys(provider, model_keys)
                # 기존 기본 연결이 무효화되어도 다른 유료 연결로 조용히 교체하지 않는다.
                if supported and self.credential_store.get_default_connection(wallet) is None:
                    self.credential_store.set_default_connection(wallet, summary.id, supported[0])
                return [
                    self._wallet_msg(
                        s.id,
                        wallet,
                        extra={"added_credential_id": summary.id, "quick_setup": quick},
                    )
                ]
            except ProtocolError:
                raise
            except (AiError, CredentialError, ValueError) as exc:
                raise ProtocolError(_sanitize_error_message(str(exc), raw_secret)) from None

        return self._run_coro(s.id, "add_credential", _do_add())

    def _handle_probe_model(self, s: Session, msg: Message) -> Outbox:
        from ..lobby import ProtocolError
        from .credentials import CredentialError
        from .errors import AiError

        wallet = self._require_wallet(s.id)
        cred_id = msg.get("credential_id") or msg.get("id")
        model_id = msg.get("model_id")
        if not isinstance(cred_id, str) or not cred_id.strip():
            raise ProtocolError("credential_id가 필요합니다")
        if not isinstance(model_id, str) or not model_id.strip():
            raise ProtocolError("검증할 모델 ID를 입력하세요")

        cred = self.credential_store.get(wallet, cred_id.strip())
        if cred is None:
            raise ProtocolError("등록된 AI 키를 찾을 수 없습니다")

        clean_model_id = model_id.strip()
        if clean_model_id.startswith(cred.provider + "/"):
            clean_model_id = clean_model_id[len(cred.provider) + 1:]
        if clean_model_id.startswith("models/"):
            clean_model_id = clean_model_id[len("models/"):]
        if not model_allowed(cred.provider, f"{cred.provider}/{clean_model_id}"):
            raise ProtocolError(MODEL_NOT_ALLOWED_MESSAGE)

        try:
            secret = self.credential_store.open_secret(wallet, cred.id)
        except CredentialError as exc:
            raise ProtocolError(_sanitize_error_message(str(exc))) from None

        meta = dict(cred.public_meta)
        loc = msg.get("location")
        if isinstance(loc, str) and loc.strip():
            meta["location"] = loc.strip()

        async def _do_probe() -> Outbox:
            try:
                spec = await self._probe_model_for_credential(
                    provider=cred.provider,
                    model_id=model_id.strip(),
                    secret=secret,
                    meta=meta,
                )
                updated_models = filter_model_keys(cred.provider, list(cred.models))
                if spec.key not in updated_models:
                    updated_models.append(spec.key)
                self.credential_store.update(
                    wallet=wallet,
                    credential_id=cred.id,
                    models=updated_models,
                    last_status="ok",
                )
                return [
                    (
                        s.id,
                        {
                            "type": "ai_model_probed",
                            "credential_id": cred.id,
                            "model": spec.to_dict(),
                        },
                    ),
                    self._wallet_msg(s.id, wallet),
                ]
            except ProtocolError:
                raise
            except (AiError, CredentialError, ValueError) as exc:
                raise ProtocolError(_sanitize_error_message(str(exc), secret)) from None

        return self._run_coro(s.id, "probe_ai_model", _do_probe())

    def _handle_update_credential(self, s: Session, msg: Message) -> Outbox:
        from ..lobby import ProtocolError
        from .credentials import CredentialError

        wallet = self._require_wallet(s.id)
        cred_id = msg.get("id") or msg.get("credential_id")
        if not isinstance(cred_id, str) or not cred_id.strip():
            raise ProtocolError("AI 키 ID가 필요합니다")

        cred = self.credential_store.get(wallet, cred_id.strip())
        if cred is None:
            raise ProtocolError("등록된 AI 키를 찾을 수 없습니다")

        # 이전 클라이언트가 보내는 호출 한도(limits) 필드는 더 이상 쓰지 않으므로 무시한다.
        alias = msg.get("alias") if "alias" in msg else None
        if alias is not None and not isinstance(alias, str):
            raise ProtocolError("별칭은 문자열이어야 합니다")

        try:
            self.credential_store.update(
                wallet=wallet,
                credential_id=cred.id,
                alias=alias,
            )
        except CredentialError as exc:
            raise ProtocolError(_sanitize_error_message(str(exc))) from None
        return [self._wallet_msg(s.id, wallet)]

    def _handle_remove_credential(self, s: Session, msg: Message) -> Outbox:
        from ..lobby import ProtocolError, RoomState
        from .credentials import CredentialError

        wallet = self._require_wallet(s.id)
        cred_id = msg.get("id") or msg.get("credential_id")
        if not isinstance(cred_id, str) or not cred_id.strip():
            raise ProtocolError("AI 키 ID가 필요합니다")
        target_id = cred_id.strip()

        rooms = list(self.lobby.rooms.values()) if self.lobby else []
        def matches(seat):
            return seat.owner_wallet == wallet.wallet_id and seat.credential_id == target_id
        for room in rooms:
            if room.state is RoomState.PLAYING and any(matches(seat) for seat in self._room_ai_seats.get(room.code, [])):
                raise ProtocolError("게임 진행 중에 사용 중인 AI 키는 삭제할 수 없습니다")

        try:
            self.credential_store.remove(wallet, target_id)
        except CredentialError as exc:
            raise ProtocolError(_sanitize_error_message(str(exc))) from None

        # 방의 명시적 선택은 무효 상태로 남긴다. 삭제를 미선택으로 바꾸면
        # 다른 유료 기본 연결로 조용히 전환될 수 있으므로 재선택을 요구한다.

        out: Outbox = [self._wallet_msg(s.id, wallet)]
        for room in rooms:
            if room.state is RoomState.WAITING:
                seats = self._room_ai_seats.get(room.code, [])
                remaining = [seat for seat in seats if not matches(seat)]
                if len(remaining) != len(seats):
                    self._room_ai_seats[room.code] = remaining
                    out += self.lobby._room_update(room)
        return out

    def _handle_check_credential(self, s: Session, msg: Message) -> Outbox:
        from ..lobby import ProtocolError
        from .credentials import CredentialError
        from .errors import AiError

        wallet = self._require_wallet(s.id)
        cred_id = msg.get("id") or msg.get("credential_id")
        if not isinstance(cred_id, str) or not cred_id.strip():
            raise ProtocolError("AI 키 ID가 필요합니다")

        cred = self.credential_store.get(wallet, cred_id.strip())
        if cred is None:
            raise ProtocolError("등록된 AI 키를 찾을 수 없습니다")

        try:
            secret = self.credential_store.open_secret(wallet, cred.id)
        except CredentialError as exc:
            raise ProtocolError(_sanitize_error_message(str(exc))) from None

        async def _do_check() -> Outbox:
            try:
                specs = await self._discover_models_for_credential(
                    provider=cred.provider,
                    secret=secret,
                    meta=cred.public_meta,
                )
                merged_models = filter_model_keys(cred.provider, [sp.key for sp in specs] + list(cred.models))
                self.credential_store.update(
                    wallet=wallet,
                    credential_id=cred.id,
                    models=merged_models,
                    last_status="ok",
                )
                return [self._wallet_msg(s.id, wallet)]
            except ProtocolError:
                raise
            except (AiError, CredentialError, ValueError) as exc:
                try:
                    self.credential_store.update(
                        wallet=wallet,
                        credential_id=cred.id,
                        last_status="error",
                    )
                except Exception:
                    pass
                raise ProtocolError(_sanitize_error_message(str(exc), secret)) from None

        return self._run_coro(s.id, "check_credential", _do_check())

    # ---- 대기실·인게임 AI 좌석, 역할, 대사 핸들러 (2-2, 2-6) ----

    def _handle_set_default_connection(self, s: Session, msg: Message) -> Outbox:
        from ..lobby import ProtocolError
        from .credentials import CredentialError
        from .seat import validate_connection

        wallet = self._require_wallet(s.id)
        cred_id = msg.get("credential_id")
        model_key = msg.get("model_key")
        if cred_id is None and model_key is None:
            self.credential_store.set_default_connection(wallet, None, None)
            return [self._wallet_msg(s.id, wallet)]

        if not isinstance(cred_id, str) or not cred_id.strip():
            raise ProtocolError("credential_id가 필요합니다")
        cred = self.credential_store.get(wallet, cred_id.strip())
        if cred is None:
            raise ProtocolError("본인 지갑의 AI 키만 사용할 수 있습니다")

        try:
            spec = validate_connection(model_key, cred, catalog=self.catalog)
            if spec.key not in exposed_model_keys(cred.provider, list(cred.models)):
                raise ValueError("사용 가능한 모델을 기본 AI 모델로 선택하세요")
            self.credential_store.set_default_connection(wallet, cred.id, spec.key)
        except (ValueError, CredentialError) as exc:
            raise ProtocolError(str(exc)) from None

        return [self._wallet_msg(s.id, wallet)]

    def _room_connection_msg(self, s: Session, room: Room, wallet: Any,
                             request: str = "get_room_ai_connection") -> tuple[str, dict[str, Any]]:
        """실제 방 연결은 소유자에게만 돌려준다. 공유 room 메시지에 인증 ID를 넣지 않는다."""
        chosen = self._room_connections.get(room.code, {}).get(s.id)
        connection = None
        if chosen is None:
            connection = self._valid_default_connection(wallet)
        else:
            cred = self.credential_store.get(wallet, chosen[0])
            if (cred is not None and cred.last_status in ("ok", "ready", "")
                    and chosen[1] in exposed_model_keys(cred.provider, list(cred.models))):
                connection = {"credential_id": chosen[0], "model_key": chosen[1]}
        return s.id, {"type": "ai_room_connection", "room_code": room.code,
                      "request": request, "connection": connection}

    def _handle_get_room_ai_connection(self, s: Session, msg: Message) -> Outbox:
        room = self.lobby._room_of(s)
        return [self._room_connection_msg(s, room, self._require_wallet(s.id))]

    def _handle_set_room_ai_connection(self, s: Session, msg: Message) -> Outbox:
        from ..lobby import ProtocolError, RoomState
        from .seat import validate_connection

        room = self.lobby._room_of(s)
        if room.state is not RoomState.WAITING:
            raise ProtocolError("게임 중에는 AI 모델을 변경할 수 없습니다")

        wallet = self._require_wallet(s.id)
        cred_id = msg.get("credential_id")
        if not isinstance(cred_id, str) or not cred_id.strip():
            raise ProtocolError("credential_id가 필요합니다")
        cred = self.credential_store.get(wallet, cred_id.strip())
        if cred is None:
            raise ProtocolError("본인 지갑의 AI 키만 사용할 수 있습니다")

        model_key = msg.get("model_key")
        try:
            spec = validate_connection(model_key, cred, catalog=self.catalog)
            if spec.key not in exposed_model_keys(cred.provider, list(cred.models)):
                raise ValueError("사용 가능한 AI 모델을 선택하세요")
        except ValueError as exc:
            raise ProtocolError(str(exc)) from None

        self._room_connections.setdefault(room.code, {})[s.id] = (cred.id, spec.key)

        for st in self._room_ai_seats.get(room.code, []):
            if st.owner_sid == s.id:
                st.credential_id = cred.id
                st.model_key = spec.key
                st.model_label = spec.label
                st.icon_key = spec.icon_key
                st.supports_reasoning = spec.supports_reasoning

        return self.lobby._room_update(room) + [
            self._room_connection_msg(s, room, wallet, "set_room_ai_connection")]

    def _handle_add_ai_seat(self, s: Session, msg: Message) -> Outbox:
        from ..lobby import ProtocolError, RoomState
        from .npc import first_available_npc, require_npc
        from .seat import AiPersona, AiSeat, validate_new_seat

        room = self.lobby._room_of(s)
        if room.state is not RoomState.WAITING:
            raise ProtocolError("게임 중에는 NPC를 추가할 수 없습니다")
        if self.occupied_count(room) >= room.max_players:
            raise ProtocolError("방이 가득 찼습니다")

        wallet = self._require_wallet(s.id)

        seats_in_room = self._room_ai_seats.get(room.code, [])
        taken_npc_ids = {st.npc_id for st in seats_in_room}
        npc_id_raw = msg.get("npc_id")
        if npc_id_raw is not None:
            try:
                npc = require_npc(npc_id_raw)
            except ValueError as exc:
                raise ProtocolError(str(exc)) from None
            if npc.npc_id in taken_npc_ids:
                raise ProtocolError(f"이미 방에 참가 중인 NPC입니다: {npc.name}")
        else:
            npc = first_available_npc(taken_npc_ids)
            if npc is None:
                raise ProtocolError("참가 가능한 NPC가 모두 배치되었습니다")

        cred_id = msg.get("credential_id")
        model_key = msg.get("model_key")
        if not isinstance(cred_id, str) or not cred_id.strip():
            room_conn = self._room_connections.get(room.code, {}).get(s.id)
            if room_conn is not None:
                cred_id = room_conn[0]
                if not model_key:
                    model_key = room_conn[1]
            else:
                default_conn = self._valid_default_connection(wallet)
                if default_conn is not None:
                    cred_id = default_conn["credential_id"]
                    if not model_key:
                        model_key = default_conn["model_key"]

        if not isinstance(cred_id, str) or not cred_id.strip():
            raise ProtocolError("credential_id가 필요합니다")

        cred = self.credential_store.get(wallet, cred_id.strip())
        if cred is None:
            raise ProtocolError("본인 지갑의 AI 키만 사용할 수 있습니다")

        if not model_key:
            default_conn = self._valid_default_connection(wallet)
            if default_conn is not None and default_conn["credential_id"] == cred.id:
                model_key = default_conn["model_key"]
            elif cred.models:
                model_key = cred.models[0]

        reasoning = msg.get("reasoning", "low")
        persona_raw = msg.get("persona", "balanced")

        try:
            spec, level = validate_new_seat(
                model_key=model_key,
                credential=cred,
                reasoning=reasoning,
                catalog=self.catalog,
                persona=persona_raw,
            )
            persona = AiPersona.from_str(persona_raw)
        except ValueError as exc:
            raise ProtocolError(str(exc)) from None

        existing_ids = {
            seat.ai_id
            for seats in self._room_ai_seats.values()
            for seat in seats
        }
        ai_id = secrets.token_hex(4)
        while ai_id in existing_ids:
            ai_id = secrets.token_hex(4)

        seat = AiSeat(
            ai_id=ai_id,
            owner_sid=s.id,
            owner_wallet=wallet.wallet_id,
            model_key=spec.key,
            credential_id=cred.id,
            npc_id=npc.npc_id,
            reasoning=level,
            persona=persona,
            owner_nickname=s.nickname,
            model_label=spec.label,
            icon_key=spec.icon_key,
            supports_reasoning=spec.supports_reasoning,
        )
        self._room_connections.setdefault(room.code, {}).setdefault(s.id, (cred.id, spec.key))
        self._room_ai_seats.setdefault(room.code, []).append(seat)
        return self.lobby._room_update(room)

    def _handle_update_ai_seat(self, s: Session, msg: Message) -> Outbox:
        from ..lobby import ProtocolError, RoomState
        from .levels import ReasoningLevel
        from .npc import require_npc
        from .seat import AiPersona, display_subtitle, validate_new_seat

        room = self.lobby._room_of(s)
        ai_id = msg.get("ai_id")
        if not isinstance(ai_id, str) or not ai_id.strip():
            raise ProtocolError("ai_id가 필요합니다")

        seats = self._room_ai_seats.get(room.code, [])
        target = next((st for st in seats if st.ai_id == ai_id.strip()), None)
        if target is None:
            raise ProtocolError("해당 NPC를 찾을 수 없습니다")
        if target.owner_sid != s.id:
            raise ProtocolError("소유자만 NPC 설정을 변경할 수 있습니다")

        if room.state is RoomState.PLAYING:
            if "model_key" in msg or "credential_id" in msg or "npc_id" in msg:
                raise ProtocolError("게임 중에는 모델이나 AI 키를 변경할 수 없습니다")
            if "reasoning" not in msg and "persona" not in msg:
                raise ProtocolError("변경할 설정(추론 수준 또는 페르소나)을 선택하세요")

            if "reasoning" in msg and msg["reasoning"] is not None:
                try:
                    new_level = ReasoningLevel.from_str(msg["reasoning"])
                except ValueError as exc:
                    raise ProtocolError(str(exc)) from None
                target.reasoning = new_level
                if self.runner is not None:
                    try:
                        self.runner.update_reasoning(target.session_id, new_level)
                    except KeyError:
                        pass

            if "persona" in msg and msg["persona"] is not None:
                try:
                    new_persona = AiPersona.from_str(msg["persona"])
                except ValueError as exc:
                    raise ProtocolError(str(exc)) from None
                target.persona = new_persona
                if self.runner is not None:
                    try:
                        self.runner.update_persona(target.session_id, new_persona)
                    except KeyError:
                        pass

            seat_idx = (
                room.seats.index(target.session_id)
                if target.session_id in room.seats
                else -1
            )
            ev_msg = {
                "type": "game_event",
                "kind": "AI_REASONING_CHANGED",
                "data": {
                    "player": seat_idx,
                    "reasoning": "default" if not target.supports_reasoning else target.reasoning.value,
                    "persona": target.persona.value,
                    "persona_label": target.persona.label,
                    "subtitle": display_subtitle(target),
                },
            }
            out: Outbox = self.lobby._room_update(room)
            for _, r_sid in self.lobby._receivers(room):
                if not self.is_ai_seat(r_sid):
                    out.append((r_sid, ev_msg))
            for spec_sid in self._connected_spectators(room):
                out.append((spec_sid, ev_msg))
            out += self.lobby._states(room)
            return out

        # 대기실(WAITING) 수정
        if "npc_id" in msg and msg["npc_id"] is not None:
            try:
                new_npc = require_npc(msg["npc_id"])
            except ValueError as exc:
                raise ProtocolError(str(exc)) from None
            if any(st.ai_id != target.ai_id and st.npc_id == new_npc.npc_id for st in seats):
                raise ProtocolError(f"이미 방에 참가 중인 NPC입니다: {new_npc.name}")
            target.npc_id = new_npc.npc_id

        wallet = self._require_wallet(s.id)
        new_cred_id = msg.get("credential_id") or target.credential_id
        if not isinstance(new_cred_id, str) or not new_cred_id.strip():
            raise ProtocolError("유효한 credential_id가 필요합니다")

        cred = self.credential_store.get(wallet, new_cred_id.strip())
        if cred is None:
            raise ProtocolError("본인 지갑의 AI 키만 사용할 수 있습니다")

        new_model_key = msg.get("model_key") or target.model_key
        new_reasoning = msg.get("reasoning") or target.reasoning
        new_persona_raw = msg.get("persona") or target.persona

        try:
            spec, level = validate_new_seat(
                model_key=new_model_key,
                credential=cred,
                reasoning=new_reasoning,
                catalog=self.catalog,
                persona=new_persona_raw,
            )
            new_persona = AiPersona.from_str(new_persona_raw)
        except ValueError as exc:
            raise ProtocolError(str(exc)) from None

        target.credential_id = cred.id
        target.model_key = spec.key
        target.model_label = spec.label
        target.icon_key = spec.icon_key
        target.supports_reasoning = spec.supports_reasoning
        target.reasoning = level
        target.persona = new_persona
        return self.lobby._room_update(room)

    def _handle_remove_ai_seat(self, s: Session, msg: Message) -> Outbox:
        from ..lobby import ProtocolError, RoomState

        room = self.lobby._room_of(s)
        if room.state is not RoomState.WAITING:
            raise ProtocolError("게임 중에는 NPC를 제외할 수 없습니다")

        ai_id = msg.get("ai_id")
        if not isinstance(ai_id, str) or not ai_id.strip():
            raise ProtocolError("ai_id가 필요합니다")

        seats = self._room_ai_seats.get(room.code, [])
        target = next((st for st in seats if st.ai_id == ai_id.strip()), None)
        if target is None:
            raise ProtocolError("해당 NPC를 찾을 수 없습니다")

        # 소유자 또는 방장만 삭제 가능 (명세 R1-3)
        if target.owner_sid != s.id and room.host != s.id:
            raise ProtocolError("소유자 또는 방장만 NPC를 제외할 수 있습니다")

        self._room_ai_seats[room.code] = [st for st in seats if st.ai_id != target.ai_id]
        return self.lobby._room_update(room)

    def _handle_set_role(self, s: Session, msg: Message) -> Outbox:
        from ..lobby import ProtocolError, RoomState

        room = self.lobby._room_of(s)
        if room.state is not RoomState.WAITING:
            raise ProtocolError("게임 중에는 역할을 변경할 수 없습니다")

        role = msg.get("role")
        if role not in ("player", "spectator"):
            raise ProtocolError("역할은 player 또는 spectator여야 합니다")

        cur_role = self.get_role(room.code, s.id)
        if cur_role != role:
            if role == "player" and self.occupied_count(room) >= room.max_players:
                raise ProtocolError("방이 가득 찼습니다")
            self._room_roles.setdefault(room.code, {})[s.id] = role

        return self.lobby._room_update(room)

    def _handle_talk(self, s: Session, msg: Message) -> Outbox:
        """인게임 대사 프리셋 발신 (acted_at 및 action_seq를 변경하지 않음)."""
        from ..lobby import ProtocolError
        from .parse import render_emote_text
        from .prompt import EMOTE_PRESETS

        room = self.lobby._room_of(s)
        if room.game is None:
            raise ProtocolError("게임이 진행 중이 아닙니다")
        if s.id not in room.seats:
            raise ProtocolError("관전자는 대사를 보낼 수 없습니다")

        preset_id = msg.get("preset_id")
        if not isinstance(preset_id, str) or preset_id not in EMOTE_PRESETS:
            raise ProtocolError(f"유효하지 않은 대사 프리셋입니다: {preset_id}")

        seat_idx = room.seats.index(s.id)
        claim = msg.get("claim") if isinstance(msg.get("claim"), str) else None
        target = msg.get("target") if isinstance(msg.get("target"), int) and not isinstance(msg.get("target"), bool) else None
        text = render_emote_text(
            preset_id=preset_id,
            claim=claim,
            target=target,
            seat_names=room.seat_names,
            persona=None,
        )
        if not text:
            raise ProtocolError("대사를 생성할 수 없습니다")

        ev_msg = {
            "type": "game_event",
            "kind": "TALK",
            "data": {
                "player": seat_idx,
                "preset_id": preset_id,
                "text": text,
            },
        }
        out: Outbox = []
        for _, r_sid in self.lobby._receivers(room):
            if not self.is_ai_seat(r_sid):
                out.append((r_sid, ev_msg))
        for spec_sid in self._connected_spectators(room):
            out.append((spec_sid, ev_msg))
        return out

    # ---- 게임 시작·진행·관전·종료 Hook (2-3, 2-4, 2-5, 2-6, 2-7) ----

    def prepare_game_seats(self, room: Room) -> tuple[list[str], list[str]]:
        human_players = [
            m for m in room.members if self.get_role(room.code, m) == "player"
        ]
        ai_seats = self._room_ai_seats.get(room.code, [])
        seats = human_players + [st.session_id for st in ai_seats]
        seat_names = (
            [self.lobby.sessions[m].nickname for m in human_players]
            + [st.nickname for st in ai_seats]
        )
        return seats, seat_names

    def on_game_started(self, room: Room) -> None:
        from .npc_bot import init_npc_game_state
        from .runner import AiSeatStats
        from .seat import AiSeatStatus

        game_id = f"{room.code}:{room.action_seq}"

        tracker = _RoomGameTracker(game_id=game_id, reveal=True)
        ai_seats = self._room_ai_seats.get(room.code, [])
        by_sid = {st.session_id: st for st in ai_seats}
        num_players = len(room.seats)

        for idx, sid in enumerate(room.seats):
            # 사람·NPC 구분 없이 전 좌석의 블러핑·의심 통계를 동등하게 집계한다.
            tracker.stats[idx] = AiSeatStats()
            ai_seat = by_sid.get(sid)
            if ai_seat is None:
                continue
            ai_seat.status = AiSeatStatus.READY
            npc_state = init_npc_game_state(
                npc_id=ai_seat.npc_id,
                seat=idx,
                num_players=num_players,
                rng=self.lobby.rng,
            )
            tracker.npc_states[idx] = npc_state

            spec = self.catalog.get(ai_seat.model_key)
            if self.runner is not None:
                self.runner.register_seat(
                    seat=ai_seat,
                    game_id=game_id,
                    model_spec=spec,
                    npc_state=npc_state,
                )

        self._room_trackers[room.code] = tracker

    def get_npc_state(self, room_code: str, seat: int) -> Any | None:
        tracker = self._room_trackers.get(room_code)
        if tracker is None:
            return None
        return tracker.npc_states.get(seat)

    def is_ai_seat(self, sid: str) -> bool:
        return isinstance(sid, str) and sid.startswith("ai:")

    def ai_due(self, room: Room, seat: int) -> tuple[str, float]:
        return "AI_TIMEOUT", room.acted_at + self.ai_deadline_s

    def auto_play_notice(self, room: Room, seat: int, reason: str) -> Event | None:
        sid = room.seats[seat]
        if self.runner is not None:
            self.runner.cancel_seat(sid)
        return Event("AI_FALLBACK", {"player": seat, "reason": reason})

    def decide_auto_play(self, room: Room, seat: int) -> dict[str, Any]:
        from .. import bot
        from . import npc_bot

        sid = room.seats[seat] if 0 <= seat < len(room.seats) else ""
        if self.is_ai_seat(sid):
            ai_seat = self._find_ai_seat_in_room(room.code, sid)
            if ai_seat is not None:
                tracker = self._room_trackers.get(room.code)
                npc_state = tracker.npc_states.get(seat) if tracker is not None else None
                if npc_state is None:
                    npc_state = npc_bot.init_npc_game_state(
                        ai_seat.npc_id, seat, len(room.seats), self.lobby.rng
                    )
                    if tracker is not None:
                        tracker.npc_states[seat] = npc_state
                return npc_bot.decide(
                    room.game.view(seat),
                    self.lobby.rng,
                    npc_id=ai_seat.npc_id,
                    state=npc_state,
                    include_emote=True,
                )
        return bot.decide(room.game.view(seat), self.lobby.rng)

    def _connected_spectators(self, room: Room) -> list[str]:
        if self.lobby is None:
            return []
        return [
            m
            for m in room.members
            if m not in room.seats
            and m in self.lobby.sessions
            and self.lobby.sessions[m].connected
        ]

    def _spectator_state_msg(self, room: Room) -> dict[str, Any]:
        from .spectate import spectator_view

        view = spectator_view(room.game)
        return {
            "type": "spectator_state",
            "seq": room.action_seq,
            "seats": [self.lobby._seat(room, i) for i in range(len(room.seats))],
            "view": view,
            "timer": self.lobby._timer(room),
            "reveal": True,
        }

    def spectator_states(self, room: Room) -> Outbox:
        if room.game is None:
            return []
        spectators = self._connected_spectators(room)
        if not spectators:
            return []
        st_msg = self._spectator_state_msg(room)
        return [(sid, st_msg) for sid in spectators]

    def spectator_broadcast(self, room: Room, events: list[Event]) -> Outbox:
        from .spectate import event_visible_to_spectator

        if room.game is None:
            return []
        spectators = self._connected_spectators(room)
        if not spectators:
            return []
        st_msg = self._spectator_state_msg(room)

        out: Outbox = []
        for sid in spectators:
            for e in events:
                if event_visible_to_spectator(e, True):
                    out.append((sid, {"type": "game_event", "kind": e.kind, "data": e.data}))
            out.append((sid, st_msg))
        return out

    def seat_dict(self, room: Room, seat: int) -> dict[str, Any]:
        sid = room.seats[seat]
        ai_seat = self._find_ai_seat_in_room(room.code, sid)
        is_bot = seat in room.bots
        ai_info: dict[str, Any] | None = None
        if ai_seat is not None:
            ai_info = ai_seat.to_game_seat_dict()
            if self.runner is not None:
                hint = self.runner.get_status_hint(sid)
                if hint:
                    ai_info["thinking_hint"] = hint
        return {
            "id": sid,
            "nickname": room.seat_names[seat],
            "connected": not is_bot,
            "bot": is_bot,
            "ai": ai_info,
        }

    def decorate_human_seat(
        self,
        room: Room,
        seat: int,
        data: dict[str, Any],
    ) -> dict[str, Any]:
        data["ai"] = None
        return data

    def decorate_room(self, room: Room, msg: dict[str, Any]) -> None:
        for m_dict in msg.get("members", []):
            mid = m_dict.get("id")
            if isinstance(mid, str):
                m_dict["role"] = self.get_role(room.code, mid)

        ai_seats = self._room_ai_seats.get(room.code, [])
        for st in ai_seats:
            if self.lobby and st.owner_sid in self.lobby.sessions:
                st.owner_nickname = self.lobby.sessions[st.owner_sid].nickname

        msg["ai_seats"] = [st.to_room_dict() for st in ai_seats]
        msg["reveal_to_spectators"] = True

    def on_member_leave(
        self,
        room: Room,
        session: Session,
        closing: bool = False,
    ) -> None:
        from ..lobby import RoomState
        from .seat import AiSeatStatus

        self._room_roles.get(room.code, {}).pop(session.id, None)

        if closing:
            tracker = self._room_trackers.pop(room.code, None)
            if self.runner is not None:
                if tracker is not None:
                    self.runner.cancel_game(tracker.game_id)
                for st in self._room_ai_seats.get(room.code, []):
                    self.runner.cancel_seat(st.session_id)
            if tracker is not None:
                self.usage.clear_game(tracker.game_id)
            self._room_ai_seats.pop(room.code, None)
            self._room_roles.pop(room.code, None)
            self._room_reveal.pop(room.code, None)
            self._room_connections.pop(room.code, None)
            return

        if room.state is RoomState.WAITING or room.game is None:
            # 대기실에서 소유자가 나가면 그 사람의 AI 좌석 삭제 (명세 5.3, 2-2)
            self._room_ai_seats[room.code] = [
                st
                for st in self._room_ai_seats.get(room.code, [])
                if st.owner_sid != session.id
            ]
            self._room_connections.get(room.code, {}).pop(session.id, None)
            return

        # 게임 중 소유자가 나가면 그 사람의 AI 좌석은 판 끝까지 규칙 봇이 맡는다 (명세 5.3, 2-6)
        if self.runner is not None:
            self.runner.mark_owner_left(session.id)
        for st in self._room_ai_seats.get(room.code, []):
            if st.owner_sid == session.id:
                st.status = AiSeatStatus.FALLBACK
                if self.runner is not None:
                    self.runner.cancel_seat(st.session_id)
                if st.session_id in room.seats:
                    room.bots.add(room.seats.index(st.session_id))

    # ---- 행동 전후 블러핑·의심 통계 및 대사 이벤트 처리 ----

    def before_apply_action(
        self,
        room: Room,
        seat: int,
        msg: dict[str, Any],
    ) -> dict[str, Any] | None:
        game = room.game
        if game is None:
            return None
        tracker = self._room_trackers.get(room.code)
        if tracker and seat in tracker.stats and tracker.action_reason_seat != seat:
            # 타임아웃·이탈 후 규칙 봇이 직접 둔 수에는 AI의 과거 근거를 붙이지 않는다.
            tracker.ai_reasons.pop(seat, None)
        kind = msg.get("type")
        if kind == "play":
            card_id = msg.get("card_id")
            claim = msg.get("claim")
            card = next((c for c in game.players[seat].hand if c.id == card_id), None)
            if card is not None and isinstance(claim, str):
                return {
                    "kind": "play",
                    "seat": seat,
                    "is_bluff": card.virus.value != claim,
                }
        elif kind == "pass":
            t = game.transfer
            claim = msg.get("claim")
            if t is not None and t.card is not None and isinstance(claim, str):
                return {
                    "kind": "pass",
                    "seat": seat,
                    "is_bluff": t.card.virus.value != claim,
                }
        elif kind == "declare":
            t = game.transfer
            says_true = msg.get("says_true")
            if t is not None and t.card is not None and isinstance(says_true, bool):
                is_bluff = t.card.virus != t.claim
                return {
                    "kind": "declare",
                    "seat": seat,
                    "sender": t.sender,
                    "is_bluff": is_bluff,
                    "says_true": says_true,
                }
        elif kind == "peek":
            t = game.transfer
            if t is not None and t.card is not None:
                return {
                    "kind": "peek",
                    "seat": seat,
                    "sender": t.sender,
                    "is_bluff": t.card.virus != t.claim,
                }
        return None

    def after_apply_action(
        self,
        room: Room,
        seat: int,
        msg: dict[str, Any],
        events: list[Event],
        ctx: Any = None,
    ) -> None:
        from .parse import render_emote_text
        from .prompt import EMOTE_PRESETS

        tracker = self._room_trackers.get(room.code)
        if tracker is not None:
            sender_hint = (
                int(ctx["sender"])
                if isinstance(ctx, dict) and isinstance(ctx.get("sender"), int)
                else None
            )
            for npc_state in tracker.npc_states.values():
                npc_state.on_events(events, sender_hint=sender_hint)

        if tracker is not None and isinstance(ctx, dict):
            def remember_highlight(target: int, label: str) -> None:
                reason = tracker.ai_reasons.get(target)
                if reason:
                    tracker.highlights[target] = {"reason": reason, "label": label}

            kind = ctx.get("kind")
            firewall = any(e.kind == "FIREWALL_TRIGGERED" for e in events)
            if kind in ("play", "pass"):
                is_bluff = bool(ctx.get("is_bluff"))
                st_stat = tracker.stats.get(seat)
                if st_stat is not None:
                    if is_bluff:
                        st_stat.bluff_attempts += 1
                    if not firewall:
                        st_stat.mindgame_attempts += 1
                tracker.active_claim = None if firewall else (seat, is_bluff)
            elif kind == "peek":
                sender = int(ctx.get("sender", -1))
                is_bluff = bool(ctx.get("is_bluff"))
                if sender in tracker.stats:
                    tracker.stats[sender].mindgame_successes += 1
                    if is_bluff:
                        tracker.stats[sender].bluff_successes += 1
                        remember_highlight(sender, "상대의 넘기기를 유도한 블러핑")
                tracker.active_claim = None
            elif kind == "declare":
                sender = int(ctx.get("sender", -1))
                is_bluff = bool(ctx.get("is_bluff"))
                says_true = bool(ctx.get("says_true"))
                correct = (not is_bluff and says_true) or (is_bluff and not says_true)
                tracker.active_claim = None
                if seat in tracker.stats:
                    tracker.stats[seat].declare_attempts += 1
                    if correct:
                        tracker.stats[seat].declare_hits += 1
                if not correct and sender in tracker.stats:
                    # 거짓 블러핑(상대가 진짜 오판) + 진실 역심리전(상대가 가짜 오판) 모두 심리전 성공으로 집계
                    tracker.stats[sender].mindgame_successes += 1
                if says_true:
                    # 상대가 내 블러핑을 진실로 믿어 넘어가면 블러핑 성공
                    if is_bluff and sender in tracker.stats:
                        tracker.stats[sender].bluff_successes += 1
                        remember_highlight(sender, "상대를 속인 블러핑")
                else:
                    # 의심(challenge) 시도 및 적중 집계 (하위 호환)
                    if seat in tracker.stats:
                        tracker.stats[seat].challenge_attempts += 1
                        if is_bluff:
                            tracker.stats[seat].challenge_hits += 1
                            remember_highlight(seat, "거짓말을 간파한 의심")

        # 정상 결판 시 패배자에게 마지막 치명 카드를 먹인 결정타 좌석 기록 (항복 제외)
        if tracker is not None:
            go_ev = next((e for e in events if e.kind == "GAME_OVER"), None)
            if go_ev is not None:
                loser_seat = go_ev.data.get("loser")
                reason = str(go_ev.data.get("reason") or "")
                finisher: int | None = None
                if reason != "SURRENDER" and isinstance(loser_seat, int):
                    hf_ev = next((e for e in events if e.kind == "HOTFIX_MOVED"), None)
                    if hf_ev is not None:
                        hf_sender = hf_ev.data.get("sender")
                        if (
                            hf_ev.data.get("receiver") == loser_seat
                            and isinstance(hf_sender, int)
                            and hf_sender != loser_seat
                        ):
                            finisher = hf_sender
                    elif isinstance(ctx, dict) and ctx.get("kind") == "declare":
                        sender = ctx.get("sender")
                        if loser_seat == seat and isinstance(sender, int) and sender != loser_seat:
                            finisher = sender
                        elif loser_seat == sender and seat != loser_seat:
                            finisher = seat
                    elif reason == "NO_CARDS" and any(
                        e.kind == "EXPLOIT_USED"
                        and isinstance(e.data.get("exploit"), dict)
                        and e.data["exploit"].get("kind") == "FORCE_QUIT"
                        for e in events
                    ):
                        if seat != loser_seat:
                            finisher = seat
                tracker.finisher_seat = finisher

        # 행동 메시지에 포함된 preset_id 대사 이벤트 부착
        preset_id = msg.get("preset_id")
        if isinstance(preset_id, str):
            from .npc import normalize_npc_preset

            sid = room.seats[seat] if 0 <= seat < len(room.seats) else ""
            ai_seat = self._find_ai_seat_in_room(room.code, sid) if self.is_ai_seat(sid) else None
            persona = ai_seat.persona if ai_seat is not None else None
            npc_id = ai_seat.npc_id if ai_seat is not None else None
            norm_preset = (
                normalize_npc_preset(preset_id)
                if npc_id
                else (preset_id if preset_id in EMOTE_PRESETS else None)
            )
            if norm_preset is not None:
                claim = msg.get("claim") if isinstance(msg.get("claim"), str) else None
                target = (
                    msg.get("target")
                    if isinstance(msg.get("target"), int) and not isinstance(msg.get("target"), bool)
                    else None
                )
                text = render_emote_text(
                    preset_id=norm_preset,
                    claim=claim,
                    target=target,
                    seat_names=room.seat_names,
                    persona=persona,
                    npc_id=npc_id,
                )
                if text and not any(e.kind == "TALK" for e in events):
                    events.append(
                        Event(
                            "TALK",
                            {"player": seat, "preset_id": norm_preset, "text": text},
                        )
                    )

    def submit_ai_action(
        self,
        ai_sid: str,
        seq: int,
        msg: dict[str, Any],
        notice: Any = None,
    ) -> Outbox:
        """AiRunner가 선택한 행동을 검증 후 로비에 적용한다."""
        from ..lobby import ProtocolError, _actor
        from .seat import AiSeatStatus

        if self.lobby is None:
            return []
        found = self._find_playing_room_and_seat(ai_sid)
        if found is None:
            return []
        room, seat_idx, ai_seat = found

        # 순번, 현재 차례 좌석, 이탈/규칙 봇 전환 여부 검사 (명세 5.3, 요청서 001 #15)
        if room.action_seq != seq:
            return []
        if _actor(room.game) != seat_idx:
            return []
        if seat_idx in room.bots:
            return []

        fallback_reason: str | None = None
        permanent_bot = False
        reasoning_changed: str | None = None
        ai_reason: str | None = None
        preset_id: str | None = None
        emote_text: str | None = None
        owner_notice: dict[str, Any] | None = None
        latency_ms: int = 0

        if isinstance(notice, Event):
            if notice.kind == "AI_FALLBACK":
                fallback_reason = str(notice.data.get("reason") or "TEMPORARY")
        elif notice is not None:
            fallback_reason = getattr(notice, "fallback_reason", None) or (
                notice.get("fallback_reason") or notice.get("reason")
                if isinstance(notice, dict)
                else None
            )
            permanent_bot = bool(
                getattr(notice, "permanent_bot", False)
                or (notice.get("permanent_bot") if isinstance(notice, dict) else False)
            )
            reasoning_changed = getattr(notice, "reasoning_changed", None) or (
                notice.get("reasoning_changed") if isinstance(notice, dict) else None
            )
            ai_reason = getattr(notice, "ai_reason", None) or (
                notice.get("ai_reason") if isinstance(notice, dict) else None
            )
            preset_id = getattr(notice, "preset_id", None) or (
                notice.get("preset_id") if isinstance(notice, dict) else None
            )
            emote_text = getattr(notice, "emote_text", None) or (
                notice.get("emote_text") if isinstance(notice, dict) else None
            )
            owner_notice = getattr(notice, "owner_notice", None) or (
                notice.get("owner_notice") if isinstance(notice, dict) else None
            )
            latency_ms = int(
                getattr(notice, "latency_ms", 0)
                or (notice.get("latency_ms", 0) if isinstance(notice, dict) else 0)
                or 0
            )

        action_msg = dict(msg)
        if preset_id and "preset_id" not in action_msg:
            action_msg["preset_id"] = preset_id

        fallback_event = (
            Event("AI_FALLBACK", {"player": seat_idx, "reason": fallback_reason})
            if fallback_reason
            else None
        )

        tracker = self._room_trackers.get(room.code)
        previous_reason = tracker.ai_reasons.get(seat_idx) if tracker else None
        if tracker is not None:
            # 근거 없는 대리 행동에 이전 AI 판단을 붙이지 않는다.
            tracker.ai_reasons.pop(seat_idx, None)
            if ai_reason and not fallback_reason:
                tracker.ai_reasons[seat_idx] = " ".join(str(ai_reason).split())[:240]

        if permanent_bot:
            ai_seat.status = AiSeatStatus.FALLBACK

        if reasoning_changed:
            ai_seat.supports_reasoning = False

        is_llm_turn = (
            not fallback_reason
            and ai_seat.status is not AiSeatStatus.FALLBACK
            and action_msg.get("type") != "choose_exploit"
        )
        if tracker is not None and seat_idx in tracker.stats and is_llm_turn:
            tracker.stats[seat_idx].calls += 1
            tracker.stats[seat_idx].total_latency_ms += max(0, latency_ms)

        try:
            if tracker is not None:
                tracker.action_reason_seat = seat_idx
            out = self.lobby._act(room, seat_idx, action_msg, fallback_event)
        except (ProtocolError, IllegalAction):
            if tracker is not None:
                tracker.ai_reasons.pop(seat_idx, None)
                if previous_reason is not None:
                    tracker.ai_reasons[seat_idx] = previous_reason
            if tracker is not None and seat_idx in tracker.stats and is_llm_turn:
                tracker.stats[seat_idx].calls = max(0, tracker.stats[seat_idx].calls - 1)
                tracker.stats[seat_idx].total_latency_ms = max(
                    0, tracker.stats[seat_idx].total_latency_ms - max(0, latency_ms)
                )
            return []
        finally:
            if tracker is not None:
                tracker.action_reason_seat = None

        if reasoning_changed:
            rc_msg = {
                "type": "game_event",
                "kind": "AI_REASONING_CHANGED",
                "data": {
                    "player": seat_idx,
                    "reasoning": reasoning_changed,
                },
            }
            for _, r_sid in self.lobby._receivers(room):
                if not self.is_ai_seat(r_sid):
                    out.append((r_sid, rc_msg))
            for spec_sid in self._connected_spectators(room):
                out.append((spec_sid, rc_msg))

        if owner_notice and isinstance(owner_notice, dict):
            owner_sid = ai_seat.owner_sid
            if owner_sid in self.lobby.sessions and self.lobby.sessions[owner_sid].connected:
                notice_payload = dict(owner_notice)
                notice_payload.setdefault("type", "ai_notice")
                notice_payload.setdefault("ai_id", ai_seat.ai_id)
                out.append((owner_sid, notice_payload))

        return out

    def on_game_finish(self, room: Room, game: Game) -> Outbox:
        from .runner import AiSeatStats, compute_post_game_awards
        from .seat import AiSeatStatus

        loser_sid = room.seats[game.loser]
        if room.last_result is not None:
            room.last_result["ai"] = self.is_ai_seat(loser_sid)

        tracker = self._room_trackers.pop(room.code, None)
        game_id = tracker.game_id if tracker is not None else f"{room.code}:{room.action_seq}"
        result_id = secrets.token_hex(12)
        if self.runner is not None:
            self.runner.cancel_game(game_id)

        ai_seats = self._room_ai_seats.get(room.code, [])
        by_sid = {st.session_id: st for st in ai_seats}

        player_stats_list: list[dict[str, Any]] = []
        ai_stats_list: list[dict[str, Any]] = []
        owner_usage_items: dict[str, list[dict[str, Any]]] = {}

        # 같은 인증 정보를 여러 AI 좌석이 공유할 때 토큰 배분을 위한 호출 수 합산
        cred_total_calls: dict[str, int] = {}
        seat_merged_stats: dict[int, AiSeatStats] = {}

        finisher_seat = tracker.finisher_seat if tracker is not None else None
        loser_name = room.seat_names[game.loser] if 0 <= game.loser < len(room.seat_names) else ""

        for idx, sid in enumerate(room.seats):
            ai_seat = by_sid.get(sid)
            tracked = tracker.stats.get(idx) if tracker is not None else None
            if ai_seat is None:
                seat_merged_stats[idx] = AiSeatStats(
                    bluff_attempts=tracked.bluff_attempts if tracked is not None else 0,
                    bluff_successes=tracked.bluff_successes if tracked is not None else 0,
                    challenge_attempts=tracked.challenge_attempts if tracked is not None else 0,
                    challenge_hits=tracked.challenge_hits if tracked is not None else 0,
                    mindgame_attempts=tracked.mindgame_attempts if tracked is not None else 0,
                    mindgame_successes=tracked.mindgame_successes if tracked is not None else 0,
                    declare_attempts=tracked.declare_attempts if tracked is not None else 0,
                    declare_hits=tracked.declare_hits if tracked is not None else 0,
                )
                continue
            runner_st = self.runner.get_stats(sid) if self.runner is not None else None
            use_runner_calls = runner_st is not None and runner_st.calls > 0

            merged = AiSeatStats(
                calls=runner_st.calls if use_runner_calls else (tracked.calls if tracked else 0),
                total_latency_ms=(
                    runner_st.total_latency_ms
                    if use_runner_calls
                    else (tracked.total_latency_ms if tracked else 0)
                ),
                bluff_attempts=tracked.bluff_attempts if tracked is not None else 0,
                bluff_successes=tracked.bluff_successes if tracked is not None else 0,
                challenge_attempts=tracked.challenge_attempts if tracked is not None else 0,
                challenge_hits=tracked.challenge_hits if tracked is not None else 0,
                mindgame_attempts=tracked.mindgame_attempts if tracked is not None else 0,
                mindgame_successes=tracked.mindgame_successes if tracked is not None else 0,
                declare_attempts=tracked.declare_attempts if tracked is not None else 0,
                declare_hits=tracked.declare_hits if tracked is not None else 0,
            )
            seat_merged_stats[idx] = merged
            cred_total_calls[ai_seat.credential_id] = (
                cred_total_calls.get(ai_seat.credential_id, 0) + max(1, merged.calls)
            )

        for idx, sid in enumerate(room.seats):
            player = game.players[idx]
            quarantine: dict[str, int] = {}
            for card in player.quarantine:
                key = card.virus.value
                quarantine[key] = quarantine.get(key, 0) + 1
            quarantine_count = len(player.quarantine)
            hand_count = len(player.hand)
            is_loser = idx == game.loser
            is_finisher = finisher_seat is not None and idx == finisher_seat and not is_loser
            merged = seat_merged_stats[idx]

            ai_seat = by_sid.get(sid)
            if ai_seat is None:
                human_dict = {
                    "seat": idx,
                    "kind": "human",
                    "ai_id": "",
                    "nickname": room.seat_names[idx],
                    "left_bot": idx in room.bots,
                    "loser": is_loser,
                    "finisher": is_finisher,
                    "finisher_victim": loser_name if is_finisher else "",
                    "hand_count": hand_count,
                    "quarantine_count": quarantine_count,
                    "quarantine": quarantine,
                    "bluff_attempts": merged.bluff_attempts,
                    "bluff_successes": merged.bluff_successes,
                    "challenge_attempts": merged.challenge_attempts,
                    "challenge_hits": merged.challenge_hits,
                    "mindgame_attempts": merged.mindgame_attempts,
                    "mindgame_successes": merged.mindgame_successes,
                    "declare_attempts": merged.declare_attempts,
                    "declare_hits": merged.declare_hits,
                    "awards": [],
                }
                player_stats_list.append(human_dict)
                continue

            stat_dict = merged.to_dict(idx, ai_seat)
            stat_dict["kind"] = "npc"
            stat_dict["left_bot"] = idx in room.bots
            stat_dict["loser"] = is_loser
            stat_dict["finisher"] = is_finisher
            stat_dict["finisher_victim"] = loser_name if is_finisher else ""
            stat_dict["hand_count"] = hand_count
            stat_dict["quarantine_count"] = quarantine_count
            stat_dict["quarantine"] = quarantine
            stat_dict["model_key"] = ai_seat.model_key
            stat_dict["icon_key"] = ai_seat.icon_key
            # 실제 성공 장면을 우선하고, 없으면 마지막 속마음임을 명시한다. 종료 응답에만 공개한다.
            highlight = tracker.highlights.get(idx) if tracker else None
            if not highlight and tracker and tracker.ai_reasons.get(idx):
                highlight = {"reason": tracker.ai_reasons[idx], "label": "마지막 속마음"}
            if highlight:
                stat_dict["highlight_reason"] = highlight["reason"]
                stat_dict["highlight_label"] = highlight["label"]
            player_stats_list.append(stat_dict)
            ai_stats_list.append(stat_dict)

            g_usage = self.usage.get_game_usage(ai_seat.credential_id, game_id)
            calls = merged.calls if merged.calls > 0 else g_usage.calls
            denom = max(1, cred_total_calls.get(ai_seat.credential_id, 1))
            weight = max(1, merged.calls) / denom if (g_usage.calls > 0 or merged.calls > 0) else 1.0
            in_tok = int(round(g_usage.input_tokens * weight)) if len(by_sid) > 1 else g_usage.input_tokens
            out_tok = int(round(g_usage.output_tokens * weight)) if len(by_sid) > 1 else g_usage.output_tokens

            owner_usage_items.setdefault(ai_seat.owner_sid, []).append(
                {
                    "ai_id": ai_seat.ai_id,
                    "seat": idx,
                    "npc_id": ai_seat.npc_id,
                    "npc_trait": ai_seat.npc.trait,
                    "nickname": ai_seat.nickname,
                    "model_label": ai_seat.model_label or ai_seat.model_key,
                    "calls": calls,
                    "input_tokens": in_tok,
                    "output_tokens": out_tok,
                    "total_tokens": in_tok + out_tok,
                    "avg_latency_ms": merged.avg_latency_ms,
                    "bluff_attempts": merged.bluff_attempts,
                    "bluff_successes": merged.bluff_successes,
                    "challenge_attempts": merged.challenge_attempts,
                    "challenge_hits": merged.challenge_hits,
                }
            )

        awards = compute_post_game_awards(player_stats_list)
        if room.last_result is not None:
            room.last_result["result_id"] = result_id
            room.last_result["player_stats"] = player_stats_list
            room.last_result["awards"] = awards
            room.last_result["ai_stats"] = ai_stats_list
            room.last_result["ai_awards"] = awards

        out: Outbox = []
        for owner_sid, items in owner_usage_items.items():
            for item in items:
                matched_stat = next(
                    (s for s in ai_stats_list if s.get("ai_id") == item["ai_id"]),
                    None,
                )
                item["awards"] = list(matched_stat.get("awards", [])) if matched_stat else []
            if owner_sid in self.lobby.sessions and self.lobby.sessions[owner_sid].connected:
                out.append(
                    (
                        owner_sid,
                        {
                            "type": "ai_usage",
                            "result_id": result_id,
                            "room_code": room.code,
                            "items": items,
                            "awards": awards,
                        },
                    )
                )

        self.usage.clear_game(game_id)

        # 게임 중 소유자가 나간 AI 좌석은 대기실 복귀 시 정리하고, 남은 좌석은 READY로 초기화
        remaining_seats: list[Any] = []
        for st in ai_seats:
            if st.owner_sid in room.members:
                st.status = AiSeatStatus.READY
                remaining_seats.append(st)
        self._room_ai_seats[room.code] = remaining_seats
        return out

    def on_session_expire(self, session: Session) -> None:
        for task in self._session_tasks.pop(session.id, set()):
            task.cancel()
        wallet = self._session_wallets.pop(session.id, None)
        if wallet is not None:
            try:
                auth = getattr(self.registry, "vertex_auth", None)
                if auth is not None:
                    for credential in self.credential_store.list(wallet):
                        if credential.provider == "vertex":
                            from .credentials import CredentialError
                            try:
                                auth.invalidate(self.credential_store.open_secret(wallet, credential.id))
                            except CredentialError:
                                # 손상된 개별 레코드 때문에 로그아웃 자체가 실패하지 않게 한다.
                                pass
            finally:
                wallet.close()

    # ---- 내부 탐색 헬퍼 ----

    def _find_ai_seat_in_room(self, room_code: str, ai_sid: str) -> Any | None:
        key = ai_sid if ai_sid.startswith("ai:") else f"ai:{ai_sid}"
        for st in self._room_ai_seats.get(room_code, []):
            if st.session_id == key:
                return st
        return None

    def _find_playing_room_and_seat(
        self,
        ai_sid: str,
    ) -> tuple[Room, int, Any] | None:
        if self.lobby is None:
            return None
        key = ai_sid if ai_sid.startswith("ai:") else f"ai:{ai_sid}"
        for room in self.lobby.rooms.values():
            if room.game is not None and key in room.seats:
                seat_idx = room.seats.index(key)
                ai_seat = self._find_ai_seat_in_room(room.code, key)
                if ai_seat is not None:
                    return room, seat_idx, ai_seat
        return None
