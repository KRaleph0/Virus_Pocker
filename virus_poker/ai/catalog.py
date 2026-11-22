"""AI 모델 카탈로그 및 동적 모델 합성."""
from __future__ import annotations

import json
from dataclasses import dataclass, field
from pathlib import Path
import re
from typing import Any

from .levels import ReasoningLevel

VALID_PROVIDERS = {"openai", "anthropic", "gemini", "vertex"}
VALID_ENDPOINTS = {"openai", "anthropic", "gemini", "vertex"}
VALID_ICON_KEYS = {"gemini", "claude", "gpt", "grok", "deepseek", "glm", "llama", "generic"}
VALID_API_STYLES = {
    "gemini_generate_content",
    "openai_chat_completions",
    "openai_responses",
    "anthropic_messages",
}
REQUIRED_REASONING_LEVELS = {level.value for level in ReasoningLevel}


@dataclass
class ModelSpec:
    key: str
    provider: str
    endpoint: str
    model_id: str
    label: str
    icon_key: str
    tier: str = "standard"
    reasoning: dict[str, Any] = field(default_factory=dict)
    timeout_s: dict[str, int] = field(default_factory=lambda: {"low": 25, "medium": 35, "high": 40})
    verified_at: str | None = None
    doc_url: str | None = None
    supports_reasoning: bool = True
    is_dynamic: bool = False
    api_style: str = "gemini_generate_content"
    default_location: str | None = None
    reasoning_note: str = ""
    availability_note: str = ""

    def to_dict(self) -> dict[str, Any]:
        return {
            "key": self.key,
            "label": self.label,
            "provider": self.provider,
            "icon_key": self.icon_key,
            "supports_reasoning": self.supports_reasoning,
            "is_dynamic": self.is_dynamic,
            "tier": self.tier,
            "reasoning_note": self.reasoning_note,
            "availability_note": self.availability_note,
        }


class ModelCatalog:
    def __init__(self, models: list[ModelSpec] | None = None) -> None:
        self._models: dict[str, ModelSpec] = {}
        for m in (models or []):
            self.add(m)

    def add(self, spec: ModelSpec) -> None:
        self._models[spec.key] = spec

    def get(self, key: str) -> ModelSpec | None:
        return self._models.get(key)

    def by_provider(self, provider: str) -> list[ModelSpec]:
        return [m for m in self._models.values() if m.provider == provider]

    def all(self) -> list[ModelSpec]:
        return list(self._models.values())

    def __len__(self) -> int:
        return len(self._models)


