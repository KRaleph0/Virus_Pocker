"""3-Track 하이브리드 모델 탐색(Discovery) 및 Provider 라우팅 모듈.

설계 원칙 (명세 6.2, 12.2, 구현 계획 3-5):
- Track A (사전 검증 정적 카탈로그 `models.json`): 공급자/엔드포인트가 일치하는 추천 모델을 기본 제공한다.
- Track B (공급자 목록 API 스마트 필터링):
  - AI Studio(`gemini`) 및 Anthropic(`anthropic`): 공식 `display_name`을 1순위로 채택하고 비텍스트·구버전 스냅샷을 제거한다.
  - OpenAI(`openai`): 허용 접두사(`^gpt-[4-9]`, `^o[1-9]`) 화이트리스트 및 비호환 변종·날짜 스냅샷 차단 필터를 적용한다.
  - Vertex AI(`vertex`): OAuth 토큰 발급으로 서비스 계정 유효성을 검증하고 정적 카탈로그 모델을 반환한다.
- Track C (단건 직접 검증 `probe_and_register_model`):
  - 사용자가 입력한 모델 ID와 리전으로 실제 단건 생성 요청(`probe_model`)을 보내 정상 종료를 확인한 뒤,
    `supports_reasoning` 여부(400 추론 폴백 결과 포함)가 반영된 동적 `ModelSpec`을 합성·등록한다.
"""
from __future__ import annotations

from typing import Any

import httpx

from ..catalog import ModelCatalog, ModelSpec, load_catalog, synthesize_dynamic_model
from ..errors import AiError, AiErrorKind
from .anthropic_provider import AnthropicProvider
from .base import DiscoveredModel, Provider
from .gemini_provider import GeminiProvider
from .openai_provider import OpenAIProvider
from .vertex_auth import VertexAuthManager


