"""Anthropic API 및 Vertex AI (Claude 파트너 모델) 통합 Provider 구현 모듈.

설계 원칙 (명세 6.1, 6.2, 12.2, 12.3, 구현 계획 3-2, 3-4, 3-5):
- Anthropic 직접 API(`POST https://api.anthropic.com/v1/messages`)는 `x-api-key`와
  `anthropic-version: 2023-06-01` 헤더를 사용한다.
- Vertex AI 파트너 모델 Claude(`POST .../publishers/anthropic/models/{model}:rawPredict`)는
  `VertexAuthManager`로 발급·캐시된 Bearer 토큰과 본문의 `"anthropic_version": "vertex-2023-10-16"`을 사용한다.
- 추론(`thinking`) 활성화 시 `temperature` 파라미터를 절대 포함하지 않으며,
  `budget_tokens`가 지정된 경우 반드시 `max_tokens > budget_tokens` 제약을 만족하도록 보정한다.
- `/v1/models` 목록 조회 시 공식 `display_name`을 우선 채택하고, 동일 모델 라인업의
  구버전 날짜 스냅샷은 최신 스냅샷 1개로 병합한다.
"""
from __future__ import annotations

import re
from typing import Any

import httpx

from ..catalog import clean_model_label, synthesize_dynamic_model
from ..errors import AiError, AiErrorKind
from ..levels import ReasoningLevel
from .base import DiscoveredModel, ProviderRequest, ProviderResult
from .vertex_auth import VertexAuthManager, vertex_base_url, validate_vertex_model

ANTHROPIC_BASE_URL = "https://api.anthropic.com"
ANTHROPIC_API_VERSION = "2023-06-01"
VERTEX_ANTHROPIC_VERSION = "vertex-2023-10-16"

# Anthropic Messages API는 max_tokens 필수 파라미터이므로 잘림 방지를 위해 넉넉하게 설정한다.
DEFAULT_MAX_TOKENS = 8192
PROBE_MAX_TOKENS = 1024

_CLAUDE_SNAPSHOT_RE = re.compile(r"^(claude-[a-z0-9.-]+?)[-@](\d{8})$", re.IGNORECASE)

_EXCLUDED_CLAUDE_PREFIXES = (
    "claude-1",
    "claude-2",
    "claude-instant",
)

_REASONING_ERROR_KEYWORDS = (
    "thinking",
    "budget_tokens",
    "output_config",
    "effort",
    "reasoning",
    "adaptive",
)


def deduplicate_anthropic_models(raw_items: list[dict[str, Any]]) -> list[DiscoveredModel]:
    """Anthropic /v1/models 응답에서 구버전 모델과 중복 날짜 스냅샷을 병합·정제한다."""
    # family_key -> (snapshot_date_str, model_id, display_name)
    best_by_family: dict[str, tuple[str, str, str | None]] = {}
    order_keys: list[str] = []

    for item in raw_items:
        if not isinstance(item, dict):
            continue
        model_id = str(item.get("id") or "").strip()
        if not model_id:
            continue
        mid_lower = model_id.lower()
        if not mid_lower.startswith("claude-"):
            continue
        if any(mid_lower.startswith(prefix) for prefix in _EXCLUDED_CLAUDE_PREFIXES):
            continue

        raw_disp = item.get("display_name") or item.get("displayName")
        disp = str(raw_disp).strip() if isinstance(raw_disp, str) and raw_disp.strip() else None

        m = _CLAUDE_SNAPSHOT_RE.match(model_id)
        if m:
            family_key = m.group(1).lower()
            snap_date = m.group(2)
        else:
            family_key = mid_lower
            snap_date = "99999999"  # 별칭(alias) ID는 날짜 스냅샷보다 우선하거나 최신으로 취급

        prev = best_by_family.get(family_key)
        if prev is None:
            order_keys.append(family_key)
            best_by_family[family_key] = (snap_date, model_id, disp)
        else:
            prev_date, _, prev_disp = prev
            if snap_date > prev_date:
                best_by_family[family_key] = (snap_date, model_id, disp or prev_disp)

    results: list[DiscoveredModel] = []
    for fkey in order_keys:
        _, chosen_id, chosen_disp = best_by_family[fkey]
        results.append(
            DiscoveredModel(
                model_id=chosen_id,
                display_name=chosen_disp,
                supports_reasoning=True,
            )
        )
    return results


