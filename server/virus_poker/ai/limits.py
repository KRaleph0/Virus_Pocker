"""AI 사용 한도(RPM, RPD, 판당 한도) 관리, 선차감 영속화 및 대기 시간 추정 모듈."""
from __future__ import annotations

import asyncio
from dataclasses import dataclass, field
import json
import math
import os
from pathlib import Path
import time
from typing import Any, Awaitable, Callable

MINUTE_WINDOW_S = 60.0
DAY_WINDOW_S = 86400.0
MIN_TURN_INTERVAL_S = 1.5  # 최소 표시 간격(BOT_DELAY_S)


@dataclass(frozen=True)
class LimitPreset:
    """공급자별 기본 사용 한도 프리셋."""
    key: str
    provider: str
    label: str
    rpm: int
    rpd: int
    per_game: int
    reset_utc_hour: int = 0
    description: str = ""

    def to_dict(self) -> dict[str, Any]:
        return {
            "key": self.key,
            "provider": self.provider,
            "label": self.label,
            "rpm": self.rpm,
            "rpd": self.rpd,
            "per_game": self.per_game,
            "reset_utc_hour": self.reset_utc_hour,
            "description": self.description,
        }


@dataclass(frozen=True)
class LimitConfig:
    """개별 인증 정보에 적용되는 사용 한도 설정."""
    preset: str = "custom"
    rpm: int = 10
    rpd: int = 250
    per_game: int = 40
    reset_utc_hour: int = 0

    def to_dict(self) -> dict[str, Any]:
        return {
            "preset": self.preset,
            "rpm": self.rpm,
            "rpd": self.rpd,
            "per_game": self.per_game,
            "reset_utc_hour": self.reset_utc_hour,
        }


@dataclass(frozen=True)
class Allowed:
    """호출 허용 결과."""
    waited_s: float = 0.0
    allowed: bool = True


@dataclass(frozen=True)
class LimitReached:
    """한도 도달로 인한 호출 거부 결과."""
    kind: str  # "rpm" | "rpd" | "per_game"
    reset_at: float | None = None
    message: str = ""
    allowed: bool = False


@dataclass
class GameUsageSummary:
    """판 단위 호출 수 및 입출력 토큰 집계."""
    calls: int = 0
    input_tokens: int = 0
    output_tokens: int = 0

    @property
    def total_tokens(self) -> int:
        return self.input_tokens + self.output_tokens

    def to_dict(self) -> dict[str, int]:
        return {
            "calls": self.calls,
            "input_tokens": self.input_tokens,
            "output_tokens": self.output_tokens,
            "total_tokens": self.total_tokens,
        }


@dataclass
class _CredentialUsageState:
    """인증 정보별 실시간·일일 누적 상태."""
    day_index: int = 0
    reset_utc_hour: int = 0
    daily_calls: int = 0
    daily_input_tokens: int = 0
    daily_output_tokens: int = 0
    minute_timestamps: list[float] = field(default_factory=list)


def load_presets(path: Path | str | None = None) -> dict[str, LimitPreset]:
    """presets.json에서 프리셋 목록을 로드한다."""
    if path is None:
        path = Path(__file__).with_name("presets.json")
    path = Path(path)
    raw = json.loads(path.read_text(encoding="utf-8"))
    items = raw.get("presets", []) if isinstance(raw, dict) else []
    result: dict[str, LimitPreset] = {}
    for item in items:
        if not isinstance(item, dict):
            continue
        preset = LimitPreset(
            key=str(item["key"]),
            provider=str(item.get("provider", "all")),
            label=str(item["label"]),
            rpm=int(item["rpm"]),
            rpd=int(item["rpd"]),
            per_game=int(item["per_game"]),
            reset_utc_hour=int(item.get("reset_utc_hour", 0)) % 24,
            description=str(item.get("description", "")),
        )
        result[preset.key] = preset
    return result


DEFAULT_PROVIDER_PRESET = {
    "gemini": "gemini_free",
    "openai": "openai_default",
    "anthropic": "anthropic_default",
    "vertex": "custom",
}


