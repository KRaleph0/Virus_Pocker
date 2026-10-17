"""OpenAI Responses API 기반 Provider 구현 모듈.

설계 원칙 (명세 6.1, 6.2, 12.2, 12.3, 구현 계획 3-3, 3-5):
- OpenAI Responses API(`POST /v1/responses`)를 사용하며 `Authorization: Bearer <key>`로 인증한다.
- 추론 수준은 `reasoning: {"effort": "low" | "medium" | "high"}`로 전달한다.
- Responses API의 최소 출력 토큰 제약(`max_output_tokens >= 16`)을 항상 보장하며,
  내부 추론 토큰이 출력 한도에 합산되는 점을 고려해 여유 있는 상한을 둔다.
- `/v1/models` 조회 시 허용 접두사(`^gpt-[4-9]`, `^o[1-9]`) 화이트리스트와
  비호환 변종(`realtime`, `audio`, `search`, 날짜 스냅샷 등) 차단 필터를 적용한다.
- 추론 파라미터 비호환 400 오류는 `is_reasoning_param_error=True`로 분류하여
  상위 러너 및 `probe_model`이 추론 파라미터 제거 재시도 및 캐싱을 수행할 수 있게 한다.
"""
from __future__ import annotations

import re
from typing import Any

import httpx

from ..catalog import clean_model_label, synthesize_dynamic_model
from ..errors import AiError, AiErrorKind
from ..levels import ReasoningLevel
from .base import DiscoveredModel, ProviderRequest, ProviderResult

OPENAI_BASE_URL = "https://api.openai.com"
MIN_OPENAI_OUTPUT_TOKENS = 16
DEFAULT_MAX_OUTPUT_TOKENS = 2048
PROBE_MAX_OUTPUT_TOKENS = 256

_OPENAI_ALLOWED_PREFIX_RE = re.compile(r"^(gpt-[4-9]|o[1-9])", re.IGNORECASE)
_OPENAI_DATE_SNAPSHOT_RE = re.compile(r"-\d{4}-\d{2}-\d{2}$")

_EXCLUDED_OPENAI_SUBSTRINGS = (
    "realtime",
    "audio",
    "transcribe",
    "tts",
    "search",
    "instruct",
    "moderation",
    "computer-use",
    "image",
    "vision",
    "embedding",
    "whisper",
    "dall-e",
    "babbage",
    "davinci",
)

_REASONING_ERROR_KEYWORDS = (
    "reasoning",
    "reasoning.effort",
    "effort",
    "thinking",
)


def is_openai_model_candidate(model_id: str) -> bool:
    """OpenAI /v1/models 응답에서 게임용 텍스트·추론 생성이 가능한 모델인지 필터링한다."""
    mid = model_id.strip().lower()
    if not mid:
        return False
    if not _OPENAI_ALLOWED_PREFIX_RE.match(mid):
        return False
    if _OPENAI_DATE_SNAPSHOT_RE.search(mid):
        return False
    if any(excluded in mid for excluded in _EXCLUDED_OPENAI_SUBSTRINGS):
        return False
    return True


def build_openai_payload(
    req: ProviderRequest,
    *,
    is_probe: bool = False,
    max_output_tokens: int | None = None,
) -> dict[str, Any]:
    """ProviderRequest를 OpenAI Responses API JSON 페이로드로 변환한다."""
    target_max = (
        max_output_tokens
        if max_output_tokens is not None
        else (PROBE_MAX_OUTPUT_TOKENS if is_probe else DEFAULT_MAX_OUTPUT_TOKENS)
    )
    safe_max_tokens = max(MIN_OPENAI_OUTPUT_TOKENS, int(target_max))

    payload: dict[str, Any] = {
        "model": req.model.model_id,
        "input": req.user,
        "max_output_tokens": safe_max_tokens,
    }
    if req.system and req.system.strip():
        payload["instructions"] = req.system

    if not is_probe:
        payload["text"] = {"format": {"type": "json_object"}}

    reasoning_val = (
        req.reasoning.value
        if isinstance(req.reasoning, ReasoningLevel)
        else str(req.reasoning).strip().lower()
    )
    if reasoning_val and reasoning_val != "none" and req.model.supports_reasoning:
        spec_reasoning = req.model.reasoning if isinstance(req.model.reasoning, dict) else {}
        level_cfg = spec_reasoning.get(reasoning_val, {})
        r_obj = level_cfg.get("reasoning") if isinstance(level_cfg, dict) else None
        effort = (
            str(r_obj.get("effort"))
            if isinstance(r_obj, dict) and r_obj.get("effort")
            else reasoning_val
        )
        payload["reasoning"] = {"effort": effort}

    return payload


