"""바이러스 포커 AI 패키지."""
from __future__ import annotations

from .hooks import NullHooks

try:
    import cryptography as _cryptography  # noqa: F401
    from .catalog import ModelCatalog, ModelSpec, load_catalog, synthesize_dynamic_model
    from .hooks import AiLobbyHooks
    from .levels import ReasoningLevel

    AI_AVAILABLE = True
except Exception:
    AI_AVAILABLE = False
    ReasoningLevel = None  # type: ignore
    ModelCatalog = None  # type: ignore
    ModelSpec = None  # type: ignore
    load_catalog = None  # type: ignore
    synthesize_dynamic_model = None  # type: ignore
    AiLobbyHooks = None  # type: ignore

__all__ = [
    "AI_AVAILABLE",
    "NullHooks",
    "AiLobbyHooks",
    "ReasoningLevel",
    "ModelCatalog",
    "ModelSpec",
    "load_catalog",
    "synthesize_dynamic_model",
]
