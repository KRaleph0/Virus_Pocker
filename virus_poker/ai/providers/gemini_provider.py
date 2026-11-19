"""Google AI Studio (Gemini API) 및 Vertex AI (Gemini · Grok · DeepSeek) Provider 구현 모듈.

설계 원칙 (명세 6.1, 6.2, 12.2, 12.3, 구현 계획 3-1, 3-2, 3-5):
- AI Studio(`endpoint == "gemini"`)는 `x-goog-api-key` 헤더로 호출하고,
  Vertex AI(`endpoint == "vertex"`)는 `VertexAuthManager`를 통해 발급·캐시된
  OAuth2 Bearer 토큰과 리전별 엔드포인트로 호출한다.
- 추론 수준은 모델 스펙의 `thinking_level`(`thinkingLevel`) 또는
  `thinking_budget`(`thinkingBudget`)을 `generationConfig.thinkingConfig`로 변환한다.
- 추론 파라미터 비호환으로 인한 400 오류는 `is_reasoning_param_error=True`로 분류하여
  상위 `AiRunner` 및 `probe_model`이 추론 파라미터 제거 폴백 및 캐싱을 수행할 수 있게 한다.
- 응답 토큰 집계 시 `candidatesTokenCount`와 내부 사고 토큰(`thoughtsTokenCount`)을 합산한다.
"""
from __future__ import annotations

from copy import deepcopy
import logging
import os
from typing import Any

import httpx

from ..catalog import ModelCatalog, clean_model_label, load_catalog, synthesize_dynamic_model
from ..errors import AiError, AiErrorKind
from ..levels import ReasoningLevel
from .base import DiscoveredModel, ProviderRequest, ProviderResult
from .openai_provider import build_openai_payload, parse_openai_response
from .vertex_auth import VertexAuthManager, vertex_base_url, validate_vertex_model

AI_STUDIO_BASE_URL = "https://generativelanguage.googleapis.com"
DEFAULT_MAX_OUTPUT_TOKENS = 2048
PROBE_MAX_OUTPUT_TOKENS = 512
_AI_LOG = logging.getLogger("virus_poker.ai.provider")

# AI Studio models.list에서 제외할 비텍스트·구버전·특수 목적 키워드
_EXCLUDED_GEMINI_SUBSTRINGS = (
    "tts",
    "image",
    "imagen",
    "vision",
    "embedding",
    "aqa",
    "veo",
    "audio",
    "transcribe",
    "banana",
    "customtools",
    "live",
    "learnlm",
    "gemma",
    "gemini-1.0",
    "gemini-1.5",
    "-001",
    "robotics",
    "computer-use",
)

_REASONING_ERROR_KEYWORDS = (
    "thinking",
    "thinkingconfig",
    "thinkinglevel",
    "thinkingbudget",
    "reasoning",
    "reasoning_effort",
    "effort",
    "budget_tokens",
    "chat_template_kwargs",
    "enable_thinking",
)


def is_vertex_responses_model(model_or_id: Any) -> bool:
    """Vertex AI의 stateless Responses API(/publishers/meta/v1/responses)를 사용하는 모델(Meta Muse 등)인지 판별한다."""
    if hasattr(model_or_id, "api_style"):
        if model_or_id.api_style == "openai_responses":
            return True
        if model_or_id.api_style in ("openai_chat_completions", "gemini_generate_content"):
            return False
    mid = (getattr(model_or_id, "model_id", None) or str(model_or_id or "")).strip().lower()
    if mid.startswith("vertex/"):
        mid = mid[len("vertex/") :]
    if mid.startswith("models/"):
        mid = mid[len("models/") :]
    return "muse" in mid or "ember" in mid


def normalize_vertex_responses_model_id(model_id: str) -> str:
    """Vertex AI Meta Responses API용 배어 모델 ID(예: 'muse-ember-1.0')로 정규화한다."""
    mid = (model_id or "").strip()
    if mid.lower().startswith("vertex/"):
        mid = mid[len("vertex/") :]
    if mid.lower().startswith("models/"):
        mid = mid[len("models/") :]
    if mid.lower().startswith("meta/"):
        mid = mid[len("meta/") :]
    return mid