def load_catalog(path: str | Path | None = None) -> ModelCatalog:
    """정적 모델 카탈로그를 로드하고 검증한다."""
    if path is None:
        path = Path(__file__).parent / "models.json"
    else:
        path = Path(path)

    with open(path, "r", encoding="utf-8") as f:
        raw_items = json.load(f)

    if not isinstance(raw_items, list):
        raise ValueError("models.json은 리스트 형식이어야 합니다")

    seen_keys: set[str] = set()
    specs: list[ModelSpec] = []

    for item in raw_items:
        key = item.get("key")
        if not key or not isinstance(key, str):
            raise ValueError("모델 key는 필수 문자열입니다")
        if key in seen_keys:
            raise ValueError(f"중복된 모델 키: {key}")
        seen_keys.add(key)

        provider = item.get("provider")
        if provider not in VALID_PROVIDERS:
            raise ValueError(f"유효하지 않은 provider: {provider}")

        endpoint = item.get("endpoint", provider)
        if endpoint not in VALID_ENDPOINTS:
            raise ValueError(f"유효하지 않은 endpoint: {endpoint}")

        icon_key = item.get("icon_key")
        if icon_key not in VALID_ICON_KEYS:
            raise ValueError(f"유효하지 않은 icon_key: {icon_key}")

        reasoning = item.get("reasoning", {})
        if not isinstance(reasoning, dict) or not REQUIRED_REASONING_LEVELS.issubset(reasoning.keys()):
            raise ValueError(f"모델 {key}에 필수 추론 단계({REQUIRED_REASONING_LEVELS})가 모두 정의되어야 합니다")

        api_style = item.get("api_style")
        if not api_style:
            mid = item.get("model_id", key).lower()
            if endpoint == "anthropic" or provider == "anthropic":
                api_style = "anthropic_messages"
            elif endpoint == "openai" or provider == "openai":
                api_style = "openai_chat_completions"
            elif endpoint == "vertex":
                if "claude" in mid:
                    api_style = "anthropic_messages"
                elif icon_key in ("grok", "deepseek", "gpt") or any(k in mid for k in ("grok", "deepseek", "llama", "gpt-oss", "glm")):
                    api_style = "openai_chat_completions"
                else:
                    api_style = "gemini_generate_content"
            else:
                api_style = "gemini_generate_content"

        if api_style not in VALID_API_STYLES:
            raise ValueError(f"유효하지 않은 api_style: {api_style}")

        specs.append(
            ModelSpec(
                key=key,
                provider=provider,
                endpoint=endpoint,
                model_id=item.get("model_id", key),
                label=item.get("label", key),
                icon_key=icon_key,
                tier=item.get("tier", "standard"),
                reasoning=reasoning,
                timeout_s=item.get("timeout_s", {"low": 25, "medium": 35, "high": 40}),
                verified_at=item.get("verified_at"),
                doc_url=item.get("doc_url"),
                supports_reasoning=item.get("supports_reasoning", True),
                is_dynamic=False,
                api_style=api_style,
                default_location=item.get("default_location"),
                reasoning_note=item.get("reasoning_note", ""),
                availability_note=item.get("availability_note", ""),
            )
        )

    return ModelCatalog(specs)


def clean_model_label(model_id: str) -> str:
    """공식 display_name이 없을 때 model_id를 사람이 읽기 좋은 표시 라벨로 정제한다."""
    name = model_id.strip()
    if name.lower().startswith("xai/"):
        name = name[4:]
    elif name.lower().startswith("deepseek-ai/"):
        name = name[len("deepseek-ai/"):]
    elif name.lower().startswith("meta/"):
        name = name[len("meta/"):]
    elif name.lower().startswith("openai/"):
        name = name[len("openai/"):]
    elif name.lower().startswith("z-ai/"):
        name = name[len("z-ai/"):]
    elif name.lower().startswith("zai-org/"):
        name = name[len("zai-org/"):]
    if name.lower().endswith("-maas"):
        name = name[:-5]

    # 날짜 스냅샷 제거 (예: -20250219, -2024-07-18, @20261101)
    name = re.sub(r"[-@](\d{4}[-_]?\d{2}[-_]?\d{2}|\d{8})$", "", name)

    # 하이픈으로 구분된 버전 숫자(예: 3-7, 2-5, 4-5)를 점 표기(3.7, 2.5, 4.5)로 변환
    name = re.sub(r"(\d+)-(\d+)", r"\1.\2", name)

    parts = name.replace("_", "-").split("-")
    cleaned_parts: list[str] = []
    for p in parts:
        if not p:
            continue
        if p.lower() in ("preview", "latest"):
            continue
        if p.lower() == "gpt":
            cleaned_parts.append("GPT")
        elif p.lower() == "oss":
            cleaned_parts.append("OSS")
        elif p.lower() == "deepseek":
            cleaned_parts.append("DeepSeek")
        elif p.lower() == "llama":
            cleaned_parts.append("Llama")
        elif p.lower() == "glm":
            cleaned_parts.append("GLM")
        elif re.match(r"^o[1-9]", p.lower()):
            cleaned_parts.append(p.upper() if len(p) <= 2 else p[0].upper() + p[1:])
        elif p.lower() in ("ai", "llm", "api"):
            cleaned_parts.append(p.upper())
        else:
            cleaned_parts.append(p.capitalize())

    return " ".join(cleaned_parts) if cleaned_parts else model_id


