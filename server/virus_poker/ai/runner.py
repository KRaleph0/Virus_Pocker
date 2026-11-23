"""AI 참가자 비동기 실행 엔진 (AiRunner) 모듈.

설계 원칙 (명세 5.2 ~ 5.3, 6.2.4, 8):
- 로비(Lobby)에 직접 결합하지 않고 콜백(submit, provider_for, open_secret)을 주입받아 동작한다.
- 동일 (ai_sid, seq)의 중복 game_state(타 플레이어 재접속/연결 끊김 시 재전송)는 무시하고,
  더 큰 seq가 도착하면 진행 중인 이전 호출 태스크를 즉시 취소(cancel)한다.
- 작업 마감 시각은 `now + min(timer.seconds_left, deadline_s) - 3.0`으로 설정하여
  로비 tick()의 _auto_play와 동시 제출 경합이 일어나지 않게 한다.
- 정상 LLM 응답, FALLBACK 상태의 규칙 봇 응답, CHOOSE_EXPLOIT 모두 비동기 태스크로 분리하고,
  턴 시작 시점으로부터 최소 bot_delay_s(1.5초)가 지난 뒤에 submit 콜백을 호출한다.
- 추론 파라미터가 포함된 호출에서 추론 파라미터 비호환 400 오류(is_reasoning_param_error=True)가
  발생하면 즉시 추론 파라미터를 제거해 1회 자동 재시도하고, 그 재시도가 200 OK로 성공한 경우에만
  supports_reasoning=False를 캐싱하여 다음 턴부터는 즉시 일반 호출을 수행한다.
- 연속 3회 실패 또는 영구 전환 대상 오류(AUTH, 공급자 할당량 LIMIT, MODEL) 발생 시
  판 끝까지 규칙 봇(FALLBACK)으로 전환한다.
- 애플리케이션 자체의 호출 횟수 제한(분당·일별·판당)은 두지 않는다. 외부 요청 수와 토큰은
  판 종료 요약용으로 UsageTracker에 기록만 한다.
"""
from __future__ import annotations

import asyncio
from dataclasses import dataclass, field
from datetime import datetime, timezone
import inspect
import json
import logging
import os
from pathlib import Path
import random
import time
from typing import Any, Awaitable, Callable

from . import npc_bot
from .catalog import ModelCatalog, ModelSpec, load_catalog, synthesize_dynamic_model
from .errors import AiError, AiErrorKind
from .legal import LegalActions, legal_actions
from .levels import ReasoningLevel
from .npc_bot import NpcGameState
from .parse import ParseError, parse_action, render_emote_text
from .prompt import build_prompt
from .prompt_compact import build_compact_prompt
from .providers.base import Provider, ProviderRequest, ProviderResult
from .seat import AiPersona, AiSeat, AiSeatStatus
from .usage import UsageTracker

DEFAULT_BOT_DELAY_MIN_S = 3.0
DEFAULT_BOT_DELAY_MAX_S = 4.0
DEFAULT_BOT_DELAY_S = 3.5
DEFAULT_EXPLOIT_CHOICE_DELAY_S = 1.5
DEFAULT_DEADLINE_S = 45.0
SAFETY_MARGIN_S = 3.0
MAX_CONSECUTIVE_FAILURES = 3
MAX_EVENT_HISTORY = 60
# 남은 턴 시간이 매우 짧을 때에는 실패한 HTTP 요청을 즉시 재발급하지 않는다.
# 제한된 시간이면 이번 턴만 규칙 봇이 처리하고 다음 턴에서 다시 LLM을 시도한다.
MIN_TEMPORARY_RETRY_BUDGET_S = 12.0
_AI_LOG = logging.getLogger("virus_poker.ai.runner")


def _env_float(name: str, default: float) -> float:
    raw = os.getenv(name, "").strip()
    if not raw:
        return default
    try:
        val = float(raw)
        return val if val >= 0.0 else default
    except ValueError:
        return default


def compute_thinking_hint(
    view: dict[str, Any] | None,
    status: AiSeatStatus | str = AiSeatStatus.THINKING,
) -> dict[str, str]:
    """현재 게임 단계와 좌석 상태에 맞는 마이크로 행동 연출 힌트를 생성한다.

    대리 진행(FALLBACK) 상태에서도 말풍선에 시스템 문구를 띄우지 않고,
    일반 생각 중 상태와 동일하게 단계별 자연스러운 생각 힌트를 반환한다.
    """
    st_enum = status if isinstance(status, AiSeatStatus) else AiSeatStatus(str(status))
    if st_enum is AiSeatStatus.READY:
        return {
            "status": st_enum.value,
            "hint_code": "READY",
            "hint_text": "",
        }

    phase = str((view or {}).get("phase") or "PLAY").upper()
    transfer = (view or {}).get("transfer")
    if phase == "RESPOND":
        if isinstance(transfer, dict) and transfer.get("card") is not None:
            return {
                "status": st_enum.value,
                "hint_code": "PEEKED_PLOTTING",
                "hint_text": "카드를 몰래 확인하고 표정을 숨기는 중…",
            }
        return {
            "status": st_enum.value,
            "hint_code": "EVALUATING_CLAIM",
            "hint_text": "상대의 주장을 의심할지 고민 중…",
        }
    if phase == "CHOOSE_EXPLOIT":
        return {
            "status": st_enum.value,
            "hint_code": "CHOOSING_EXPLOIT",
            "hint_text": "남길 익스플로잇 카드를 고르는 중…",
        }
    return {
        "status": st_enum.value,
        "hint_code": "SCANNING_HAND",
        "hint_text": "손패를 스캔하며 타깃을 고르는 중…",
    }