def build_vertex_responses_payload(
    req: ProviderRequest,
    *,
    is_probe: bool = False,
) -> dict[str, Any]:
    """Vertex AI Meta Responses API 페이로드를 생성한다(stateless, store 미전송)."""
    payload = build_openai_payload(req, is_probe=is_probe)
    payload["model"] = normalize_vertex_responses_model_id(req.model.model_id)
    payload.pop("store", None)
    return payload


def is_vertex_openapi_model(model_or_id: Any) -> bool:
    """Vertex AI의 OpenAI 호환 서버리스 엔드포인트(/endpoints/openapi/chat/completions)를 사용하는 파트너 모델(DeepSeek 등)인지 판별한다."""
    if is_vertex_responses_model(model_or_id):
        return False
    if hasattr(model_or_id, "api_style"):
        if model_or_id.api_style == "openai_chat_completions":
            return True
        if model_or_id.api_style == "gemini_generate_content":
            return False
    mid = (getattr(model_or_id, "model_id", None) or str(model_or_id or "")).strip().lower()
    if mid.startswith("vertex/"):
        mid = mid[len("vertex/") :]
    if mid.startswith("models/"):
        mid = mid[len("models/") :]
    return (
        mid.startswith("xai/")
        or "grok" in mid
        or mid.startswith("deepseek-ai/")
        or "deepseek" in mid
        or mid.startswith("meta/")
        or "llama" in mid
        or "gpt-oss" in mid
        or mid.startswith("z-ai/")
        or "glm" in mid
    )


def normalize_vertex_openapi_model_id(model_id: str) -> str:
    """Vertex AI OpenAI 호환 엔드포인트용 모델 식별자(예: 'xai/grok-4.7', 'deepseek-ai/deepseek-v4.1-flash-1017-maas')로 정규화한다."""
    mid = (model_id or "").strip()
    if mid.lower().startswith("vertex/"):
        mid = mid[len("vertex/") :]
    if mid.lower().startswith("models/"):
        mid = mid[len("models/") :]
    # grok-4-7 -> grok-4.7 정규화
    if "grok-" in mid.lower() and not mid.lower().startswith("xai/"):
        mid = f"xai/{mid}"
    mid = mid.replace("grok-4-7", "grok-4.7").replace("grok-4-6", "grok-4.6").replace("grok-4-3", "grok-4.3")
    if "deepseek" in mid.lower() and not mid.lower().startswith("deepseek-ai/"):
        mid = f"deepseek-ai/{mid}"
    return mid


def build_vertex_openapi_payload(
    req: ProviderRequest,
    *,
    is_probe: bool = False,
) -> dict[str, Any]:
    """Vertex AI OpenAI 호환 엔드포인트(Grok, DeepSeek 등)용 Chat Completions 페이로드를 생성한다."""
    messages: list[dict[str, str]] = []
    if req.system and req.system.strip():
        messages.append({"role": "system", "content": req.system.strip()})
    messages.append({"role": "user", "content": req.user})

    payload: dict[str, Any] = {
        "model": normalize_vertex_openapi_model_id(req.model.model_id),
        "messages": messages,
    }
    if is_probe and not (req.model.default_location and req.model.supports_reasoning):
        # 일반 게임 호출에서는 출력 토큰 인위 상한을 두지 않고, 비추론 단건 검증만 짧게 제한한다.
        payload["max_tokens"] = PROBE_MAX_OUTPUT_TOKENS
    if not is_probe:
        payload["response_format"] = {"type": "json_object"}

    reasoning_val = (
        req.reasoning.value
        if isinstance(req.reasoning, ReasoningLevel)
        else str(req.reasoning).strip().lower()
    )
    if reasoning_val and reasoning_val != "none" and req.model.supports_reasoning:
        # DeepSeek 실험 튜닝용 환경변수 오버라이드(미설정 시 models.json 그대로 사용)
        ds_override = os.getenv("VP_DEEPSEEK_REASONING", "").strip().lower()
        if ds_override and "deepseek" in (req.model.model_id or "").lower():
            if ds_override in ("off", "none", "0", "false"):
                pass
            elif ds_override.isdigit():
                effort_num = max(1, min(100, int(ds_override)))
                payload["chat_template_kwargs"] = {
                    "thinking": True,
                    "reasoning_effort": effort_num,
                }
            else:
                payload["chat_template_kwargs"] = {
                    "thinking": True,
                    "reasoning_effort": ds_override,
                }
        else:
            spec_reasoning = req.model.reasoning if isinstance(req.model.reasoning, dict) else {}
            level_cfg = spec_reasoning.get(reasoning_val, {})
            # 모델이 명시한 옵션만 전송한다. 사고 모드와 추론 강도는 서로 다른 기능이다.
            if isinstance(level_cfg, dict):
                for key in ("reasoning_effort", "chat_template_kwargs"):
                    if key in level_cfg:
                        payload[key] = deepcopy(level_cfg[key])

    return payload


