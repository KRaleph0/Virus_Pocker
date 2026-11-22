"""연결 확인 계약과 NPC 예외 판단의 회귀 검증. 외부 공급자는 호출하지 않는다."""
import random
import unittest

from tests.test_ai_lobby import AiLobbyTestBase, last
from virus_poker.ai.npc_bot import NpcGameState, decide, _unseen_counts
from virus_poker.ai.providers.discovery import recommend_quick_setup
from virus_poker.cards import Card, Virus, ExploitCard, Exploit
from virus_poker.game import Game, Rules


class TestRoomConnectionContract(AiLobbyTestBase):
    def test_supported_default_private_ack_same_model_different_key_and_rejection(self):
        host, _, first = self.connect_with_wallet("방장", self.DEVICE_KEY_A, self.SECRET_OPENAI)
        guest, _, _ = self.connect_with_wallet("손님", self.DEVICE_KEY_B)
        wallet = self.hooks._session_wallets[host]
        default = {"credential_id": first, "model_key": "openai/gpt-6-luna"}
        self.assertEqual(self.store.get_default_connection(wallet), default)
        second = self.store.add(wallet=wallet, alias="두 번째 테스트 키", provider="openai",
                                secret="sk-test-fake", public_meta={"hint": "…fake"},
                                models=["openai/gpt-6-luna"])
        code = last(self.handle(host, {"type": "create_room"}), host, "room")["code"]
        self.handle(guest, {"type": "join_room", "code": code})
        self.handle(host, {"type": "add_ai_seat", "npc_id": "cipher"})
        out = self.handle(host, {"type": "set_room_ai_connection", "credential_id": second.id,
                                 "model_key": "openai/gpt-6-luna"})
        ack = last(out, host, "ai_room_connection")
        self.assertEqual(ack["connection"]["credential_id"], second.id)
        self.assertEqual(ack["request"], "set_room_ai_connection")
        self.assertEqual(self.store.get_default_connection(wallet), default)
        self.assertFalse(any(sid == guest and msg["type"] == "ai_room_connection" for sid, msg in out))
        self.assertNotIn("credential_id", str(last(out, guest, "room")))
        again = self.handle(host, {"type": "get_room_ai_connection"})
        self.assertEqual(last(again, host, "ai_room_connection")["connection"], ack["connection"])
        rejected = self.handle(host, {"type": "set_room_ai_connection", "credential_id": first,
                                      "model_key": "openai/gpt-6-astra"})
        self.assertTrue(last(rejected, host, "error"))
        self.assertEqual(last(self.handle(host, {"type": "get_room_ai_connection"}), host,
                              "ai_room_connection")["connection"], ack["connection"])
        self.handle(host, {"type": "remove_credential", "credential_id": second.id})
        self.assertIsNone(last(self.handle(host, {"type": "get_room_ai_connection"}), host,
                               "ai_room_connection")["connection"])
        self.assertTrue(last(self.handle(host, {"type": "add_ai_seat", "npc_id": "raven"}), host, "error"))
        self.assertEqual(self.store.get_default_connection(wallet), default)

    def test_invalid_default_does_not_silently_switch_to_new_paid_key(self):
        host, _, first = self.connect_with_wallet("방장", self.DEVICE_KEY_A, self.SECRET_OPENAI)
        wallet = self.hooks._session_wallets[host]
        self.store.set_default_connection(wallet, first, "openai/gpt-6-astra")
        self.handle(host, {"type": "add_credential", "provider": "openai", "alias": "새 테스트 키",
                           "secret": self.SECRET_OPENAI})
        self.assertEqual(self.store.get_default_connection(wallet)["credential_id"], first)
        self.assertIsNone(self.hooks._valid_default_connection(wallet))

    def test_recommendations_follow_supported_order_and_empty_discovery_stays_empty(self):
        expected = {"openai": "openai/gpt-6-luna", "anthropic": "anthropic/claude-haiku-5-5",
                    "vertex": "vertex/gemini-4-hydrogen", "gemini": "gemini/gemini-4-hydrogen"}
        for provider, key in expected.items():
            self.assertEqual(recommend_quick_setup(provider)["recommended_model_key"], key)
            self.assertEqual(recommend_quick_setup(provider, [])["recommended_model_key"], "")