def classify_openai_http_error(status_code: int, body_text: str) -> AiError:
    """OpenAI HTTP 오류 상태 코드와 응답 본문을 AiError로 분류한다."""
    msg_detail = ""
    err_code = ""
    err_param = ""
    err_type = ""
    try:
        parsed = httpx.Response(status_code, text=body_text).json()
        if isinstance(parsed, dict) and isinstance(parsed.get("error"), dict):
            err_obj = parsed["error"]
            msg_detail = str(err_obj.get("message") or "")
            err_code = str(err_obj.get("code") or "")
            err_param = str(err_obj.get("param") or "")
            err_type = str(err_obj.get("type") or "")
    except Exception:
        msg_detail = body_text or ""

    combined_lower = f"{err_code} {err_param} {err_type} {msg_detail}".lower()

    if status_code == 400:
        if any(kw in combined_lower for kw in _REASONING_ERROR_KEYWORDS):
            return AiError(
                AiErrorKind.MODEL,
                "해당 OpenAI 모델은 추론 수준 파라미터(reasoning.effort)를 지원하지 않습니다.",
                is_reasoning_param_error=True,
            )
        if "invalid_api_key" in combined_lower:
            return AiError(
                AiErrorKind.AUTH,
                "OpenAI API 키가 유효하지 않습니다. 키를 확인해 주세요.",
            )
        if "insufficient_quota" in combined_lower or "billing" in combined_lower:
            return AiError(
                AiErrorKind.LIMIT,
                "OpenAI 계정의 크레딧 또는 결제 한도가 부족합니다.",
            )
        return AiError(
            AiErrorKind.MODEL,
            "OpenAI 모델 요청 파라미터가 호환되지 않습니다.",
            is_reasoning_param_error=False,
        )

    if status_code in (401, 403):
        return AiError(
            AiErrorKind.AUTH,
            "OpenAI API 인증이 거부되었거나 해당 모델에 접근 권한이 없습니다.",
        )

    if status_code == 404:
        return AiError(
            AiErrorKind.MODEL,
            "요청한 OpenAI 모델을 찾을 수 없습니다.",
        )

    if status_code == 429:
        return AiError(
            AiErrorKind.LIMIT,
            "OpenAI API 호출 한도 또는 크레딧 한도(429)에 도달했습니다.",
        )

    if status_code >= 500 or status_code == 408:
        return AiError(
            AiErrorKind.TEMPORARY,
            f"OpenAI 서버에 일시적인 오류(HTTP {status_code})가 발생했습니다.",
        )

    return AiError(
        AiErrorKind.TEMPORARY,
        f"OpenAI API 호출 중 예상치 못한 오류(HTTP {status_code})가 발생했습니다.",
    )


def parse_openai_response(
    data: dict[str, Any],
    model_id: str,
    *,
    require_completed: bool = False,
) -> ProviderResult:
    """OpenAI Responses API 응답 JSON에서 출력 텍스트와 토큰 사용량을 추출한다."""
    if not isinstance(data, dict):
        raise AiError(AiErrorKind.OUTPUT, "OpenAI 응답이 올바른 JSON 객체가 아닙니다.")

    status = str(data.get("status") or "completed").lower()
    if require_completed and status not in ("completed", ""):
        raise AiError(
            AiErrorKind.MODEL,
            f"OpenAI 모델 검증 응답이 정상 완료되지 않았습니다(status={status}).",
        )

    text = ""
    if isinstance(data.get("output_text"), str) and data["output_text"].strip():
        text = data["output_text"].strip()
    else:
        output_items = data.get("output")
        if isinstance(output_items, list):
            collected: list[str] = []
            for item in output_items:
                if not isinstance(item, dict):
                    continue
                # message 타입 내 content 배열 추출
                if item.get("type") in ("message", None):
                    contents = item.get("content")
                    if isinstance(contents, list):
                        for part in contents:
                            if isinstance(part, dict) and part.get("type") in ("output_text", "text", None):
                                if isinstance(part.get("text"), str):
                                    collected.append(part["text"])
                    elif isinstance(item.get("text"), str):
                        collected.append(item["text"])
            text = "".join(collected).strip()

    if not text:
        if status == "incomplete":
            raise AiError(
                AiErrorKind.OUTPUT,
                "OpenAI 응답이 출력 토큰 상한(incomplete)으로 인해 잘렸습니다.",
            )
        raise AiError(AiErrorKind.OUTPUT, "OpenAI 응답에 출력 텍스트가 없습니다.")

    usage = data.get("usage") if isinstance(data.get("usage"), dict) else {}
    input_tokens = int(usage.get("input_tokens") or usage.get("prompt_tokens") or 0)
    output_tokens = int(usage.get("output_tokens") or usage.get("completion_tokens") or 0)

    return ProviderResult(
        text=text,
        model_id=str(data.get("model") or model_id),
        input_tokens=input_tokens,
        output_tokens=output_tokens,
    )