def resolve_limits(
    limits_dict: dict[str, Any] | LimitConfig | None,
    provider: str = "gemini",
    presets: dict[str, LimitPreset] | None = None,
) -> LimitConfig:
    """사용자 입력 dict 또는 프리셋 키를 검증된 LimitConfig로 변환한다."""
    if isinstance(limits_dict, LimitConfig):
        return limits_dict
    if presets is None:
        presets = load_presets()

    raw = limits_dict if isinstance(limits_dict, dict) else {}
    default_key = DEFAULT_PROVIDER_PRESET.get(provider, "custom")
    preset_key = str(raw.get("preset") or default_key)
    base = presets.get(preset_key) or presets.get(default_key) or LimitPreset(
        key="custom",
        provider="all",
        label="직접 설정",
        rpm=15,
        rpd=300,
        per_game=50,
        reset_utc_hour=0,
    )

    rpm = int(raw["rpm"]) if "rpm" in raw and raw["rpm"] is not None else base.rpm
    rpd = int(raw["rpd"]) if "rpd" in raw and raw["rpd"] is not None else base.rpd
    per_game = (
        int(raw["per_game"])
        if "per_game" in raw and raw["per_game"] is not None
        else base.per_game
    )
    reset_utc_hour = (
        int(raw["reset_utc_hour"]) % 24
        if "reset_utc_hour" in raw and raw["reset_utc_hour"] is not None
        else base.reset_utc_hour
    )

    if rpm <= 0 or rpd <= 0 or per_game <= 0:
        raise ValueError("호출 한도(rpm, rpd, per_game)는 모두 1 이상의 정수여야 합니다.")

    return LimitConfig(
        preset=preset_key,
        rpm=rpm,
        rpd=rpd,
        per_game=per_game,
        reset_utc_hour=reset_utc_hour,
    )


def compute_day_bucket(now: float, reset_utc_hour: int) -> tuple[int, float]:
    """주어진 시각(now)과 일일 초기화 시각(UTC 시)에 해당하는 (day_index, next_reset_at)을 반환한다."""
    hour_offset_s = (reset_utc_hour % 24) * 3600.0
    shifted = now - hour_offset_s
    day_index = int(math.floor(shifted / DAY_WINDOW_S))
    next_reset_at = (day_index + 1) * DAY_WINDOW_S + hour_offset_s
    return day_index, next_reset_at


def estimate_wait(rpm: int, ai_count: int) -> float:
    """동일 인증 정보를 공유하는 AI 좌석 수와 분당 한도(RPM)로 1수당 예상 최대 대기 시간(초)을 계산한다."""
    if ai_count <= 0 or rpm <= 0:
        return 0.0
    min_interval = MINUTE_WINDOW_S / float(rpm)
    # 1명일 때도 RPM이 매우 낮으면(예: 5 RPM -> 12초 간격) 연속 호출(우회 2단계 등)에서 대기 발생 가능
    # 여러 AI가 같은 키를 공유하면 AI 비율에 비례해 체감 대기 시간 증가
    base_wait = max(0.0, min_interval - MIN_TURN_INTERVAL_S)
    if ai_count == 1:
        return round(base_wait * 0.5, 1)
    scale = min(float(ai_count), 6.0) / 3.0
    return round(base_wait * scale, 1)