def build_anthropic_payload(
    req: ProviderRequest,
    *,
    is_vertex: bool = False,
    is_probe: bool = False,
    max_tokens: int | None = None,
) -> dict[str, Any]:
    """ProviderRequest를 Anthropic Messages API 또는 Vertex rawPredict 페이로드로 변환한다.
    
    중요 제약:
    - thinking이 활성화되면 temperature를 절대 포함하지 않는다.
    - thinking.budget_tokens가 있으면 max_tokens > budget_tokens를 항상 보장한다.
    """
    base_max = (
        max_tokens
        if max_tokens is not None
        else (PROBE_MAX_TOKENS if is_probe else DEFAULT_MAX_TOKENS)
    )
    target_max_tokens = max(256, int(base_max))

    payload: dict[str, Any] = {
        "messages": [
            {
                "role": "user",
                "content": req.user,
            }
        ],
    }
    if is_vertex:
        payload["anthropic_version"] = VERTEX_ANTHROPIC_VERSION
    else:
        payload["model"] = req.model.model_id

    if req.system and req.system.strip():
        payload["system"] = req.system

    reasoning_val = (
        req.reasoning.value
        if isinstance(req.reasoning, ReasoningLevel)
        else str(req.reasoning).strip().lower()
    )

    if reasoning_val and reasoning_val != "none" and req.model.supports_reasoning:
        spec_reasoning = req.model.reasoning if isinstance(req.model.reasoning, dict) else {}
        level_cfg = spec_reasoning.get(reasoning_val, {})
        if not isinstance(level_cfg, dict):
            level_cfg = {}

        thinking_cfg = level_cfg.get("thinking")
        output_cfg = level_cfg.get("output_config")

        if isinstance(thinking_cfg, dict) and thinking_cfg:
            payload["thinking"] = dict(thinking_cfg)
        else:
            payload["thinking"] = {"type": "adaptive"}

        if isinstance(output_cfg, dict) and output_cfg:
            payload["output_config"] = dict(output_cfg)
        elif payload["thinking"].get("type") == "adaptive":
            payload["output_config"] = {"effort": reasoning_val}

        # budget_tokens가 설정된 경우 max_tokens > budget_tokens 보장
        budget = payload["thinking"].get("budget_tokens")
        if isinstance(budget, (int, float)) and int(budget) >= target_max_tokens:
            target_max_tokens = int(budget) + 1024

        # thinking 사용 시 temperature는 절대 포함하지 않음
        payload.pop("temperature", None)

    payload["max_tokens"] = target_max_tokens
    return payload