class ProviderRegistry:
    """공급자 및 모델 키에 따라 적절한 Provider 어댑터를 반환하고 하이브리드 모델 탐색을 수행한다."""

    def __init__(
        self,
        catalog: ModelCatalog | None = None,
        vertex_auth: VertexAuthManager | None = None,
        http_client: httpx.AsyncClient | None = None,
        gemini_provider: GeminiProvider | None = None,
        openai_provider: OpenAIProvider | None = None,
        anthropic_provider: AnthropicProvider | None = None,
    ) -> None:
        self.catalog = catalog if catalog is not None else load_catalog()
        self.vertex_auth = (
            vertex_auth
            if vertex_auth is not None
            else VertexAuthManager(http_client=http_client)
        )
        self.gemini = (
            gemini_provider
            if gemini_provider is not None
            else GeminiProvider(vertex_auth=self.vertex_auth, http_client=http_client, catalog=self.catalog)
        )
        self.openai = (
            openai_provider
            if openai_provider is not None
            else OpenAIProvider(http_client=http_client)
        )
        self.anthropic = (
            anthropic_provider
            if anthropic_provider is not None
            else AnthropicProvider(vertex_auth=self.vertex_auth, http_client=http_client)
        )

    def provider_for(self, provider_or_model_key: str) -> Provider:
        """공급자 이름('gemini', 'openai', 'anthropic', 'vertex') 또는 모델 키('vertex/claude-...')로 Provider를 선택한다."""
        target = (provider_or_model_key or "").strip()
        spec = self.catalog.get(target)
        if spec is not None:
            # Vertex인 경우: Claude 계열만 anthropic으로 가고, 나머지는 모두 gemini(Vertex 통합 어댑터)로 라우팅한다.
            # icon_key가 'gpt'여도 Vertex 모델이면 절대 OpenAI 직접 Provider로 가지 않는다.
            if spec.endpoint == "vertex" or spec.provider == "vertex":
                if spec.api_style == "anthropic_messages" or "claude" in spec.model_id.lower():
                    return self.anthropic
                return self.gemini
            if spec.provider == "anthropic" or spec.endpoint == "anthropic":
                return self.anthropic
            if spec.provider == "openai" or spec.endpoint == "openai":
                return self.openai
            return self.gemini

        lower = target.lower()
        if lower == "openai" or lower.startswith("openai/"):
            return self.openai
        if lower == "anthropic" or lower.startswith("anthropic/"):
            return self.anthropic
        if lower.startswith("vertex/"):
            model_part = lower.split("/", 1)[1]
            if "claude" in model_part:
                return self.anthropic
            return self.gemini
        if lower in ("gemini", "vertex") or lower.startswith("gemini/"):
            return self.gemini

        raise AiError(
            AiErrorKind.MODEL,
            f"지원하지 않는 AI 공급자 또는 모델 키입니다: {provider_or_model_key}",
        )

    def _static_models_for_provider(self, provider: str) -> list[ModelSpec]:
        prov = provider.strip().lower()
        results: list[ModelSpec] = []
        for spec in self.catalog.all():
            if spec.is_dynamic:
                continue
            if prov == "vertex":
                if spec.endpoint == "vertex" or spec.key.startswith("vertex/"):
                    results.append(spec)
            else:
                if spec.endpoint == prov and spec.provider == prov:
                    results.append(spec)
        return results

    async def discover_models(
        self,
        provider: str,
        secret: str,
        meta: dict[str, Any] | None = None,
    ) -> list[ModelSpec]:
        """인증 정보 등록/확인 시 Track A(정적 카탈로그)와 Track B(목록 API 필터링)를 병합해 반환한다."""
        prov = (provider or "").strip().lower()
        if prov not in ("gemini", "openai", "anthropic", "vertex"):
            raise AiError(AiErrorKind.MODEL, f"지원하지 않는 공급자입니다: {provider}")

        adapter = self.provider_for(prov)
        discovered_list: list[DiscoveredModel] = await adapter.list_models(secret, meta=meta)

        static_specs = self._static_models_for_provider(prov)
        merged: list[ModelSpec] = list(static_specs)
        seen_model_ids: set[str] = {s.model_id.lower() for s in static_specs}
        seen_keys: set[str] = {s.key.lower() for s in static_specs}

        for dm in discovered_list:
            mid = dm.model_id.strip()
            if not mid:
                continue
            dyn_key = f"{prov}/{mid}".lower()
            if mid.lower() in seen_model_ids or dyn_key in seen_keys:
                continue
            seen_model_ids.add(mid.lower())
            seen_keys.add(dyn_key)

            dyn_spec = synthesize_dynamic_model(
                model_id=mid,
                provider=prov,
                display_name=dm.display_name,
            )
            dyn_spec.supports_reasoning = dm.supports_reasoning
            self.catalog.add(dyn_spec)
            merged.append(dyn_spec)

        return merged

    async def probe_and_register_model(
        self,
        provider: str,
        model_id: str,
        secret: str,
        meta: dict[str, Any] | None = None,
    ) -> ModelSpec:
        """Track C: 특정 모델 ID를 단건 호출로 직접 검증하고 카탈로그에 합성 등록한다."""
        prov = (provider or "").strip().lower()
        if prov not in ("gemini", "openai", "anthropic", "vertex"):
            raise AiError(AiErrorKind.MODEL, f"지원하지 않는 공급자입니다: {provider}")

        clean_mid = (model_id or "").strip()
        if not clean_mid:
            raise AiError(AiErrorKind.MODEL, "검증할 모델 ID를 입력해 주세요.")
        if clean_mid.startswith(f"{prov}/"):
            clean_mid = clean_mid[len(prov) + 1 :]
        if clean_mid.startswith("models/"):
            clean_mid = clean_mid[len("models/") :]

        # Vertex의 경우 모델 ID가 claude 계열이면 AnthropicProvider, 아니면 GeminiProvider로 라우팅
        if prov == "vertex" and "claude" in clean_mid.lower():
            adapter: Provider = self.anthropic
        else:
            adapter = self.provider_for(prov)

        probed = await adapter.probe_model(clean_mid, secret, meta=meta)

        # 내부 키가 API 모델명과 다른 기존 카탈로그 항목도 동일 모델로 유지한다.
        for existing in self._static_models_for_provider(prov):
            if existing.model_id == probed.model_id:
                existing.supports_reasoning = probed.supports_reasoning
                return existing

        candidate_keys = [f"{prov}/{probed.model_id}"]
        if probed.model_id.lower().startswith("xai/"):
            candidate_keys.append(f"{prov}/{probed.model_id[4:]}")
        elif probed.model_id.lower().startswith("deepseek-ai/"):
            short_ds = probed.model_id[len("deepseek-ai/"):]
            if short_ds.lower().endswith("-maas"):
                short_ds = short_ds[:-5]
            candidate_keys.append(f"{prov}/{short_ds}")
        for cand_key in candidate_keys:
            existing = self.catalog.get(cand_key)
            if existing is not None and not existing.is_dynamic:
                existing.supports_reasoning = probed.supports_reasoning
                return existing

        dyn_spec = synthesize_dynamic_model(
            model_id=probed.model_id,
            provider=prov,
            display_name=probed.display_name,
        )
        dyn_spec.supports_reasoning = probed.supports_reasoning
        self.catalog.add(dyn_spec)
        return dyn_spec

    def recommend_quick_setup(
        self,
        provider: str,
        discovered_models: list[ModelSpec] | None = None,
    ) -> dict[str, Any]:
        """공급자별 추천 대표 모델 및 안전 한도 프리셋을 반환한다."""
        return recommend_quick_setup(
            provider=provider,
            discovered_models=discovered_models,
            catalog=self.catalog,
        )