def is_gemini_model_candidate(
    model_id: str,
    supported_methods: list[str] | None = None,
) -> bool:
    """AI Studio 모델 목록에서 게임용 텍스트/추론 생성에 적합한 Gemini 모델인지 판별한다."""
    mid = model_id.strip().lower()
    if mid.startswith("models/"):
        mid = mid[len("models/") :]
    if not mid.startswith("gemini-"):
        return False
    if any(excluded in mid for excluded in _EXCLUDED_GEMINI_SUBSTRINGS):
        return False
    if supported_methods is not None:
        if "generateContent" not in supported_methods:
            return False
    return True


def build_gemini_payload(
    req: ProviderRequest,
    *,
    is_probe: bool = False,
) -> dict[str, Any]:
    """ProviderRequest를 Gemini generateContent JSON 페이로드로 변환한다."""
    gen_cfg: dict[str, Any] = {}
    if is_probe:
        gen_cfg["maxOutputTokens"] = PROBE_MAX_OUTPUT_TOKENS
    else:
        gen_cfg["responseMimeType"] = "application/json"

    reasoning_val = (
        req.reasoning.value
        if isinstance(req.reasoning, ReasoningLevel)
        else str(req.reasoning).strip().lower()
    )

    if reasoning_val and reasoning_val != "none" and req.model.supports_reasoning:
        spec_reasoning = req.model.reasoning if isinstance(req.model.reasoning, dict) else {}
        level_cfg = spec_reasoning.get(reasoning_val, {})
        t_cfg = (
            level_cfg.get("thinking_config")
            or level_cfg.get("thinkingConfig")
            or {}
            if isinstance(level_cfg, dict)
            else {}
        )
        if "thinking_budget" in t_cfg or "thinkingBudget" in t_cfg:
            budget = int(
                t_cfg["thinking_budget"]
                if "thinking_budget" in t_cfg
                else t_cfg["thinkingBudget"]
            )
            gen_cfg["thinkingConfig"] = {"thinkingBudget": budget}
            gen_cfg["maxOutputTokens"] = max(gen_cfg.get("maxOutputTokens", 0), budget + 1024)
        else:
            t_level = str(
                t_cfg.get("thinking_level")
                or t_cfg.get("thinkingLevel")
                or reasoning_val
            )
            gen_cfg["thinkingConfig"] = {"thinkingLevel": t_level}

    payload: dict[str, Any] = {
        "contents": [
            {
                "role": "user",
                "parts": [{"text": req.user}],
            }
        ],
        "generationConfig": gen_cfg,
    }
    if req.system and req.system.strip():
        payload["systemInstruction"] = {
            "parts": [{"text": req.system}],
        }
    return payload


