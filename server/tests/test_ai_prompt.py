"""ai/prompt.py 단위 테스트 — 프롬프트 조립 및 정보 은닉(공정성) 검증."""
import random
import unittest

from virus_poker.cards import Virus
from virus_poker.game import Game
from virus_poker.ai.prompt import EMOTE_PRESETS, build_prompt


class TestAiPrompt(unittest.TestCase):
    def test_prompt_determinism(self):
        game = Game(num_players=3, rng=random.Random(42))
        active = game.active
        view = game.view(active)
        history = ["1턴 시작", "플레이어 0이 플레이어 1에게 카드 전달"]
        seat_names = ["Alice", "Bob", "Charlie"]

        p1 = build_prompt(view, history, seat_names)
        p2 = build_prompt(view, history, seat_names)

        self.assertEqual(p1.system, p2.system)
        self.assertEqual(p1.user, p2.user)

    def test_prompt_contains_legal_options_and_presets(self):
        game = Game(num_players=3, rng=random.Random(42))
        active = game.active
        view = game.view(active)
        seat_names = ["Alpha", "Beta", "Gamma"]

        p = build_prompt(view, seat_names=seat_names)

        # 내 손패 카드 id와 대상이 프롬프트에 포함되어 있는지 검증
        for card in game.players[active].hand:
            self.assertIn(str(card.id), p.user)

        # 상대방 좌석 번호가 포함되어 있는지 검증
        for other in (0, 1, 2):
            if other != active:
                self.assertIn(str(other), p.user)

        # 대사 프리셋 키들이 포함되어 있는지 검증
        for preset_id in EMOTE_PRESETS.keys():
            self.assertIn(preset_id, p.user)

    def test_no_leak_of_other_players_hands(self):
        game = Game(num_players=4, rng=random.Random(123))
        active = game.active
        view = game.view(active)
        seat_names = ["P0", "P1", "P2", "P3"]

        p = build_prompt(view, seat_names=seat_names)

        # 다른 플레이어들의 손패 카드 id 수집
        other_hand_card_ids = [
            c.id
            for pid, player in enumerate(game.players)
            if pid != active
            for c in player.hand
        ]

        # 다른 플레이어의 손패 카드 id가 프롬프트 어디에도 들어가선 안 됨
        for cid in other_hand_card_ids:
            # "[ID:cid]" 형태 또는 단독 id가 내 손패에 없는 경우 유출 여부 검사
            my_hand_ids = {c.id for c in game.players[active].hand}
            if cid not in my_hand_ids:
                self.assertNotIn(f"[ID:{cid}]", p.user)

    def test_no_leak_of_unpeeked_transfer_card(self):
        game = Game(num_players=3, rng=random.Random(42))
        active = game.active
        receiver = (active + 1) % 3
        card = game.players[active].hand[0]

        # 블러핑으로 전달 (실제 카드는 WANNACRY인데 MEMZ라고 주장)
        card_virus = card.virus
        claim_virus = Virus.MEMZ if card_virus != Virus.MEMZ else Virus.CIH
        game.play(active, card.id, receiver, claim_virus)

        # 수신자가 카드를 확인(peek)하기 전의 프롬프트 검사
        view_recv = game.view(receiver)
        p = build_prompt(view_recv, seat_names=["A", "B", "C"])

        self.assertIn(f"주장된 바이러스: {claim_virus.value}", p.user)
        self.assertIn("카드 실체: 비공개 (미확인)", p.user)
        self.assertNotIn(f"실제 카드 [{card_virus.value}]", p.user)

    def test_history_capped_at_30(self):
        game = Game(num_players=3, rng=random.Random(42))
        active = game.active
        view = game.view(active)

        long_history = [f"이벤트 기록 {i}" for i in range(50)]
        p = build_prompt(view, history=long_history)

        # 처음 20개는 잘리고 최근 30개만 포함되어야 함
        self.assertNotIn("이벤트 기록 19", p.user)
        self.assertIn("이벤트 기록 20", p.user)
        self.assertIn("이벤트 기록 49", p.user)


if __name__ == "__main__":
    unittest.main()
