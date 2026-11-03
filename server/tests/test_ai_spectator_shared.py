"""공통 관전 화면용 공개 익스플로잇 정보와 비공개 카드 경계를 검증한다."""
import unittest
from virus_poker.game import Game, Rules
from virus_poker.ai.spectate import spectator_view


class TestSharedSpectator(unittest.TestCase):
    def test_rotation_public_but_held_cards_still_private(self):
        game = Game(3, rules=Rules())
        public = spectator_view(game, reveal=False)
        self.assertEqual([kind.value for kind in game.exploit_kinds], public["exploit_kinds"])
        self.assertEqual([kind.value for kind in game.banned_exploits], public["banned_exploits"])
        self.assertEqual(game.captcha_armed, public["captcha_armed"])
        for player in public["players"]:
            self.assertNotIn("hand", player)
            self.assertNotIn("exploit", player)

    def test_firewall_turns_left_public(self):
        game = Game(3, rules=Rules())
        game.players[1].firewall_until = game.turn + game.rules.firewall_turns
        view = spectator_view(game, reveal=False)
        self.assertTrue(view["players"][1]["firewall"])
        self.assertEqual(game.rules.firewall_turns, view["players"][1]["firewall_turns"])
        self.assertEqual(0, view["players"][0]["firewall_turns"])

    def test_disabled_exploits_keep_empty_rotation(self):
        game = Game(3, rules=Rules(exploits_enabled=False))
        view = spectator_view(game, reveal=True)
        self.assertEqual([], view["exploit_kinds"])
        self.assertFalse(view["captcha_armed"])
        self.assertTrue(view["players"][0]["hand"])
