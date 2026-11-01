"""MaaS 카탈로그부터 실제 어댑터·게임 턴까지 외부 연결 없이 검증한다."""
import asyncio
import json
from pathlib import Path
import random
import tempfile
from types import SimpleNamespace
import unittest
from contextlib import redirect_stdout
import io

import httpx

from virus_poker.ai.catalog import load_catalog
from virus_poker.ai.errors import AiError, AiErrorKind
from virus_poker.ai.levels import ReasoningLevel
from virus_poker.ai.limits import LimitConfig, UsageLimiter
from virus_poker.ai.providers.base import ProviderRequest
from virus_poker.ai.providers.discovery import ProviderRegistry
from virus_poker.ai.providers.gemini_provider import (
    GeminiProvider, build_vertex_openapi_payload, parse_vertex_openapi_response,
)
from virus_poker.ai.runner import AiRunner
from virus_poker.ai.seat import AiSeat
from virus_poker.game import Game, Rules


IDS = (
    "openai/gpt-oss-120b-maas",
    "deepseek-ai/deepseek-v4.1-flash-maas",
    "zai-org/glm-5.2-maas",
    "meta/llama-4-scout-17b-16e-instruct-maas",
    "meta/llama-4-maverick-17b-128e-instruct-maas",
)


class FakeAuth:
    def __init__(self):
        self.invalidated = False

    async def get_access_token(self, secret, meta=None, timeout_s=15):
        return "fake-access-token", SimpleNamespace(
            project_id="test-project", location=(meta or {}).get("location", "global"))

    def invalidate(self, secret):
        self.invalidated = True


def response(text="OK", finish="stop"):
    return {"choices": [{"finish_reason": finish, "message": {
        "content": text, "reasoning_content": '비공개 사고 {"action":"invalid"}'}}],
        "usage": {"prompt_tokens": 12, "completion_tokens": 34}}


