"""3-1 & 3-2단계: Gemini(AI Studio) 및 Vertex AI 인증·생성 Provider 단위 테스트."""
from __future__ import annotations

import base64
import json
import unittest
from typing import Any

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa
import httpx

from virus_poker.ai.catalog import ModelSpec, load_catalog, synthesize_dynamic_model
from virus_poker.ai.errors import AiError, AiErrorKind
from virus_poker.ai.levels import ReasoningLevel
from virus_poker.ai.providers.base import ProviderRequest
from virus_poker.ai.providers.gemini_provider import (
    GeminiProvider,
    build_gemini_payload,
    classify_gemini_http_error,
    is_gemini_model_candidate,
)
from virus_poker.ai.providers.vertex_auth import (
    VertexAuthManager,
    parse_vertex_credentials,
    vertex_base_url,
)


def _generate_fake_sa_json(
    project_id: str = "test-proj-123",
    client_email: str = "bot-runner@test-proj-123.iam.gserviceaccount.com",
    private_key_id: str = "fake-key-id-001",
) -> str:
    """테스트 전용 임시 RSA 2048 개인키를 생성하여 가짜 GCP 서비스 계정 JSON을 만든다."""
    private_key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    pem_bytes = private_key.private_bytes(
        encoding=serialization.Encoding.PEM,
        format=serialization.PrivateFormat.PKCS8,
        encryption_algorithm=serialization.NoEncryption(),
    )
    payload = {
        "type": "service_account",
        "project_id": project_id,
        "private_key_id": private_key_id,
        "private_key": pem_bytes.decode("utf-8"),
        "client_email": client_email,
        "token_uri": "https://oauth2.googleapis.com/token",
    }
    return json.dumps(payload)


