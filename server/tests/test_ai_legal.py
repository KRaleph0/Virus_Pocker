"""ai/legal.py 단위 테스트 — 실제 Game 객체를 생성하여 다양한 상태에서 검증."""
import random
import unittest

from virus_poker.cards import Exploit, ExploitCard, Virus
from virus_poker.game import Game, Rules
from virus_poker.ai.legal import legal_actions


class TestAiLegal(unittest.TestCase):
    def setUp(self):
        self.rng = random.Random(42)

    def test_play_phase_active_and_non_active(self):
        game = Game(num_players=3, rng=random.Random(42))
        active = game.active
        non_active = (active + 1) % 3

        # 액티브 플레이어의 view
        view_active = game.view(active)
        legal_active = legal_actions(view_active)
        self.assertFalse(legal_active.is_empty)
        self.assertIsNotNone(legal_active.play)
        self.assertIsNone(legal_active.respond)
        self.assertIsNone(legal_active.pass_card)

        # 손패 카드 id와 대상 플레이어 확인
        hand_ids = [c.id for c in game.players[active].hand]
        self.assertEqual(legal_active.play.card_ids, hand_ids)
        self.assertEqual(set(legal_active.play.targets), {p.id for p in game.players if p.id != active})
        self.assertEqual(len(legal_active.play.claims), 8)

        # 비액티브 플레이어의 view -> 빈 목록
        view_non_active = game.view(non_active)
        legal_non_active = legal_actions(view_non_active)
        self.assertTrue(legal_non_active.is_empty)

    def test_respond_phase_before_peek(self):
        game = Game(num_players=3, rng=random.Random(42))
        active = game.active
        receiver = (active + 1) % 3
        card = game.players[active].hand[0]

        # 카드 플레이 -> RESPOND 단계 진입
        game.play(active, card.id, receiver, Virus.MEMZ)

        # 수신자의 view
        view_recv = game.view(receiver)
        legal_recv = legal_actions(view_recv)
        self.assertFalse(legal_recv.is_empty)
        self.assertIsNone(legal_recv.play)
        self.assertIsNone(legal_recv.pass_card)
        self.assertIsNotNone(legal_recv.respond)
        self.assertTrue(legal_recv.respond.can_declare)
        self.assertTrue(legal_recv.respond.can_peek)  # 3인 판이므로 아직 카드를 안 본 3번째 플레이어가 있음

        # 발신자의 view -> 응답 차례가 아니므로 빈 목록
        view_sender = game.view(active)
        self.assertTrue(legal_actions(view_sender).is_empty)

    def test_respond_phase_captcha_prevents_peek(self):
        game = Game(num_players=3, rng=random.Random(42))
        active = game.active
        receiver = (active + 1) % 3
        card = game.players[active].hand[0]

        # 캡차를 활성화한 상태에서 카드 플레이
        game.captcha_armed = True
        game.play(active, card.id, receiver, Virus.MEMZ)

        view_recv = game.view(receiver)
        legal_recv = legal_actions(view_recv)
        self.assertIsNotNone(legal_recv.respond)
        self.assertTrue(legal_recv.respond.can_declare)
        self.assertFalse(legal_recv.respond.can_peek)  # 캡차로 인해 peek 불가

    def test_respond_phase_no_pass_targets_prevents_peek(self):
        # 2인 판에서는 카드를 넘길 제3자가 없음
        game = Game(num_players=2, rng=random.Random(42))
        active = game.active
        receiver = (active + 1) % 2
        card = game.players[active].hand[0]

        game.play(active, card.id, receiver, Virus.MEMZ)

        view_recv = game.view(receiver)
        legal_recv = legal_actions(view_recv)
        self.assertIsNotNone(legal_recv.respond)
        self.assertTrue(legal_recv.respond.can_declare)
        self.assertFalse(legal_recv.respond.can_peek)  # 넘길 상대가 없으므로 peek 불가

    def test_respond_phase_after_peek(self):
        game = Game(num_players=3, rng=random.Random(42))
        active = game.active
        receiver = (active + 1) % 3
        card = game.players[active].hand[0]

        game.play(active, card.id, receiver, Virus.MEMZ)
        game.peek(receiver)  # 수신자가 카드를 확인

        view_recv = game.view(receiver)
        legal_recv = legal_actions(view_recv)
        self.assertFalse(legal_recv.is_empty)
        self.assertIsNone(legal_recv.play)
        self.assertIsNone(legal_recv.respond)  # 확인 후에는 declare, peek 불가
        self.assertIsNotNone(legal_recv.pass_card)  # pass만 가능

        third_player = [p.id for p in game.players if p.id not in (active, receiver)][0]
        self.assertEqual(legal_recv.pass_card.targets, [third_player])
        self.assertEqual(len(legal_recv.pass_card.claims), 8)

    def test_exploit_actions(self):
        game = Game(num_players=3, rules=Rules(exploits_enabled=True), rng=random.Random(42))
        active = game.active

        # active 플레이어에게 CAPTCHA 익스플로잇 부여
        game.players[active].exploit = ExploitCard(999, Exploit.CAPTCHA)
        view = game.view(active)
        legal = legal_actions(view)

        self.assertIsNotNone(legal.play)
        self.assertEqual(len(legal.exploits), 1)
        self.assertEqual(legal.exploits[0].kind, Exploit.CAPTCHA.value)

        # HOTFIX: 격리소가 비어있으면 후보 없음
        game.players[active].exploit = ExploitCard(998, Exploit.HOTFIX)
        view = game.view(active)
        legal = legal_actions(view)
        self.assertEqual(len(legal.exploits), 0)

        # 격리소에 카드가 있으면 HOTFIX 후보 활성화
        quarantine_card = game.players[active].hand.pop()
        game.players[active].quarantine.append(quarantine_card)
        view = game.view(active)
        legal = legal_actions(view)
        self.assertEqual(len(legal.exploits), 1)
        self.assertEqual(legal.exploits[0].kind, Exploit.HOTFIX.value)
        self.assertIn(quarantine_card.id, legal.exploits[0].card_ids)

    def test_choose_exploit_phase(self):
        game = Game(num_players=3, rules=Rules(exploits_enabled=True), rng=random.Random(42))
        active = game.active
        me = game.players[active]
        me.exploit = ExploitCard(101, Exploit.CAPTCHA)
        new_card = ExploitCard(102, Exploit.FIREWALL)

        # 초과 드로우 모의 설정
        game.pending_exploit = (active, new_card)
        game.phase = game.phase.CHOOSE_EXPLOIT

        view = game.view(active)
        legal = legal_actions(view)
        self.assertEqual(set(legal.choose_exploit), {101, 102})


if __name__ == "__main__":
    unittest.main()