@dataclass
class AiActionNotice:
    """AI 행동 제출 시 로비/소유자/관전자에게 함께 전달할 부가 알림 정보."""
    fallback_reason: str | None = None        # AI_FALLBACK 이벤트용 사유 코드 (AUTH/LIMIT/MODEL/TEMPORARY/OUTPUT)
    owner_notice: dict[str, Any] | None = None  # 소유자 전용 ai_notice 메시지
    permanent_bot: bool = False               # 판 끝까지 규칙 봇 전환 여부
    reasoning_changed: str | None = None      # 추론 미지원 폴백 시 변경된 표기 ("default")
    ai_reason: str | None = None              # 전체 공개 관전용 1문장 판단 근거
    preset_id: str | None = None              # 대사 프리셋 ID
    emote_text: str | None = None             # 렌더링된 대사 문자열
    latency_ms: int = 0                       # 응답 소요 시간 (ms)

    @property
    def kind(self) -> str | None:
        return self.fallback_reason

    @property
    def reason(self) -> str | None:
        return self.fallback_reason

    def to_dict(self) -> dict[str, Any]:
        return {
            "fallback_reason": self.fallback_reason,
            "owner_notice": self.owner_notice,
            "permanent_bot": self.permanent_bot,
            "reasoning_changed": self.reasoning_changed,
            "ai_reason": self.ai_reason,
            "preset_id": self.preset_id,
            "emote_text": self.emote_text,
            "latency_ms": self.latency_ms,
        }

    def __getitem__(self, key: str) -> Any:
        if key in ("reason", "kind"):
            return self.fallback_reason
        return self.to_dict()[key]

    def get(self, key: str, default: Any = None) -> Any:
        if key in ("reason", "kind"):
            return self.fallback_reason if self.fallback_reason is not None else default
        return self.to_dict().get(key, default)


@dataclass
class AiSeatStats:
    """판 종료 시 제공되는 좌석별 플레이 통계 (사람·NPC 공통)."""
    calls: int = 0
    total_latency_ms: int = 0
    bluff_attempts: int = 0
    bluff_successes: int = 0
    challenge_attempts: int = 0
    challenge_hits: int = 0
    mindgame_attempts: int = 0
    mindgame_successes: int = 0
    declare_attempts: int = 0
    declare_hits: int = 0
    awards: list[dict[str, str]] = field(default_factory=list)

    @property
    def avg_latency_ms(self) -> int:
        return int(self.total_latency_ms / self.calls) if self.calls > 0 else 0

    def to_dict(self, seat_idx: int, seat: AiSeat) -> dict[str, Any]:
        return {
            "seat": seat_idx,
            "ai_id": seat.ai_id,
            "nickname": seat.nickname,
            "npc_id": seat.npc_id,
            "npc_trait": seat.npc.trait,
            "model_label": seat.model_label or seat.model_key,
            "reasoning": "default" if not seat.supports_reasoning else seat.reasoning.value,
            "persona": seat.persona.value,
            "persona_label": seat.persona.label,
            "calls": self.calls,
            "avg_latency_ms": self.avg_latency_ms,
            "bluff_attempts": self.bluff_attempts,
            "bluff_successes": self.bluff_successes,
            "challenge_attempts": self.challenge_attempts,
            "challenge_hits": self.challenge_hits,
            "mindgame_attempts": self.mindgame_attempts,
            "mindgame_successes": self.mindgame_successes,
            "declare_attempts": self.declare_attempts,
            "declare_hits": self.declare_hits,
            "awards": list(self.awards),
        }


