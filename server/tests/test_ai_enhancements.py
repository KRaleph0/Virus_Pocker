"""1-12단계 백엔드 확장(NPC·페르소나, 상태 힌트, 관전 판정 배지, 통계 칭호, 원탭 빠른 설정) 단위 테스트."""
from __future__ import annotations

import json
import random
import unittest

from virus_poker.ai.catalog import determine_icon_key, load_catalog, synthesize_dynamic_model
from virus_poker.ai.credentials import CredentialSummary, detect_provider_from_secret
from virus_poker.ai.legal import legal_actions
from virus_poker.ai.levels import ReasoningLevel
from virus_poker.ai.parse import parse_action, render_emote_text
from virus_poker.ai.prompt import EMOTE_PRESETS, PERSONA_EMOTE_PRESETS, PERSONA_GUIDELINES, build_prompt
from virus_poker.ai.providers.base import ProviderRequest
from virus_poker.ai.providers.discovery import recommend_quick_setup
from virus_poker.ai.providers.fake import FakeProvider
from virus_poker.ai.providers.gemini_provider import (
    build_vertex_openapi_payload,
    is_vertex_openapi_model,
    parse_vertex_openapi_response,
)
from virus_poker.ai.runner import (
    DEFAULT_DEADLINE_S,
    AiActionNotice,
    AiRunner,
    compute_post_game_awards,
    compute_thinking_hint,
)
from virus_poker.ai.seat import (
    AiPersona,
    AiSeat,
    AiSeatStatus,
    display_subtitle,
    display_waiting_room_subtitle,
    validate_new_seat,
)
from virus_poker.ai.spectate import spectator_view
from virus_poker.ai.usage import UsageTracker
from virus_poker.cards import Virus
from virus_poker.game import Game, Rules


class FakeClock:
    def __init__(self, initial: float = 100.0) -> None:
        self.now = initial

    def __call__(self) -> float:
        return self.now

    async def sleep(self, seconds: float) -> None:
        self.now += seconds


