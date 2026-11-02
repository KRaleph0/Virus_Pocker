"""경량 프롬프트 회귀 테스트: 단계·페르소나·정보 비공개·출력 호환성."""
import json
import random
import unittest

from virus_poker.ai.legal import legal_actions
from virus_poker.ai.parse import parse_action
from virus_poker.ai.prompt import build_prompt
from virus_poker.ai.prompt_compact import build_compact_prompt
from virus_poker.cards import Virus
from virus_poker.game import Game, Rules


class TestCompactPrompt(unittest.TestCase):
    def setUp(self):
        self.game = Game(3, Rules(exploits_enabled=False), rng=random.Random(42))
        self.active = self.game.active

    def test_smaller_and_deterministic_and_personas(self):
        view = self.game.view(self.active)
        history = [f"카드 전달 및 격리 공개 기록 {i}" for i in range(30)]
        original = build_prompt(view, history)
        for key in ("balanced", "bluffer", "detective", "trickster"):
            a = build_compact_prompt(view, history, persona=key)
            b = build_compact_prompt(view, history, persona=key)
            self.assertEqual(a, b)
            self.assertIn('플레이스타일:', a.user)
            self.assertIn('legal_actions', a.user)
            self.assertLess(len(a.system) + len(a.user), 0.8 * (len(original.system) + len(original.user)))
        self.assertNotIn('공개 기록 21', a.user)
        self.assertIn('공개 기록 29', a.user)

    def test_play_action_and_private_hands(self):
        view = self.game.view(self.active)
        prompt = build_compact_prompt(view)
        legal = legal_actions(view)
        self.assertIn('"play"', prompt.user)
        self.assertIn('"card_ids"', prompt.user)
        my_ids = {c['id'] for c in view['hand']}
        for p in self.game.players:
            if p.id != self.active:
                for c in p.hand:
                    if c.id not in my_ids:
                        self.assertNotIn(f'[{c.id},"{c.virus.value}"]', prompt.user)
        result = json.dumps({
            'action': 'play', 'card_id': legal.play.card_ids[0],
            'target': legal.play.targets[0], 'claim': 'MEMZ',
            'preset_id': 'TAUNT', 'reason': '상대가 주장을 믿는지 보자',
        })
        action = parse_action(result, legal, persona='bluffer')
        self.assertEqual(action['type'], 'play')
        self.assertEqual(action['card_id'], legal.play.card_ids[0])
        self.assertIn('talk_text', action)
        self.assertIn('reason', action)

    def test_transfer_unseen_then_peeked(self):
        receiver = (self.active + 1) % 3
        card = self.game.players[self.active].hand[0]
        self.game.play(self.active, card.id, receiver, Virus.MEMZ)
        hidden = self.game.view(receiver)
        p0 = build_compact_prompt(hidden)
        self.assertIn('"card":"미확인"', p0.user)
        self.assertIn('"declare"', p0.user)
        self.assertIn('"peek"', p0.user)
        self.assertNotIn('"pass":{', p0.user)
        self.assertEqual(parse_action('{"action":"peek"}', legal_actions(hidden))['type'], 'peek')
        self.game.peek(receiver)
        peeked = self.game.view(receiver)
        p1 = build_compact_prompt(peeked)
        self.assertIn(f'"card":"{card.virus.value}"', p1.user)
        self.assertIn('"pass"', p1.user)
        self.assertNotIn('"declare":', p1.user)
        legal = legal_actions(peeked)
        result = json.dumps({'action': 'pass', 'target': legal.pass_card.targets[0], 'claim': 'MEMZ'})
        self.assertEqual(parse_action(result, legal)['type'], 'pass')

    def test_exploit_only_held_kind_is_explained(self):
        from virus_poker.cards import Exploit, ExploitCard
        player = self.game.players[self.active]
        player.exploit = ExploitCard(id=99,kind=Exploit.FIREWALL)
        p = build_compact_prompt(self.game.view(self.active))
        self.assertIn('FIREWALL', p.user)
        self.assertIn('발신자 손패로 반송', p.user)
        self.assertNotIn('FORCE_QUIT', p.user)
        self.assertIn('"use_exploit"', p.user)

    def test_choose_exploit_phase(self):
        from virus_poker.cards import Exploit, ExploitCard
        from virus_poker.game import Phase
        own = self.game.players[self.active]
        own.exploit = ExploitCard(id=100,kind=Exploit.CAPTCHA)
        self.game.phase = Phase.CHOOSE_EXPLOIT
        self.game.pending_exploit = (self.active, ExploitCard(id=101,kind=Exploit.HOTFIX))
        p = build_compact_prompt(self.game.view(self.active))
        self.assertIn('"choose_exploit"', p.user)
        self.assertIn('"keep_id"', p.user)
        self.assertIn('"pending_exploits"', p.user)
        self.assertEqual(parse_action('{"action":"choose_exploit","keep_id":101}', legal_actions(self.game.view(self.active)))['type'], 'choose_exploit')


if __name__ == '__main__':
    unittest.main()
