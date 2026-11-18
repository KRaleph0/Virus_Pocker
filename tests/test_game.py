import itertools
import random
import unittest

from virus_poker import Card, Exploit, ExploitCard, Game, IllegalAction, Phase, Rules, Virus, bot

V = Virus
_ids = itertools.count(1000)


def cards(*viruses):
    return [Card(next(_ids), v) for v in viruses]


def make(n=3, hands=None, exploits=False, active=0, **rules):
    """손패를 직접 지정한 게임. hands[i]는 플레이어 i의 바이러스 목록."""
    g = Game(n, Rules(exploits_enabled=exploits, **rules), random.Random(1))
    if hands is not None:
        for p, viruses in zip(g.players, hands):
            p.hand = cards(*viruses)
    g.active, g.phase, g.turn = active, Phase.PLAY, 1
    return g


def give_exploit(g, pid, kind):
    g.players[pid].exploit = ExploitCard(next(_ids), kind)


class DealTest(unittest.TestCase):
    def test_all_64_cards_dealt_evenly(self):
        for n in range(2, 7):
            g = Game(n, rng=random.Random(n))
            sizes = [len(p.hand) for p in g.players]
            self.assertEqual(sum(sizes), 64)
            self.assertLessEqual(max(sizes) - min(sizes), 1)
            self.assertEqual(g.phase, Phase.PLAY)
            self.assertEqual(g.turn, 1)

    def test_firewall_excluded_in_two_player_game(self):
        g = Game(2, rng=random.Random(0))
        self.assertNotIn(Exploit.FIREWALL, {c.kind for c in g.exploit_deck})
        self.assertNotIn(Exploit.FIREWALL, g.exploit_kinds + g.banned_exploits)
        g = Game(3, Rules(exploit_bans=(0, 0)), rng=random.Random(0))
        self.assertIn(Exploit.FIREWALL, {c.kind for c in g.exploit_deck})


class RotationTest(unittest.TestCase):
    def test_one_or_two_kinds_banned_and_deck_matches(self):
        for seed in range(50):
            n = 2 + seed % 5
            g = Game(n, rng=random.Random(seed))
            self.assertIn(len(g.banned_exploits), (1, 2))
            self.assertFalse(set(g.banned_exploits) & set(g.exploit_kinds))
            self.assertEqual({c.kind for c in g.exploit_deck}, set(g.exploit_kinds))
            self.assertEqual(len(g.exploit_kinds) + len(g.banned_exploits), len(Exploit) - (n == 2))

    def test_rotation_announced_at_start_and_in_view(self):
        g = Game(4, rng=random.Random(3))
        first = g.initial_events[0]
        self.assertEqual(first.kind, "EXPLOIT_ROTATION")
        self.assertEqual(first.data["kinds"], [k.value for k in g.exploit_kinds])
        self.assertEqual(first.data["banned"], [k.value for k in g.banned_exploits])
        v = g.view(1)
        self.assertEqual(v["exploit_kinds"], first.data["kinds"])
        self.assertEqual(v["banned_exploits"], first.data["banned"])

    def test_no_rotation_when_exploits_off(self):
        g = Game(4, Rules(exploits_enabled=False), random.Random(3))
        self.assertEqual((g.exploit_kinds, g.banned_exploits, g.exploit_deck), ([], [], []))
        self.assertNotIn("EXPLOIT_ROTATION", [e.kind for e in g.initial_events])


