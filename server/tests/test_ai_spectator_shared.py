"""공통 관전 화면용 공개 익스플로잇·손패 정보 경계를 검증한다."""
import unittest
from virus_poker.game import Game, Rules
from virus_poker.ai.spectate import spectator_view


class TestSharedSpectator(unittest.TestCase):
    def test_rotation_and_hands_always_public_in_spectator_view(self):
        game = Game(3, rules=Rules())
        public = spectator_view(game)
        self.assertEqual([kind.value for kind in game.exploit_kinds], public["exploit_kinds"])
        self.assertEqual([kind.value for kind in game.banned_exploits], public["banned_exploits"])
        self.assertEqual(game.captcha_armed, public["captcha_armed"])
        for player in public["players"]:
            self.assertIn("hand", player)
            self.assertIn("exploit", player)

    def test_disabled_exploits_keep_empty_rotation(self):
        game = Game(3, rules=Rules(exploits_enabled=False))
        view = spectator_view(game)
        self.assertEqual([], view["exploit_kinds"])
        self.assertFalse(view["captcha_armed"])
        self.assertTrue(view["players"][0]["hand"])
