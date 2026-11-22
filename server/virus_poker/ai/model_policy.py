"""AI 모델 사용 범위 정책. 공급자 결제 상태를 조회하지 않는다.

애플리케이션 자체 호출 한도 프리셋은 제거되었다. AI Studio(`gemini`) 키의 노출 모델은
Gemini 4 Hydrogen 한 종으로 고정한다 (docs/NPC_OPPONENT_DESIGN.md 4.2절).
"""
from __future__ import annotations

GEMINI_EXPOSED_KEY = "gemini/gemini-4-hydrogen"
GEMINI_FLASH_KEY = GEMINI_EXPOSED_KEY  # 기존 호출부 호환 별칭
MODEL_NOT_ALLOWED_MESSAGE = "AI Studio 키에서는 Gemini 4 Hydrogen만 사용할 수 있습니다."

# 사용자에게 제공하는 실행 연결 순서(6종 고정: 상단 직접 API 키 3종 -> 하단 Vertex AI 3종).
EXPOSED_MODEL_KEYS = (
    "gemini/gemini-4-hydrogen",
    "openai/gpt-6-luna",
    "anthropic/claude-haiku-5-5",
    "vertex/gemini-4-hydrogen",
    "vertex/deepseek-v4.1-flash-1017",
    "vertex/meta/muse-ember-1.0",
)


def exposed_model_keys(provider: str, keys: list[str]) -> list[str]:
    """등록된 모델 중 공개 지원 목록에 속하는 연결만 고정 순서로 반환한다."""
    return [key for key in EXPOSED_MODEL_KEYS if key.startswith(provider + "/") and key in keys]


def model_allowed(provider: str, model_key: str) -> bool:
    """AI Studio 키는 Gemini 4 Hydrogen만 허용하며 다른 공급자에는 적용하지 않는다."""
    return provider != "gemini" or model_key == GEMINI_EXPOSED_KEY


def filter_model_keys(provider: str, keys: list[str]) -> list[str]:
    """허용 범위 밖 모델을 걸러 내고 순서를 유지한 채 중복을 제거한다."""
    return list(dict.fromkeys(key for key in keys if model_allowed(provider, key)))
