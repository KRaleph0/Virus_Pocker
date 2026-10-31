"""Vertex AI 신규 모델 연결, api_style 및 라우팅 핵심 검증 테스트."""
import unittest
from unittest.mock import AsyncMock, MagicMock, patch

from virus_poker.ai.catalog import (
    ModelCatalog,
    ModelSpec,
    load_catalog,
    synthesize_dynamic_model,
)
from virus_poker.ai.errors import AiError, AiErrorKind
from virus_poker.ai.levels import ReasoningLevel
from virus_poker.ai.providers.base import ProviderRequest
from virus_poker.ai.providers.discovery import ProviderRegistry
from virus_poker.ai.providers.gemini_provider import (
    GeminiProvider,
    build_vertex_openapi_payload,
    is_vertex_openapi_model,
    normalize_vertex_openapi_model_id,
    parse_vertex_openapi_response,
)


class VertexOpenApiRoutingTest(unittest.IsolatedAsyncioTestCase):
    def setUp(self) -> None:
        self.catalog = load_catalog()
        self.registry = ProviderRegistry(catalog=self.catalog)

    def test_vertex_with_gpt_icon_routes_to_gemini_provider_not_openai(self) -> None:
        """Vertex 엔드포인트 모델에 gpt 아이콘이 지정되어도 OpenAI 직접 API가 아닌 GeminiProvider로 라우팅된다."""
        spec = ModelSpec(
            key="vertex/gpt-oss-120b",
            provider="vertex",
            endpoint="vertex",
            model_id="gpt-oss-120b",
            label="GPT OSS 120B",
            icon_key="gpt",
            api_style="openai_chat_completions",
        )
        self.catalog.add(spec)

        provider = self.registry.provider_for("vertex/gpt-oss-120b")
        self.assertIs(provider, self.registry.gemini)
        self.assertIsNot(provider, self.registry.openai)

    def test_dynamic_synthesis_determines_correct_api_style_and_icon(self) -> None:
        """동적 모델 합성 시 provider와 model_id에 따라 api_style과 icon_key가 올바르게 설정된다."""
        spec_llama = synthesize_dynamic_model("meta/llama-4-maverick", provider="vertex")
        self.assertEqual(spec_llama.api_style, "openai_chat_completions")
        self.assertEqual(spec_llama.icon_key, "generic")

        spec_gpt_oss = synthesize_dynamic_model("openai/gpt-oss-120b", provider="vertex")
        self.assertEqual(spec_gpt_oss.api_style, "openai_chat_completions")
        self.assertEqual(spec_gpt_oss.icon_key, "gpt")

        spec_deepseek = synthesize_dynamic_model("deepseek-ai/deepseek-v4.1-flash", provider="vertex")
        self.assertEqual(spec_deepseek.api_style, "openai_chat_completions")
        self.assertEqual(spec_deepseek.icon_key, "deepseek")

        spec_gemini = synthesize_dynamic_model("gemini-2.5-flash", provider="vertex")
        self.assertEqual(spec_gemini.api_style, "gemini_generate_content")
        self.assertEqual(spec_gemini.icon_key, "gemini")

        spec_claude = synthesize_dynamic_model("claude-sonnet-5-5", provider="vertex")
        self.assertEqual(spec_claude.api_style, "anthropic_messages")
        self.assertEqual(spec_claude.icon_key, "claude")

    def test_is_vertex_openapi_model_matches_spec_and_patterns(self) -> None:
        """is_vertex_openapi_model이 ModelSpec.api_style 및 파트너 모델 접두사를 정확히 판별한다."""
        spec_openapi = ModelSpec(
            key="vertex/test-openapi",
            provider="vertex",
            endpoint="vertex",
            model_id="custom-model",
            label="Custom",
            icon_key="generic",
            api_style="openai_chat_completions",
        )
        self.assertTrue(is_vertex_openapi_model(spec_openapi))

        spec_gemini = ModelSpec(
            key="vertex/gemini-test",
            provider="vertex",
            endpoint="vertex",
            model_id="gemini-test",
            label="Gemini",
            icon_key="gemini",
            api_style="gemini_generate_content",
        )
        self.assertFalse(is_vertex_openapi_model(spec_gemini))

        self.assertTrue(is_vertex_openapi_model("deepseek-ai/deepseek-v4.1-flash-1017-maas"))
        self.assertTrue(is_vertex_openapi_model("xai/grok-4.7"))
        self.assertTrue(is_vertex_openapi_model("meta/llama-4-maverick"))
        self.assertTrue(is_vertex_openapi_model("gpt-oss-120b"))
        self.assertTrue(is_vertex_openapi_model("z-ai/glm-5.2"))

    def test_parse_vertex_openapi_response_separates_reasoning_and_content(self) -> None:
        """OpenAPI 응답에서 reasoning_content와 content가 있을 때 최종 content만 응답으로 추출한다."""
        data = {
            "model": "deepseek-ai/deepseek-v4.1-flash-1017-maas",
            "choices": [
                {
                    "message": {
                        "role": "assistant",
                        "content": '{"action": "CALL"}',
                        "reasoning_content": "내 손패가 좋으므로 콜을 선택한다.",
                    },
                    "finish_reason": "stop",
                }
            ],
            "usage": {
                "prompt_tokens": 15,
                "completion_tokens": 25,
            },
        }

        res = parse_vertex_openapi_response(data, "test-model", require_stop_reason=True)
        self.assertEqual(res.text, '{"action": "CALL"}')
        self.assertNotIn("내 손패가 좋으므로", res.text)
        self.assertEqual(res.input_tokens, 15)
        self.assertEqual(res.output_tokens, 25)

    def test_build_vertex_openapi_payload_structure(self) -> None:
        """Chat Completions 요청 페이로드가 올바른 구조로 구성된다."""
        spec = ModelSpec(
            key="vertex/deepseek-test",
            provider="vertex",
            endpoint="vertex",
            model_id="deepseek-ai/deepseek-v4.1-flash-1017-maas",
            label="DeepSeek",
            icon_key="deepseek",
            api_style="openai_chat_completions",
            reasoning={"medium": {"reasoning_effort": "medium"}},
            supports_reasoning=True,
        )
        req = ProviderRequest(
            model=spec,
            reasoning=ReasoningLevel.MEDIUM,
            system="System rule.",
            user='{"hand": [1, 2]}',
            timeout_s=30.0,
        )

        payload = build_vertex_openapi_payload(req, is_probe=False)
        self.assertEqual(payload["model"], "deepseek-ai/deepseek-v4.1-flash-1017-maas")
        self.assertEqual(payload["response_format"], {"type": "json_object"})
        self.assertEqual(payload["reasoning_effort"], "medium")
        self.assertEqual(len(payload["messages"]), 2)
        self.assertEqual(payload["messages"][0]["role"], "system")
        self.assertEqual(payload["messages"][1]["role"], "user")


if __name__ == "__main__":
    unittest.main()