def classify_anthropic_http_error(status_code: int, body_text: str) -> AiError:
    """Anthropic / Vertex Claude HTTP 오류 응답을 AiError로 분류한다."""
    msg_detail = ""
    err_type = ""
    try:
        parsed = httpx.Response(status_code, text=body_text).json()
        if isinstance(parsed, dict):
            err_obj = parsed.get("error")
            if isinstance(err_obj, dict):
                msg_detail = str(err_obj.get("message") or "")
                err_type = str(err_obj.get("type") or err_obj.get("status") or "")
            elif isinstance(parsed.get("message"), str):
                msg_detail = parsed["message"]
    except Exception:
        msg_detail = body_text or ""

    combined_lower = f"{err_type} {msg_detail}".lower()

    if status_code == 400:
        if any(kw in combined_lower for kw in _REASONING_ERROR_KEYWORDS):
            return AiError(
                AiErrorKind.MODEL,
                "해당 Claude 모델은 요청된 추론 파라미터(thinking/effort)를 지원하지 않습니다.",
                is_reasoning_param_error=True,
            )
        if "credit balance is too low" in combined_lower or "billing" in combined_lower:
            return AiError(
                AiErrorKind.LIMIT,
                "Anthropic 계정의 크레딧 잔액이 부족합니다.",
            )
        return AiError(
            AiErrorKind.MODEL,
            "Claude 모델 요청 파라미터가 호환되지 않습니다.",
            is_reasoning_param_error=False,
        )

    if status_code in (401, 403):
        return AiError(
            AiErrorKind.AUTH,
            "Anthropic/Vertex Claude 인증이 거부되었거나 모델 접근 권한(약관 동의 등)이 없습니다.",
        )

    if status_code == 404:
        return AiError(
            AiErrorKind.MODEL,
            "요청한 Claude 모델을 찾을 수 없거나 선택한 리전에서 지원하지 않습니다.",
        )

    if status_code == 429:
        return AiError(
            AiErrorKind.LIMIT,
            "Claude API 호출 한도(429)에 도달했습니다.",
        )

    if status_code in (408, 529) or status_code >= 500:
        return AiError(
            AiErrorKind.TEMPORARY,
            f"Claude 서버에 일시적인 과부하 또는 오류(HTTP {status_code})가 발생했습니다.",
        )

    return AiError(
        AiErrorKind.TEMPORARY,
        f"Claude API 호출 중 예상치 못한 오류(HTTP {status_code})가 발생했습니다.",
    )


def parse_anthropic_response(
    data: dict[str, Any],
    model_id: str,
    *,
    require_complete_stop: bool = False,
) -> ProviderResult:
    """Anthropic Messages 응답에서 thinking 블록을 제외하고 출력 텍스트와 토큰을 추출한다."""
    if not isinstance(data, dict):
        raise AiError(AiErrorKind.OUTPUT, "Claude 응답이 올바른 JSON 객체가 아닙니다.")

    stop_reason = str(data.get("stop_reason") or "end_turn").lower()
    if require_complete_stop and stop_reason == "max_tokens":
        raise AiError(
            AiErrorKind.MODEL,
            "Claude 모델 검증 응답이 토큰 상한(max_tokens)으로 인해 잘렸습니다.",
        )

    content_blocks = data.get("content")
    if not isinstance(content_blocks, list) or not content_blocks:
        raise AiError(AiErrorKind.OUTPUT, "Claude 응답에 content 블록이 없습니다.")

    text_parts: list[str] = []
    for block in content_blocks:
        if not isinstance(block, dict):
            continue
        btype = str(block.get("type") or "text").lower()
        if btype in ("thinking", "redacted_thinking"):
            continue
        if btype == "text" and isinstance(block.get("text"), str):
            text_parts.append(block["text"])

    text = "".join(text_parts).strip()
    if not text:
        if stop_reason == "max_tokens":
            raise AiError(
                AiErrorKind.OUTPUT,
                "Claude 응답이 출력 토큰 한도(max_tokens)로 인해 잘렸습니다.",
            )
        raise AiError(AiErrorKind.OUTPUT, "Claude 응답에 텍스트 블록이 없습니다.")

    usage = data.get("usage") if isinstance(data.get("usage"), dict) else {}
    input_tokens = int(usage.get("input_tokens") or 0)
    output_tokens = int(usage.get("output_tokens") or 0)

    return ProviderResult(
        text=text,
        model_id=str(data.get("model") or model_id),
        input_tokens=input_tokens,
        output_tokens=output_tokens,
    )