class CoreRuleTest(unittest.TestCase):
    def test_trust_correct_sender_eats_and_takes_turn(self):
        g = make(hands=[[V.WANNACRY, V.CIH], [V.CIH], [V.CIH]])
        card = g.players[0].hand[0]
        g.play(0, card.id, 1, V.WANNACRY)
        self.assertEqual(g.phase, Phase.RESPOND)
        g.declare(1, says_true=True)
        self.assertEqual(g.players[0].quarantine, [card])
        self.assertEqual(g.active, 0)
        self.assertEqual(g.phase, Phase.PLAY)

    def test_doubt_wrong_receiver_eats_and_takes_turn(self):
        g = make(hands=[[V.CIH, V.CIH], [V.CIH], [V.CIH]])
        card = g.players[0].hand[0]
        g.play(0, card.id, 1, V.CIH)
        g.declare(1, says_true=False)
        self.assertEqual(g.players[1].quarantine, [card])
        self.assertEqual(g.active, 1)

    def test_lie_caught_sender_eats(self):
        g = make(hands=[[V.CIH, V.CIH], [V.CIH], [V.CIH]])
        g.play(0, g.players[0].hand[0].id, 1, V.MEMZ)
        g.declare(1, says_true=False)
        self.assertEqual(len(g.players[0].quarantine), 1)
        self.assertEqual(g.active, 0)

    def test_pass_peeks_and_excludes_seen_players(self):
        g = make(hands=[[V.CIH, V.CIH], [V.CIH], [V.CIH]])
        g.play(0, g.players[0].hand[0].id, 1, V.MEMZ)
        self.assertEqual(g.pass_targets(), [2])
        events = g.peek(1)
        peek = next(e for e in events if e.kind == "CARD_PEEKED")
        self.assertTrue(peek.visible(1))
        self.assertFalse(peek.visible(0))
        self.assertFalse(peek.visible(2))
        with self.assertRaises(IllegalAction):
            g.pass_card(1, 0, V.CIH)  # 원래 낸 사람은 이미 봤음
        g.pass_card(1, 2, V.CIH)
        # 모두 봤으므로 더 넘길 수 없음 → 선언해야 함
        self.assertEqual(g.pass_targets(), [])
        with self.assertRaises(IllegalAction):
            g.peek(2)
        g.declare(2, says_true=True)  # 진짜 CIH → 마지막 주장자(1)가 먹음
        self.assertEqual(len(g.players[1].quarantine), 1)
        self.assertEqual(g.active, 1)

    def test_peek_commits_to_pass(self):
        g = make(hands=[[V.CIH, V.CIH], [V.CIH], [V.CIH]])
        g.play(0, g.players[0].hand[0].id, 1, V.MEMZ)
        with self.assertRaises(IllegalAction):
            g.pass_card(1, 2, V.CIH)  # 확인 없이 넘기기 불가
        g.peek(1)
        self.assertIsNotNone(g.view(1)["transfer"]["card"])  # 확인 후에는 받은 사람에게 보임
        self.assertIsNone(g.view(2)["transfer"]["card"])
        with self.assertRaises(IllegalAction):
            g.declare(1, True)  # 본 카드로 판정 불가
        with self.assertRaises(IllegalAction):
            g.peek(1)
        g.pass_card(1, 2, V.MEMZ)
        self.assertEqual((g.transfer.sender, g.transfer.receiver), (1, 2))

    def test_cannot_peek_in_two_player_game(self):
        g = make(n=2, hands=[[V.CIH, V.CIH], [V.CIH]])
        g.play(0, g.players[0].hand[0].id, 1, V.MEMZ)
        with self.assertRaises(IllegalAction):
            g.peek(1)

    def test_view_hides_card_in_transit_from_unseen(self):
        g = make(hands=[[V.CIH, V.CIH], [V.CIH], [V.CIH]])
        g.play(0, g.players[0].hand[0].id, 1, V.MEMZ)
        self.assertIsNotNone(g.view(0)["transfer"]["card"])
        self.assertIsNone(g.view(1)["transfer"]["card"])
        self.assertEqual(g.view(1)["pass_targets"], [2])

    def test_wrong_player_actions_rejected(self):
        g = make(hands=[[V.CIH, V.CIH], [V.CIH], [V.CIH]])
        with self.assertRaises(IllegalAction):
            g.play(1, g.players[1].hand[0].id, 0, V.CIH)
        with self.assertRaises(IllegalAction):
            g.play(0, g.players[0].hand[0].id, 0, V.CIH)  # 자기 자신
        g.play(0, g.players[0].hand[0].id, 1, V.CIH)
        with self.assertRaises(IllegalAction):
            g.declare(2, True)


