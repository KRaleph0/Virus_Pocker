"""Vertex AI 파트너 모델(DeepSeek V4.1 Flash 1017 & Meta Muse Ember) 어댑터·페이로드·게임 턴 검증."""
import asyncio
from contextlib import redirect_stdout
import io
import json
import os
import random
from types import SimpleNamespace
import unittest
from unittest.mock import patch

import httpx

from virus_poker.ai.catalog import load_catalog
from virus_poker.ai.errors import AiError, AiErrorKind
from virus_poker.ai.levels import ReasoningLevel
from virus_poker.ai.providers.base import ProviderRequest
from virus_poker.ai.providers.discovery import ProviderRegistry
from virus_poker.ai.providers.gemini_provider import (
    GeminiProvider,
    build_vertex_openapi_payload,
    build_vertex_responses_payload,
    classify_gemini_http_error,
    is_vertex_responses_model,
    normalize_vertex_responses_model_id,
    parse_vertex_openapi_response,
)
from virus_poker.ai.runner import AiRunner
from virus_poker.ai.seat import AiSeat
from virus_poker.ai.usage import UsageTracker
from virus_poker.cards import Virus
from virus_poker.game import Game, Rules


DEEPSEEK_ID = "deepseek-ai/deepseek-v4.1-flash-1017-maas"
MUSE_ID = "meta/muse-ember-1.0"
IDS = (DEEPSEEK_ID, MUSE_ID)


class FakeAuth:
    def __init__(self):
        self.invalidated = False

    async def get_access_token(self, secret, meta=None, timeout_s=15):
        return "fake-access-token", SimpleNamespace(
            project_id="test-project", location=(meta or {}).get("location", "global")
        )

    def invalidate(self, secret):
        self.invalidated = True


def chat_response(text="OK", finish="stop"):
    return {
        "choices": [
            {
                "finish_reason": finish,
                "message": {
                    "content": text,
                    "reasoning_content": '비공개 사고 {"action":"invalid"}',
                },
            }
        ],
        "usage": {"prompt_tokens": 12, "completion_tokens": 34},
    }


def responses_api_response(text="OK", status="completed"):
    return {
        "id": "resp_muse_01",
        "model": "muse-ember-1.0",
        "status": status,
        "output": [
            {"type": "reasoning", "summary": []},
            {
                "type": "message",
                "role": "assistant",
                "content": [{"type": "output_text", "text": text}],
            },
        ],
        "usage": {"input_tokens": 18, "output_tokens": 27},
    }


