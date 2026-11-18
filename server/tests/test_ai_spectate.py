"""관전자 뷰(spectate.py) 항상 전체 공개 및 실시간 ai_reasons 미노출 단위 테스트."""
import random
import unittest

from virus_poker.ai.spectate import (
    can_reveal_to_spectators,
    event_visible_to_spectator,
    spectator_view,
)
from virus_poker.cards import Exploit, ExploitCard, Virus
from virus_poker.game import Event, Game, Rules


class TestAiSpectate(unittest.TestCase):
    def setUp(self) -> None:
        self.game = Game(num_players=3, rules=Rules(exploits_enabled=True), rng=random.Random(42))
        self.active = self.game.active
        self.receiver = (self.active + 1) % 3
        self.card = self.game.players[self.active].hand[0]
        # 테스트용으로 0번 플레이어에게 익스플로잇 부여
        self.game.players[0].exploit = ExploitCard(id=99, kind=Exploit.FIREWALL)
        self.ai_reasons = {self.active: "상대 격리소에 MEMZ가 많아 압박"}

    def test_spectator_view_always_reveals_hands_transfer_and_hides_ai_reasons(self) -> None:
        """블록 11: 관전 뷰는 비공개 옵션 없이 항상 손패·전달 카드·익스플로잇을 공개하고 실시간 ai_reasons는 포함하지 않는다."""
        self.game.play(self.active, self.card.id, self.receiver, Virus.MEMZ)
        view = spectator_view(self.game, reveal=False, ai_reasons=self.ai_reasons)

        self.assertNotIn("ai_reasons", view)
        self.assertIsNotNone(view["transfer"]["card"])
        self.assertEqual(view["transfer"]["card"]["id"], self.card.id)
        self.assertEqual(view["transfer"]["verdict_badge"], "TRUTH" if self.card.virus == Virus.MEMZ else "BLUFF")

        for p in view["players"]:
            self.assertIn("hand", p)
            self.assertEqual(len(p["hand"]), p["hand_count"])
            self.assertIn("exploit", p)
        self.assertEqual(view["players"][0]["exploit"]["kind"], "FIREWALL")

    def test_spectator_view_after_peek_keeps_card_and_events_visible(self) -> None:
        """우회 1단계(peek) 직후에도 관전자는 전달 카드와 PEEK 이벤트를 계속 볼 수 있다."""
        self.game.play(self.active, self.card.id, self.receiver, Virus.MEMZ)
        events = self.game.peek(self.receiver)

        spec_view = spectator_view(self.game, ai_reasons=self.ai_reasons)
        self.assertEqual(spec_view["transfer"]["card"]["id"], self.card.id)
        self.assertNotIn("ai_reasons", spec_view)

        peek_events = [e for e in events if e.kind == "CARD_PEEKED"]
        self.assertEqual(len(peek_events), 1)
        self.assertTrue(event_visible_to_spectator(peek_events[0], reveal=False))
        self.assertTrue(event_visible_to_spectator(peek_events[0], reveal=True))

    def test_event_visibility_and_can_reveal_always_open(self) -> None:
        """관전 이벤트 및 can_reveal_to_spectators는 사람 참가자·방 옵션과 무관하게 항상 공개를 반환한다."""
        pub_evt = Event("CARD_GIVEN", {"sender": 0, "receiver": 1}, visible_to=None)
        priv_evt = Event("EXPLOIT_RECEIVED", {"exploit": {"id": 1, "kind": "HOTFIX"}}, visible_to=frozenset({0}))

        self.assertTrue(event_visible_to_spectator(pub_evt))
        self.assertTrue(event_visible_to_spectator(priv_evt))
        self.assertTrue(can_reveal_to_spectators(human_player_count=1, reveal_requested=False))
        self.assertTrue(can_reveal_to_spectators(human_player_count=0, reveal_requested=True))


if __name__ == "__main__":
    unittest.main()