class TestNpcExceptionBoundaries(unittest.TestCase):
    def game(self):
        return Game(num_players=4, rules=Rules(exploits_enabled=False), rng=random.Random(7))

    def test_unrelated_quarantine_does_not_override_focus_or_revenge(self):
        for npc in ("cipher", "raven"):
            game = self.game()
            me = game.active
            other = [i for i in range(4) if i != me]
            game.players[me].hand = [Card(901, Virus.ILOVEYOU)]
            state = NpcGameState(npc, me, focus_target=other[0], revenge_target=other[0])
            before = [decide(game.view(me), random.Random(seed), npc, state)["target"] for seed in range(30)]
            game.players[other[1]].quarantine = [Card(800+i, Virus.MEMZ) for i in range(3)]
            after = [decide(game.view(me), random.Random(seed), npc, state)["target"] for seed in range(30)]
            self.assertEqual(before, after)

    def test_jet_keeps_declaring_for_unrelated_risk_and_seven_types_not_eighth(self):
        game = self.game()
        sender = game.active
        receiver = (sender + 1) % 4
        game.players[sender].hand = [Card(901, Virus.ILOVEYOU)]
        game.play(sender, 901, receiver, Virus.ILOVEYOU)
        for quarantine in ([Card(800+i, Virus.MEMZ) for i in range(3)],
                           [Card(810+i, v) for i, v in enumerate(list(Virus)[:7])]):
            game.players[receiver].quarantine = quarantine
            self.assertGreater(sum(decide(game.view(receiver), random.Random(i), "jet")["type"] == "declare"
                                   for i in range(100)), 70)
        game.players[receiver].quarantine = [Card(800+i, Virus.ILOVEYOU) for i in range(3)]
        self.assertEqual(decide(game.view(receiver), random.Random(1), "jet")["type"], "peek")

    def test_luke_does_not_force_lies_when_all_cards_are_dangerous(self):
        game = self.game()
        me = game.active
        game.players[me].hand = [Card(901, Virus.ILOVEYOU)]
        game.players[me].quarantine = [Card(800+i, Virus.ILOVEYOU) for i in range(3)]
        truthful = sum(decide(game.view(me), random.Random(i), "luke")["claim"] == "ILOVEYOU" for i in range(100))
        self.assertGreater(truthful, 65)
        game.players[me].hand.append(Card(902, Virus.MEMZ))
        for i in range(20):
            self.assertEqual(decide(game.view(me), random.Random(i), "luke")["card_id"], 902)

    def test_hotfix_winning_move_overrides_favorite_and_ignores_firewall(self):
        game = self.game()
        me = game.active
        others = [i for i in range(4) if i != me]
        game.players[me].exploit = ExploitCard(900, Exploit.HOTFIX)
        game.players[me].quarantine = [Card(800+i, Virus.MEMZ) for i in range(3)]
        game.players[others[0]].quarantine = [Card(810+i, Virus.MEMZ) for i in range(3)]
        game.players[others[0]].firewall_until = game.turn + 2
        state = NpcGameState("mocha", me, favorite_target=others[0])
        for i in range(20):
            self.assertEqual(decide(game.view(me), random.Random(i), "mocha", state)["target"], others[0])

    def test_peeked_card_count_is_added_to_own_hand(self):
        view = {"phase": "RESPOND", "players": [], "hand": [{"virus": "MEMZ"}] * 2,
                "transfer": {"card": {"virus": "MEMZ"}}}
        self.assertEqual(_unseen_counts(view)["MEMZ"], 5)

    def test_force_quit_keeps_focus_despite_firewall_and_unrelated_quarantine(self):
        game = self.game()
        me = game.active
        others = [i for i in range(4) if i != me]
        game.players[me].hand = [Card(901, Virus.ILOVEYOU)]
        game.players[me].exploit = ExploitCard(900, Exploit.FORCE_QUIT)
        state = NpcGameState("cipher", me, focus_target=others[0])
        before = [decide(game.view(me), random.Random(i), "cipher", state)["target"] for i in range(30)]
        game.players[others[0]].firewall_until = game.turn + 2
        game.players[others[1]].quarantine = [Card(810+i, Virus.MEMZ) for i in range(3)]
        after = [decide(game.view(me), random.Random(i), "cipher", state)["target"] for i in range(30)]
        self.assertEqual(before, after)

    def test_byte_private_hand_does_not_make_a_claim_publicly_impossible(self):
        game = self.game()
        sender = game.active
        receiver = (sender + 1) % 4
        game.players[sender].hand = [Card(901, Virus.ILOVEYOU)]
        game.players[receiver].hand = [Card(800+i, Virus.MEMZ) for i in range(8)]
        game.play(sender, 901, receiver, Virus.ILOVEYOU)
        game.peek(receiver)
        claims = {decide(game.view(receiver), random.Random(i), "byte")["claim"] for i in range(100)}
        self.assertIn("MEMZ", claims)


if __name__ == "__main__":
    unittest.main()
