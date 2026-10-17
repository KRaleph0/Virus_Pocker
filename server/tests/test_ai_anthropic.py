"""3-4단계: Anthropic Provider (직접 API 및 Vertex 파트너 Claude) 단위 테스트."""
from __future__ import annotations

import json
import unittest
from typing import Any

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa
import httpx

from virus_poker.ai.catalog import ModelSpec, load_catalog, synthesize_dynamic_model
from virus_poker.ai.errors import AiError, AiErrorKind
from virus_poker.ai.levels import ReasoningLevel
from virus_poker.ai.providers.anthropic_provider import (
    AnthropicProvider,
    build_anthropic_payload,
    classify_anthropic_http_error,
    deduplicate_anthropic_models,
)
from virus_poker.ai.providers.base import ProviderRequest


def _generate_fake_sa_json() -> str:
    private_key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    pem_bytes = private_key.private_bytes(
        encoding=serialization.Encoding.PEM,
        format=serialization.PrivateFormat.PKCS8,
        encryption_algorithm=serialization.NoEncryption(),
    )
    return json.dumps(
        {
            "type": "service_account",
            "project_id": "vertex-claude-proj",
            "private_key_id": "key-claude-1",
            "private_key": pem_bytes.decode("utf-8"),
            "client_email": "claude-bot@vertex-claude-proj.iam.gserviceaccount.com",
            "token_uri": "https://oauth2.googleapis.com/token",
        }
    )