class LossTest(unittest.TestCase):
    def test_four_same_virus(self):
        g = make(hands=[[V.CIH, V.CIH], [V.MEMZ], [V.MEMZ]])
        g.players[1].quarantine = cards(V.CIH, V.CIH, V.CIH)
        g.play(0, g.players[0].hand[0].id, 1, V.CIH)
        g.declare(1, says_true=False)
        self.assertEqual((g.phase, g.loser, g.loss_reason), (Phase.GAME_OVER, 1, "SAME_VIRUS"))
        with self.assertRaises(IllegalAction):
            g.play(0, g.players[0].hand[0].id, 1, V.CIH)

    def test_highlander(self):
        g = make(hands=[[V.NO_ESCAPE, V.CIH], [V.MEMZ], [V.MEMZ]])
        g.players[1].quarantine = cards(*[v for v in Virus if v is not V.NO_ESCAPE])
        g.play(0, g.players[0].hand[0].id, 1, V.NO_ESCAPE)
        g.declare(1, says_true=False)
        self.assertEqual((g.loser, g.loss_reason), (1, "HIGHLANDER"))

    def test_no_cards_at_turn_start(self):
        g = make(hands=[[V.CIH], [V.MEMZ], [V.MEMZ]])
        g.play(0, g.players[0].hand[0].id, 1, V.MEMZ)
        g.declare(1, says_true=False)  # 거짓말 적발 → 0이 먹고 턴을 받지만 손패 0장
        self.assertEqual((g.loser, g.loss_reason), (0, "NO_CARDS"))