def determine_icon_key(model_id: str, provider: str) -> str:
    """모델 ID 및 공급자를 기반으로 icon_key를 자동 결정한다."""
    mid = model_id.lower()
    p = provider.lower()
    if "grok" in mid or mid.startswith("xai/"):
        return "grok"
    if "deepseek" in mid or mid.startswith("deepseek-ai/"):
        return "deepseek"
    if "glm" in mid or mid.startswith("zai-org/"):
        return "glm"
    if "llama" in mid or "muse" in mid or "ember" in mid or mid.startswith("meta/"):
        return "llama"
    if "gemini" in mid or (p == "gemini" and "gpt" not in mid):
        return "gemini"
    if "claude" in mid or p == "anthropic":
        return "claude"
    if "gpt" in mid or re.search(r"^o[1-9]", mid) or p == "openai":
        return "gpt"
    return "generic"


def synthesize_dynamic_model(model_id: str, provider: str, display_name: str | None = None) -> ModelSpec:
    """카탈로그에 없는 신규/동적 모델의 ModelSpec을 자동 합성한다."""
    if provider not in VALID_PROVIDERS:
        raise ValueError(f"유효하지 않은 provider: {provider}")

    key = f"{provider}/{model_id}"
    label = display_name if (display_name and display_name.strip()) else clean_model_label(model_id)
    icon_key = determine_icon_key(model_id, provider)

    api_style = "gemini_generate_content"
    if provider == "anthropic":
        api_style = "anthropic_messages"
    elif provider == "openai":
        api_style = "openai_chat_completions"
    elif provider == "vertex":
        mid = model_id.lower()
        if "claude" in mid:
            api_style = "anthropic_messages"
        elif "gemini" in mid:
            api_style = "gemini_generate_content"
        elif "muse" in mid or "ember" in mid:
            api_style = "openai_responses"
        else:
            api_style = "openai_chat_completions"

    reasoning: dict[str, Any] = {}
    if api_style == "gemini_generate_content":
        reasoning = {
            "low": {"thinking_config": {"thinking_level": "low"}},
            "medium": {"thinking_config": {"thinking_level": "medium"}},
            "high": {"thinking_config": {"thinking_level": "high"}},
        }
    elif api_style == "anthropic_messages":
        reasoning = {
            "low": {"thinking": {"type": "adaptive"}, "output_config": {"effort": "low"}},
            "medium": {"thinking": {"type": "adaptive"}, "output_config": {"effort": "medium"}},
            "high": {"thinking": {"type": "adaptive"}, "output_config": {"effort": "high"}},
        }
    elif api_style == "openai_responses":
        reasoning = {
            "low": {"reasoning": {"effort": "low"}},
            "medium": {"reasoning": {"effort": "medium"}},
            "high": {"reasoning": {"effort": "high"}},
        }
    elif api_style == "openai_chat_completions":
        if provider == "vertex":
            reasoning = {
                "low": {"reasoning_effort": "low"},
                "medium": {"reasoning_effort": "medium"},
                "high": {"reasoning_effort": "high"},
            }
        else:
            reasoning = {
                "low": {"reasoning": {"effort": "low"}},
                "medium": {"reasoning": {"effort": "medium"}},
                "high": {"reasoning": {"effort": "high"}},
            }
    else:
        reasoning = {
            "low": {},
            "medium": {},
            "high": {},
        }

    return ModelSpec(
        key=key,
        provider=provider,
        endpoint=provider,
        model_id=model_id,
        label=label,
        icon_key=icon_key,
        tier="dynamic",
        reasoning=reasoning,
        timeout_s={"low": 25, "medium": 35, "high": 40},
        supports_reasoning=True,
        is_dynamic=True,
        api_style=api_style,
    )