class MaasCatalogTest(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        self.catalog = load_catalog()
        self.models = [next(m for m in self.catalog.all() if m.model_id == mid) for mid in IDS]

    def request(self, model, reasoning=ReasoningLevel.MEDIUM):
        return ProviderRequest(model=model, reasoning=reasoning, system="JSON으로 응답하세요.",
                               user="행동을 선택하세요.", timeout_s=35)

    def test_catalog_keeps_identity_and_does_not_claim_verified(self):
        self.assertEqual(len(self.models), 5)
        self.assertEqual(self.models[1].key, "vertex/deepseek-v4.1-flash-1017")
        for model in self.models:
            self.assertEqual(model.provider, "vertex")
            self.assertFalse(model.is_dynamic)
            self.assertIsNone(model.verified_at)
            self.assertTrue(model.to_dict()["availability_note"])
            self.assertTrue(model.to_dict()["reasoning_note"])
        self.assertEqual([m.icon_key for m in self.models], ["gpt", "deepseek", "generic", "generic", "generic"])

    def test_medium_parameters_are_model_specific_and_immutable(self):
        for model in self.models:
            with self.subTest(model=model.model_id):
                payload = build_vertex_openapi_payload(self.request(model))
                self.assertEqual(payload["model"], model.model_id)
                self.assertEqual(payload["response_format"], {"type": "json_object"})
                if model == self.models[0]:
                    self.assertEqual(payload["reasoning_effort"], "medium")
                else:
                    self.assertNotIn("reasoning_effort", payload)
                if model == self.models[2]:
                    self.assertEqual(payload["chat_template_kwargs"], {"enable_thinking": True})
                    payload["chat_template_kwargs"]["enable_thinking"] = False
                    self.assertTrue(model.reasoning["medium"]["chat_template_kwargs"]["enable_thinking"])
                else:
                    self.assertNotIn("chat_template_kwargs", payload)
                fallback = build_vertex_openapi_payload(self.request(model, "none"))
                self.assertNotIn("reasoning_effort", fallback)
                self.assertNotIn("chat_template_kwargs", fallback)

    async def test_same_credential_routes_game_and_probe_to_model_region(self):
        requests = []
        def handler(req):
            requests.append(req)
            return httpx.Response(200, json=response())
        async with httpx.AsyncClient(transport=httpx.MockTransport(handler)) as client:
            registry = ProviderRegistry(catalog=self.catalog, vertex_auth=FakeAuth(), http_client=client)
            discovered = await registry.discover_models("vertex", "{}", {"location": "global"})
            self.assertTrue(set(IDS).issubset({m.model_id for m in discovered}))
            for model in self.models:
                with self.subTest(model=model.model_id):
                    self.assertIs(registry.provider_for(model.key), registry.gemini)
                    # 지갑 기본 리전이 달라도 지원 모델은 정확한 리전으로 고정한다.
                    meta = {"location": "europe-west4"}
                    await registry.gemini.complete(self.request(model), "{}", meta)
                    probed = await registry.probe_and_register_model("vertex", model.key, "{}", meta)
                    self.assertIs(probed, model)
                    self.assertEqual(meta, {"location": "europe-west4"})
                    location = "us-east5" if model.model_id.startswith("meta/") else "global"
                    host = "us-east5-aiplatform.googleapis.com" if location == "us-east5" else "aiplatform.googleapis.com"
                    for req in requests[-2:]:
                        self.assertEqual(req.url.host, host)
                        self.assertIn(f"/locations/{location}/endpoints/openapi/chat/completions", req.url.path)
                        payload = json.loads(req.content)
                        self.assertEqual(payload["model"], model.model_id)
                        if model == self.models[0]:
                            self.assertEqual(payload["reasoning_effort"], "medium")
                    self.assertIsNone(model.verified_at)
            self.assertEqual(len(requests), 10)
            self.assertFalse(any(m.is_dynamic and m.model_id in IDS for m in self.catalog.all()))

    def test_only_final_content_can_become_an_action(self):
        result = parse_vertex_openapi_response(response('<think>비공개 사고</think>{"action":"call"}'), IDS[0])
        self.assertEqual(result.text, '{"action":"call"}')
        self.assertEqual(result.output_tokens, 34)
        for content in (None, [], {}, "", "<think>미완료"):
            with self.subTest(content=content), self.assertRaises(AiError):
                parse_vertex_openapi_response(response(content), IDS[0])
        with self.assertRaises(AiError):
            parse_vertex_openapi_response(response('{"action":"call"}', "length"), IDS[0])

    async def test_http_failures_are_distinct_and_redacted(self):
        for status, kind in [(400, AiErrorKind.MODEL), (401, AiErrorKind.AUTH),
                             (403, AiErrorKind.AUTH), (404, AiErrorKind.MODEL), (429, AiErrorKind.LIMIT)]:
            with self.subTest(status=status):
                auth = FakeAuth()
                async with httpx.AsyncClient(transport=httpx.MockTransport(
                        lambda req: httpx.Response(status, json={"error": {"message": "fake-secret-should-not-leak"}}))) as client:
                    provider = GeminiProvider(http_client=client, vertex_auth=auth)
                    with self.assertRaises(AiError) as caught:
                        await provider.complete(self.request(self.models[0]), "{}")
                    self.assertEqual(caught.exception.kind, kind)
                    self.assertIn(str(status), str(caught.exception))
                    self.assertNotIn("fake-secret", repr(caught.exception))
                    self.assertEqual(auth.invalidated, status == 401)

    async def test_timeout_is_temporary(self):
        def handler(req):
            raise httpx.ReadTimeout("fake-secret-should-not-leak", request=req)
        async with httpx.AsyncClient(transport=httpx.MockTransport(handler)) as client:
            with self.assertRaises(AiError) as caught:
                await GeminiProvider(http_client=client, vertex_auth=FakeAuth()).complete(self.request(self.models[0]), "{}")
            self.assertEqual(caught.exception.kind, AiErrorKind.TEMPORARY)
            self.assertNotIn("fake-secret", str(caught.exception))

    async def test_cli_turn_by_publisher_id_does_not_add_a_paid_probe(self):
        from scripts.ai_probe import run_probe_workflow, build_sample_turn_context
        _, legal, _, _ = build_sample_turn_context()
        action = {"action": "play", "card_id": legal.play.card_ids[0],
                  "target": legal.play.targets[0], "claim": legal.play.claims[0]}
        requests = []
        def handler(req):
            requests.append(req)
            return httpx.Response(200, json=response(json.dumps(action)))
        async with httpx.AsyncClient(transport=httpx.MockTransport(handler)) as client:
            registry = ProviderRegistry(catalog=self.catalog, vertex_auth=FakeAuth(), http_client=client)
            with redirect_stdout(io.StringIO()):
                result = await run_probe_workflow(registry, "vertex", "{}", IDS[0], mode="turn")
            self.assertEqual(len(requests), 1)
            self.assertIsNone(result["probed_model"])
            self.assertEqual(len(result["turn_results"]), 1)

    async def test_all_models_submit_legal_game_turn_through_real_adapter(self):
        for model in self.models:
            with self.subTest(model=model.model_id), tempfile.TemporaryDirectory() as tmp:
                game = Game(num_players=3, rules=Rules(exploits_enabled=False), rng=random.Random(10))
                active = game.active
                view = game.view(active)
                action = {"action": "play", "card_id": view["hand"][0]["id"],
                          "target": (active + 1) % 3, "claim": "MEMZ", "reason": "공개용 한 줄 판단"}
                submissions = []
                async with httpx.AsyncClient(transport=httpx.MockTransport(
                        lambda req: httpx.Response(200, json=response(json.dumps(action))))) as client:
                    registry = ProviderRegistry(catalog=self.catalog, vertex_auth=FakeAuth(), http_client=client)
                    async def no_wait(seconds):
                        await asyncio.sleep(0)
                    runner = AiRunner(submit=lambda *args: submissions.append(args),
                                      provider_for=registry.provider_for, open_secret=lambda *args: "{}",
                                      limiter=UsageLimiter(storage_path=Path(tmp)/"usage.json"),
                                      catalog=self.catalog, sleep=no_wait, bot_delay_s=0)
                    seat = AiSeat(ai_id="test", owner_sid="owner", owner_wallet="wallet",
                                  model_key=model.key, credential_id="credential", reasoning=ReasoningLevel.MEDIUM,
                                  nickname="Test")
                    runner.register_seat(seat, game_id="game", limits=LimitConfig(preset="custom", rpm=60, rpd=500, per_game=100))
                    await runner.feed(seat.session_id, {"type":"game_state", "seq":1, "view":view})
                    self.assertEqual(len(submissions), 1)
                    submitted = submissions[0][2]
                    self.assertEqual(submitted["type"], "play")
                    self.assertEqual(submissions[0][3].ai_reason, "공개용 한 줄 판단")
                    self.assertNotIn("비공개 사고", str(submissions))
                    from virus_poker.cards import Virus
                    game.play(active, submitted["card_id"], submitted["target"], Virus(submitted["claim"]))


if __name__ == "__main__":
    unittest.main()