class UsageLimiter:
    """인증 정보별 분당·하루·판 한도 제어 및 일일 사용량 즉시 영속화 관리기."""

    def __init__(
        self,
        storage_path: Path | str | None = None,
        clock: Callable[[], float] = time.time,
        sleep: Callable[[float], Awaitable[None]] = asyncio.sleep,
        presets: dict[str, LimitPreset] | None = None,
    ) -> None:
        if storage_path is None:
            storage_path = Path(__file__).resolve().parents[2] / "data" / "ai_usage.json"
        self.storage_path: Path = Path(storage_path)
        self._clock = clock
        self._sleep = sleep
        self._presets = presets if presets is not None else load_presets()

        self._configs: dict[str, LimitConfig] = {}
        self._states: dict[str, _CredentialUsageState] = {}
        self._game_usage: dict[tuple[str, str], GameUsageSummary] = {}
        self._locks: dict[str, asyncio.Lock] = {}
        self._load()

    def _get_lock(self, credential_id: str) -> asyncio.Lock:
        lock = self._locks.get(credential_id)
        if lock is None:
            lock = asyncio.Lock()
            self._locks[credential_id] = lock
        return lock

    def _load(self) -> None:
        if not self.storage_path.exists():
            return
        try:
            raw = json.loads(self.storage_path.read_text(encoding="utf-8"))
        except Exception:
            return
        creds_raw = raw.get("credentials", {}) if isinstance(raw, dict) else {}
        if not isinstance(creds_raw, dict):
            return
        for cid, cdata in creds_raw.items():
            if not isinstance(cdata, dict):
                continue
            self._states[cid] = _CredentialUsageState(
                day_index=int(cdata.get("day_index", 0)),
                reset_utc_hour=int(cdata.get("reset_utc_hour", 0)) % 24,
                daily_calls=int(cdata.get("daily_calls", 0)),
                daily_input_tokens=int(cdata.get("daily_input_tokens", 0)),
                daily_output_tokens=int(cdata.get("daily_output_tokens", 0)),
                minute_timestamps=[],
            )

    def _save(self) -> None:
        self.storage_path.parent.mkdir(parents=True, exist_ok=True)
        out: dict[str, Any] = {}
        for cid, st in self._states.items():
            out[cid] = {
                "day_index": st.day_index,
                "reset_utc_hour": st.reset_utc_hour,
                "daily_calls": st.daily_calls,
                "daily_input_tokens": st.daily_input_tokens,
                "daily_output_tokens": st.daily_output_tokens,
            }
        payload = json.dumps({"version": 1, "credentials": out}, ensure_ascii=False, indent=2)
        tmp_path = self.storage_path.with_suffix(self.storage_path.suffix + ".tmp")
        tmp_path.write_text(payload, encoding="utf-8")
        os.replace(tmp_path, self.storage_path)

    def set_limits(
        self,
        credential_id: str,
        limits: LimitConfig | dict[str, Any] | None,
        provider: str = "gemini",
    ) -> LimitConfig:
        """해당 인증 정보의 한도 설정을 등록·갱신한다."""
        cfg = resolve_limits(limits, provider=provider, presets=self._presets)
        self._configs[credential_id] = cfg
        return cfg

    def get_limits(self, credential_id: str) -> LimitConfig:
        cfg = self._configs.get(credential_id)
        if cfg is None:
            cfg = resolve_limits(None, presets=self._presets)
            self._configs[credential_id] = cfg
        return cfg

    def _ensure_state(self, credential_id: str, now: float, cfg: LimitConfig) -> tuple[_CredentialUsageState, float]:
        day_idx, next_reset_at = compute_day_bucket(now, cfg.reset_utc_hour)
        st = self._states.get(credential_id)
        if st is None:
            st = _CredentialUsageState(
                day_index=day_idx,
                reset_utc_hour=cfg.reset_utc_hour,
                daily_calls=0,
                daily_input_tokens=0,
                daily_output_tokens=0,
                minute_timestamps=[],
            )
            self._states[credential_id] = st
        elif st.day_index != day_idx or st.reset_utc_hour != cfg.reset_utc_hour:
            # 초기화 시각이 지났거나 기준 시각이 변경된 경우 일일 집계 초기화
            st.day_index = day_idx
            st.reset_utc_hour = cfg.reset_utc_hour
            st.daily_calls = 0
            st.daily_input_tokens = 0
            st.daily_output_tokens = 0
            self._save()
        return st, next_reset_at

    async def acquire(
        self,
        credential_id: str,
        game_id: str | None,
        deadline: float,
        limits: LimitConfig | dict[str, Any] | None = None,
    ) -> Allowed | LimitReached:
        """호출 권한을 요청한다.
        
        - 하루 한도(rpd) 또는 판 한도(per_game) 도달 시 즉시 LimitReached 반환.
        - 분당 한도(rpm) 도달 시 deadline 이내라면 필요한 시간만큼 대기 후 허용하고,
          대기 완료 예정 시각이 deadline을 넘으면 즉시 LimitReached(kind='rpm') 반환.
        - 허용 시 즉시 호출 수를 +1 선차감(Pre-increment)하고 파일에 영속화한다.
        """
        if limits is not None:
            cfg = self.set_limits(credential_id, limits)
        else:
            cfg = self.get_limits(credential_id)

        lock = self._get_lock(credential_id)
        async with lock:
            now = self._clock()
            st, next_reset_at = self._ensure_state(credential_id, now, cfg)

            # 1. 하루 한도 검사
            if st.daily_calls >= cfg.rpd:
                return LimitReached(
                    kind="rpd",
                    reset_at=next_reset_at,
                    message="하루 최대 호출 한도에 도달했습니다.",
                )

            # 2. 한 판 한도 검사 (게임 외부의 연결 확인/모델 단건 검증은 game_id=None으로 제외)
            if game_id is not None:
                g_usage = self._game_usage.get((credential_id, game_id))
                if g_usage is not None and g_usage.calls >= cfg.per_game:
                    return LimitReached(
                        kind="per_game",
                        reset_at=None,
                        message="이번 판 최대 호출 한도에 도달했습니다.",
                    )

            # 3. 분당 한도(슬라이딩 윈도 60초) 검사 및 대기
            cutoff = now - MINUTE_WINDOW_S
            st.minute_timestamps = [t for t in st.minute_timestamps if t > cutoff]

            waited_s = 0.0
            if len(st.minute_timestamps) >= cfg.rpm:
                oldest = st.minute_timestamps[0]
                wake_at = oldest + MINUTE_WINDOW_S
                wait_needed = max(0.0, wake_at - now)
                if now + wait_needed > deadline:
                    return LimitReached(
                        kind="rpm",
                        reset_at=wake_at,
                        message="분당 호출 한도 대기 시간이 턴 제한 시간을 초과합니다.",
                    )
                if wait_needed > 0.0:
                    await self._sleep(wait_needed)
                    waited_s = wait_needed
                    now = max(self._clock(), wake_at)

                # 대기 후 일자 변경 및 한도 재확인
                st, next_reset_at = self._ensure_state(credential_id, now, cfg)
                if st.daily_calls >= cfg.rpd:
                    return LimitReached(
                        kind="rpd",
                        reset_at=next_reset_at,
                        message="하루 최대 호출 한도에 도달했습니다.",
                    )
                if game_id is not None:
                    g_usage = self._game_usage.get((credential_id, game_id))
                    if g_usage is not None and g_usage.calls >= cfg.per_game:
                        return LimitReached(
                            kind="per_game",
                            reset_at=None,
                            message="이번 판 최대 호출 한도에 도달했습니다.",
                        )
                cutoff = now - MINUTE_WINDOW_S
                st.minute_timestamps = [t for t in st.minute_timestamps if t > cutoff]

            # 4. 호출 전 선차감(Pre-increment) 및 즉시 디스크 영속화
            st.daily_calls += 1
            st.minute_timestamps.append(now)
            if game_id is not None:
                key = (credential_id, game_id)
                g_usage = self._game_usage.get(key)
                if g_usage is None:
                    g_usage = GameUsageSummary()
                    self._game_usage[key] = g_usage
                g_usage.calls += 1

            self._save()
            return Allowed(waited_s=waited_s)

    def record_tokens(
        self,
        credential_id: str,
        game_id: str | None,
        input_tokens: int,
        output_tokens: int,
    ) -> None:
        """호출 완료 후 실제 입출력 토큰 사용량을 추가 기록하고 영속화한다."""
        in_tok = max(0, int(input_tokens))
        out_tok = max(0, int(output_tokens))
        cfg = self.get_limits(credential_id)
        now = self._clock()
        st, _ = self._ensure_state(credential_id, now, cfg)
        st.daily_input_tokens += in_tok
        st.daily_output_tokens += out_tok

        if game_id is not None:
            key = (credential_id, game_id)
            g_usage = self._game_usage.get(key)
            if g_usage is None:
                g_usage = GameUsageSummary()
                self._game_usage[key] = g_usage
            g_usage.input_tokens += in_tok
            g_usage.output_tokens += out_tok

        self._save()

    def get_game_usage(self, credential_id: str, game_id: str) -> GameUsageSummary:
        """특정 판에서 해당 인증 정보의 누적 호출 수 및 토큰 요약을 반환한다."""
        g_usage = self._game_usage.get((credential_id, game_id))
        if g_usage is None:
            return GameUsageSummary()
        return GameUsageSummary(
            calls=g_usage.calls,
            input_tokens=g_usage.input_tokens,
            output_tokens=g_usage.output_tokens,
        )

    def get_daily_usage(
        self,
        credential_id: str,
        limits: LimitConfig | dict[str, Any] | None = None,
    ) -> dict[str, Any]:
        """해당 인증 정보의 오늘 누적 호출 수, 남은 호출 수, 초기화 시각을 반환한다."""
        cfg = self.set_limits(credential_id, limits) if limits is not None else self.get_limits(credential_id)
        now = self._clock()
        st, next_reset_at = self._ensure_state(credential_id, now, cfg)
        return {
            "daily_calls": st.daily_calls,
            "daily_limit": cfg.rpd,
            "remaining_daily_calls": max(0, cfg.rpd - st.daily_calls),
            "daily_input_tokens": st.daily_input_tokens,
            "daily_output_tokens": st.daily_output_tokens,
            "reset_at": next_reset_at,
        }

    def clear_game(self, game_id: str) -> None:
        """판 종료 후 메모리에서 해당 판의 집계 데이터를 정리한다."""
        to_remove = [k for k in self._game_usage if k[1] == game_id]
        for k in to_remove:
            del self._game_usage[k]