_PREFERRED_MODEL_KEYS: dict[str, tuple[str, ...]] = {
    "gemini": ("gemini/gemini-3.8-flash", "gemini/gemini-4-argon"),
    "openai": ("openai/gpt-6.1-sol", "openai/gpt-6-astra", "openai/gpt-6-luna"),
    "anthropic": (
        "anthropic/claude-sonnet-5-5",
        "anthropic/claude-opus-5-5",
        "anthropic/claude-fable-5-1",
        "anthropic/claude-haiku-5-5",
    ),
    "vertex": (
        "vertex/gemini-4-argon",
        "vertex/gemini-3.8-flash",
        "vertex/claude-opus-5-5",
        "vertex/claude-fable-5-1",
        "vertex/grok-4.7",
        "vertex/deepseek-v4.1-flash-1017",
        "vertex/claude-sonnet-5-5",
    ),
}


_DEFAULT_QUICK_LIMITS: dict[str, dict[str, Any]] = {
    "gemini": {"preset": "gemini_free", "rpm": 10, "rpd": 250, "per_game": 40, "reset_utc_hour": 8},
    "openai": {"preset": "openai_default", "rpm": 30, "rpd": 500, "per_game": 60, "reset_utc_hour": 0},
    "anthropic": {"preset": "anthropic_default", "rpm": 20, "rpd": 500, "per_game": 60, "reset_utc_hour": 0},
    "vertex": {"preset": "custom", "rpm": 15, "rpd": 300, "per_game": 50, "reset_utc_hour": 0},
}


def recommend_quick_setup(
    provider: str,
    discovered_models: list[ModelSpec] | None = None,
    catalog: ModelCatalog | None = None,
) -> dict[str, Any]:
    """모바일 원탭 빠른 시작을 위해 공급자에 맞는 추천 대표 모델, 추론 수준, 페르소나, 한도 프리셋을 반환한다."""
    prov = (provider or "").strip().lower()
    if prov not in ("gemini", "openai", "anthropic", "vertex"):
        raise AiError(AiErrorKind.MODEL, f"지원하지 않는 공급자입니다: {provider}")

    cat = catalog if catalog is not None else load_catalog()
    candidates = list(discovered_models) if discovered_models else [
        s for s in cat.all()
        if not s.is_dynamic and (
            (prov == "vertex" and (s.endpoint == "vertex" or s.key.startswith("vertex/")))
            or (prov != "vertex" and s.provider == prov and s.endpoint == prov)
        )
    ]

    chosen: ModelSpec | None = None
    by_key = {m.key: m for m in candidates}
    for pref_key in _PREFERRED_MODEL_KEYS.get(prov, ()):
        if pref_key in by_key:
            chosen = by_key[pref_key]
            break
        cat_match = cat.get(pref_key)
        if cat_match is not None and not discovered_models:
            chosen = cat_match
            break

    if chosen is None and candidates:
        chosen = candidates[0]

    limits = dict(_DEFAULT_QUICK_LIMITS[prov])
    return {
        "provider": prov,
        "recommended_model_key": chosen.key if chosen else "",
        "recommended_model_label": chosen.label if chosen else "",
        "recommended_reasoning": "medium" if (chosen is None or chosen.supports_reasoning) else "default",
        "recommended_persona": "balanced",
        "recommended_limits": limits,
    }