class ExploitTest(unittest.TestCase):
    def test_draw_every_two_quarantined_cards(self):
        g = make(hands=[[V.CIH] * 4, [V.MEMZ] * 2, [V.MEMZ]], exploits=True, exploit_draw_every=2)
        g.play(0, g.players[0].hand[0].id, 1, V.MEMZ)
        g.declare(1, says_true=False)
        self.assertIsNone(g.players[0].exploit)
        g.play(0, g.players[0].hand[0].id, 1, V.MEMZ)
        g.declare(1, says_true=False)
        self.assertIsNotNone(g.players[0].exploit)

    def test_hold_limit_one_choose_which_to_keep(self):
        g = make(hands=[[V.CIH] * 3, [V.MEMZ], [V.MEMZ]], exploits=True, exploit_draw_every=1)
        give_exploit(g, 0, Exploit.CAPTCHA)
        old = g.players[0].exploit
        g.play(0, g.players[0].hand[0].id, 1, V.MEMZ)
        g.declare(1, says_true=False)
        self.assertEqual(g.phase, Phase.CHOOSE_EXPLOIT)
        new = g.pending_exploit[1]
        self.assertEqual(len(g.view(0)["pending_exploit"]), 2)
        with self.assertRaises(IllegalAction):
            g.choose_exploit(1, new.id)
        g.choose_exploit(0, new.id)
        self.assertEqual(g.players[0].exploit, new)
        self.assertIn(old, g.exploit_discard)
        self.assertEqual((g.phase, g.active), (Phase.PLAY, 0))

    def test_own_turn_only_and_once_per_turn(self):
        g = make(hands=[[V.CIH] * 2, [V.MEMZ], [V.MEMZ]], exploits=True)
        give_exploit(g, 1, Exploit.CAPTCHA)
        with self.assertRaises(IllegalAction):
            g.use_exploit(1)
        give_exploit(g, 0, Exploit.CAPTCHA)
        g.use_exploit(0)
        self.assertIsNone(g.players[0].exploit)
        give_exploit(g, 0, Exploit.CAPTCHA)
        with self.assertRaises(IllegalAction):
            g.use_exploit(0)

    def test_force_quit_ends_turn_and_hands_over(self):
        g = make(hands=[[V.CIH] * 2, [V.MEMZ], [V.MEMZ]], exploits=True)
        give_exploit(g, 0, Exploit.FORCE_QUIT)
        with self.assertRaises(IllegalAction):
            g.use_exploit(0, target=0)
        self.assertIsNotNone(g.players[0].exploit)  # 검증 실패 시 소모되지 않음
        g.use_exploit(0, target=2)
        self.assertEqual((g.active, g.turn, len(g.players[0].hand)), (2, 2, 2))

    def test_captcha_blocks_pass(self):
        g = make(hands=[[V.CIH] * 2, [V.MEMZ], [V.MEMZ]], exploits=True)
        give_exploit(g, 0, Exploit.CAPTCHA)
        g.use_exploit(0)
        g.play(0, g.players[0].hand[0].id, 1, V.CIH)
        self.assertEqual(g.pass_targets(), [])
        with self.assertRaises(IllegalAction):
            g.peek(1)
        g.declare(1, True)

    def test_firewall_reveals_and_returns_card(self):
        g = make(hands=[[V.CIH] * 2, [V.MEMZ] * 2, [V.MEMZ] * 2], exploits=True, active=2)
        give_exploit(g, 2, Exploit.FIREWALL)
        g.use_exploit(2)
        self.assertTrue(g.view(0)["players"][2]["firewall"])  # 설치 사실은 공개
        g.play(2, g.players[2].hand[0].id, 0, V.MEMZ)
        g.declare(0, says_true=False)  # 0이 틀림 → 0이 먹고 0의 턴
        card = g.players[0].hand[0]
        events = g.play(0, card.id, 2, V.WANNACRY)
        trig = next(e for e in events if e.kind == "FIREWALL_TRIGGERED")
        self.assertIsNone(trig.visible_to)  # 전원 공개
        self.assertIn(card, g.players[0].hand)
        self.assertEqual((g.active, g.phase), (0, Phase.PLAY))
        self.assertIsNone(g.players[2].firewall_until)  # 1회 발동 후 소멸

    def test_firewall_on_pass_gives_turn_to_passer(self):
        g = make(hands=[[V.CIH] * 2, [V.MEMZ] * 2, [V.MEMZ] * 2], exploits=True)
        g.players[2].firewall_until = 10
        card = g.players[0].hand[0]
        g.play(0, card.id, 1, V.CIH)
        g.peek(1)
        g.pass_card(1, 2, V.CIH)
        self.assertIn(card, g.players[1].hand)
        self.assertEqual((g.active, g.phase), (1, Phase.PLAY))

    def test_firewall_expires_after_three_turns(self):
        g = make(hands=[[V.CIH] * 2, [V.MEMZ] * 2, [V.MEMZ] * 2], exploits=True)
        give_exploit(g, 0, Exploit.FIREWALL)
        g.use_exploit(0)  # 1턴에 설치
        self.assertEqual(g.view(1)["players"][0]["firewall_turns"], 3)
        for left in (3, 2, 1):  # 2, 3, 4턴
            g._start_turn(1)
            self.assertIsNotNone(g.players[0].firewall_until)
            self.assertEqual(g.view(1)["players"][0]["firewall_turns"], left)
        g._start_turn(1)  # 5턴
        self.assertIsNone(g.players[0].firewall_until)
        self.assertEqual(g.view(1)["players"][0]["firewall_turns"], 0)

    def test_hotfix_moves_quarantine_card(self):
        g = make(hands=[[V.CIH] * 2, [V.MEMZ], [V.MEMZ]], exploits=True)
        moved = cards(V.CIH)[0]
        g.players[0].quarantine = [moved]
        give_exploit(g, 0, Exploit.HOTFIX)
        g.use_exploit(0, target=1, card_id=moved.id)
        self.assertEqual((g.players[0].quarantine, g.players[1].quarantine), ([], [moved]))
        self.assertEqual(g.phase, Phase.PLAY)

    def test_hotfix_can_knock_out_target(self):
        g = make(hands=[[V.CIH] * 2, [V.MEMZ], [V.MEMZ]], exploits=True)
        g.players[0].quarantine = cards(V.CIH)
        g.players[1].quarantine = cards(V.CIH, V.CIH, V.CIH)
        give_exploit(g, 0, Exploit.HOTFIX)
        g.use_exploit(0, target=1, card_id=g.players[0].quarantine[0].id)
        self.assertEqual((g.loser, g.loss_reason), (1, "SAME_VIRUS"))

    def test_system_restore_returns_card_to_hand(self):
        g = make(hands=[[V.CIH] * 2, [V.MEMZ], [V.MEMZ]], exploits=True)
        q = cards(V.WANNACRY)[0]
        g.players[0].quarantine = [q]
        give_exploit(g, 0, Exploit.SYSTEM_RESTORE)
        g.use_exploit(0)
        self.assertEqual(g.players[0].quarantine, [])
        self.assertIn(q, g.players[0].hand)

    def test_p2p_share_keeps_counts_and_cards(self):
        g = Game(4, Rules(), random.Random(3))
        g.phase = Phase.PLAY
        before_sizes = [len(p.hand) for p in g.players]
        before_cards = sorted(c.id for p in g.players for c in p.hand)
        give_exploit(g, g.active, Exploit.P2P_SHARE)
        g.use_exploit(g.active)
        self.assertEqual([len(p.hand) for p in g.players], before_sizes)
        self.assertEqual(sorted(c.id for p in g.players for c in p.hand), before_cards)

    def test_surrender_ends_game_immediately_even_off_turn(self):
        g = make(hands=[[V.CIH] * 2, [V.MEMZ] * 2, [V.BEN_DROWNED] * 2], exploits=False)
        events = g.surrender(2)  # 0번 차례여도 2번이 즉시 항복 가능
        self.assertEqual((g.phase, g.loser, g.loss_reason), (Phase.GAME_OVER, 2, "SURRENDER"))
        self.assertEqual([(e.kind, e.data) for e in events], [("GAME_OVER", {"loser": 2, "reason": "SURRENDER"})])
        with self.assertRaises(IllegalAction):
            g.surrender(1)