class OpenAIProvider:
    """OpenAI Responses API 어댑터."""

    def __init__(
        self,
        base_url: str = OPENAI_BASE_URL,
        http_client: httpx.AsyncClient | None = None,
    ) -> None:
        self.base_url = base_url.rstrip("/")
        self._http_client = http_client

    @staticmethod
    def _headers(secret: str) -> dict[str, str]:
        if not isinstance(secret, str) or not secret.strip():
            raise AiError(AiErrorKind.AUTH, "OpenAI API 키가 비어 있습니다.")
        return {
            "Authorization": f"Bearer {secret.strip()}",
            "Content-Type": "application/json",
        }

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
                )
            async with httpx.AsyncClient(timeout=timeout_s) as client:
                return await client.post(url, headers=headers, json=payload)
        except httpx.TimeoutException as exc:
            raise AiError(
                AiErrorKind.TEMPORARY,
                "OpenAI API 요청 시간이 초과되었습니다.",
            ) from exc
        except httpx.HTTPError as exc:
            raise AiError(
                AiErrorKind.TEMPORARY,
                "OpenAI API 네트워크 연결 중 일시 오류가 발생했습니다.",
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
                "OpenAI 모델 목록 조회 시간이 초과되었습니다.",
            ) from exc
        except httpx.HTTPError as exc:
            raise AiError(
                AiErrorKind.TEMPORARY,
                "OpenAI 서버에 연결할 수 없습니다.",
            ) from exc

    async def complete(
        self,
        req: ProviderRequest,
        secret: str,
        meta: dict[str, Any] | None = None,
    ) -> ProviderResult:
        headers = self._headers(secret)
        url = f"{self.base_url}/v1/responses"
        payload = build_openai_payload(req, is_probe=False)
        resp = await self._post_json(url, headers, payload, timeout_s=req.timeout_s)
        if resp.status_code != 200:
            raise classify_openai_http_error(resp.status_code, resp.text)

        try:
            data = resp.json()
        except ValueError as exc:
            raise AiError(
                AiErrorKind.OUTPUT,
                "OpenAI 서버가 유효하지 않은 JSON 응답을 반환했습니다.",
            ) from exc

        return parse_openai_response(data, req.model.model_id, require_completed=False)

    async def list_models(
        self,
        secret: str,
        meta: dict[str, Any] | None = None,
    ) -> list[DiscoveredModel]:
        """OpenAI /v1/models 목록을 조회하고 화이트리스트 및 변종 차단 필터를 적용한다."""
        headers = self._headers(secret)
        url = f"{self.base_url}/v1/models"
        resp = await self._get_json(url, headers, timeout_s=15.0)
        if resp.status_code != 200:
            raise classify_openai_http_error(resp.status_code, resp.text)

        try:
            body = resp.json()
        except ValueError as exc:
            raise AiError(
                AiErrorKind.TEMPORARY,
                "OpenAI 모델 목록 응답을 해석할 수 없습니다.",
            ) from exc

        raw_items = body.get("data", []) if isinstance(body, dict) else []
        discovered: list[DiscoveredModel] = []
        seen: set[str] = set()

        for item in raw_items:
            if not isinstance(item, dict):
                continue
            model_id = str(item.get("id") or "").strip()
            if not is_openai_model_candidate(model_id):
                continue
            if model_id in seen:
                continue
            seen.add(model_id)
            # OpenAI /v1/models에는 공식 display_name 필드가 없으므로 None으로 두고 합성 시 정제 라벨 사용
            discovered.append(
                DiscoveredModel(
                    model_id=model_id,
                    display_name=None,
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
        """단건 생성 요청을 보내 모델 호출 가능 여부와 추론 파라미터 호환성을 검증한다."""
        if not isinstance(model_id, str) or not model_id.strip():
            raise AiError(AiErrorKind.MODEL, "검증할 OpenAI 모델 ID를 입력해 주세요.")

        clean_mid = model_id.strip()
        headers = self._headers(secret)
        url = f"{self.base_url}/v1/responses"
        spec = synthesize_dynamic_model(clean_mid, provider="openai")

        probe_req = ProviderRequest(
            model=spec,
            reasoning=ReasoningLevel.LOW,
            system="You are a readiness probe.",
            user="Reply with OK.",
            timeout_s=20.0,
        )
        payload = build_openai_payload(probe_req, is_probe=True)
        resp = await self._post_json(url, headers, payload, timeout_s=20.0)

        supports_reasoning = True
        if resp.status_code != 200:
            err = classify_openai_http_error(resp.status_code, resp.text)
            if err.is_reasoning_param_error:
                fallback_req = ProviderRequest(
                    model=spec,
                    reasoning="none",
                    system="You are a readiness probe.",
                    user="Reply with OK.",
                    timeout_s=20.0,
                )
                fallback_payload = build_openai_payload(fallback_req, is_probe=True)
                resp = await self._post_json(url, headers, fallback_payload, timeout_s=20.0)
                if resp.status_code != 200:
                    raise classify_openai_http_error(resp.status_code, resp.text)
                supports_reasoning = False
            else:
                raise err

        try:
            data = resp.json()
        except ValueError as exc:
            raise AiError(AiErrorKind.MODEL, "OpenAI 모델 검증 응답이 유효한 JSON이 아닙니다.") from exc

        parse_openai_response(data, clean_mid, require_completed=True)
        return DiscoveredModel(
            model_id=clean_mid,
            display_name=clean_model_label(clean_mid),
            supports_reasoning=supports_reasoning,
        )
