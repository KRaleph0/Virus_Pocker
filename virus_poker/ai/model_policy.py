"""사용자가 선택한 AI Studio 이용 프리셋의 모델 범위. 공급자 결제 상태를 조회하지 않는다."""
from dataclasses import replace
from typing import Any

from .limits import LimitConfig, resolve_limits

GEMINI_FLASH_KEY = "gemini/gemini-3.8-flash"


def credential_limits(provider: str, requested: Any, previous: dict | None = None) -> LimitConfig:
    """호출 수를 직접 수정해도 기존 AI Studio 이용 프리셋은 유지한다."""
    cfg = resolve_limits(requested, provider=provider)
    if provider == "gemini" and cfg.preset not in ("gemini_free", "gemini_paid"):
        prior = (previous or {}).get("preset")
        preset = prior if prior in ("gemini_free", "gemini_paid") else "gemini_free"
        cfg = replace(cfg, preset=preset)
    return cfg


def model_allowed(provider: str, limits: dict, model_key: str) -> bool:
    """무료 프리셋은 지원 대표 모델인 Flash만 허용하며 다른 공급자에는 적용하지 않는다."""
    return not (provider == "gemini" and limits.get("preset") == "gemini_free") or model_key == GEMINI_FLASH_KEY


def filter_model_keys(provider: str, limits: dict, keys: list[str]) -> list[str]:
    return list(dict.fromkeys(key for key in keys if model_allowed(provider, limits, key)))