class BotTest(unittest.TestCase):
    """서버 봇(나간 자리·시간 초과 대리)이 익스플로잇을 포함해 합법 행동만 하고 판을 끝내는지."""

    def test_bot_only_legal_actions_and_uses_exploits(self):
        used = set()
        for seed in range(80):
            rng = random.Random(seed)
            g = Game(rng.randint(2, 6), Rules(exploit_draw_every=1), random.Random(seed))
            for _ in range(5000):
                if g.phase is Phase.GAME_OVER:
                    break
                pid = g.pending_exploit[0] if g.phase is Phase.CHOOSE_EXPLOIT else (
                    g.transfer.receiver if g.phase is Phase.RESPOND else g.active)
                msg = bot.decide(g.view(pid), rng)
                kind = msg.pop("type")
                if kind == "use_exploit":
                    used.add(g.players[pid].exploit.kind)
                    g.use_exploit(pid, **msg)
                elif kind == "pass":
                    g.pass_card(pid, msg["target"], Virus(msg["claim"]))
                elif kind == "play":
                    g.play(pid, msg["card_id"], msg["target"], Virus(msg["claim"]))
                else:
                    getattr(g, kind)(pid, **msg)
            self.assertEqual(g.phase, Phase.GAME_OVER, f"seed {seed}")
        self.assertEqual(used, set(Exploit))


class RandomPlaythroughTest(unittest.TestCase):
    """무작위 합법 액션으로 끝까지 진행 — 게임이 끝나고 기본 카드 64장이 보존되는지."""

    def test_games_terminate_and_conserve_cards(self):
        for seed in range(200):
            rng = random.Random(seed)
            g = Game(rng.randint(2, 6), Rules(exploit_draw_every=rng.choice([1, 2])), random.Random(seed))
            for _ in range(5000):
                if g.phase is Phase.GAME_OVER:
                    break
                self._step(g, rng)
                self._assert_conserved(g)
            self.assertEqual(g.phase, Phase.GAME_OVER, f"seed {seed}")

    def _assert_conserved(self, g):
        ids = [c.id for p in g.players for c in p.hand + p.quarantine]
        if g.transfer:
            ids.append(g.transfer.card.id)
        self.assertEqual(sorted(ids), list(range(64)))

    def _step(self, g, rng):
        if g.phase is Phase.CHOOSE_EXPLOIT:
            pid, new = g.pending_exploit
            g.choose_exploit(pid, rng.choice([g.players[pid].exploit.id, new.id]))
        elif g.phase is Phase.RESPOND:
            receiver = g.transfer.receiver
            targets = g.pass_targets()
            if g.transfer.peeked:
                g.pass_card(receiver, rng.choice(targets), rng.choice(list(Virus)))
            elif targets and rng.random() < 0.3:
                g.peek(receiver)
            else:
                g.declare(receiver, rng.random() < 0.5)
        else:
            pid = g.active
            me = g.players[pid]
            others = [p.id for p in g.players if p.id != pid]
            if me.exploit and not g.exploit_used and rng.random() < 0.5:
                try:
                    g.use_exploit(pid, target=rng.choice(others),
                                  card_id=rng.choice(me.quarantine).id if me.quarantine else None)
                    return
                except IllegalAction:
                    pass
            g.play(pid, rng.choice(me.hand).id, rng.choice(others), rng.choice(list(Virus)))


if __name__ == "__main__":
    unittest.main()