def classify_gemini_http_error(status_code: int, body_text: str) -> AiError:
    """Gemini REST API HTTP 오류 상태 코드와 응답 본문을 AiError로 분류한다."""
    msg_detail = ""
    status_str = ""
    try:
        parsed = httpx.Response(status_code, text=body_text).json()
        if isinstance(parsed, dict) and isinstance(parsed.get("error"), dict):
            err_obj = parsed["error"]
            msg_detail = str(err_obj.get("message") or "")
            status_str = str(err_obj.get("status") or "")
    except Exception:
        msg_detail = body_text or ""

    combined_lower = f"{status_str} {msg_detail}".lower()

    # 1. 400 Bad Request 중 추론 파라미터 비호환 판별
    if status_code == 400:
        if any(kw in combined_lower for kw in _REASONING_ERROR_KEYWORDS):
            return AiError(
                AiErrorKind.MODEL,
                "해당 모델은 추론 수준 파라미터(thinkingConfig)를 지원하지 않습니다.",
                is_reasoning_param_error=True,
            )
        if "api_key_invalid" in combined_lower or "api key not valid" in combined_lower:
            return AiError(
                AiErrorKind.AUTH,
                "Gemini API 키가 유효하지 않습니다. 키를 확인하세요.",
            )
        return AiError(
            AiErrorKind.MODEL,
            "Gemini 모델 요청 파라미터가 호환되지 않습니다.",
            is_reasoning_param_error=False,
        )

    # 2. 401 / 403 인증 및 권한 실패 (단, 할당량 초과 메시지가 명시된 경우 LIMIT)
    if status_code in (401, 403):
        if "resource_exhausted" in combined_lower or "quota" in combined_lower:
            return AiError(
                AiErrorKind.LIMIT,
                "Gemini API 할당량 또는 호출 한도를 초과했습니다.",
            )
        return AiError(
            AiErrorKind.AUTH,
            "Gemini API 인증이 거부되었거나 모델 접근 권한이 없습니다.",
        )

    # 3. 404 모델 또는 리전 없음
    if status_code == 404:
        return AiError(
            AiErrorKind.MODEL,
            "요청한 Gemini 모델을 찾을 수 없거나 선택한 리전에서 지원하지 않습니다.",
        )

    # 4. 429 호출 제한 / 할당량 초과
    if status_code == 429:
        return AiError(
            AiErrorKind.LIMIT,
            "Gemini API 호출 한도(429)에 도달했습니다.",
        )

    # 5. 5xx 또는 408 서버·일시 오류
    if status_code >= 500 or status_code == 408:
        return AiError(
            AiErrorKind.TEMPORARY,
            f"Gemini 서버에 일시적인 오류(HTTP {status_code})가 발생했습니다.",
        )

    return AiError(
        AiErrorKind.TEMPORARY,
        f"Gemini API 호출 중 예상치 못한 오류(HTTP {status_code})가 발생했습니다.",
    )


def parse_gemini_response(
    data: dict[str, Any],
    model_id: str,
    *,
    require_stop_reason: bool = False,
) -> ProviderResult:
    """Gemini generateContent 응답 JSON에서 텍스트와 토큰 사용량을 추출한다."""
    if not isinstance(data, dict):
        raise AiError(AiErrorKind.OUTPUT, "Gemini 응답이 올바른 JSON 객체가 아닙니다.")

    candidates = data.get("candidates")
    if not isinstance(candidates, list) or not candidates:
        raise AiError(AiErrorKind.OUTPUT, "Gemini 응답에 생성된 후보(candidates)가 없습니다.")

    first = candidates[0] if isinstance(candidates[0], dict) else {}
    finish_reason = str(first.get("finishReason") or "STOP").upper()
    if require_stop_reason and finish_reason not in ("STOP", ""):
        raise AiError(
            AiErrorKind.MODEL,
            f"모델 검증 응답이 정상 종료되지 않았습니다(finishReason={finish_reason}).",
        )

    content = first.get("content") if isinstance(first.get("content"), dict) else {}
    parts = content.get("parts") if isinstance(content.get("parts"), list) else []

    # 사고 과정(thought=True) 파트를 제외한 실제 출력 텍스트 추출
    non_thought_texts: list[str] = []
    all_texts: list[str] = []
    for p in parts:
        if isinstance(p, dict) and isinstance(p.get("text"), str):
            all_texts.append(p["text"])
            if not p.get("thought"):
                non_thought_texts.append(p["text"])

    text = "".join(non_thought_texts).strip() or "".join(all_texts).strip()
    if not text:
        if finish_reason == "MAX_TOKENS":
            raise AiError(
                AiErrorKind.OUTPUT,
                "모델 응답이 출력 토큰 한도(MAX_TOKENS)로 인해 잘렸습니다.",
            )
        raise AiError(AiErrorKind.OUTPUT, "Gemini 응답에 텍스트 내용이 없습니다.")

    usage = data.get("usageMetadata") if isinstance(data.get("usageMetadata"), dict) else {}
    input_tokens = int(usage.get("promptTokenCount") or 0)
    output_tokens = int(usage.get("candidatesTokenCount") or 0) + int(
        usage.get("thoughtsTokenCount") or 0
    )

    return ProviderResult(
        text=text,
        model_id=str(data.get("modelVersion") or model_id),
        input_tokens=input_tokens,
        output_tokens=output_tokens,
    )