class MaasCatalogTest(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        self.catalog = load_catalog()
        self.deepseek = next(m for m in self.catalog.all() if m.model_id == DEEPSEEK_ID)
        self.muse = next(m for m in self.catalog.all() if m.model_id == MUSE_ID)
        self.models = [self.deepseek, self.muse]

    def request(self, model, reasoning=ReasoningLevel.LOW):
        return ProviderRequest(
            model=model,
            reasoning=reasoning,
            system="JSON으로 응답하세요.",
            user="행동을 선택하세요.",
            timeout_s=35,
        )

    def test_catalog_keeps_identity_and_api_styles(self):
        self.assertEqual(len(self.models), 2)
        self.assertEqual(self.deepseek.key, "vertex/deepseek-v4.1-flash-1017")
        self.assertEqual(self.deepseek.label, "DeepSeek V4.1 Flash 1017")
        self.assertEqual(self.deepseek.api_style, "openai_chat_completions")
        self.assertEqual(self.deepseek.icon_key, "deepseek")

        self.assertEqual(self.muse.key, "vertex/meta/muse-ember-1.0")
        self.assertEqual(self.muse.label, "Muse Ember")
        self.assertEqual(self.muse.api_style, "openai_responses")
        self.assertEqual(self.muse.icon_key, "llama")
        self.assertTrue(is_vertex_responses_model(self.muse))
        self.assertFalse(is_vertex_responses_model(self.deepseek))
        self.assertEqual(normalize_vertex_responses_model_id("meta/muse-ember-1.0"), "muse-ember-1.0")

        for model in self.models:
            self.assertEqual(model.provider, "vertex")
            self.assertFalse(model.is_dynamic)
            self.assertTrue(model.to_dict()["availability_note"])
            self.assertTrue(model.to_dict()["reasoning_note"])

    def test_deepseek_1017_reasoning_parameters_immutability_and_env_overrides(self):
        with patch.dict(os.environ, {}, clear=False):
            os.environ.pop("VP_DEEPSEEK_REASONING", None)
            # 기본(low)은 빠른 비추론 모드이며 일반 게임 호출에 인위적 max_tokens 상한을 두지 않는다.
            payload = build_vertex_openapi_payload(self.request(self.deepseek, ReasoningLevel.LOW))
            self.assertEqual(payload["model"], DEEPSEEK_ID)
            self.assertEqual(payload["response_format"], {"type": "json_object"})
            self.assertNotIn("chat_template_kwargs", payload)
            self.assertNotIn("max_tokens", payload)

            # high 단계 요청 시 chat_template_kwargs가 포함되며 원본 카탈로그는 오염되지 않는다.
            high_default = build_vertex_openapi_payload(self.request(self.deepseek, ReasoningLevel.HIGH))
            self.assertEqual(
                high_default["chat_template_kwargs"],
                {"thinking": True, "reasoning_effort": "low"},
            )
            high_default["chat_template_kwargs"]["thinking"] = False
            self.assertTrue(self.deepseek.reasoning["high"]["chat_template_kwargs"]["thinking"])

            fallback = build_vertex_openapi_payload(self.request(self.deepseek, "none"))
            self.assertNotIn("chat_template_kwargs", fallback)

        # VP_DEEPSEEK_REASONING 실험 환경변수 오버라이드 검증
        with patch.dict(os.environ, {"VP_DEEPSEEK_REASONING": "off"}):
            off_payload = build_vertex_openapi_payload(self.request(self.deepseek, ReasoningLevel.HIGH))
            self.assertNotIn("chat_template_kwargs", off_payload)

        with patch.dict(os.environ, {"VP_DEEPSEEK_REASONING": "low"}):
            low_payload = build_vertex_openapi_payload(self.request(self.deepseek, ReasoningLevel.LOW))
            self.assertEqual(
                low_payload["chat_template_kwargs"],
                {"thinking": True, "reasoning_effort": "low"},
            )

        with patch.dict(os.environ, {"VP_DEEPSEEK_REASONING": "25"}):
            num_payload = build_vertex_openapi_payload(self.request(self.deepseek, ReasoningLevel.LOW))
            self.assertEqual(
                num_payload["chat_template_kwargs"],
                {"thinking": True, "reasoning_effort": 25},
            )

        with patch.dict(os.environ, {"VP_DEEPSEEK_REASONING": "high"}):
            high_payload = build_vertex_openapi_payload(self.request(self.deepseek, ReasoningLevel.LOW))
            self.assertEqual(
                high_payload["chat_template_kwargs"],
                {"thinking": True, "reasoning_effort": "high"},
            )

    def test_muse_ember_responses_payload_is_stateless_and_uses_bare_model_id(self):
        payload = build_vertex_responses_payload(self.request(self.muse, ReasoningLevel.LOW))
        self.assertEqual(payload["model"], "muse-ember-1.0")
        self.assertEqual(payload["reasoning"], {"effort": "low"})
        self.assertEqual(payload["text"], {"format": {"type": "json_object"}})
        self.assertNotIn("store", payload)
        self.assertNotIn("max_output_tokens", payload)

        fallback = build_vertex_responses_payload(self.request(self.muse, "none"))
        self.assertNotIn("reasoning", fallback)

    async def test_same_credential_routes_deepseek_chat_and_muse_responses_endpoints(self):
        requests = []

        def handler(req):
            requests.append(req)
            if "/publishers/meta/v1/responses" in req.url.path:
                return httpx.Response(200, json=responses_api_response())
            return httpx.Response(200, json=chat_response())

        async with httpx.AsyncClient(transport=httpx.MockTransport(handler)) as client:
            registry = ProviderRegistry(catalog=self.catalog, vertex_auth=FakeAuth(), http_client=client)
            discovered = await registry.discover_models("vertex", "{}", {"location": "global"})
            self.assertTrue(set(IDS).issubset({m.model_id for m in discovered}))

            for model in self.models:
                with self.subTest(model=model.model_id):
                    self.assertIs(registry.provider_for(model.key), registry.gemini)
                    meta = {"location": "europe-west4"}
                    await registry.gemini.complete(self.request(model), "{}", meta)
                    probed = await registry.probe_and_register_model("vertex", model.key, "{}", meta)
                    self.assertIs(probed, model)
                    self.assertEqual(meta, {"location": "europe-west4"})
                    for req in requests[-2:]:
                        self.assertEqual(req.url.host, "aiplatform.googleapis.com")
                        payload = json.loads(req.content)
                        if model is self.muse:
                            self.assertEqual(
                                req.url.path,
                                "/v1/projects/test-project/locations/global/publishers/meta/v1/responses",
                            )
                            self.assertEqual(payload["model"], "muse-ember-1.0")
                            self.assertEqual(payload["reasoning"], {"effort": "low"})
                        else:
                            self.assertIn(
                                "/locations/global/endpoints/openapi/chat/completions",
                                req.url.path,
                            )
                            self.assertEqual(payload["model"], DEEPSEEK_ID)
                            self.assertNotIn("chat_template_kwargs", payload)
                            self.assertNotIn("max_tokens", payload)
            self.assertEqual(len(requests), 4)
            self.assertFalse(any(m.is_dynamic and m.model_id in IDS for m in self.catalog.all()))

    def test_only_final_content_can_become_an_action(self):
        result = parse_vertex_openapi_response(
            chat_response('<think>비공개 사고</think>{"action":"call"}'), DEEPSEEK_ID
        )
        self.assertEqual(result.text, '{"action":"call"}')
        self.assertEqual(result.output_tokens, 34)
        for content in (None, [], {}, "", "<think>미완료"):
            with self.subTest(content=content), self.assertRaises(AiError):
                parse_vertex_openapi_response(chat_response(content), DEEPSEEK_ID)
        with self.assertRaises(AiError):
            parse_vertex_openapi_response(chat_response('{"action":"call"}', "length"), DEEPSEEK_ID)

    def test_chat_template_kwargs_400_is_classified_as_reasoning_param_error(self):
        err = classify_gemini_http_error(
            400,
            '{"error": {"message": "Unknown field chat_template_kwargs in request"}}',
        )
        self.assertEqual(err.kind, AiErrorKind.MODEL)
        self.assertTrue(err.is_reasoning_param_error)

    async def test_http_failures_are_distinct_and_redacted(self):
        for status, kind in [
            (400, AiErrorKind.MODEL),
            (401, AiErrorKind.AUTH),
            (403, AiErrorKind.AUTH),
            (404, AiErrorKind.MODEL),
            (429, AiErrorKind.LIMIT),
        ]:
            with self.subTest(status=status):
                auth = FakeAuth()
                async with httpx.AsyncClient(
                    transport=httpx.MockTransport(
                        lambda req: httpx.Response(
                            status, json={"error": {"message": "fake-secret-should-not-leak"}}
                        )
                    )
                ) as client:
                    provider = GeminiProvider(http_client=client, vertex_auth=auth)
                    with self.assertRaises(AiError) as caught:
                        await provider.complete(self.request(self.deepseek), "{}")
                    self.assertEqual(caught.exception.kind, kind)
                    self.assertIn(str(status), str(caught.exception))
                    self.assertNotIn("fake-secret", repr(caught.exception))
                    self.assertEqual(auth.invalidated, status == 401)

    async def test_timeout_is_temporary(self):
        def handler(req):
            raise httpx.ReadTimeout("fake-secret-should-not-leak", request=req)

        async with httpx.AsyncClient(transport=httpx.MockTransport(handler)) as client:
            with self.assertRaises(AiError) as caught:
                await GeminiProvider(http_client=client, vertex_auth=FakeAuth()).complete(
                    self.request(self.deepseek), "{}"
                )
            self.assertEqual(caught.exception.kind, AiErrorKind.TEMPORARY)
            self.assertNotIn("fake-secret", str(caught.exception))

    async def test_cli_turn_by_publisher_id_does_not_add_a_paid_probe(self):
        from scripts.ai_probe import build_sample_turn_context, run_probe_workflow

        _, legal, _, _ = build_sample_turn_context()
        action = {
            "action": "play",
            "card_id": legal.play.card_ids[0],
            "target": legal.play.targets[0],
            "claim": legal.play.claims[0],
        }
        requests = []

        def handler(req):
            requests.append(req)
            return httpx.Response(200, json=chat_response(json.dumps(action)))

        async with httpx.AsyncClient(transport=httpx.MockTransport(handler)) as client:
            registry = ProviderRegistry(catalog=self.catalog, vertex_auth=FakeAuth(), http_client=client)
            with redirect_stdout(io.StringIO()):
                result = await run_probe_workflow(registry, "vertex", "{}", DEEPSEEK_ID, mode="turn")
            self.assertEqual(len(requests), 1)
            self.assertIsNone(result["probed_model"])
            self.assertEqual(len(result["turn_results"]), 1)

    async def test_all_partner_models_submit_legal_game_turn_through_real_adapter(self):
        for model in self.models:
            with self.subTest(model=model.model_id):
                game = Game(num_players=3, rules=Rules(exploits_enabled=False), rng=random.Random(10))
                active = game.active
                view = game.view(active)
                action = {
                    "action": "play",
                    "card_id": view["hand"][0]["id"],
                    "target": (active + 1) % 3,
                    "claim": "MEMZ",
                    "reason": "공개용 한 줄 판단",
                }
                submissions = []

                def handler(req, _model=model, _action=action):
                    if _model is self.muse:
                        return httpx.Response(200, json=responses_api_response(json.dumps(_action)))
                    return httpx.Response(200, json=chat_response(json.dumps(_action)))

                async with httpx.AsyncClient(transport=httpx.MockTransport(handler)) as client:
                    registry = ProviderRegistry(
                        catalog=self.catalog, vertex_auth=FakeAuth(), http_client=client
                    )

                    async def no_wait(seconds):
                        await asyncio.sleep(0)

                    runner = AiRunner(
                        submit=lambda *args: submissions.append(args),
                        provider_for=registry.provider_for,
                        open_secret=lambda *args: "{}",
                        usage=UsageTracker(),
                        catalog=self.catalog,
                        sleep=no_wait,
                        bot_delay_s=0,
                    )
                    seat = AiSeat(
                        ai_id="test",
                        owner_sid="owner",
                        owner_wallet="wallet",
                        model_key=model.key,
                        credential_id="credential",
                        npc_id="cipher",
                        reasoning=ReasoningLevel.LOW,
                    )
                    runner.register_seat(seat, game_id="game")
                    await runner.feed(seat.session_id, {"type": "game_state", "seq": 1, "view": view})
                    self.assertEqual(len(submissions), 1)
                    submitted = submissions[0][2]
                    self.assertEqual(submitted["type"], "play")
                    self.assertEqual(submissions[0][3].ai_reason, "공개용 한 줄 판단")
                    self.assertNotIn("비공개 사고", str(submissions))
                    game.play(active, submitted["card_id"], submitted["target"], Virus(submitted["claim"]))


if __name__ == "__main__":
    unittest.main()
