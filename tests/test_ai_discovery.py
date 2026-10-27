"""3-5단계: 3-Track 하이브리드 모델 탐색(Discovery) 및 ProviderRegistry 단위 테스트."""
from __future__ import annotations

import json
import unittest
from typing import Any

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa
import httpx

from virus_poker.ai.catalog import load_catalog
from virus_poker.ai.providers.anthropic_provider import AnthropicProvider
from virus_poker.ai.providers.discovery import ProviderRegistry
from virus_poker.ai.providers.gemini_provider import GeminiProvider
from virus_poker.ai.providers.openai_provider import OpenAIProvider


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
            "project_id": "hybrid-test-proj",
            "private_key_id": "hybrid-key-1",
            "private_key": pem_bytes.decode("utf-8"),
            "client_email": "bot@hybrid-test-proj.iam.gserviceaccount.com",
            "token_uri": "https://oauth2.googleapis.com/token",
        }
    )


class HybridDiscoveryTests(unittest.IsolatedAsyncioTestCase):
    """ProviderRegistry의 공급자 라우팅 및 Track A + B + C 하이브리드 탐색을 검증한다."""

    @classmethod
    def setUpClass(cls) -> None:
        cls.fake_sa_json = _generate_fake_sa_json()

    def test_provider_routing_for_models_and_vertex_partners(self) -> None:
        """모델 키 및 공급자 이름에 따른 어댑터 라우팅(Vertex Gemini/Grok/DeepSeek vs Vertex Claude)을 검증한다."""
        reg = ProviderRegistry(catalog=load_catalog())
        self.assertIsInstance(reg.provider_for("gemini"), GeminiProvider)
        self.assertIsInstance(reg.provider_for("gemini/gemini-3.8-flash"), GeminiProvider)
        self.assertIsInstance(reg.provider_for("vertex/gemini-3.8-flash"), GeminiProvider)
        self.assertIsInstance(reg.provider_for("vertex/grok-4.7"), GeminiProvider)
        self.assertIsInstance(reg.provider_for("vertex/deepseek-v4.1-flash-1017"), GeminiProvider)
        self.assertIsInstance(reg.provider_for("vertex/claude-opus-5-5"), AnthropicProvider)
        self.assertIsInstance(reg.provider_for("vertex/claude-fable-5-1"), AnthropicProvider)
        self.assertIsInstance(reg.provider_for("anthropic/claude-sonnet-5-5"), AnthropicProvider)
        self.assertIsInstance(reg.provider_for("openai/gpt-6.1-sol"), OpenAIProvider)
        self.assertIsInstance(reg.provider_for("openai/gpt-6-astra"), OpenAIProvider)

    async def test_track_a_and_b_merge_without_duplicates(self) -> None:
        """정적 카탈로그(Track A)와 목록 API(Track B) 병합 시 중복은 제거되고 신규 모델은 합성 등록된다."""

        def handler(request: httpx.Request) -> httpx.Response:
            url_str = str(request.url)
            if "generativelanguage.googleapis.com" in url_str:
                return httpx.Response(
                    200,
                    json={
                        "models": [
                            {
                                # 이미 정적 카탈로그에 있는 모델 -> is_dynamic=False 유지
                                "name": "models/gemini-3.8-flash",
                                "displayName": "Gemini 3.8 Flash Official",
                                "supportedGenerationMethods": ["generateContent"],
                            },
                            {
                                # 신규 동적 모델 -> is_dynamic=True 합성
                                "name": "models/gemini-4.1-pro-preview",
                                "displayName": "Gemini 4.1 Pro Preview",
                                "supportedGenerationMethods": ["generateContent"],
                            },
                        ]
                    },
                )
            if "oauth2.googleapis.com/token" in url_str:
                return httpx.Response(
                    200,
                    json={"access_token": "ya29.vertex_ok", "expires_in": 3600},
                )
            return httpx.Response(404)

        client = httpx.AsyncClient(transport=httpx.MockTransport(handler))
        self.addAsyncCleanup(client.aclose)

        reg = ProviderRegistry(catalog=load_catalog(), http_client=client)

        gemini_specs = await reg.discover_models("gemini", secret="AIzaSyFAKE")
        keys = [s.key for s in gemini_specs]
        self.assertIn("gemini/gemini-3.8-flash", keys)
        self.assertIn("gemini/gemini-4.1-pro-preview", keys)

        static_spec = reg.catalog.get("gemini/gemini-3.8-flash")
        dyn_spec = reg.catalog.get("gemini/gemini-4.1-pro-preview")
        assert static_spec is not None and dyn_spec is not None
        self.assertFalse(static_spec.is_dynamic)
        self.assertTrue(dyn_spec.is_dynamic)
        self.assertEqual(dyn_spec.label, "Gemini 4.1 Pro Preview")

        # Vertex AI는 OAuth 토큰 발급 검증 후 정적 카탈로그의 Vertex 모델(Gemini + Claude + Grok + DeepSeek)을 반환
        vertex_specs = await reg.discover_models("vertex", secret=self.fake_sa_json)
        v_keys = [s.key for s in vertex_specs]
        self.assertIn("vertex/gemini-3.8-flash", v_keys)
        self.assertIn("vertex/claude-opus-5-5", v_keys)
        self.assertIn("vertex/claude-fable-5-1", v_keys)
        self.assertIn("vertex/grok-4.7", v_keys)
        self.assertIn("vertex/deepseek-v4.1-flash-1017", v_keys)

    async def test_track_c_probe_and_register_vertex_claude_and_gemini(self) -> None:
        """Track C: Vertex AI에서 신규 Claude 및 Gemini 모델 ID를 단건 검증해 카탈로그에 등록한다."""
        probed_urls: list[str] = []

        def handler(request: httpx.Request) -> httpx.Response:
            url_str = str(request.url)
            if "oauth2.googleapis.com/token" in url_str:
                return httpx.Response(
                    200,
                    json={"access_token": "ya29.vertex_probe", "expires_in": 3600},
                )
            probed_urls.append(url_str)
            if "/publishers/anthropic/" in url_str:
                return httpx.Response(
                    200,
                    json={
                        "stop_reason": "end_turn",
                        "content": [{"type": "text", "text": "OK"}],
                        "usage": {"input_tokens": 12, "output_tokens": 2},
                    },
                )
            return httpx.Response(
                200,
                json={
                    "candidates": [
                        {
                            "content": {"parts": [{"text": "OK"}]},
                            "finishReason": "STOP",
                        }
                    ],
                    "usageMetadata": {"promptTokenCount": 10, "candidatesTokenCount": 2},
                },
            )

        client = httpx.AsyncClient(transport=httpx.MockTransport(handler))
        self.addAsyncCleanup(client.aclose)

        reg = ProviderRegistry(catalog=load_catalog(), http_client=client)

        claude_spec = await reg.probe_and_register_model(
            provider="vertex",
            model_id="claude-sonnet-4-6@20260514",
            secret=self.fake_sa_json,
            meta={"location": "us-east5"},
        )
        self.assertEqual(claude_spec.key, "vertex/claude-sonnet-4-6@20260514")
        self.assertEqual(claude_spec.icon_key, "claude")
        self.assertEqual(claude_spec.label, "Claude Sonnet 4.6")
        self.assertIn("/publishers/anthropic/models/claude-sonnet-4-6@20260514:rawPredict", probed_urls[-1])

        gemini_spec = await reg.probe_and_register_model(
            provider="vertex",
            model_id="gemini-3-flash-preview",
            secret=self.fake_sa_json,
            meta={"location": "global"},
        )
        self.assertEqual(gemini_spec.key, "vertex/gemini-3-flash-preview")
        self.assertEqual(gemini_spec.icon_key, "gemini")
        self.assertEqual(gemini_spec.label, "Gemini 3 Flash")
        self.assertIn("/publishers/google/models/gemini-3-flash-preview:generateContent", probed_urls[-1])


if __name__ == "__main__":
    unittest.main()
