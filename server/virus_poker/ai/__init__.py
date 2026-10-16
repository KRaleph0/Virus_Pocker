"""바이러스 포커 AI 패키지."""
from __future__ import annotations

try:
    import cryptography as _cryptography  # noqa: F401
    from .levels import ReasoningLevel
    from .catalog import ModelCatalog, ModelSpec, load_catalog, synthesize_dynamic_model
    AI_AVAILABLE = True
except Exception:
    AI_AVAILABLE = False
    ReasoningLevel = None  # type: ignore
    ModelCatalog = None  # type: ignore
    ModelSpec = None  # type: ignore
    load_catalog = None  # type: ignore
    synthesize_dynamic_model = None  # type: ignore

__all__ = [
    "AI_AVAILABLE",
    "ReasoningLevel",
    "ModelCatalog",
    "ModelSpec",
    "load_catalog",
    "synthesize_dynamic_model",
]