def compute_post_game_awards(seat_stats: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """판 종료 시 전 좌석(사람·NPC 동등) 통계를 비교해 5종 칭호 배지를 산출하고 각 항목의 awards에도 기록한다."""
    for entry in seat_stats:
        entry.setdefault("awards", [])

    awards_out: list[dict[str, Any]] = []
    if not seat_stats:
        return awards_out

    def _mg_pair(entry: dict[str, Any]) -> tuple[int, int, bool]:
        if "mindgame_attempts" in entry or "mindgame_successes" in entry:
            return int(entry.get("mindgame_successes", 0)), int(entry.get("mindgame_attempts", 0)), True
        return int(entry.get("bluff_successes", 0)), int(entry.get("bluff_attempts", 0)), False

    def _dec_pair(entry: dict[str, Any]) -> tuple[int, int, bool]:
        if "declare_attempts" in entry or "declare_hits" in entry:
            return int(entry.get("declare_hits", 0)), int(entry.get("declare_attempts", 0)), True
        return int(entry.get("challenge_hits", 0)), int(entry.get("challenge_attempts", 0)), False

    def _grant(entry: dict[str, Any], code: str, title: str, detail: str) -> None:
        badge = {"code": code, "title": title, "detail": detail}
        if not any(b.get("code") == code for b in entry["awards"]):
            entry["awards"].append(badge)
        awards_out.append(
            {
                "seat": entry.get("seat"),
                "kind": entry.get("kind") or ("npc" if entry.get("ai_id") else "human"),
                "ai_id": entry.get("ai_id") or "",
                "nickname": entry.get("nickname"),
                "code": code,
                "title": title,
                "detail": detail,
            }
        )

    # 1. 오늘의 사기꾼 (BEST_BLUFFER): 심리전(블러핑+역심리전) 성공 횟수 최다 (최소 1회 이상)
    bluff_candidates = [e for e in seat_stats if _mg_pair(e)[0] >= 1]
    if bluff_candidates:
        best_bluffer = max(
            bluff_candidates,
            key=lambda e: (
                _mg_pair(e)[0],
                _mg_pair(e)[0] / max(1, _mg_pair(e)[1]),
            ),
        )
        succ, att, uses_mg = _mg_pair(best_bluffer)
        label = "심리전 성공" if uses_mg else "블러핑 성공"
        _grant(best_bluffer, "BEST_BLUFFER", "오늘의 사기꾼", f"{label} {succ}/{max(succ, att)}회")

    # 2. 거짓말 탐지기 (SHARP_DETECTIVE): 판정(진짜+가짜 통합) 적중 횟수 최다 (최소 1회 이상)
    detective_candidates = [e for e in seat_stats if _dec_pair(e)[0] >= 1]
    if detective_candidates:
        best_detective = max(
            detective_candidates,
            key=lambda e: (
                _dec_pair(e)[0],
                _dec_pair(e)[0] / max(1, _dec_pair(e)[1]),
            ),
        )
        hits, att, uses_dec = _dec_pair(best_detective)
        label = "판정 적중" if uses_dec else "거짓말 간파"
        _grant(best_detective, "SHARP_DETECTIVE", "거짓말 탐지기", f"{label} {hits}/{max(hits, att)}회")

    # 3. 무결점 포커페이스 (POKER_FACE): 심리전 시도 2회 이상 & 성공률 100%
    for entry in seat_stats:
        succ, att, uses_mg = _mg_pair(entry)
        if att >= 2 and succ == att:
            label = "심리전" if uses_mg else "블러핑"
            _grant(entry, "POKER_FACE", "무결점 포커페이스", f"{label} {succ}전 전승")

    # 4. 철벽 방어 (IRON_DEFENSE): 판에서 격리된 카드가 1장 이상 나온 뒤, 패배하지 않고 격리소 0장 완주
    if any(int(e.get("quarantine_count", 0)) > 0 for e in seat_stats):
        for entry in seat_stats:
            if "quarantine_count" not in entry:
                continue
            if int(entry.get("quarantine_count", 0)) == 0 and not bool(entry.get("loser", False)):
                _grant(entry, "IRON_DEFENSE", "철벽 방어", "격리소 0장 무감염 생존")

    # 5. 결정타 (FINISHER): 정상 결판에서 패배자에게 마지막 치명 카드를 먹여 게임을 끝낸 참가자
    for entry in seat_stats:
        if bool(entry.get("finisher", False)) and not bool(entry.get("loser", False)):
            victim = str(entry.get("finisher_victim") or "").strip()
            detail = f"{victim} 탈락 마무리" if victim else "결정적 마무리 일격"
            _grant(entry, "FINISHER", "결정타", detail)

    return awards_out


@dataclass
class _SeatRuntimeState:
    seat: AiSeat
    model_spec: ModelSpec
    game_id: str = "default"
    npc_state: NpcGameState | None = None
    history: list[dict[str, Any]] = field(default_factory=list)
    seat_names: dict[int, str] = field(default_factory=dict)
    consecutive_failures: int = 0
    active_seq: int | None = None
    completed_seq: int | None = None
    latest_seen_seq: int = -1
    task: asyncio.Task[None] | None = None
    last_reason: str | None = None
    last_status_hint: dict[str, str] | None = None
    stats: AiSeatStats = field(default_factory=AiSeatStats)


class AiRunner:
    """AI 좌석의 메시지 수신, LLM 비동기 호출, 사용량 기록 및 규칙 봇 대체 실행기."""

    def __init__(
        self,
        submit: Callable[[str, int, dict[str, Any], AiActionNotice | None], Any],
        provider_for: Callable[[str], Provider],
        open_secret: Callable[..., str],
        usage: UsageTracker | None = None,
        catalog: ModelCatalog | None = None,
        clock: Callable[[], float] = time.time,
        sleep: Callable[[float], Awaitable[None]] = asyncio.sleep,
        rng: random.Random | None = None,
        bot_delay_s: float | None = None,
        bot_delay_min_s: float | None = None,
        bot_delay_max_s: float | None = None,
        exploit_choice_delay_s: float | None = None,
        deadline_s: float = DEFAULT_DEADLINE_S,
        safety_margin_s: float = SAFETY_MARGIN_S,
        on_status_change: Callable[[str, dict[str, Any]], Any] | None = None,
        limiter: UsageTracker | None = None,
        turn_log_path: str | Path | None = None,
    ) -> None:
        self._submit = submit
        self._provider_for = provider_for
        self._open_secret = open_secret
        resolved_usage = usage if usage is not None else limiter
        self._usage = resolved_usage if resolved_usage is not None else UsageTracker()
        self._catalog = catalog if catalog is not None else load_catalog()
        self._clock = clock
        self._sleep = sleep
        self._rng = rng if rng is not None else random.Random()
        if bot_delay_s is not None and bot_delay_min_s is None and bot_delay_max_s is None:
            fixed = max(0.0, float(bot_delay_s))
            self.bot_delay_min_s = fixed
            self.bot_delay_max_s = fixed
            self.bot_delay_s = fixed
            self.exploit_choice_delay_s = (
                max(0.0, float(exploit_choice_delay_s))
                if exploit_choice_delay_s is not None
                else min(fixed, DEFAULT_EXPLOIT_CHOICE_DELAY_S)
            )
        else:
            min_s = (
                max(0.0, float(bot_delay_min_s))
                if bot_delay_min_s is not None
                else _env_float("VP_BOT_DELAY_MIN_S", DEFAULT_BOT_DELAY_MIN_S)
            )
            max_s = (
                max(0.0, float(bot_delay_max_s))
                if bot_delay_max_s is not None
                else _env_float("VP_BOT_DELAY_MAX_S", DEFAULT_BOT_DELAY_MAX_S)
            )
            if max_s < min_s:
                max_s = min_s
            self.bot_delay_min_s = min_s
            self.bot_delay_max_s = max_s
            self.bot_delay_s = (min_s + max_s) * 0.5
            self.exploit_choice_delay_s = (
                max(0.0, float(exploit_choice_delay_s))
                if exploit_choice_delay_s is not None
                else _env_float("VP_EXPLOIT_DELAY_S", DEFAULT_EXPLOIT_CHOICE_DELAY_S)
            )
        self.deadline_s = float(deadline_s)
        self.safety_margin_s = float(safety_margin_s)
        self._on_status_change = on_status_change
        raw_log_path = str(turn_log_path).strip() if turn_log_path is not None else os.getenv("VP_AI_TURN_LOG", "").strip()
        self._turn_log_path: Path | None = Path(raw_log_path) if raw_log_path else None

        self._seats: dict[str, _SeatRuntimeState] = {}

    def _emit_status_hint(
        self,
        ai_sid: str,
        st: _SeatRuntimeState,
        view: dict[str, Any] | None,
        status_override: AiSeatStatus | None = None,
    ) -> dict[str, str]:
        hint = compute_thinking_hint(view, status_override or st.seat.status)
        st.last_status_hint = hint
        if self._on_status_change is not None:
            try:
                self._on_status_change(ai_sid, dict(hint))
            except Exception:
                pass
        return hint

    def _emit_idle_hint(
        self,
        ai_sid: str,
        st: _SeatRuntimeState,
    ) -> dict[str, str]:
        hint = {
            "status": st.seat.status.value,
            "hint_code": "READY",
            "hint_text": "",
        }
        st.last_status_hint = hint
        if self._on_status_change is not None:
            try:
                self._on_status_change(ai_sid, dict(hint))
            except Exception:
                pass
        return hint

    def register_seat(
        self,
        seat: AiSeat,
        game_id: str = "default",
        model_spec: ModelSpec | None = None,
        npc_state: NpcGameState | None = None,
    ) -> None:
        """AI 좌석을 러너에 등록한다."""
        ai_sid = seat.session_id if not seat.ai_id.startswith("ai:") else seat.ai_id
        if model_spec is None:
            model_spec = self._catalog.get(seat.model_key)
            if model_spec is None:
                # 동적 모델 키 합성 ("provider/model_id")
                if "/" in seat.model_key:
                    prov, mid = seat.model_key.split("/", 1)
                else:
                    prov, mid = "gemini", seat.model_key
                model_spec = synthesize_dynamic_model(
                    model_id=mid,
                    provider=prov if prov in ("openai", "anthropic", "gemini", "vertex") else "gemini",
                    display_name=seat.model_label or None,
                )
                model_spec.supports_reasoning = seat.supports_reasoning
                self._catalog.add(model_spec)

        if not seat.model_label:
            seat.model_label = model_spec.label
        seat.supports_reasoning = model_spec.supports_reasoning

        self._seats[ai_sid] = _SeatRuntimeState(
            seat=seat,
            model_spec=model_spec,
            game_id=game_id,
            npc_state=npc_state,
        )

    def get_npc_state(self, ai_sid: str) -> NpcGameState | None:
        key = ai_sid if ai_sid.startswith("ai:") else f"ai:{ai_sid}"
        st = self._seats.get(key)
        return st.npc_state if st is not None else None

    def get_seat(self, ai_sid: str) -> AiSeat | None:
        key = ai_sid if ai_sid.startswith("ai:") else f"ai:{ai_sid}"
        st = self._seats.get(key)
        return st.seat if st is not None else None

    def get_model_spec(self, ai_sid: str) -> ModelSpec | None:
        key = ai_sid if ai_sid.startswith("ai:") else f"ai:{ai_sid}"
        st = self._seats.get(key)
        return st.model_spec if st is not None else None

    def get_last_reason(self, ai_sid: str) -> str | None:
        key = ai_sid if ai_sid.startswith("ai:") else f"ai:{ai_sid}"
        st = self._seats.get(key)
        return st.last_reason if st is not None else None

    def get_status_hint(self, ai_sid: str) -> dict[str, str] | None:
        key = ai_sid if ai_sid.startswith("ai:") else f"ai:{ai_sid}"
        st = self._seats.get(key)
        return dict(st.last_status_hint) if st is not None and st.last_status_hint else None

    def get_stats(self, ai_sid: str) -> AiSeatStats | None:
        key = ai_sid if ai_sid.startswith("ai:") else f"ai:{ai_sid}"
        st = self._seats.get(key)
        return st.stats if st is not None else None

    def update_reasoning(self, ai_sid: str, reasoning: str | ReasoningLevel) -> ReasoningLevel:
        """좌석의 추론 수준을 변경한다. 진행 중인 호출에는 영향을 주지 않고 다음 호출부터 적용된다."""
        key = ai_sid if ai_sid.startswith("ai:") else f"ai:{ai_sid}"
        st = self._seats.get(key)
        if st is None:
            raise KeyError(f"등록되지 않은 AI 좌석입니다: {ai_sid}")
        level = reasoning if isinstance(reasoning, ReasoningLevel) else ReasoningLevel.from_str(reasoning)
        st.seat.reasoning = level
        return level

    def update_persona(self, ai_sid: str, persona: str | AiPersona) -> AiPersona:
        """좌석의 플레이스타일 페르소나를 변경한다. 다음 호출부터 적용된다."""
        key = ai_sid if ai_sid.startswith("ai:") else f"ai:{ai_sid}"
        st = self._seats.get(key)
        if st is None:
            raise KeyError(f"등록되지 않은 AI 좌석입니다: {ai_sid}")
        p_enum = persona if isinstance(persona, AiPersona) else AiPersona.from_str(persona)
        st.seat.persona = p_enum
        return p_enum


    def mark_owner_left(self, owner_sid: str) -> None:
        """게임 도중 소유자가 방을 나가면 해당 소유자의 AI 좌석을 판 끝까지 규칙 봇(FALLBACK)으로 전환한다."""
        for st in self._seats.values():
            if st.seat.owner_sid == owner_sid:
                st.seat.status = AiSeatStatus.FALLBACK

    def cancel_seat(self, ai_sid: str) -> None:
        """특정 AI 좌석의 진행 중 태스크를 즉시 취소한다."""
        key = ai_sid if ai_sid.startswith("ai:") else f"ai:{ai_sid}"
        st = self._seats.get(key)
        if st is not None and st.task is not None and not st.task.done():
            st.task.cancel()
            st.task = None
            st.active_seq = None

    def cancel_game(self, game_id: str | None = None) -> None:
        """방 종료 또는 게임 종료 시 진행 중인 AI 호출 태스크를 즉시 취소한다."""
        for st in self._seats.values():
            if game_id is None or st.game_id == game_id:
                if st.task is not None and not st.task.done():
                    st.task.cancel()
                st.task = None
                st.active_seq = None

    def feed(self, ai_sid: str, msg: dict[str, Any]) -> asyncio.Task[None] | None:
        """로비 Outbox에서 ai:<id>로 전달된 메시지(game_event, game_state)를 수신해 처리한다."""
        key = ai_sid if ai_sid.startswith("ai:") else f"ai:{ai_sid}"
        st = self._seats.get(key)
        if st is None or not isinstance(msg, dict):
            return None

        msg_type = msg.get("type")
        if msg_type == "game_event":
            st.history.append(msg)
            if len(st.history) > MAX_EVENT_HISTORY:
                st.history = st.history[-MAX_EVENT_HISTORY:]
            if st.npc_state is not None:
                ev_kind = str(msg.get("kind") or "")
                ev_data = msg.get("data") if isinstance(msg.get("data"), dict) else {}
                st.npc_state.on_event(ev_kind, ev_data)
            if msg.get("kind") == "GAME_OVER":
                self.cancel_seat(key)
            return None

        if msg_type != "game_state":
            return None

        view = msg.get("view")
        if not isinstance(view, dict):
            return None

        if st.npc_state is None:
            st.npc_state = NpcGameState(npc_id=st.seat.npc_id, seat=int(view.get("you", 0)))
        st.npc_state.ensure_targets(view, self._rng)

        seq = int(msg.get("seq", 0))
        seats_info = msg.get("seats")
        if isinstance(seats_info, list):
            for idx, s_item in enumerate(seats_info):
                if isinstance(s_item, dict) and s_item.get("nickname"):
                    st.seat_names[idx] = str(s_item["nickname"])

        # 더 큰 seq가 도착했으면 기존 진행 중이던 이전 턴 태스크를 취소
        if seq > st.latest_seen_seq:
            st.latest_seen_seq = seq
            if st.active_seq is not None and st.active_seq != seq:
                if st.task is not None and not st.task.done():
                    st.task.cancel()
                st.task = None
                st.active_seq = None

        if view.get("phase") == "GAME_OVER":
            self.cancel_seat(key)
            return None

        legal = legal_actions(view)
        if legal.is_empty:
            return None

        # 이미 처리 중이거나 제출을 완료한 동일 (ai_sid, seq)는 무시 (재접속/이탈 등으로 인한 중복 상태 전송 방어)
        if seq == st.active_seq or seq == st.completed_seq:
            if st.task is not None and not st.task.done():
                return st.task
            return None

        # 이전 태스크가 남아 있다면 취소
        if st.task is not None and not st.task.done():
            st.task.cancel()

        # 호출 시작 시점의 추론 수준 및 페르소나를 스냅샷으로 고정 (진행 중 변경은 다음 호출부터 반영)
        reasoning_snapshot = st.seat.reasoning
        persona_snapshot = st.seat.persona
        timer_info = msg.get("timer") if isinstance(msg.get("timer"), dict) else None

        st.active_seq = seq
        task = asyncio.create_task(
            self._execute_turn(
                ai_sid=key,
                st=st,
                seq=seq,
                view=view,
                timer_info=timer_info,
                legal=legal,
                reasoning_snapshot=reasoning_snapshot,
                persona_snapshot=persona_snapshot,
            )
        )
        st.task = task
        return task

    def _pick_target_delay_s(self, is_exploit_choice: bool) -> float:
        if is_exploit_choice:
            return self.exploit_choice_delay_s
        if self.bot_delay_max_s <= self.bot_delay_min_s:
            return self.bot_delay_min_s
        return self._rng.uniform(self.bot_delay_min_s, self.bot_delay_max_s)

    async def _ensure_min_delay(self, start_time: float, target_delay_s: float | None = None) -> None:
        target = self.bot_delay_s if target_delay_s is None else target_delay_s
        elapsed = self._clock() - start_time
        remaining = target - elapsed
        if remaining > 0.0:
            await self._sleep(remaining)

    def _record_turn_telemetry(
        self,
        *,
        st: _SeatRuntimeState,
        view: dict[str, Any],
        reasoning_snapshot: ReasoningLevel,
        outcome: str,
        start_time: float,
        target_delay_s: float,
        api_latency_ms: int | None = None,
        input_tokens: int = 0,
        output_tokens: int = 0,
        action: dict[str, Any] | None = None,
        preset_id: str | None = None,
        reason: str | None = None,
        error_kind: str | None = None,
        reasoning_changed: str | None = None,
    ) -> None:
        """비밀 값·원문 프롬프트 없이 AI 턴 지연·토큰·행동 통계를 JSONL 파일에 기록한다."""
        if self._turn_log_path is None:
            return
        try:
            self._turn_log_path.parent.mkdir(parents=True, exist_ok=True)
            total_ms = max(0, int((self._clock() - start_time) * 1000))
            rec: dict[str, Any] = {
                "ts": datetime.now(timezone.utc).astimezone().isoformat(timespec="milliseconds"),
                "game_id": st.game_id,
                "turn": view.get("turn"),
                "phase": view.get("phase"),
                "seat": view.get("you"),
                "npc_id": st.seat.npc_id,
                "nickname": st.seat.nickname,
                "model_id": st.model_spec.model_id,
                "reasoning": reasoning_snapshot.value if hasattr(reasoning_snapshot, "value") else str(reasoning_snapshot),
                "deepseek_override": os.getenv("VP_DEEPSEEK_REASONING", "").strip().lower() or None,
                "outcome": outcome,
                "error_kind": error_kind,
                "reasoning_changed": reasoning_changed,
                "api_latency_ms": api_latency_ms,
                "target_delay_ms": int(round(target_delay_s * 1000)),
                "total_turn_ms": total_ms,
                "input_tokens": int(input_tokens),
                "output_tokens": int(output_tokens),
                "action_type": action.get("type") if isinstance(action, dict) else None,
                "claim": action.get("claim") if isinstance(action, dict) else None,
                "preset_id": preset_id,
                "reason": reason,
            }
            with self._turn_log_path.open("a", encoding="utf-8") as fh:
                fh.write(json.dumps(rec, ensure_ascii=False) + "\n")
        except Exception:
            pass

    def _compute_deadline(self, start_time: float, timer_info: dict[str, Any] | None) -> float:
        seconds_left = self.deadline_s
        if isinstance(timer_info, dict) and timer_info.get("seconds_left") is not None:
            try:
                seconds_left = float(timer_info["seconds_left"])
            except (TypeError, ValueError):
                seconds_left = self.deadline_s
        window = min(seconds_left, self.deadline_s)
        return start_time + max(0.5, window - self.safety_margin_s)

    def _resolve_secret(self, seat: AiSeat) -> str:
        try:
            sig = inspect.signature(self._open_secret)
            params = [
                p for p in sig.parameters.values()
                if p.kind in (inspect.Parameter.POSITIONAL_ONLY, inspect.Parameter.POSITIONAL_OR_KEYWORD)
            ]
            has_varargs = any(p.kind == inspect.Parameter.VAR_POSITIONAL for p in sig.parameters.values())
            if len(params) >= 2 or has_varargs:
                secret = self._open_secret(seat.owner_wallet, seat.credential_id)
            elif len(params) == 1:
                secret = self._open_secret(seat.credential_id)
            else:
                secret = self._open_secret()
        except AiError:
            raise
        except Exception as exc:
            raise AiError(
                AiErrorKind.AUTH,
                "인증 정보를 복호화하거나 열 수 없습니다.",
            ) from exc

        if not isinstance(secret, str) or not secret.strip():
            raise AiError(AiErrorKind.AUTH, "유효한 인증 비밀 값이 없습니다.")
        return secret

    async def _deliver_submit(
        self,
        ai_sid: str,
        st: _SeatRuntimeState,
        seq: int,
        action: dict[str, Any],
        notice: AiActionNotice | None,
    ) -> None:
        # 제출 직전 순번이 바뀌었는지 최종 확인
        if st.active_seq != seq or st.latest_seen_seq != seq:
            return
        st.completed_seq = seq
        st.active_seq = None
        res = self._submit(ai_sid, seq, action, notice)
        if inspect.isawaitable(res):
            await res

    async def _execute_turn(
        self,
        ai_sid: str,
        st: _SeatRuntimeState,
        seq: int,
        view: dict[str, Any],
        timer_info: dict[str, Any] | None,
        legal: LegalActions,
        reasoning_snapshot: ReasoningLevel,
        persona_snapshot: AiPersona = AiPersona.BALANCED,
    ) -> None:
        start_time = self._clock()
        deadline = self._compute_deadline(start_time, timer_info)
        is_choose_exploit_only = (
            bool(legal.choose_exploit)
            and legal.play is None
            and legal.respond is None
            and legal.pass_card is None
        )
        target_delay_s = self._pick_target_delay_s(is_choose_exploit_only)

        try:
            # 1. CHOOSE_EXPLOIT 등 LLM 비호출 단계 또는 이미 영구 FALLBACK 상태인 경우
            if is_choose_exploit_only or st.seat.status is AiSeatStatus.FALLBACK:
                was_fallback = st.seat.status is AiSeatStatus.FALLBACK
                if not was_fallback:
                    st.seat.status = AiSeatStatus.THINKING
                # 지터 대기 구간 전체에 고민 애니메이션이 유지되도록 THINKING 힌트를 송신한다.
                self._emit_status_hint(ai_sid, st, view, status_override=AiSeatStatus.THINKING)
                action = npc_bot.decide(
                    view,
                    self._rng,
                    npc_id=st.seat.npc_id,
                    state=st.npc_state,
                    include_emote=not is_choose_exploit_only,
                )
                preset_id = action.pop("preset_id", None)
                notice: AiActionNotice | None = None
                if preset_id:
                    names_list = self._seat_names_list(st, view)
                    emote_text = render_emote_text(
                        preset_id=preset_id,
                        claim=action.get("claim") if isinstance(action.get("claim"), str) else None,
                        target=action.get("target") if isinstance(action.get("target"), int) else None,
                        seat_names=names_list,
                        persona=persona_snapshot,
                        npc_id=st.seat.npc_id,
                    )
                    notice = AiActionNotice(preset_id=preset_id, emote_text=emote_text)
                await self._ensure_min_delay(start_time, target_delay_s)
                if not was_fallback and st.seat.status is AiSeatStatus.THINKING:
                    st.seat.status = AiSeatStatus.READY
                self._record_turn_telemetry(
                    st=st,
                    view=view,
                    reasoning_snapshot=reasoning_snapshot,
                    outcome="exploit_choice" if is_choose_exploit_only else "fallback_permanent",
                    start_time=start_time,
                    target_delay_s=target_delay_s,
                    action=action,
                    preset_id=preset_id,
                )
                self._emit_idle_hint(ai_sid, st)
                await self._deliver_submit(ai_sid, st, seq, action, notice)
                return

            # 2. 정상 LLM 호출 진행
            action, notice, call_meta = await self._call_llm_and_parse(
                ai_sid=ai_sid,
                st=st,
                view=view,
                legal=legal,
                reasoning_snapshot=reasoning_snapshot,
                persona_snapshot=persona_snapshot,
                start_time=start_time,
                deadline=deadline,
            )
            st.consecutive_failures = 0
            st.last_reason = notice.ai_reason

            # 최소 지연(지터) 대기 중에도 클라이언트가 고민 상태를 유지하도록
            # READY 전환과 AI_STATUS(READY) 방출은 대기 완료 후 제출 직전에 수행한다.
            await self._ensure_min_delay(start_time, target_delay_s)
            st.seat.status = AiSeatStatus.READY
            self._emit_status_hint(ai_sid, st, view)
            self._record_turn_telemetry(
                st=st,
                view=view,
                reasoning_snapshot=reasoning_snapshot,
                outcome="reasoning_fallback_ok" if notice.reasoning_changed else "llm_ok",
                start_time=start_time,
                target_delay_s=target_delay_s,
                api_latency_ms=notice.latency_ms,
                input_tokens=call_meta.get("input_tokens", 0),
                output_tokens=call_meta.get("output_tokens", 0),
                action=action,
                preset_id=notice.preset_id,
                reason=notice.ai_reason,
                reasoning_changed=notice.reasoning_changed,
            )
            await self._deliver_submit(ai_sid, st, seq, action, notice)

        except asyncio.CancelledError:
            if st.seat.status is AiSeatStatus.THINKING:
                st.seat.status = AiSeatStatus.READY
            raise
        except AiError as err:
            await self._handle_failure(
                ai_sid=ai_sid,
                st=st,
                seq=seq,
                view=view,
                start_time=start_time,
                err=err,
                target_delay_s=target_delay_s,
                reasoning_snapshot=reasoning_snapshot,
            )
        except Exception:
            err = AiError(AiErrorKind.TEMPORARY, "일시적인 내부 오류가 발생했습니다.")
            await self._handle_failure(
                ai_sid=ai_sid,
                st=st,
                seq=seq,
                view=view,
                start_time=start_time,
                err=err,
                target_delay_s=target_delay_s,
                reasoning_snapshot=reasoning_snapshot,
            )

    def _begin_call(
        self,
        st: _SeatRuntimeState,
        ai_sid: str = "",
        view: dict[str, Any] | None = None,
    ) -> None:
        """외부 API 요청 직전에 THINKING 상태를 알리고 요청 1건을 사용량에 기록한다 (제한 없음)."""
        if st.seat.status is not AiSeatStatus.THINKING:
            st.seat.status = AiSeatStatus.THINKING
            if ai_sid:
                self._emit_status_hint(ai_sid, st, view)
        self._usage.record_call(st.seat.credential_id, st.game_id)

    def _seat_names_list(self, st: _SeatRuntimeState, view: dict[str, Any]) -> list[str]:
        players = view.get("players")
        n = len(players) if isinstance(players, list) else (max(st.seat_names.keys(), default=-1) + 1)
        return [st.seat_names.get(i, f"{i}번") for i in range(max(0, n))]

    async def _call_llm_and_parse(
        self,
        ai_sid: str,
        st: _SeatRuntimeState,
        view: dict[str, Any],
        legal: LegalActions,
        reasoning_snapshot: ReasoningLevel,
        persona_snapshot: AiPersona,
        start_time: float,
        deadline: float,
    ) -> tuple[dict[str, Any], AiActionNotice, dict[str, int]]:
        reasoning_str = (
            reasoning_snapshot.value
            if hasattr(reasoning_snapshot, "value")
            else str(reasoning_snapshot)
        )
        _AI_LOG.info(
            "AI request start model=%s reasoning=%s ai_id=%s nickname=%s game_id=%s",
            st.model_spec.model_id,
            reasoning_str,
            st.seat.ai_id,
            st.seat.nickname,
            st.game_id,
        )
        self._begin_call(st, ai_sid=ai_sid, view=view)

        secret = self._resolve_secret(st.seat)
        try:
            provider = self._provider_for(st.model_spec.key)
        except Exception:
            provider = self._provider_for(st.model_spec.endpoint)
        names_list = self._seat_names_list(st, view)
        # Prompt mode can be rolled back without code changes. Medium reasoning remains unchanged.
        prompt_mode = os.getenv("VP_AI_PROMPT_MODE", "compact").strip().lower()
        if prompt_mode == "legacy":
            prompt_parts = build_prompt(
                view,
                st.history,
                names_list,
                persona=persona_snapshot,
                npc_id=st.seat.npc_id,
                npc_state=st.npc_state,
            )
        else:
            prompt_mode = "compact"
            prompt_parts = build_compact_prompt(
                view,
                st.history,
                names_list,
                persona=persona_snapshot,
                npc_id=st.seat.npc_id,
                npc_state=st.npc_state,
            )
        # Only lengths are logged; never record prompts, keys or model responses.
        _AI_LOG.info(
            "AI prompt model=%s mode=%s system_chars=%d user_chars=%d",
            st.model_spec.model_id, prompt_mode,
            len(prompt_parts.system), len(prompt_parts.user),
        )

        use_reasoning = bool(st.model_spec.supports_reasoning and st.seat.supports_reasoning)
        req_reasoning: ReasoningLevel | str = reasoning_snapshot if use_reasoning else "none"
        reasoning_changed: str | None = None

        result = await self._invoke_with_fallback_and_retry(
            provider=provider,
            st=st,
            system=prompt_parts.system,
            user=prompt_parts.user,
            req_reasoning=req_reasoning,
            reasoning_snapshot=reasoning_snapshot,
            secret=secret,
            deadline=deadline,
            ai_sid=ai_sid,
            view=view,
        )
        if use_reasoning and not st.model_spec.supports_reasoning:
            reasoning_changed = "default"

        self._usage.record_tokens(
            credential_id=st.seat.credential_id,
            game_id=st.game_id,
            input_tokens=result.input_tokens,
            output_tokens=result.output_tokens,
        )

        try:
            parsed = parse_action(result.text, legal, names_list, persona=persona_snapshot, npc_id=st.seat.npc_id)
        except ParseError as exc:
            raise AiError(AiErrorKind.OUTPUT, f"AI 응답 형식이 올바르지 않습니다: {exc}") from exc

        # 부가 필드(reason, preset_id, talk_text) 분리 및 순수 게임 행동 메시지 구성
        ai_reason = parsed.pop("reason", None)
        preset_id = parsed.pop("preset_id", None)
        emote_text = parsed.pop("talk_text", None) or parsed.pop("emote_text", None)

        elapsed_ms = max(0, int((self._clock() - start_time) * 1000))
        st.stats.calls += 1
        st.stats.total_latency_ms += elapsed_ms
        _AI_LOG.info(
            "AI request success model=%s reasoning=%s latency_ms=%d input_tokens=%d output_tokens=%d",
            st.model_spec.model_id,
            reasoning_str,
            elapsed_ms,
            result.input_tokens,
            result.output_tokens,
        )

        notice = AiActionNotice(
            reasoning_changed=reasoning_changed,
            ai_reason=ai_reason,
            preset_id=preset_id,
            emote_text=emote_text,
            latency_ms=elapsed_ms,
        )
        return parsed, notice, {
            "input_tokens": result.input_tokens,
            "output_tokens": result.output_tokens,
        }

    async def _invoke_once(
        self,
        provider: Provider,
        model_spec: ModelSpec,
        reasoning: ReasoningLevel | str,
        system: str,
        user: str,
        secret: str,
        timeout_s: float,
    ) -> ProviderResult:
        req = ProviderRequest(
            model=model_spec,
            reasoning=reasoning,
            system=system,
            user=user,
            timeout_s=timeout_s,
        )
        try:
            return await asyncio.wait_for(
                provider.complete(req, secret),
                timeout=max(0.05, timeout_s),
            )
        except asyncio.TimeoutError as exc:
            _AI_LOG.warning(
                "AI provider timeout model=%s timeout_s=%.1f",
                model_spec.model_id, timeout_s,
            )
            raise AiError(AiErrorKind.TEMPORARY, "AI 응답 시간이 초과되었습니다.") from exc

    async def _invoke_with_fallback_and_retry(
        self,
        provider: Provider,
        st: _SeatRuntimeState,
        system: str,
        user: str,
        req_reasoning: ReasoningLevel | str,
        reasoning_snapshot: ReasoningLevel,
        secret: str,
        deadline: float,
        ai_sid: str = "",
        view: dict[str, Any] | None = None,
    ) -> ProviderResult:
        model_timeout = float(st.model_spec.timeout_s.get(reasoning_snapshot.value, 30))
        remaining = max(0.1, deadline - self._clock())
        timeout_s = min(model_timeout, remaining)

        try:
            return await self._invoke_once(
                provider=provider,
                model_spec=st.model_spec,
                reasoning=req_reasoning,
                system=system,
                user=user,
                secret=secret,
                timeout_s=timeout_s,
            )
        except AiError as err:
            # 1) 추론 파라미터 비호환 400 오류 시: 추론 파라미터를 제거해 1회 자동 재시도 후 성공 시에만 캐싱
            if req_reasoning != "none" and err.is_reasoning_param_error:
                if self._clock() >= deadline:
                    raise
                self._begin_call(st, ai_sid=ai_sid, view=view)
                rem2 = max(0.1, deadline - self._clock())
                fallback_result = await self._invoke_once(
                    provider=provider,
                    model_spec=st.model_spec,
                    reasoning="none",
                    system=system,
                    user=user,
                    secret=secret,
                    timeout_s=min(model_timeout, rem2),
                )
                # 200 OK로 성공한 경우에만 supports_reasoning = False 런타임 캐싱
                st.model_spec.supports_reasoning = False
                st.seat.supports_reasoning = False
                return fallback_result

            # 2) TEMPORARY의 자동 재시도는 턴 예산이 충분할 때에만 수행한다.
            # 35초 타임아웃 뒤 7초만 남은 상황에서 재시도하면 실패 호출과 비용만 늘어난다.
            if err.policy.retry_allowed and self._clock() + MIN_TEMPORARY_RETRY_BUDGET_S < deadline:
                self._begin_call(st, ai_sid=ai_sid, view=view)
                rem2 = max(0.1, deadline - self._clock())
                return await self._invoke_once(
                    provider=provider,
                    model_spec=st.model_spec,
                    reasoning=req_reasoning,
                    system=system,
                    user=user,
                    secret=secret,
                    timeout_s=min(model_timeout, rem2),
                )
            raise

    async def _handle_failure(
        self,
        ai_sid: str,
        st: _SeatRuntimeState,
        seq: int,
        view: dict[str, Any],
        start_time: float,
        err: AiError,
        target_delay_s: float | None = None,
        reasoning_snapshot: ReasoningLevel = ReasoningLevel.LOW,
    ) -> None:
        st.consecutive_failures += 1
        permanent = err.policy.permanent_bot or (
            st.consecutive_failures >= MAX_CONSECUTIVE_FAILURES
        )
        notify_owner = err.policy.notify_owner or permanent

        elapsed_ms = max(0, int((self._clock() - start_time) * 1000))
        # 비밀 키·프롬프트·응답 내용은 기록하지 않고, 분류와 모델 ID만 남긴다.
        _AI_LOG.warning(
            "AI turn failed model=%s kind=%s consecutive_failures=%d permanent_bot=%s elapsed_ms=%d fallback=rule_bot",
            st.model_spec.model_id,
            err.kind.value,
            st.consecutive_failures,
            permanent,
            elapsed_ms,
        )

        # 실패 폴백 대기 중에도 고민 상태가 끊기지 않게 유지하고,
        # 최종 상태(FALLBACK/READY)는 대기 완료 후 제출 직전에 반영한다.
        if st.seat.status is not AiSeatStatus.THINKING:
            self._emit_status_hint(ai_sid, st, view, status_override=AiSeatStatus.THINKING)

        owner_notice: dict[str, Any] | None = None
        if notify_owner:
            owner_notice = {
                "type": "ai_notice",
                "ai_id": st.seat.ai_id,
                "kind": err.kind.value,
                "message": err.user_message,
            }

        fallback_action = npc_bot.decide(
            view,
            self._rng,
            npc_id=st.seat.npc_id,
            state=st.npc_state,
            include_emote=True,
        )
        preset_id = fallback_action.pop("preset_id", None)
        emote_text: str | None = None
        if preset_id:
            names_list = self._seat_names_list(st, view)
            emote_text = render_emote_text(
                preset_id=preset_id,
                claim=fallback_action.get("claim") if isinstance(fallback_action.get("claim"), str) else None,
                target=fallback_action.get("target") if isinstance(fallback_action.get("target"), int) else None,
                seat_names=names_list,
                persona=st.seat.persona,
                npc_id=st.seat.npc_id,
            )

        notice = AiActionNotice(
            fallback_reason=err.kind.value,
            owner_notice=owner_notice,
            permanent_bot=permanent,
            preset_id=preset_id,
            emote_text=emote_text,
        )

        effective_delay = self.bot_delay_s if target_delay_s is None else target_delay_s
        await self._ensure_min_delay(start_time, effective_delay)
        if permanent:
            st.seat.status = AiSeatStatus.FALLBACK
        else:
            st.seat.status = AiSeatStatus.READY
        self._record_turn_telemetry(
            st=st,
            view=view,
            reasoning_snapshot=reasoning_snapshot,
            outcome="fallback_error_permanent" if permanent else "fallback_error_turn",
            start_time=start_time,
            target_delay_s=effective_delay,
            api_latency_ms=elapsed_ms,
            action=fallback_action,
            preset_id=preset_id,
            error_kind=err.kind.value,
        )
        self._emit_idle_hint(ai_sid, st)
        await self._deliver_submit(ai_sid, st, seq, fallback_action, notice)