class AnthropicProvider:
    """Anthropic API 및 Vertex AI(Claude 파트너 모델) 통합 어댑터."""

    def __init__(
        self,
        base_url: str = ANTHROPIC_BASE_URL,
        vertex_auth: VertexAuthManager | None = None,
        http_client: httpx.AsyncClient | None = None,
    ) -> None:
        self.base_url = base_url.rstrip("/")
        self.vertex_auth = vertex_auth if vertex_auth is not None else VertexAuthManager(http_client=http_client)
        self._http_client = http_client

    @staticmethod
    def _is_vertex_request(req: ProviderRequest, secret: str) -> bool:
        if req.model.endpoint == "vertex" or req.model.key.startswith("vertex/"):
            return True
        return secret.strip().startswith("{")

    async def _prepare_url_and_headers(
        self,
        model_id: str,
        secret: str,
        is_vertex: bool,
        meta: dict[str, Any] | None,
        timeout_s: float,
    ) -> tuple[str, dict[str, str]]:
        clean_mid = model_id.strip()
        if is_vertex:
            validate_vertex_model(clean_mid)
            token, v_info = await self.vertex_auth.get_access_token(
                secret,
                meta=meta,
                timeout_s=min(timeout_s, 15.0),
            )
            base = vertex_base_url(v_info.location)
            url = (
                f"{base}/v1/projects/{v_info.project_id}"
                f"/locations/{v_info.location}/publishers/anthropic"
                f"/models/{clean_mid}:rawPredict"
            )
            headers = {
                "Authorization": f"Bearer {token}",
                "Content-Type": "application/json",
            }
            return url, headers

        if not isinstance(secret, str) or not secret.strip():
            raise AiError(AiErrorKind.AUTH, "Anthropic API 키가 비어 있습니다.")
        url = f"{self.base_url}/v1/messages"
        headers = {
            "x-api-key": secret.strip(),
            "anthropic-version": ANTHROPIC_API_VERSION,
            "Content-Type": "application/json",
        }
        return url, headers

    async def _post_json(
        self,
        url: str,
        headers: dict[str, str],
        payload: dict[str, Any],
        timeout_s: float,
    ) -> httpx.Response:
        try:
            if self._http_client is not None:
                return await self._http_client.post(
                    url,
                    headers=headers,
                    json=payload,
                    timeout=timeout_s,
                    follow_redirects=False,
                )
            async with httpx.AsyncClient(timeout=timeout_s) as client:
                return await client.post(url, headers=headers, json=payload, follow_redirects=False)
        except httpx.TimeoutException as exc:
            raise AiError(
                AiErrorKind.TEMPORARY,
                "Claude API 요청 시간이 초과되었습니다.",
            ) from exc
        except httpx.HTTPError as exc:
            raise AiError(
                AiErrorKind.TEMPORARY,
                "Claude API 네트워크 연결 중 일시 오류가 발생했습니다.",
            ) from exc

    async def _get_json(
        self,
        url: str,
        headers: dict[str, str],
        timeout_s: float = 15.0,
    ) -> httpx.Response:
        try:
            if self._http_client is not None:
                return await self._http_client.get(url, headers=headers, timeout=timeout_s)
            async with httpx.AsyncClient(timeout=timeout_s) as client:
                return await client.get(url, headers=headers)
        except httpx.TimeoutException as exc:
            raise AiError(
                AiErrorKind.TEMPORARY,
                "Anthropic 모델 목록 조회 시간이 초과되었습니다.",
            ) from exc
        except httpx.HTTPError as exc:
            raise AiError(
                AiErrorKind.TEMPORARY,
                "Anthropic 서버에 연결할 수 없습니다.",
            ) from exc

    async def complete(
        self,
        req: ProviderRequest,
        secret: str,
        meta: dict[str, Any] | None = None,
    ) -> ProviderResult:
        is_vertex = self._is_vertex_request(req, secret)
        url, headers = await self._prepare_url_and_headers(
            model_id=req.model.model_id,
            secret=secret,
            is_vertex=is_vertex,
            meta=meta,
            timeout_s=req.timeout_s,
        )
        payload = build_anthropic_payload(req, is_vertex=is_vertex, is_probe=False)
        resp = await self._post_json(url, headers, payload, timeout_s=req.timeout_s)
        if resp.status_code != 200:
            raise classify_anthropic_http_error(resp.status_code, resp.text)

        try:
            data = resp.json()
        except ValueError as exc:
            raise AiError(
                AiErrorKind.OUTPUT,
                "Claude 서버가 유효하지 않은 JSON 응답을 반환했습니다.",
            ) from exc

        return parse_anthropic_response(data, req.model.model_id, require_complete_stop=False)

    async def list_models(
        self,
        secret: str,
        meta: dict[str, Any] | None = None,
    ) -> list[DiscoveredModel]:
        """Anthropic /v1/models 목록을 조회·병합하거나 Vertex 서비스 계정을 검증한다."""
        if not isinstance(secret, str) or not secret.strip():
            raise AiError(AiErrorKind.AUTH, "Anthropic 인증 비밀 값이 비어 있습니다.")

        if secret.strip().startswith("{"):
            await self.vertex_auth.get_access_token(secret, meta=meta, timeout_s=15.0)
            return []

        url = f"{self.base_url}/v1/models?limit=100"
        headers = {
            "x-api-key": secret.strip(),
            "anthropic-version": ANTHROPIC_API_VERSION,
        }
        resp = await self._get_json(url, headers, timeout_s=15.0)
        if resp.status_code != 200:
            raise classify_anthropic_http_error(resp.status_code, resp.text)

        try:
            body = resp.json()
        except ValueError as exc:
            raise AiError(
                AiErrorKind.TEMPORARY,
                "Anthropic 모델 목록 응답을 해석할 수 없습니다.",
            ) from exc

        raw_items = body.get("data", []) if isinstance(body, dict) else []
        if not isinstance(raw_items, list):
            return []
        return deduplicate_anthropic_models(raw_items)

    async def probe_model(
        self,
        model_id: str,
        secret: str,
        meta: dict[str, Any] | None = None,
    ) -> DiscoveredModel:
        """단건 생성 요청을 보내 Claude 모델(직접 API 또는 Vertex 파트너 모델)을 검증한다."""
        if not isinstance(model_id, str) or not model_id.strip():
            raise AiError(AiErrorKind.MODEL, "검증할 Claude 모델 ID를 입력하세요.")

        clean_mid = model_id.strip()
        is_vertex = secret.strip().startswith("{")
        provider_name = "vertex" if is_vertex else "anthropic"
        spec = synthesize_dynamic_model(clean_mid, provider=provider_name)

        url, headers = await self._prepare_url_and_headers(
            model_id=clean_mid,
            secret=secret,
            is_vertex=is_vertex,
            meta=meta,
            timeout_s=20.0,
        )

        probe_req = ProviderRequest(
            model=spec,
            reasoning=ReasoningLevel.LOW,
            system="You are a readiness probe.",
            user="Reply with OK.",
            timeout_s=20.0,
        )
        payload = build_anthropic_payload(probe_req, is_vertex=is_vertex, is_probe=True)
        resp = await self._post_json(url, headers, payload, timeout_s=20.0)

        supports_reasoning = True
        if resp.status_code != 200:
            err = classify_anthropic_http_error(resp.status_code, resp.text)
            if err.is_reasoning_param_error:
                fallback_req = ProviderRequest(
                    model=spec,
                    reasoning="none",
                    system="You are a readiness probe.",
                    user="Reply with OK.",
                    timeout_s=20.0,
                )
                fallback_payload = build_anthropic_payload(
                    fallback_req,
                    is_vertex=is_vertex,
                    is_probe=True,
                )
                resp = await self._post_json(url, headers, fallback_payload, timeout_s=20.0)
                if resp.status_code != 200:
                    raise classify_anthropic_http_error(resp.status_code, resp.text)
                supports_reasoning = False
            else:
                raise err

        try:
            data = resp.json()
        except ValueError as exc:
            raise AiError(AiErrorKind.MODEL, "Claude 모델 검증 응답이 유효한 JSON이 아닙니다.") from exc

        parse_anthropic_response(data, clean_mid, require_complete_stop=True)
        return DiscoveredModel(
            model_id=clean_mid,
            display_name=clean_model_label(clean_mid),
            supports_reasoning=supports_reasoning,
        )