class AnthropicProviderTests(unittest.IsolatedAsyncioTestCase):
    """AnthropicProvider의 페이로드 제약, Vertex Claude 라우팅, 오류 분류 및 스냅샷 병합 검증."""

    @classmethod
    def setUpClass(cls) -> None:
        cls.catalog = load_catalog()
        cls.fake_sa_json = _generate_fake_sa_json()

    def test_thinking_payload_omits_temperature_and_enforces_max_tokens_over_budget(self) -> None:
        """thinking 활성화 시 temperature 제외 및 max_tokens > budget_tokens 보장을 검증한다."""
        spec_adaptive = self.catalog.get("anthropic/claude-3-7-sonnet")
        self.assertIsNotNone(spec_adaptive)
        assert spec_adaptive is not None

        req = ProviderRequest(
            model=spec_adaptive,
            reasoning=ReasoningLevel.HIGH,
            system="Sys prompt",
            user="User prompt",
            timeout_s=30.0,
        )
        payload = build_anthropic_payload(req, is_vertex=False)
        self.assertEqual(payload["model"], "claude-3-7-sonnet-20250219")
        self.assertEqual(payload["thinking"], {"type": "adaptive"})
        self.assertEqual(payload["output_config"], {"effort": "high"})
        self.assertNotIn("temperature", payload)

        # budget_tokens가 max_tokens 이상으로 주어진 경우 max_tokens 자동 상향 검증
        spec_budget = ModelSpec(
            key="anthropic/claude-budget-test",
            provider="anthropic",
            endpoint="anthropic",
            model_id="claude-3-7-sonnet-20250219",
            label="Claude Budget Test",
            icon_key="claude",
            reasoning={
                "high": {
                    "thinking": {"type": "enabled", "budget_tokens": 8192},
                }
            },
            supports_reasoning=True,
        )
        req_budget = ProviderRequest(
            model=spec_budget,
            reasoning=ReasoningLevel.HIGH,
            system="S",
            user="U",
            timeout_s=30.0,
        )
        payload_budget = build_anthropic_payload(req_budget, max_tokens=2048)
        self.assertGreater(
            payload_budget["max_tokens"],
            payload_budget["thinking"]["budget_tokens"],
        )
        self.assertNotIn("temperature", payload_budget)

    async def test_direct_anthropic_and_vertex_claude_complete(self) -> None:
        """Anthropic 직접 API 및 Vertex AI 파트너 Claude(rawPredict) 호출을 모두 검증한다."""
        captured_requests: list[httpx.Request] = []

        def handler(request: httpx.Request) -> httpx.Response:
            url_str = str(request.url)
            if "oauth2.googleapis.com/token" in url_str:
                return httpx.Response(
                    200,
                    json={"access_token": "ya29.vertex_claude_token", "expires_in": 3600},
                )
            captured_requests.append(request)
            return httpx.Response(
                200,
                json={
                    "id": "msg_01",
                    "type": "message",
                    "role": "assistant",
                    "model": "claude-opus-5-5",
                    "stop_reason": "end_turn",
                    "content": [
                        {"type": "thinking", "thinking": "카드를 분석 중..."},
                        {"type": "text", "text": '{"action": "peek", "reason": "안전 확인"}'},
                    ],
                    "usage": {"input_tokens": 180, "output_tokens": 65},
                },
            )

        client = httpx.AsyncClient(transport=httpx.MockTransport(handler))
        self.addAsyncCleanup(client.aclose)

        provider = AnthropicProvider(http_client=client)

        # 1) Anthropic 직접 API 호출
        spec_direct = self.catalog.get("anthropic/claude-3-7-sonnet")
        assert spec_direct is not None
        req_direct = ProviderRequest(
            model=spec_direct,
            reasoning=ReasoningLevel.MEDIUM,
            system="S",
            user="U",
            timeout_s=20.0,
        )
        res1 = await provider.complete(req_direct, secret="sk-ant-fake-key-1111")
        self.assertEqual(res1.text, '{"action": "peek", "reason": "안전 확인"}')
        self.assertEqual(res1.input_tokens, 180)
        self.assertEqual(res1.output_tokens, 65)
        self.assertEqual(captured_requests[0].headers.get("x-api-key"), "sk-ant-fake-key-1111")
        self.assertEqual(captured_requests[0].headers.get("anthropic-version"), "2023-06-01")
        body_direct = json.loads(captured_requests[0].content.decode("utf-8"))
        self.assertIn("model", body_direct)

        # 2) Vertex AI 파트너 모델 Claude (rawPredict) 호출
        spec_vertex = self.catalog.get("vertex/claude-opus-5-5")
        assert spec_vertex is not None
        req_vertex = ProviderRequest(
            model=spec_vertex,
            reasoning=ReasoningLevel.LOW,
            system="S",
            user="U",
            timeout_s=20.0,
        )
        res2 = await provider.complete(
            req_vertex,
            secret=self.fake_sa_json,
            meta={"location": "us-east5"},
        )
        self.assertEqual(res2.text, '{"action": "peek", "reason": "안전 확인"}')
        sent_vertex = captured_requests[1]
        self.assertEqual(
            str(sent_vertex.url),
            "https://us-east5-aiplatform.googleapis.com/v1/projects/vertex-claude-proj/locations/us-east5/publishers/anthropic/models/claude-opus-5-5:rawPredict",
        )
        self.assertEqual(sent_vertex.headers.get("Authorization"), "Bearer ya29.vertex_claude_token")
        body_vertex = json.loads(sent_vertex.content.decode("utf-8"))
        self.assertEqual(body_vertex.get("anthropic_version"), "vertex-2023-10-16")
        self.assertNotIn("model", body_vertex)

    def test_error_classification_and_snapshot_deduplication(self) -> None:
        """Anthropic 오류 코드 분류 및 동일 라인업 구버전 날짜 스냅샷 병합을 검증한다."""
        err_401 = classify_anthropic_http_error(
            401,
            '{"type": "error", "error": {"type": "authentication_error", "message": "invalid x-api-key"}}',
        )
        self.assertEqual(err_401.kind, AiErrorKind.AUTH)

        err_400_credit = classify_anthropic_http_error(
            400,
            '{"type": "error", "error": {"type": "invalid_request_error", "message": "Your credit balance is too low to access the Anthropic API."}}',
        )
        self.assertEqual(err_400_credit.kind, AiErrorKind.LIMIT)

        err_400_thinking = classify_anthropic_http_error(
            400,
            '{"type": "error", "error": {"type": "invalid_request_error", "message": "thinking is not supported for this model"}}',
        )
        self.assertEqual(err_400_thinking.kind, AiErrorKind.MODEL)
        self.assertTrue(err_400_thinking.is_reasoning_param_error)

        err_529 = classify_anthropic_http_error(
            529,
            '{"type": "error", "error": {"type": "overloaded_error", "message": "Overloaded"}}',
        )
        self.assertEqual(err_529.kind, AiErrorKind.TEMPORARY)

        # 스냅샷 병합 검증: 동일 라인업(claude-3-5-sonnet) 중 최신 스냅샷만 유지하고 공식 display_name 채택
        raw_models = [
            {
                "id": "claude-3-5-sonnet-20240620",
                "display_name": "Claude 3.5 Sonnet (Old)",
            },
            {
                "id": "claude-3-5-sonnet-20241022",
                "display_name": "Claude 3.5 Sonnet",
            },
            {
                "id": "claude-3-7-sonnet-20250219",
                "display_name": "Claude 3.7 Sonnet",
            },
            {
                "id": "claude-2.1",
                "display_name": "Claude 2.1",
            },
        ]
        deduped = deduplicate_anthropic_models(raw_models)
        self.assertEqual(
            [(m.model_id, m.display_name) for m in deduped],
            [
                ("claude-3-5-sonnet-20241022", "Claude 3.5 Sonnet"),
                ("claude-3-7-sonnet-20250219", "Claude 3.7 Sonnet"),
            ],
        )

    async def test_probe_model_reasoning_fallback(self) -> None:
        """probe_model 호출 시 thinking 미지원 400 발생 시 일반 요청으로 폴백 검증을 수행한다."""
        attempts: list[dict[str, Any]] = []

        def handler(request: httpx.Request) -> httpx.Response:
            body = json.loads(request.content.decode("utf-8"))
            attempts.append(body)
            if "thinking" in body:
                return httpx.Response(
                    400,
                    json={
                        "type": "error",
                        "error": {
                            "type": "invalid_request_error",
                            "message": "Extra inputs are not permitted: output_config, thinking",
                        },
                    },
                )
            return httpx.Response(
                200,
                json={
                    "stop_reason": "end_turn",
                    "content": [{"type": "text", "text": "OK"}],
                    "usage": {"input_tokens": 10, "output_tokens": 2},
                },
            )

        client = httpx.AsyncClient(transport=httpx.MockTransport(handler))
        self.addAsyncCleanup(client.aclose)

        provider = AnthropicProvider(http_client=client)
        probed = await provider.probe_model("claude-3-5-haiku-20241022", secret="sk-ant-fake")
        self.assertEqual(len(attempts), 2)
        self.assertFalse(probed.supports_reasoning)
        self.assertEqual(probed.display_name, "Claude 3.5 Haiku")


if __name__ == "__main__":
    unittest.main()
