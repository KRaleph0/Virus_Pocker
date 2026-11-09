"""판 단위 사용량 집계기(UsageTracker) 및 고정 NPC 6인 대사 비누출 단위 테스트."""
import unittest

from virus_poker.ai.npc import (
    NPC_CATALOG,
    NPC_EMOTE_KEYS,
    NPC_EMOTE_PRESETS,
    NPC_IDS,
    normalize_npc_preset,
    render_npc_emote,
)
from virus_poker.ai.parse import parse_action, render_emote_text
from virus_poker.ai.legal import LegalActions, LegalPlay
from virus_poker.ai.usage import GameUsageSummary, UsageTracker
from virus_poker.cards import Virus


class TestAiUsageAndNpcEmotes(unittest.TestCase):
    def test_usage_tracker_per_game_tracking_and_clear(self) -> None:
        """UsageTracker가 자체 호출 한도 없이 판별 호출 수와 입출력 토큰만 정확히 집계·정리하는지 검증."""
        tracker = UsageTracker()

        # game_id=None (예: 설정 화면 단건 검증)은 판 집계에 포함되지 않는다
        tracker.record_call("cred1", None)
        tracker.record_tokens("cred1", None, input_tokens=50, output_tokens=10)
        self.assertEqual(tracker.get_game_usage("cred1", "game1"), GameUsageSummary(0, 0, 0))

        # game1에서 수백 번 연속 호출해도 차단 없이 누적된다
        for _ in range(120):
            tracker.record_call("cred1", "game1")
        tracker.record_tokens("cred1", "game1", input_tokens=1200, output_tokens=340)
        tracker.record_tokens("cred1", "game1", input_tokens=300, output_tokens=60)

        g1 = tracker.get_game_usage("cred1", "game1")
        self.assertEqual(g1.calls, 120)
        self.assertEqual(g1.input_tokens, 1500)
        self.assertEqual(g1.output_tokens, 400)
        self.assertEqual(g1.total_tokens, 1900)

        # 다른 판(game2)과 격리되며 clear_game 호출 시 해당 판 집계만 정리된다
        tracker.record_call("cred1", "game2")
        tracker.record_tokens("cred1", "game2", input_tokens=80, output_tokens=20)
        tracker.clear_game("game1")

        self.assertEqual(tracker.get_game_usage("cred1", "game1"), GameUsageSummary(0, 0, 0))
        self.assertEqual(tracker.get_game_usage("cred1", "game2"), GameUsageSummary(1, 80, 20))

    def test_npc_emote_presets_truth_non_leakage_and_completeness(self) -> None:
        """모든 NPC가 7종 키를 가지며 CLAIM_TRUTH와 CLAIM_LIE가 항상 동일한 중립 대사로 치환되는지 검증."""
        self.assertEqual(len(NPC_CATALOG), 6)
        for npc_id in NPC_IDS:
            self.assertIn(npc_id, NPC_EMOTE_PRESETS)
            self.assertEqual(set(NPC_EMOTE_PRESETS[npc_id].keys()), set(NPC_EMOTE_KEYS))

            for virus in Virus:
                v_name = virus.value
                claim_neutral = render_npc_emote(npc_id, "CLAIM", claim=v_name)
                claim_truth = render_npc_emote(npc_id, "CLAIM_TRUTH", claim=v_name)
                claim_lie = render_npc_emote(npc_id, "CLAIM_LIE", claim=v_name)
                self.assertIsNotNone(claim_neutral)
                self.assertEqual(claim_neutral, claim_truth)
                self.assertEqual(claim_neutral, claim_lie)
                if claim_neutral:
                    self.assertIn(v_name, claim_neutral)

            taunt = render_npc_emote(npc_id, "TAUNT", target_name="테스터")
            self.assertIsNotNone(taunt)
            if taunt:
                self.assertIn("테스터", taunt)

            # 필수 맥락 변수가 빠지면 None 반환
            self.assertIsNone(render_npc_emote(npc_id, "CLAIM", claim=None))
            self.assertIsNone(render_npc_emote(npc_id, "TAUNT", target_name=None))

    def test_parse_action_with_npc_id_normalizes_claim_presets(self) -> None:
        """parse_action에 npc_id가 주어지면 CLAIM_TRUTH/CLAIM_LIE가 CLAIM으로 정규화되고 NPC 고유 대사가 생성되는지 검증."""
        legal = LegalActions(play=LegalPlay(card_ids=[1], targets=[2], claims=["MEMZ"]))
        seat_names = ["사이퍼", "레이븐", "사람"]

        act_truth = parse_action(
            '{"action": "play", "card_id": 1, "target": 2, "claim": "MEMZ", "preset_id": "CLAIM_TRUTH"}',
            legal,
            seat_names=seat_names,
            npc_id="cipher",
        )
        act_lie = parse_action(
            '{"action": "play", "card_id": 1, "target": 2, "claim": "MEMZ", "preset_id": "CLAIM_LIE"}',
            legal,
            seat_names=seat_names,
            npc_id="cipher",
        )
        self.assertEqual(act_truth["preset_id"], "CLAIM")
        self.assertEqual(act_lie["preset_id"], "CLAIM")
        self.assertEqual(act_truth["talk_text"], act_lie["talk_text"])
        self.assertEqual(
            act_truth["talk_text"],
            render_emote_text("CLAIM", claim="MEMZ", npc_id="cipher"),
        )
        self.assertEqual(normalize_npc_preset("claim_truth"), "CLAIM")
        self.assertEqual(normalize_npc_preset("claim_lie"), "CLAIM")
        self.assertIsNone(normalize_npc_preset("UNKNOWN"))


if __name__ == "__main__":
    unittest.main()
