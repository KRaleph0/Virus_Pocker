"""관전자 뷰(spectate.py) 및 비공개 정보 차단 단위 테스트."""
import json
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

    def test_normal_spectator_view_hides_all_private_info(self) -> None:
        """일반 관전(reveal=False)에서 손패, 전달 카드, 익스플로잇 상세, AI 판단 근거가 숨겨지는지 검증."""
        self.game.play(self.active, self.card.id, self.receiver, Virus.MEMZ)
        view = spectator_view(self.game, reveal=False, ai_reasons=self.ai_reasons)

        self.assertNotIn("ai_reasons", view)
        self.assertNotIn("hand", view)
        self.assertIsNotNone(view["transfer"])
        self.assertIsNone(view["transfer"]["card"])

        for p in view["players"]:
            self.assertNotIn("hand", p)
            self.assertNotIn("exploit", p)
            self.assertIn("hand_count", p)
            self.assertIn("has_exploit", p)

        # JSON 직렬화 문자열에도 전달 중인 카드의 실제 id가 없어야 함
        dumped = json.dumps(view)
        self.assertNotIn(f'"id": {self.card.id}', dumped)
        self.assertNotIn("상대 격리소에 MEMZ가 많아 압박", dumped)

    def test_normal_spectator_view_after_peek_still_hides_card(self) -> None:
        """우회 1단계(peek) 직후에도 일반 관전(reveal=False)에는 전달 카드가 노출되지 않는지 검증."""
        self.game.play(self.active, self.card.id, self.receiver, Virus.MEMZ)
        events = self.game.peek(self.receiver)

        # 수신자 본인 view에는 카드가 보이지만 일반 관전자 view에는 여전히 None이어야 함
        receiver_view = self.game.view(self.receiver)
        self.assertIsNotNone(receiver_view["transfer"]["card"])

        spec_view = spectator_view(self.game, reveal=False, ai_reasons=self.ai_reasons)
        self.assertIsNone(spec_view["transfer"]["card"])

        # CARD_PEEKED 이벤트는 일반 관전에게 차단되고 전체 공개 관전에게만 허용됨
        peek_events = [e for e in events if e.kind == "CARD_PEEKED"]
        self.assertEqual(len(peek_events), 1)
        self.assertFalse(event_visible_to_spectator(peek_events[0], reveal=False))
        self.assertTrue(event_visible_to_spectator(peek_events[0], reveal=True))

    def test_full_reveal_spectator_view_includes_everything(self) -> None:
        """전체 공개 관전(reveal=True)에서 모든 손패, 전달 카드, 익스플로잇, AI 판단 근거가 포함되는지 검증."""
        self.game.play(self.active, self.card.id, self.receiver, Virus.WANNACRY)
        view = spectator_view(self.game, reveal=True, ai_reasons=self.ai_reasons)

        self.assertIsNotNone(view["transfer"]["card"])
        self.assertEqual(view["transfer"]["card"]["id"], self.card.id)
        self.assertEqual(view["ai_reasons"][self.active], "상대 격리소에 MEMZ가 많아 압박")

        for p in view["players"]:
            self.assertIn("hand", p)
            self.assertEqual(len(p["hand"]), p["hand_count"])
            self.assertIn("exploit", p)
        self.assertEqual(view["players"][0]["exploit"]["kind"], "FIREWALL")

    def test_event_visibility_and_can_reveal_guard(self) -> None:
        """비공개 이벤트 차단 및 인간 참가자 유무에 따른 전체 공개 허용 규칙 검증."""
        pub_evt = Event("CARD_GIVEN", {"sender": 0, "receiver": 1}, visible_to=None)
        priv_evt = Event("EXPLOIT_RECEIVED", {"exploit": {"id": 1, "kind": "HOTFIX"}}, visible_to=frozenset({0}))

        self.assertTrue(event_visible_to_spectator(pub_evt, reveal=False))
        self.assertFalse(event_visible_to_spectator(priv_evt, reveal=False))
        self.assertTrue(event_visible_to_spectator(priv_evt, reveal=True))

        # 인간 플레이어가 1명이라도 있으면 전체 공개 불가
        self.assertFalse(can_reveal_to_spectators(human_player_count=1, reveal_requested=True))
        self.assertFalse(can_reveal_to_spectators(human_player_count=0, reveal_requested=False))
        self.assertTrue(can_reveal_to_spectators(human_player_count=0, reveal_requested=True))


if __name__ == "__main__":
    unittest.main()