class GeminiAndVertexProviderTests(unittest.IsolatedAsyncioTestCase):
    """GeminiProvider(AI Studio & Vertex AI) 및 VertexAuthManager 검증."""

    @classmethod
    def setUpClass(cls) -> None:
        cls.fake_sa_json = _generate_fake_sa_json()
        cls.catalog = load_catalog()

    def test_payload_assembly_thinking_level_and_budget(self) -> None:
        """thinkingLevel 및 thinkingBudget 페이로드 변환을 검증한다."""
        spec_level = synthesize_dynamic_model("gemini-3.8-flash", provider="gemini")

        req_high = ProviderRequest(
            model=spec_level,
            reasoning=ReasoningLevel.HIGH,
            system="시스템 지침",
            user="유저 입력",
            timeout_s=30.0,
        )
        payload = build_gemini_payload(req_high)
        self.assertEqual(
            payload["systemInstruction"],
            {"parts": [{"text": "시스템 지침"}]},
        )
        self.assertEqual(
            payload["contents"],
            [{"role": "user", "parts": [{"text": "유저 입력"}]}],
        )
        gen_cfg = payload["generationConfig"]
        self.assertEqual(gen_cfg["responseMimeType"], "application/json")
        self.assertEqual(gen_cfg["thinkingConfig"], {"thinkingLevel": "high"})

        # thinking_budget 방식의 ModelSpec 변환 검증
        spec_budget = ModelSpec(
            key="gemini/gemini-budget-test",
            provider="gemini",
            endpoint="gemini",
            model_id="gemini-budget-test",
            label="Gemini Budget Test",
            icon_key="gemini",
            reasoning={
                "low": {"thinking_config": {"thinking_budget": 1024}},
                "medium": {"thinking_config": {"thinking_budget": 4096}},
                "high": {"thinking_config": {"thinking_budget": 16384}},
            },
            supports_reasoning=True,
        )
        req_budget = ProviderRequest(
            model=spec_budget,
            reasoning=ReasoningLevel.MEDIUM,
            system="S",
            user="U",
            timeout_s=30.0,
        )
        payload_budget = build_gemini_payload(req_budget)
        self.assertEqual(
            payload_budget["generationConfig"]["thinkingConfig"],
            {"thinkingBudget": 4096},
        )
        self.assertGreaterEqual(
            payload_budget["generationConfig"]["maxOutputTokens"],
            4096 + 1024,
        )

    async def test_ai_studio_complete_and_thought_filtering(self) -> None:
        """AI Studio 호출 시 헤더, 페이로드, 사고(thought) 파트 제외 및 토큰 합산을 검증한다."""
        captured_requests: list[httpx.Request] = []

        def handler(request: httpx.Request) -> httpx.Response:
            captured_requests.append(request)
            return httpx.Response(
                200,
                json={
                    "candidates": [
                        {
                            "content": {
                                "role": "model",
                                "parts": [
                                    {"text": "내부 추론 과정...", "thought": True},
                                    {"text": '{"action": "pass", "reason": "안전하게 통과"}'},
                                ],
                            },
                            "finishReason": "STOP",
                        }
                    ],
                    "usageMetadata": {
                        "promptTokenCount": 120,
                        "candidatesTokenCount": 25,
                        "thoughtsTokenCount": 80,
                    },
                    "modelVersion": "gemini-3.8-flash",
                },
            )

        client = httpx.AsyncClient(transport=httpx.MockTransport(handler))
        self.addAsyncCleanup(client.aclose)

        provider = GeminiProvider(http_client=client)
        spec = synthesize_dynamic_model("gemini-3.8-flash", provider="gemini")

        req = ProviderRequest(
            model=spec,
            reasoning=ReasoningLevel.MEDIUM,
            system="Sys",
            user="Usr",
            timeout_s=20.0,
        )
        secret_key = "AIzaSyFAKE_SECRET_KEY_DO_NOT_LEAK_9999"
        result = await provider.complete(req, secret=secret_key)

        self.assertEqual(len(captured_requests), 1)
        sent = captured_requests[0]
        self.assertEqual(sent.headers.get("x-goog-api-key"), secret_key)
        self.assertIn(
            "/v1beta/models/gemini-3.8-flash:generateContent",
            str(sent.url),
        )
        self.assertEqual(result.text, '{"action": "pass", "reason": "안전하게 통과"}')
        self.assertEqual(result.input_tokens, 120)
        self.assertEqual(result.output_tokens, 105)  # 25 + 80

    def test_http_error_classification_and_secret_safety(self) -> None:
        """HTTP 상태 코드별 AiErrorKind 매핑과 추론 파라미터 400 구분을 검증한다."""
        err_401 = classify_gemini_http_error(
            401,
            '{"error": {"code": 401, "message": "Request had invalid authentication credentials.", "status": "UNAUTHENTICATED"}}',
        )
        self.assertEqual(err_401.kind, AiErrorKind.AUTH)

        err_429 = classify_gemini_http_error(
            429,
            '{"error": {"code": 429, "message": "Resource has been exhausted.", "status": "RESOURCE_EXHAUSTED"}}',
        )
        self.assertEqual(err_429.kind, AiErrorKind.LIMIT)

        err_404 = classify_gemini_http_error(
            404,
            '{"error": {"code": 404, "message": "models/gemini-unknown is not found.", "status": "NOT_FOUND"}}',
        )
        self.assertEqual(err_404.kind, AiErrorKind.MODEL)
        self.assertFalse(err_404.is_reasoning_param_error)

        err_400_reasoning = classify_gemini_http_error(
            400,
            '{"error": {"code": 400, "message": "Invalid value at generation_config.thinking_config.thinking_level", "status": "INVALID_ARGUMENT"}}',
        )
        self.assertEqual(err_400_reasoning.kind, AiErrorKind.MODEL)
        self.assertTrue(err_400_reasoning.is_reasoning_param_error)

        err_400_other = classify_gemini_http_error(
            400,
            '{"error": {"code": 400, "message": "Invalid JSON payload received.", "status": "INVALID_ARGUMENT"}}',
        )
        self.assertEqual(err_400_other.kind, AiErrorKind.MODEL)
        self.assertFalse(err_400_other.is_reasoning_param_error)

        err_503 = classify_gemini_http_error(503, "Service Unavailable")
        self.assertEqual(err_503.kind, AiErrorKind.TEMPORARY)

    async def test_vertex_auth_jwt_caching_and_refresh(self) -> None:
        """VertexAuthManager의 비동기 JWT 서명, 토큰 캐싱 및 만료 임박 시 재발급을 검증한다."""
        now_val = 1_700_000_000.0
        token_calls: list[httpx.Request] = []

        def handler(request: httpx.Request) -> httpx.Response:
            token_calls.append(request)
            idx = len(token_calls)
            return httpx.Response(
                200,
                json={
                    "access_token": f"ya29.fake_vertex_token_{idx}",
                    "expires_in": 3600,
                    "token_type": "Bearer",
                },
            )

        client = httpx.AsyncClient(transport=httpx.MockTransport(handler))
        self.addAsyncCleanup(client.aclose)

        auth = VertexAuthManager(
            clock=lambda: now_val,
            refresh_margin_s=120.0,
            http_client=client,
        )

        # 1. 최초 호출 -> OAuth 토큰 엔드포인트 호출 및 JWT 구조 검증
        token1, info1 = await auth.get_access_token(
            self.fake_sa_json,
            meta={"location": "us-central1"},
        )
        self.assertEqual(token1, "ya29.fake_vertex_token_1")
        self.assertEqual(info1.project_id, "test-proj-123")
        self.assertEqual(info1.location, "us-central1")
        self.assertNotIn("BEGIN PRIVATE KEY", repr(info1))
        self.assertEqual(len(token_calls), 1)

        # 전송된 form-urlencoded 본문에서 JWT 헤더/페이로드 디코딩 검증
        form_text = token_calls[0].content.decode("utf-8")
        self.assertIn("grant_type=", form_text)
        self.assertIn("assertion=", form_text)
        assertion_part = form_text.split("assertion=")[1].split("&")[0]
        jwt_parts = assertion_part.split(".")
        self.assertEqual(len(jwt_parts), 3)
        padded_payload = jwt_parts[1] + "=" * (-len(jwt_parts[1]) % 4)
        claims = json.loads(base64.urlsafe_b64decode(padded_payload).decode("utf-8"))
        self.assertEqual(claims["iss"], "bot-runner@test-proj-123.iam.gserviceaccount.com")
        self.assertEqual(claims["scope"], "https://www.googleapis.com/auth/cloud-platform")

        # 2. 만료 전(1000초 경과) 재호출 -> 네트워크 호출 없이 캐시된 토큰 반환
        now_val += 1000.0
        token2, _ = await auth.get_access_token(self.fake_sa_json)
        self.assertEqual(token2, "ya29.fake_vertex_token_1")
        self.assertEqual(len(token_calls), 1)

        # 3. 만료 60초 전(3540초 경과, refresh_margin_s=120 이내) -> 새 토큰 자동 갱신
        now_val = 1_700_000_000.0 + 3540.0
        token3, _ = await auth.get_access_token(self.fake_sa_json)
        self.assertEqual(token3, "ya29.fake_vertex_token_2")
        self.assertEqual(len(token_calls), 2)

    async def test_vertex_gemini_regional_and_global_endpoints(self) -> None:
        """Vertex Gemini 호출 시 global 및 리전별 엔드포인트 URL 조립과 Bearer 헤더를 검증한다."""
        seen_urls: list[str] = []
        seen_auth_headers: list[str] = []

        def handler(request: httpx.Request) -> httpx.Response:
            url_str = str(request.url)
            if "oauth2.googleapis.com/token" in url_str:
                return httpx.Response(
                    200,
                    json={"access_token": "ya29.vertex_secret_token", "expires_in": 3600},
                )
            seen_urls.append(url_str)
            seen_auth_headers.append(request.headers.get("Authorization", ""))
            return httpx.Response(
                200,
                json={
                    "candidates": [
                        {
                            "content": {"parts": [{"text": '{"action": "pass"}'}]},
                            "finishReason": "STOP",
                        }
                    ],
                    "usageMetadata": {"promptTokenCount": 50, "candidatesTokenCount": 10},
                },
            )

        client = httpx.AsyncClient(transport=httpx.MockTransport(handler))
        self.addAsyncCleanup(client.aclose)

        provider = GeminiProvider(http_client=client)
        spec = synthesize_dynamic_model("gemini-4-argon", provider="vertex")

        req = ProviderRequest(
            model=spec,
            reasoning=ReasoningLevel.LOW,
            system="S",
            user="U",
            timeout_s=20.0,
        )

        # 1) global 리전 (기본값)
        await provider.complete(req, secret=self.fake_sa_json, meta={"location": "global"})
        self.assertEqual(
            seen_urls[-1],
            "https://aiplatform.googleapis.com/v1beta1/projects/test-proj-123/locations/global/publishers/google/models/gemini-4-argon:generateContent",
        )
        self.assertEqual(seen_auth_headers[-1], "Bearer ya29.vertex_secret_token")

        # 2) us-central1 리전
        await provider.complete(req, secret=self.fake_sa_json, meta={"location": "us-central1"})
        self.assertEqual(
            seen_urls[-1],
            "https://us-central1-aiplatform.googleapis.com/v1beta1/projects/test-proj-123/locations/us-central1/publishers/google/models/gemini-4-argon:generateContent",
        )
        self.assertEqual(vertex_base_url("asia-northeast3"), "https://asia-northeast3-aiplatform.googleapis.com")

    async def test_list_models_filtering_and_probe_fallback(self) -> None:
        """AI Studio 모델 목록 필터링과 probe_model의 추론 미지원 400 폴백을 검증한다."""
        probe_attempts: list[dict[str, Any]] = []

        def handler(request: httpx.Request) -> httpx.Response:
            if request.method == "GET" and "/v1beta/models" in str(request.url):
                return httpx.Response(
                    200,
                    json={
                        "models": [
                            {
                                "name": "models/gemini-3.8-flash",
                                "displayName": "Gemini 3.8 Flash",
                                "supportedGenerationMethods": ["generateContent", "countTokens"],
                            },
                            {
                                "name": "models/gemini-2.5-flash-preview-tts",
                                "displayName": "Gemini 2.5 Flash TTS",
                                "supportedGenerationMethods": ["generateContent"],
                            },
                            {
                                "name": "models/gemini-embedding-001",
                                "displayName": "Gemini Embedding",
                                "supportedGenerationMethods": ["embedContent"],
                            },
                            {
                                "name": "models/gemini-1.5-pro",
                                "displayName": "Gemini 1.5 Pro",
                                "supportedGenerationMethods": ["generateContent"],
                            },
                        ]
                    },
                )
            # POST generateContent (probe_model)
            body = json.loads(request.content.decode("utf-8"))
            probe_attempts.append(body)
            gen_cfg = body.get("generationConfig", {})
            if "thinkingConfig" in gen_cfg:
                return httpx.Response(
                    400,
                    json={
                        "error": {
                            "code": 400,
                            "message": "thinkingConfig is not supported for this model.",
                            "status": "INVALID_ARGUMENT",
                        }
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
                    ]
                },
            )

        client = httpx.AsyncClient(transport=httpx.MockTransport(handler))
        self.addAsyncCleanup(client.aclose)

        provider = GeminiProvider(http_client=client)
        models = await provider.list_models(secret="AIzaSyFAKE_KEY")
        self.assertEqual(len(models), 1)
        self.assertEqual(models[0].model_id, "gemini-3.8-flash")
        self.assertEqual(models[0].display_name, "Gemini 3.8 Flash")
        self.assertFalse(is_gemini_model_candidate("models/gemini-2.5-flash-image"))

        # probe_model 호출 시 첫 시도(thinkingConfig 포함) 400 -> 두 번째 시도(제거) 200 -> supports_reasoning=False
        probed = await provider.probe_model("gemini-custom-lite", secret="AIzaSyFAKE_KEY")
        self.assertEqual(len(probe_attempts), 2)
        self.assertEqual(probed.model_id, "gemini-custom-lite")
        self.assertFalse(probed.supports_reasoning)

    def test_invalid_service_account_secret_never_leaks_in_error(self) -> None:
        """잘못된 서비스 계정 비밀 값이 들어와도 예외 메시지에 원문이 노출되지 않는다."""
        raw_secret = '{"type": "service_account", "project_id": "p", "client_email": "e", "private_key": "SUPER_SECRET_PEM_KEY_DATA"}'
        with self.assertRaises(AiError) as ctx:
            info = parse_vertex_credentials(raw_secret)
            from virus_poker.ai.providers.vertex_auth import _build_signed_jwt_sync
            _build_signed_jwt_sync(info, 1700000000)

        self.assertEqual(ctx.exception.kind, AiErrorKind.AUTH)
        self.assertNotIn("SUPER_SECRET_PEM_KEY_DATA", str(ctx.exception))


if __name__ == "__main__":
    unittest.main()