def parse_vertex_openapi_response(
    data: dict[str, Any],
    model_id: str,
    *,
    require_stop_reason: bool = False,
) -> ProviderResult:
    """Vertex AI OpenAI 호환 엔드포인트(Grok, DeepSeek 등) 응답에서 텍스트와 토큰 사용량을 추출한다."""
    if not isinstance(data, dict):
        raise AiError(AiErrorKind.OUTPUT, "Vertex OpenAPI 응답이 올바른 JSON 객체가 아닙니다.")

    choices = data.get("choices")
    if not isinstance(choices, list) or not choices:
        raise AiError(AiErrorKind.OUTPUT, "Vertex OpenAPI 응답에 choices가 없습니다.")

    first = choices[0] if isinstance(choices[0], dict) else {}
    finish_reason = str(first.get("finish_reason") or "stop").lower()
    if require_stop_reason and finish_reason not in ("stop", ""):
        raise AiError(
            AiErrorKind.MODEL,
            f"모델 검증 응답이 정상 종료되지 않았습니다(finish_reason={finish_reason}).",
        )

    msg = first.get("message") if isinstance(first.get("message"), dict) else {}
    content = msg.get("content")
    text = content.strip() if isinstance(content, str) else ""
    # 일부 MaaS 응답은 사고 내용을 content 앞에 넣는다. 행동 JSON에 섞이지 않게 제거한다.
    if "</think>" in text:
        text = text.rsplit("</think>", 1)[1].strip()
    elif text.startswith("<think>"):
        text = ""
    if finish_reason not in ("stop", ""):
        if finish_reason == "length":
            raise AiError(AiErrorKind.OUTPUT, "모델 응답이 출력 토큰 한도(length)로 인해 잘렸습니다.")
        raise AiError(AiErrorKind.OUTPUT, "Vertex AI 모델의 최종 응답이 정상 종료되지 않았습니다.")
    if not text:
        raise AiError(AiErrorKind.OUTPUT, "Vertex OpenAPI 응답에 텍스트 내용이 없습니다.")

    usage = data.get("usage") if isinstance(data.get("usage"), dict) else {}
    input_tokens = int(usage.get("prompt_tokens") or 0)
    output_tokens = int(usage.get("completion_tokens") or 0)

    return ProviderResult(
        text=text,
        model_id=str(data.get("model") or model_id),
        input_tokens=input_tokens,
        output_tokens=output_tokens,
    )


