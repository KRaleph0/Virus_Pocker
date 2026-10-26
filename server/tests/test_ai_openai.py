"""3-3단계: OpenAI Provider(Responses API) 단위 테스트."""
from __future__ import annotations

import json
import unittest
from typing import Any

import httpx

from virus_poker.ai.catalog import load_catalog, synthesize_dynamic_model
from virus_poker.ai.errors import AiError, AiErrorKind
from virus_poker.ai.levels import ReasoningLevel
from virus_poker.ai.providers.base import ProviderRequest
from virus_poker.ai.providers.openai_provider import (
    MIN_OPENAI_OUTPUT_TOKENS,
    OpenAIProvider,
    build_openai_payload,
    classify_openai_http_error,
    is_openai_model_candidate,
)


class OpenAIProviderTests(unittest.IsolatedAsyncioTestCase):
    """OpenAIProvider의 페이로드 조립, 최소 토큰 제약, 오류 분류 및 모델 필터링 검증."""

    @classmethod
    def setUpClass(cls) -> None:
        cls.catalog = load_catalog()

    def test_payload_assembly_and_min_output_tokens_guard(self) -> None:
        """reasoning.effort 매핑과 max_output_tokens >= 16 하한 보장을 검증한다."""
        spec = self.catalog.get("openai/gpt-6.1-sol")
        self.assertIsNotNone(spec)
        assert spec is not None

        req = ProviderRequest(
            model=spec,
            reasoning=ReasoningLevel.HIGH,
            system="You are a JSON agent.",
            user="Return JSON.",
            timeout_s=30.0,
        )
        payload = build_openai_payload(req, max_output_tokens=4)
        self.assertEqual(payload["model"], "gpt-6.1-sol")
        self.assertEqual(payload["instructions"], "You are a JSON agent.")
        self.assertEqual(payload["input"], "Return JSON.")
        self.assertEqual(payload["max_output_tokens"], MIN_OPENAI_OUTPUT_TOKENS)
        self.assertEqual(payload["reasoning"], {"effort": "high"})
        self.assertEqual(payload["text"], {"format": {"type": "json_object"}})

    async def test_complete_parses_output_items_and_usage(self) -> None:
        """Responses API의 message output 배열 파싱과 Bearer 인증 헤더를 검증한다."""
        captured: list[httpx.Request] = []

        def handler(request: httpx.Request) -> httpx.Response:
            captured.append(request)
            return httpx.Response(
                200,
                json={
                    "id": "resp_123",
                    "model": "gpt-6-astra",
                    "status": "completed",
                    "output": [
                        {
                            "type": "reasoning",
                            "summary": [],
                        },
                        {
                            "type": "message",
                            "role": "assistant",
                            "content": [
                                {
                                    "type": "output_text",
                                    "text": '{"action": "declare", "says_true": true}',
                                }
                            ],
                        },
                    ],
                    "usage": {
                        "input_tokens": 210,
                        "output_tokens": 95,
                    },
                },
            )

        client = httpx.AsyncClient(transport=httpx.MockTransport(handler))
        self.addAsyncCleanup(client.aclose)

        provider = OpenAIProvider(http_client=client)
        spec = synthesize_dynamic_model("o3-mini", provider="openai")
        req = ProviderRequest(
            model=spec,
            reasoning=ReasoningLevel.MEDIUM,
            system="Sys",
            user="Usr",
            timeout_s=20.0,
        )
        res = await provider.complete(req, secret="sk-fake-openai-key-0000")

        self.assertEqual(len(captured), 1)
        self.assertEqual(captured[0].headers.get("Authorization"), "Bearer sk-fake-openai-key-0000")
        self.assertEqual(res.text, '{"action": "declare", "says_true": true}')
        self.assertEqual(res.input_tokens, 210)
        self.assertEqual(res.output_tokens, 95)

    def test_error_classification_and_reasoning_400_flag(self) -> None:
        """OpenAI HTTP 상태 코드별 AiErrorKind 분류 및 추론 파라미터 400 구분을 검증한다."""
        err_auth = classify_openai_http_error(
            401,
            '{"error": {"message": "Incorrect API key provided: sk-secret", "type": "invalid_request_error", "code": "invalid_api_key"}}',
        )
        self.assertEqual(err_auth.kind, AiErrorKind.AUTH)
        self.assertNotIn("sk-secret", str(err_auth))

        err_limit = classify_openai_http_error(
            429,
            '{"error": {"message": "You exceeded your current quota.", "type": "insufficient_quota"}}',
        )
        self.assertEqual(err_limit.kind, AiErrorKind.LIMIT)

        err_404 = classify_openai_http_error(
            404,
            '{"error": {"message": "The model gpt-99 does not exist", "code": "model_not_found"}}',
        )
        self.assertEqual(err_404.kind, AiErrorKind.MODEL)

        err_400_reasoning = classify_openai_http_error(
            400,
            '{"error": {"message": "Unsupported parameter: reasoning.effort is not supported with this model.", "param": "reasoning.effort", "code": "unsupported_parameter"}}',
        )
        self.assertEqual(err_400_reasoning.kind, AiErrorKind.MODEL)
        self.assertTrue(err_400_reasoning.is_reasoning_param_error)

        err_400_other = classify_openai_http_error(
            400,
            '{"error": {"message": "Invalid input type.", "param": "input"}}',
        )
        self.assertEqual(err_400_other.kind, AiErrorKind.MODEL)
        self.assertFalse(err_400_other.is_reasoning_param_error)

        err_502 = classify_openai_http_error(502, "Bad Gateway")
        self.assertEqual(err_502.kind, AiErrorKind.TEMPORARY)

    async def test_list_models_strict_whitelist_and_probe_fallback(self) -> None:
        """OpenAI /v1/models 화이트리스트+변종 차단 필터 및 probe_model 400 폴백을 검증한다."""
        probe_payloads: list[dict[str, Any]] = []

        def handler(request: httpx.Request) -> httpx.Response:
            if request.method == "GET" and "/v1/models" in str(request.url):
                return httpx.Response(
                    200,
                    json={
                        "data": [
                            {"id": "gpt-6-astra", "owned_by": "system"},
                            {"id": "gpt-6.1-sol", "owned_by": "system"},
                            {"id": "o3-mini", "owned_by": "system"},
                            {"id": "gpt-4o-2024-08-06", "owned_by": "system"},
                            {"id": "gpt-4o-realtime-preview", "owned_by": "system"},
                            {"id": "gpt-4o-audio-preview", "owned_by": "system"},
                            {"id": "gpt-4o-search-preview", "owned_by": "system"},
                            {"id": "gpt-3.5-turbo", "owned_by": "openai"},
                            {"id": "text-embedding-3-large", "owned_by": "system"},
                            {"id": "omni-moderation-latest", "owned_by": "system"},
                        ]
                    },
                )
            body = json.loads(request.content.decode("utf-8"))
            probe_payloads.append(body)
            if "reasoning" in body:
                return httpx.Response(
                    400,
                    json={
                        "error": {
                            "message": "Unsupported parameter: 'reasoning.effort'",
                            "param": "reasoning.effort",
                            "code": "unsupported_parameter",
                        }
                    },
                )
            return httpx.Response(
                200,
                json={
                    "status": "completed",
                    "output_text": "OK",
                    "usage": {"input_tokens": 10, "output_tokens": 2},
                },
            )

        client = httpx.AsyncClient(transport=httpx.MockTransport(handler))
        self.addAsyncCleanup(client.aclose)

        provider = OpenAIProvider(http_client=client)
        models = await provider.list_models(secret="sk-fake-key")
        self.assertEqual([m.model_id for m in models], ["gpt-6-astra", "gpt-6.1-sol", "o3-mini"])
        self.assertFalse(is_openai_model_candidate("gpt-4o-transcribe"))
        self.assertFalse(is_openai_model_candidate("gpt-4o-2024-11-20"))

        probed = await provider.probe_model("gpt-6-luna", secret="sk-fake-key")
        self.assertEqual(len(probe_payloads), 2)
        self.assertGreaterEqual(probe_payloads[0]["max_output_tokens"], MIN_OPENAI_OUTPUT_TOKENS)
        self.assertFalse(probed.supports_reasoning)
        self.assertEqual(probed.display_name, "GPT 6 Luna")


if __name__ == "__main__":
    unittest.main()