class TestAiEnhancements(unittest.IsolatedAsyncioTestCase):
    def setUp(self) -> None:
        self.catalog = load_catalog()
        self.game = Game(num_players=3, rules=Rules(exploits_enabled=False), rng=random.Random(7))

    def test_default_deadline_is_45_seconds(self) -> None:
        """팀원 요청에 따라 AI 차례 기본 마감 시간이 45.0초로 설정되어 있는지 검증."""
        self.assertEqual(DEFAULT_DEADLINE_S, 45.0)

    def test_persona_enum_seat_subtitle_and_prompt_injection(self) -> None:
        """4종 AI 페르소나 파싱, NPC 좌석 부제 표기 및 프롬프트 지침·전용 대사 주입 검증."""
        self.assertEqual(AiPersona.from_str(None), AiPersona.BALANCED)
        self.assertEqual(AiPersona.from_str("bluffer"), AiPersona.BLUFFER)
        self.assertEqual(AiPersona.from_str("DETECTIVE"), AiPersona.DETECTIVE)
        self.assertEqual(AiPersona.from_str("trickster"), AiPersona.TRICKSTER)
        with self.assertRaises(ValueError):
            AiPersona.from_str("berserker")

        seat = AiSeat(
            ai_id="a1",
            owner_sid="s1",
            owner_wallet="w1",
            owner_nickname="semplicevita",
            model_key="gemini/gemini-3.8-flash",
            model_label="Gemini 3.8 Flash",
            credential_id="c1",
            npc_id="byte",
            reasoning=ReasoningLevel.HIGH,
            persona=AiPersona.BLUFFER,
        )
        self.assertEqual(seat.nickname, "바이트")
        self.assertEqual(display_subtitle(seat), "허풍쟁이")
        self.assertEqual(
            display_waiting_room_subtitle(seat),
            "허풍쟁이 — semplicevita 추가",
        )
        room_dict = seat.to_room_dict()
        self.assertEqual(room_dict["npc_id"], "byte")
        self.assertEqual(room_dict["npc_name"], "바이트")
        self.assertEqual(room_dict["npc_trait"], "허풍쟁이")
        self.assertEqual(room_dict["persona"], "bluffer")
        self.assertEqual(room_dict["persona_label"], "승부사")

        cred = CredentialSummary(
            id="c1",
            wallet_id="w1",
            alias="키",
            provider="gemini",
            public_meta={"hint": "…1234"},
            models=["gemini/gemini-3.8-flash"],
        )
        validate_new_seat("gemini/gemini-3.8-flash", cred, "high", catalog=self.catalog, persona="detective")
        with self.assertRaises(ValueError):
            validate_new_seat("gemini/gemini-3.8-flash", cred, "high", catalog=self.catalog, persona="invalid_persona")

        view = self.game.view(self.game.active)
        for p_key, expected_guide in PERSONA_GUIDELINES.items():
            parts = build_prompt(view, persona=p_key)
            self.assertIn(expected_guide, parts.system)
            self.assertIn(expected_guide, parts.user)
            self.assertEqual(set(PERSONA_EMOTE_PRESETS[p_key].keys()), set(EMOTE_PRESETS.keys()))
            for pid, human_line in EMOTE_PRESETS.items():
                self.assertNotEqual(PERSONA_EMOTE_PRESETS[p_key][pid], human_line)

        human_doubt = render_emote_text("DOUBT")
        balanced_doubt = render_emote_text("DOUBT", persona="balanced")
        bluffer_doubt = render_emote_text("DOUBT", persona="bluffer")
        detective_doubt = render_emote_text("DOUBT", persona="detective")
        trickster_doubt = render_emote_text("DOUBT", persona="trickster")

        self.assertEqual(human_doubt, "그 말은 못 믿겠는데요.")
        self.assertEqual(balanced_doubt, "앞뒤 맥락이 맞지 않네요. 거짓말로 보입니다.")
        self.assertEqual(bluffer_doubt, "에이, 배짱 한 번 좋네요. 거짓말이죠?")
        self.assertEqual(detective_doubt, "남은 카드 수를 보면 방금 말은 거짓이네요.")
        self.assertEqual(trickster_doubt, "에이~ 방금 속임수는 다 보였어요!")
        self.assertEqual(
            len({human_doubt, balanced_doubt, bluffer_doubt, detective_doubt, trickster_doubt}),
            5,
        )

        legal = legal_actions(view)
        cid = legal.play.card_ids[0]
        target = legal.play.targets[0]
        raw_json = json.dumps(
            {
                "action": "play",
                "card_id": cid,
                "target": target,
                "claim": "MEMZ",
                "preset_id": "CLAIM_TRUTH",
            }
        )
        parsed_human = parse_action(raw_json, legal)
        parsed_balanced = parse_action(raw_json, legal, persona="balanced")
        parsed_bluffer = parse_action(raw_json, legal, persona="bluffer")
        self.assertEqual(parsed_human["talk_text"], "MEMZ 맞아요. 진짜로요.")
        self.assertEqual(parsed_balanced["talk_text"], "제 계산대로라면 MEMZ 카드가 맞습니다.")
        self.assertEqual(parsed_bluffer["talk_text"], "제 눈을 봐요. 진짜 MEMZ 카드 맞다니까요?")

    async def test_thinking_micro_status_hints_and_runner_callback(self) -> None:
        """게임 단계별 마이크로 상태 힌트 생성 및 AiRunner의 on_status_change 콜백 검증."""
        active = self.game.active
        receiver = (active + 1) % 3
        card = self.game.players[active].hand[0]

        # 1. PLAY 단계
        play_view = self.game.view(active)
        h_play = compute_thinking_hint(play_view, AiSeatStatus.THINKING)
        self.assertEqual(h_play["hint_code"], "SCANNING_HAND")
        self.assertIn("손패를 스캔", h_play["hint_text"])

        # 2. RESPOND 단계 (peek 전: 주장 의심 고민)
        self.game.play(active, card.id, receiver, Virus.MEMZ)
        resp_view_before = self.game.view(receiver)
        h_resp1 = compute_thinking_hint(resp_view_before, AiSeatStatus.THINKING)
        self.assertEqual(h_resp1["hint_code"], "EVALUATING_CLAIM")
        self.assertIn("주장을 의심할지", h_resp1["hint_text"])

        # 3. RESPOND 단계 (peek 후: 우회 2단계 표정 숨기기)
        self.game.peek(receiver)
        resp_view_after = self.game.view(receiver)
        h_resp2 = compute_thinking_hint(resp_view_after, AiSeatStatus.THINKING)
        self.assertEqual(h_resp2["hint_code"], "PEEKED_PLOTTING")
        self.assertIn("몰래 확인하고", h_resp2["hint_text"])

        # 4. FALLBACK 상태 (시스템 문구 없이 단계별 자연스러운 생각 힌트 유지)
        h_fb = compute_thinking_hint(resp_view_after, AiSeatStatus.FALLBACK)
        self.assertEqual(h_fb["status"], "FALLBACK")
        self.assertEqual(h_fb["hint_code"], "PEEKED_PLOTTING")
        self.assertNotIn("규칙 봇", h_fb["hint_text"])

        # 5. AiRunner 실행 시 on_status_change 콜백 호출 순서 검증
        clock = FakeClock()
        usage = UsageTracker()
        provider = FakeProvider()
        status_events: list[tuple[str, dict]] = []
        submissions: list[tuple[str, int, dict, AiActionNotice | None]] = []

        runner = AiRunner(
            submit=lambda sid, seq, act, n: submissions.append((sid, seq, act, n)),
            provider_for=lambda _ep: provider,
            open_secret=lambda _w, _c: "fake-secret",
            usage=usage,
            catalog=self.catalog,
            clock=clock,
            sleep=clock.sleep,
            on_status_change=lambda sid, hint: status_events.append((sid, hint)),
        )
        seat = AiSeat(
            ai_id="a_resp",
            owner_sid="s1",
            owner_wallet="w1",
            model_key="gemini/gemini-3.8-flash",
            credential_id="c1",
            npc_id="byte",
            persona=AiPersona.TRICKSTER,
        )
        runner.register_seat(seat, game_id="g1")
        target = 3 - active - receiver
        provider.add_response(
            json.dumps(
                {
                    "action": "pass",
                    "target": target,
                    "claim": "WANNACRY",
                    "preset_id": "PASS_THREAT",
                    "reason": "확인 후 제3자에게 폭탄 넘기기",
                }
            )
        )
        task = runner.feed(
            seat.session_id,
            {
                "type": "game_state",
                "seq": 5,
                "view": resp_view_after,
                "timer": {"seconds_left": 45.0},
            },
        )
        self.assertIsNotNone(task)
        if task is not None:
            await task

        codes = [item[1]["hint_code"] for item in status_events]
        self.assertIn("PEEKED_PLOTTING", codes)
        self.assertEqual(codes[-1], "READY")
        self.assertIn("바이트", provider.complete_calls[0][0].system)
        self.assertIn("허풍쟁이", provider.complete_calls[0][0].system)

    def test_spectator_verdict_badge_only_in_full_reveal(self) -> None:
        """전체 공개 관전(reveal=True)에서만 진실/블러핑 판정 배지가 붙고 일반 관전에서는 숨겨지는지 검증."""
        active = self.game.active
        receiver = (active + 1) % 3
        card = self.game.players[active].hand[0]

        self.game.play(active, card.id, receiver, card.virus)
        reveal_truth = spectator_view(self.game, reveal=True)
        self.assertFalse(reveal_truth["transfer"]["is_bluff"])
        self.assertEqual(reveal_truth["transfer"]["verdict_badge"], "TRUTH")
        self.assertEqual(reveal_truth["transfer"]["verdict_label"], "진실")

        normal_truth = spectator_view(self.game, reveal=False)
        self.assertNotIn("is_bluff", normal_truth["transfer"])
        self.assertNotIn("verdict_badge", normal_truth["transfer"])
        self.assertNotIn("verdict_label", normal_truth["transfer"])
        self.assertNotIn("TRUTH", json.dumps(normal_truth))

        game2 = Game(num_players=3, rules=Rules(exploits_enabled=False), rng=random.Random(11))
        a2 = game2.active
        r2 = (a2 + 1) % 3
        c2 = game2.players[a2].hand[0]
        fake_claim = next(v for v in Virus if v != c2.virus)
        game2.play(a2, c2.id, r2, fake_claim)

        reveal_bluff = spectator_view(game2, reveal=True)
        self.assertTrue(reveal_bluff["transfer"]["is_bluff"])
        self.assertEqual(reveal_bluff["transfer"]["verdict_badge"], "BLUFF")
        self.assertEqual(reveal_bluff["transfer"]["verdict_label"], "블러핑!")

        normal_bluff = spectator_view(game2, reveal=False)
        self.assertNotIn("is_bluff", normal_bluff["transfer"])
        self.assertNotIn("verdict_badge", normal_bluff["transfer"])
        self.assertNotIn("BLUFF", json.dumps(normal_bluff))

    def test_compute_post_game_awards(self) -> None:
        """판 종료 통계 기반 NPC 하이라이트 칭호 배지(사기꾼, 거짓말 탐지기, 포커페이스) 산출 및 SPEED_DEMON 제외 검증."""
        stats_list = [
            {
                "seat": 0,
                "ai_id": "a0",
                "nickname": "사이퍼",
                "avg_latency_ms": 2400,
                "bluff_attempts": 3,
                "bluff_successes": 3,
                "challenge_attempts": 2,
                "challenge_hits": 0,
            },
            {
                "seat": 1,
                "ai_id": "a1",
                "nickname": "루크",
                "avg_latency_ms": 1100,
                "bluff_attempts": 1,
                "bluff_successes": 0,
                "challenge_attempts": 4,
                "challenge_hits": 3,
            },
        ]
        awards = compute_post_game_awards(stats_list)
        by_code = {a["code"]: a for a in awards}

        self.assertEqual(by_code["BEST_BLUFFER"]["nickname"], "사이퍼")
        self.assertEqual(by_code["POKER_FACE"]["nickname"], "사이퍼")
        self.assertEqual(by_code["SHARP_DETECTIVE"]["nickname"], "루크")
        self.assertEqual(by_code["SHARP_DETECTIVE"]["title"], "거짓말 탐지기")
        self.assertNotIn("SPEED_DEMON", by_code)

        cipher_codes = {b["code"] for b in stats_list[0]["awards"]}
        rook_codes = {b["code"] for b in stats_list[1]["awards"]}
        self.assertIn("BEST_BLUFFER", cipher_codes)
        self.assertIn("POKER_FACE", cipher_codes)
        self.assertIn("SHARP_DETECTIVE", rook_codes)
        self.assertNotIn("SPEED_DEMON", rook_codes)

    def test_detect_provider_and_recommend_quick_setup(self) -> None:
        """키 패턴 기반 공급자 자동 감지 및 원탭 빠른 시작 추천 설정(한도 미포함) 검증."""
        self.assertEqual(detect_provider_from_secret("AIzaSyDummyGeminiKey12345"), "gemini")
        self.assertEqual(detect_provider_from_secret("sk-ant-api03-dummyClaudeKey"), "anthropic")
        self.assertEqual(detect_provider_from_secret("sk-proj-dummyOpenAiKey"), "openai")
        self.assertEqual(
            detect_provider_from_secret('{"type": "service_account", "project_id": "p1", "private_key": "k"}'),
            "vertex",
        )
        self.assertIsNone(detect_provider_from_secret(""))
        self.assertIsNone(detect_provider_from_secret("unknown-token-format"))

        gem_setup = recommend_quick_setup("gemini", catalog=self.catalog)
        self.assertEqual(gem_setup["recommended_model_key"], "gemini/gemini-3.8-flash")
        self.assertEqual(gem_setup["recommended_reasoning"], "medium")
        self.assertEqual(gem_setup["recommended_persona"], "balanced")
        self.assertNotIn("recommended_limits", gem_setup)

        oai_setup = recommend_quick_setup("openai", catalog=self.catalog)
        self.assertEqual(oai_setup["recommended_model_key"], "openai/gpt-6-luna")
        self.assertNotIn("recommended_limits", oai_setup)

        ant_setup = recommend_quick_setup("anthropic", catalog=self.catalog)
        self.assertEqual(ant_setup["recommended_model_key"], "anthropic/claude-haiku-5-5")
        self.assertNotIn("recommended_limits", ant_setup)

        vtx_setup = recommend_quick_setup("vertex", catalog=self.catalog)
        self.assertEqual(vtx_setup["recommended_model_key"], "vertex/gemini-3.8-flash")
        self.assertNotIn("recommended_limits", vtx_setup)

    def test_vertex_flagship_catalog_and_grok_openapi_support(self) -> None:
        """Vertex AI 최신 플래그십 카탈로그(Gemini 4 Argon, Grok 4.7, DeepSeek 4.1 Flash, Claude Fable 5.1 / 5.5) 및 OpenAPI 빌더·파서 검증."""
        argon = self.catalog.get("vertex/gemini-4-argon")
        grok = self.catalog.get("vertex/grok-4.7")
        deepseek = self.catalog.get("vertex/deepseek-v4.1-flash-1017")
        fable51 = self.catalog.get("vertex/claude-fable-5-1")
        opus55 = self.catalog.get("vertex/claude-opus-5-5")
        sonnet55 = self.catalog.get("vertex/claude-sonnet-5-5")
        haiku55 = self.catalog.get("vertex/claude-haiku-5-5")

        self.assertIsNotNone(argon)
        self.assertIsNotNone(grok)
        self.assertIsNotNone(deepseek)
        self.assertIsNotNone(fable51)
        self.assertIsNotNone(opus55)
        self.assertIsNotNone(sonnet55)
        self.assertIsNotNone(haiku55)

        if argon and grok and deepseek and fable51 and opus55 and sonnet55 and haiku55:
            self.assertEqual(argon.label, "Gemini 4 Argon")
            self.assertEqual(argon.icon_key, "gemini")
            self.assertEqual(grok.label, "Grok 4.7")
            self.assertEqual(grok.icon_key, "grok")
            self.assertEqual(grok.model_id, "xai/grok-4.7")
            self.assertEqual(deepseek.label, "DeepSeek V4.1 Flash")
            self.assertEqual(deepseek.icon_key, "deepseek")
            self.assertEqual(deepseek.model_id, "deepseek-ai/deepseek-v4.1-flash-maas")
            self.assertEqual(fable51.label, "Claude Fable 5.1")
            self.assertEqual(opus55.label, "Claude Opus 5.5")
            self.assertEqual(sonnet55.label, "Claude Sonnet 5.5")
            self.assertEqual(haiku55.label, "Claude Haiku 5.5")

            self.assertTrue(is_vertex_openapi_model("xai/grok-4.7"))
            self.assertTrue(is_vertex_openapi_model("grok-4.7"))
            self.assertTrue(is_vertex_openapi_model("deepseek-ai/deepseek-v4.1-flash-1017-maas"))
            self.assertFalse(is_vertex_openapi_model("gemini-4-argon"))

            req = ProviderRequest(
                model=grok,
                reasoning=ReasoningLevel.HIGH,
                system="You are a player.",
                user="Choose an action.",
                timeout_s=30.0,
            )
            payload = build_vertex_openapi_payload(req, is_probe=False)
            self.assertEqual(payload["model"], "xai/grok-4.7")
            self.assertEqual(payload["reasoning_effort"], "high")
            self.assertEqual(payload["response_format"], {"type": "json_object"})

            parsed = parse_vertex_openapi_response(
                {
                    "model": "xai/grok-4.7",
                    "choices": [{"finish_reason": "stop", "message": {"content": '{"action": "peek"}'}}],
                    "usage": {"prompt_tokens": 950, "completion_tokens": 420},
                },
                grok.model_id,
                require_stop_reason=True,
            )
            self.assertEqual(parsed.text, '{"action": "peek"}')
            self.assertEqual(parsed.input_tokens, 950)
            self.assertEqual(parsed.output_tokens, 420)

        self.assertEqual(determine_icon_key("xai/grok-4.7", "vertex"), "grok")
        self.assertEqual(determine_icon_key("deepseek-ai/deepseek-v4.1-flash-1017-maas", "vertex"), "deepseek")
        dyn_grok = synthesize_dynamic_model("xai/grok-4.6", "vertex")
        self.assertEqual(dyn_grok.icon_key, "grok")
        self.assertEqual(dyn_grok.label, "Grok 4.6")
        self.assertEqual(dyn_grok.reasoning["high"]["reasoning_effort"], "high")


if __name__ == "__main__":
    unittest.main()