class GeminiProvider:
    """Google AI Studio 및 Vertex AI(Gemini · Grok · DeepSeek 파트너 모델) 통합 Provider."""

    def __init__(
        self,
        ai_studio_base_url: str = AI_STUDIO_BASE_URL,
        vertex_auth: VertexAuthManager | None = None,
        http_client: httpx.AsyncClient | None = None,
        meta_by_credential: dict[str, dict[str, Any]] | None = None,
        catalog: ModelCatalog | None = None,
    ) -> None:
        self.ai_studio_base_url = ai_studio_base_url.rstrip("/")
        self.vertex_auth = vertex_auth if vertex_auth is not None else VertexAuthManager(http_client=http_client)
        self._http_client = http_client
        self._meta_by_credential = meta_by_credential or {}
        self.catalog = catalog if catalog is not None else load_catalog()

    @staticmethod
    def _is_vertex_request(req: ProviderRequest, secret: str) -> bool:
        if req.model.endpoint == "vertex" or req.model.provider == "vertex":
            return True
        return secret.strip().startswith("{")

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
                "AI API 요청 시간이 초과되었습니다.",
            ) from exc
        except httpx.HTTPError as exc:
            raise AiError(
                AiErrorKind.TEMPORARY,
                "AI API 네트워크 연결 중 일시 오류가 발생했습니다.",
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
                "Gemini 모델 목록 조회 시간이 초과되었습니다.",
            ) from exc
        except httpx.HTTPError as exc:
            raise AiError(
                AiErrorKind.TEMPORARY,
                "Gemini 서버에 연결할 수 없습니다.",
            ) from exc

    async def _prepare_url_and_headers(
        self,
        model_id: str,
        secret: str,
        is_vertex: bool,
        meta: dict[str, Any] | None,
        timeout_s: float,
        model_spec: Any | None = None,
    ) -> tuple[str, dict[str, str]]:
        clean_mid = model_id.strip()
        if clean_mid.startswith("models/"):
            clean_mid = clean_mid[len("models/") :]

        if is_vertex:
            validate_vertex_model(clean_mid)
            # 지갑 메타데이터는 보존하고 지원 모델의 호출 리전을 우선한다.
            req_meta = dict(meta) if meta else {}
            if model_spec and getattr(model_spec, "default_location", None):
                req_meta["location"] = model_spec.default_location

            token, v_info = await self.vertex_auth.get_access_token(
                secret,
                meta=req_meta,
                timeout_s=min(timeout_s, 15.0),
            )
            base = vertex_base_url(v_info.location)
            if is_vertex_responses_model(model_spec or clean_mid):
                url = (
                    f"{base}/v1/projects/{v_info.project_id}"
                    f"/locations/{v_info.location}/publishers/meta/v1/responses"
                )
            elif is_vertex_openapi_model(model_spec or clean_mid):
                url = (
                    f"{base}/v1/projects/{v_info.project_id}"
                    f"/locations/{v_info.location}/endpoints/openapi/chat/completions"
                )
            else:
                url = (
                    f"{base}/v1beta1/projects/{v_info.project_id}"
                    f"/locations/{v_info.location}/publishers/google"
                    f"/models/{clean_mid}:generateContent"
                )
            headers = {
                "Authorization": f"Bearer {token}",
                "Content-Type": "application/json",
            }
            return url, headers

        if not isinstance(secret, str) or not secret.strip():
            raise AiError(AiErrorKind.AUTH, "Gemini API 키가 비어 있습니다.")
        url = f"{self.ai_studio_base_url}/v1beta/models/{clean_mid}:generateContent"
        headers = {
            "x-goog-api-key": secret.strip(),
            "Content-Type": "application/json",
        }
        return url, headers

    async def complete(
        self,
        req: ProviderRequest,
        secret: str,
        meta: dict[str, Any] | None = None,
    ) -> ProviderResult:
        is_vertex = self._is_vertex_request(req, secret)
        use_responses = is_vertex and is_vertex_responses_model(req.model)
        use_openapi = is_vertex and not use_responses and is_vertex_openapi_model(req.model)
        url, headers = await self._prepare_url_and_headers(
            model_id=req.model.model_id,
            secret=secret,
            is_vertex=is_vertex,
            meta=meta,
            timeout_s=req.timeout_s,
            model_spec=req.model,
        )
        if use_responses:
            payload = build_vertex_responses_payload(req, is_probe=False)
        elif use_openapi:
            payload = build_vertex_openapi_payload(req, is_probe=False)
        else:
            payload = build_gemini_payload(req, is_probe=False)
        resp = await self._post_json(url, headers, payload, timeout_s=req.timeout_s)
        if resp.status_code == 200:
            _AI_LOG.info(
                "AI HTTP response provider=%s model=%s status=200",
                "vertex" if is_vertex else "gemini", req.model.model_id,
            )
        else:
            _AI_LOG.warning(
                "AI HTTP error provider=%s model=%s status=%d",
                "vertex" if is_vertex else "gemini", req.model.model_id, resp.status_code,
            )
            if is_vertex and resp.status_code == 401:
                self.vertex_auth.invalidate(secret)
            raise self._classify_error(resp, is_vertex)

        try:
            data = resp.json()
        except ValueError as exc:
            raise AiError(
                AiErrorKind.OUTPUT,
                "Gemini 서버가 유효하지 않은 JSON 응답을 반환했습니다.",
            ) from exc

        if use_responses:
            return parse_openai_response(data, req.model.model_id, require_completed=False)
        if use_openapi:
            return parse_vertex_openapi_response(data, req.model.model_id, require_stop_reason=False)
        return parse_gemini_response(data, req.model.model_id, require_stop_reason=False)

    async def list_models(
        self,
        secret: str,
        meta: dict[str, Any] | None = None,
    ) -> list[DiscoveredModel]:
        """AI Studio 모델 목록을 조회·필터링하거나 Vertex 서비스 계정 토큰 발급을 검증한다."""
        if not isinstance(secret, str) or not secret.strip():
            raise AiError(AiErrorKind.AUTH, "인증 비밀 값이 비어 있습니다.")

        # Vertex 서비스 계정인 경우: OAuth 토큰 발급으로 자격증명을 검증하고 정적/Probe 트랙 사용
        if secret.strip().startswith("{"):
            await self.vertex_auth.get_access_token(secret, meta=meta, timeout_s=15.0)
            return []

        url = f"{self.ai_studio_base_url}/v1beta/models?pageSize=100"
        headers = {"x-goog-api-key": secret.strip()}
        resp = await self._get_json(url, headers, timeout_s=15.0)
        if resp.status_code != 200:
            raise classify_gemini_http_error(resp.status_code, resp.text)

        try:
            body = resp.json()
        except ValueError as exc:
            raise AiError(
                AiErrorKind.TEMPORARY,
                "Gemini 모델 목록 응답을 해석할 수 없습니다.",
            ) from exc

        raw_models = body.get("models", []) if isinstance(body, dict) else []
        discovered: list[DiscoveredModel] = []
        seen: set[str] = set()

        for item in raw_models:
            if not isinstance(item, dict):
                continue
            name = str(item.get("name") or "").strip()
            if not name:
                continue
            model_id = name[len("models/") :] if name.startswith("models/") else name
            methods = (
                item.get("supportedGenerationMethods")
                or item.get("supported_actions")
                or []
            )
            if not isinstance(methods, list):
                methods = []
            if not is_gemini_model_candidate(model_id, methods):
                continue
            if model_id in seen:
                continue
            seen.add(model_id)

            display_name = item.get("displayName") or item.get("display_name")
            clean_disp = str(display_name).strip() if isinstance(display_name, str) and display_name.strip() else None
            discovered.append(
                DiscoveredModel(
                    model_id=model_id,
                    display_name=clean_disp,
                    supports_reasoning=True,
                )
            )
        return discovered

    async def probe_model(
        self,
        model_id: str,
        secret: str,
        meta: dict[str, Any] | None = None,
    ) -> DiscoveredModel:
        """단건 생성 요청을 보내 모델 호출 가능 여부, 추론 파라미터 지원 여부 및 정상 종료(STOP)를 검증한다."""
        if not isinstance(model_id, str) or not model_id.strip():
            raise AiError(AiErrorKind.MODEL, "검증할 모델 ID를 입력하세요.")

        clean_mid = model_id.strip()
        if clean_mid.startswith("models/"):
            clean_mid = clean_mid[len("models/") :]

        is_vertex = secret.strip().startswith("{")
        provider_name = "vertex" if is_vertex else "gemini"
        spec = next((m for m in self.catalog.all()
                     if m.endpoint == provider_name and (m.model_id == clean_mid or m.key == f"{provider_name}/{clean_mid}")), None)
        if spec is None:
            spec = synthesize_dynamic_model(clean_mid, provider=provider_name)
        clean_mid = spec.model_id
        use_responses = is_vertex and is_vertex_responses_model(spec)
        use_openapi = is_vertex and not use_responses and is_vertex_openapi_model(spec)

        url, headers = await self._prepare_url_and_headers(
            model_id=clean_mid,
            secret=secret,
            is_vertex=is_vertex,
            meta=meta,
            timeout_s=20.0,
            model_spec=spec,
        )

        probe_req = ProviderRequest(
            model=spec,
            reasoning=ReasoningLevel.LOW,
            system="You are a readiness probe.",
            user="Reply with OK.",
            timeout_s=20.0,
        )
        if use_responses:
            payload = build_vertex_responses_payload(probe_req, is_probe=True)
        elif use_openapi:
            payload = build_vertex_openapi_payload(probe_req, is_probe=True)
        else:
            payload = build_gemini_payload(probe_req, is_probe=True)
        resp = await self._post_json(url, headers, payload, timeout_s=20.0)

        supports_reasoning = spec.supports_reasoning
        if resp.status_code == 200:
            _AI_LOG.info(
                "AI HTTP response provider=%s model=%s status=200 probe=True",
                "vertex" if is_vertex else "gemini", clean_mid,
            )
        else:
            _AI_LOG.warning(
                "AI HTTP error provider=%s model=%s status=%d",
                "vertex" if is_vertex else "gemini", clean_mid, resp.status_code,
            )
            if is_vertex and resp.status_code == 401:
                self.vertex_auth.invalidate(secret)
            err = self._classify_error(resp, is_vertex)
            if err.is_reasoning_param_error:
                # 추론 파라미터 미지원 모델인 경우 추론 설정을 제거하고 1회 재검증
                fallback_req = ProviderRequest(
                    model=spec,
                    reasoning="none",
                    system="You are a readiness probe.",
                    user="Reply with OK.",
                    timeout_s=20.0,
                )
                if use_responses:
                    fallback_payload = build_vertex_responses_payload(fallback_req, is_probe=True)
                elif use_openapi:
                    fallback_payload = build_vertex_openapi_payload(fallback_req, is_probe=True)
                else:
                    fallback_payload = build_gemini_payload(fallback_req, is_probe=True)
                resp = await self._post_json(url, headers, fallback_payload, timeout_s=20.0)
                if resp.status_code != 200:
                    raise self._classify_error(resp, is_vertex)
                supports_reasoning = False
            else:
                raise err

        try:
            data = resp.json()
        except ValueError as exc:
            raise AiError(AiErrorKind.MODEL, "모델 검증 응답이 유효한 JSON이 아닙니다.") from exc

        if use_responses:
            parse_openai_response(data, clean_mid, require_completed=True)
        elif use_openapi:
            parse_vertex_openapi_response(data, clean_mid, require_stop_reason=True)
        else:
            parse_gemini_response(data, clean_mid, require_stop_reason=True)
        return DiscoveredModel(
            model_id=clean_mid,
            display_name=spec.label if not spec.is_dynamic else clean_model_label(clean_mid),
            supports_reasoning=supports_reasoning,
        )

    @staticmethod
    def _classify_error(resp: httpx.Response, is_vertex: bool) -> AiError:
        """공급자 응답 본문이나 자격증명을 노출하지 않고 MaaS 오류를 안내한다."""
        error = classify_gemini_http_error(resp.status_code, resp.text)
        if not is_vertex:
            return error
        messages = {
            400: "Vertex AI 요청 옵션이 모델과 호환되지 않습니다(HTTP 400).",
            401: "Vertex AI 인증이 만료되었거나 거부되었습니다. 다시 연결하세요(HTTP 401).",
            403: "Vertex AI 모델 사용 설정 또는 서비스 계정 권한을 확인하세요(HTTP 403).",
            404: "Vertex AI 모델 ID·리전 또는 모델 제공 여부를 확인하세요(HTTP 404).",
            429: "Vertex AI 호출 한도 또는 가용 처리량을 초과했습니다(HTTP 429).",
        }
        return AiError(error.kind, messages.get(resp.status_code,
                       f"Vertex AI 호출에 실패했습니다(HTTP {resp.status_code})."),
                       is_reasoning_param_error=error.is_reasoning_param_error)
