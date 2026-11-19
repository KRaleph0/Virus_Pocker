"""블록 2: 6인 고정 NPC 행동 엔진(npc_bot), 대국 상태 추적, 프롬프트·대사·5대 실행 경로 통합 테스트."""
from __future__ import annotations

import base64
from pathlib import Path
import random
import tempfile
import unittest

from virus_poker.ai.credentials import JsonFileCredentialStore
from virus_poker.ai.hooks import AiLobbyHooks
from virus_poker.ai.npc import NPC_IDS, render_npc_emote
from virus_poker.ai.npc_bot import NpcGameState, decide, init_npc_game_state
from virus_poker.ai.prompt import build_prompt
from virus_poker.ai.prompt_compact import build_compact_prompt
from virus_poker.ai.providers.base import DiscoveredModel
from virus_poker.ai.providers.fake import FakeProvider
from virus_poker.ai.runner import compute_thinking_hint
from virus_poker.ai.seat import AiSeatStatus
from virus_poker.cards import Card, Exploit, ExploitCard, Virus
from virus_poker.game import Event, Game, Phase, Rules
from virus_poker.lobby import Lobby


class FakeLobbyClock:
    def __init__(self, initial: float = 100.0) -> None:
        self.now = initial

    def __call__(self) -> float:
        return self.now

    def advance(self, seconds: float) -> None:
        self.now += seconds


class TestAiNpcBotAndIntegration(unittest.TestCase):
    def setUp(self) -> None:
        self.rng = random.Random(20261110)

    def test_cipher_focus_target_preference_and_exceptions(self) -> None:
        """사이퍼(집착형): 약 75%로 focus_target을 우선 공격하되, 방화벽 활성·타 상대 확정 킬각 시 유예 검증."""
        game = Game(num_players=4, rules=Rules(exploits_enabled=False), rng=random.Random(11))
        you = game.active
        others = [i for i in range(4) if i != you]
        focus = others[0]
        state = NpcGameState(npc_id="cipher", seat=you, focus_target=focus)
        view = game.view(you)

        # 1) 일반 상황: 약 75% 확률로 focus_target 공격
        hits = sum(
            1
            for _ in range(200)
            if decide(view, self.rng, npc_id="cipher", state=state)["target"] == focus
        )
        self.assertGreater(hits, 120)
        self.assertLess(hits, 185)

        # 2) 예외 1: focus_target에게 방화벽이 켜져 있으면 공격하지 않음
        game.players[focus].firewall_until = game.turn + 2
        fw_view = game.view(you)
        for _ in range(40):
            act = decide(fw_view, self.rng, npc_id="cipher", state=state)
            self.assertNotEqual(act["target"], focus)
        game.players[focus].firewall_until = None

        # 3) 예외 2: 다른 상대에게 확정 킬각(격리소 3장 누적)이 열렸고 focus_target은 안전할 때 유예
        kill_target = others[1]
        game.players[kill_target].quarantine = [
            Card(900 + i, Virus.MEMZ) for i in range(3)
        ]
        game.players[you].hand = [Card(990, Virus.MEMZ)]
        kill_view = game.view(you)
        for _ in range(30):
            act = decide(kill_view, self.rng, npc_id="cipher", state=state)
            self.assertEqual(act["target"], kill_target)

    def test_raven_deterministic_revenge_updates_and_preference(self) -> None:
        """레이븐(복수귀): CARD_REVEALED 맞상대 및 HOTFIX_MOVED 발신자 원한 귀속과 공격 선호 검증."""
        state = init_npc_game_state("raven", seat=1, num_players=4, rng=self.rng)
        self.assertIsNone(state.revenge_target)

        # 1) CARD_REVEALED (레이븐이 수신자로서 판정에 실패해 카드를 먹은 경우 -> 발신자 2번에게 원한)
        state.on_events(
            [
                Event("CARD_GIVEN", {"sender": 2, "receiver": 1, "claim": "MEMZ", "can_pass": True}),
                Event("CARD_REVEALED", {"player": 1, "claim": "MEMZ", "says_true": True, "correct": False}),
            ]
        )
        self.assertEqual(state.revenge_target, 2)

        # 2) CARD_REVEALED (레이븐이 발신자로서 상대 3번에게 간파당해 카드를 먹은 경우 -> 수신자 3번으로 갱신)
        state.on_events(
            [
                Event("CARD_GIVEN", {"sender": 1, "receiver": 3, "claim": "CIH", "can_pass": True}),
                Event("CARD_REVEALED", {"player": 3, "claim": "CIH", "says_true": False, "correct": True}),
            ]
        )
        self.assertEqual(state.revenge_target, 3)

        # 3) 다른 사람이 먹은 판정 사건에서는 기존 원한 대상(3번) 유지
        state.on_events(
            [
                Event("CARD_GIVEN", {"sender": 0, "receiver": 2, "claim": "CIH", "can_pass": True}),
                Event("CARD_REVEALED", {"player": 2, "claim": "CIH", "says_true": False, "correct": False}),
            ]
        )
        self.assertEqual(state.revenge_target, 3)

        # 4) HOTFIX_MOVED (0번이 레이븐에게 격리소 카드를 넘긴 경우 -> 발신자 0번으로 즉시 갱신)
        state.on_events(
            [
                Event("HOTFIX_MOVED", {"sender": 0, "receiver": 1, "card": {"id": 5, "virus": "MEMZ"}}),
            ]
        )
        self.assertEqual(state.revenge_target, 0)

        # 5) 원한 대상(0번)을 약 75% 확률로 우선 공격
        game = Game(num_players=4, rules=Rules(exploits_enabled=False), rng=random.Random(19))
        game.active = 1
        view = game.view(1)
        hits = sum(
            1
            for _ in range(200)
            if decide(view, self.rng, npc_id="raven", state=state)["target"] == 0
        )
        self.assertGreater(hits, 120)

    def test_luke_and_byte_claim_preferences_and_exposed_lie_avoidance(self) -> None:
        """루크(원칙주의자 ~80% 진실)와 바이트(허풍쟁이 ~80% 거짓 및 노출된 거짓말 회피) 검증."""
        game = Game(num_players=3, rules=Rules(exploits_enabled=False), rng=random.Random(23))
        you = game.active
        view = game.view(you)
        hand_by_id = {c["id"]: c["virus"] for c in view["hand"]}

        luke_truths = 0
        byte_bluffs = 0
        for _ in range(200):
            l_act = decide(view, self.rng, npc_id="luke")
            if l_act["claim"] == hand_by_id[l_act["card_id"]]:
                luke_truths += 1
            b_act = decide(view, self.rng, npc_id="byte")
            if b_act["claim"] != hand_by_id[b_act["card_id"]]:
                byte_bluffs += 1

        self.assertGreater(luke_truths, 130)
        self.assertGreater(byte_bluffs, 130)

        # 바이트 예외: 특정 바이러스(WANNACRY) 8장이 모두 공개된 상태에서는 절대 WANNACRY로 거짓말하지 않음
        game.players[(you + 1) % 3].quarantine = [Card(800 + i, Virus.WANNACRY) for i in range(8)]
        exposed_view = game.view(you)
        for _ in range(50):
            b_act = decide(exposed_view, self.rng, npc_id="byte")
            actual = hand_by_id[b_act["card_id"]]
            if actual != Virus.WANNACRY.value:
                self.assertNotEqual(b_act["claim"], Virus.WANNACRY.value)

    def test_jet_declare_preference_and_high_risk_peek_exception(self) -> None:
        """제트(판정광): 다인전 RESPOND에서 약 85% 직접 판정(declare), 오판 시 즉시 패배 위기면 peek 예외 검증."""
        game = Game(num_players=4, rules=Rules(exploits_enabled=False), rng=random.Random(31))
        sender = game.active
        jet_seat = (sender + 1) % 4
        card = game.players[sender].hand[0]
        game.play(sender, card.id, jet_seat, Virus.ILOVEYOU)

        resp_view = game.view(jet_seat)
        self.assertTrue(resp_view["pass_targets"])

        declares = sum(
            1
            for _ in range(200)
            if decide(resp_view, self.rng, npc_id="jet")["type"] == "declare"
        )
        self.assertGreater(declares, 145)

        # 예외: 주장된 ILOVEYOU가 이미 제트의 격리소에 3장 쌓여 있어 오판 시 즉시 패배하는 위기면 peek 선택
        game.players[jet_seat].quarantine = [Card(700 + i, Virus.ILOVEYOU) for i in range(3)]
        danger_view = game.view(jet_seat)
        for _ in range(20):
            act = decide(danger_view, self.rng, npc_id="jet")
            self.assertEqual(act["type"], "peek")

    def test_mocha_multiplayer_avoidance_and_duel_normal_play(self) -> None:
        """모카(편애꾼): 다인전에서는 약 80%로 최애 공격 회피, 2인전(1:1)에서는 정상 공격 및 대사 포함 검증."""
        # 1) 다인전(4인): favorite_target 회피
        game4 = Game(num_players=4, rules=Rules(exploits_enabled=False), rng=random.Random(41))
        you = game4.active
        others = [i for i in range(4) if i != you]
        fav = others[0]
        state4 = NpcGameState(npc_id="mocha", seat=you, favorite_target=fav)
        view4 = game4.view(you)

        avoided = sum(
            1
            for _ in range(200)
            if decide(view4, self.rng, npc_id="mocha", state=state4)["target"] != fav
        )
        self.assertGreater(avoided, 135)

        # 2) 2인전(1:1): 유일한 상대가 favorite_target이어도 정상 공격 및 대사 프리셋 부착
        game2 = Game(num_players=2, rules=Rules(exploits_enabled=False), rng=random.Random(43))
        you2 = game2.active
        opp2 = 1 - you2
        state2 = NpcGameState(npc_id="mocha", seat=you2, favorite_target=opp2)
        view2 = game2.view(you2)
        act2 = decide(view2, self.rng, npc_id="mocha", state=state2)
        self.assertEqual(act2["type"], "play")
        self.assertEqual(act2["target"], opp2)
        self.assertIn(act2["preset_id"], ("TAUNT", "CLAIM"))
        emote = render_npc_emote("mocha", act2["preset_id"], claim=act2["claim"], target_name="사이퍼")
        self.assertTrue(emote)

    def test_choose_exploit_and_non_leaking_emote_presets(self) -> None:
        """CHOOSE_EXPLOIT 선택 및 NPC 대사 프리셋이 실제 카드의 진위를 누출하지 않는지 검증."""
        game = Game(num_players=3, rules=Rules(exploits_enabled=True), rng=random.Random(53))
        you = game.active
        game.players[you].quarantine = [Card(600 + i, Virus.MEMZ) for i in range(3)]
        game.players[you].exploit = ExploitCard(id=10, kind=Exploit.P2P_SHARE)
        game.pending_exploit = (you, ExploitCard(id=11, kind=Exploit.SYSTEM_RESTORE))
        game.phase = Phase.CHOOSE_EXPLOIT

        view = game.view(you)
        choice = decide(view, self.rng, npc_id="luke")
        self.assertEqual(choice, {"type": "choose_exploit", "keep_id": 11})

        # 모든 6인 NPC가 PLAY에서 반환하는 preset_id는 CLAIM 또는 TAUNT뿐이며 CLAIM_TRUTH/CLAIM_LIE를 쓰지 않음
        game.phase = Phase.PLAY
        game.pending_exploit = None
        game.players[you].exploit = None
        play_view = game.view(you)
        for npc_id in NPC_IDS:
            for _ in range(20):
                act = decide(play_view, self.rng, npc_id=npc_id)
                self.assertIn(act.get("preset_id"), ("CLAIM", "TAUNT"))

    def test_prompts_inject_npc_guideline_and_dynamic_targets(self) -> None:
        """build_prompt 및 build_compact_prompt에 6인 NPC 지침과 타깃 상태가 주입되는지 검증."""
        game = Game(num_players=3, rules=Rules(exploits_enabled=False), rng=random.Random(61))
        you = game.active
        target = (you + 1) % 3
        view = game.view(you)
        names = ["사이퍼", "레이븐", "모카"]

        cipher_state = NpcGameState(npc_id="cipher", seat=you, focus_target=target)
        full_p = build_prompt(view, seat_names=names, npc_id="cipher", npc_state=cipher_state)
        compact_p = build_compact_prompt(view, seat_names=names, npc_id="cipher", npc_state=cipher_state)

        self.assertIn("사이퍼", full_p.system)
        self.assertIn("focus_target", full_p.system)
        self.assertIn(f"{target}번 ({names[target]})", full_p.system)
        self.assertNotIn("CLAIM_TRUTH", full_p.user)
        self.assertIn("CLAIM", full_p.user)

        self.assertIn("사이퍼(집착형)", compact_p.system)
        self.assertIn('"focus_target":' + str(target), compact_p.user)
        self.assertNotIn("CLAIM_TRUTH", compact_p.user)

    def test_owner_leave_and_auto_play_preserve_npc_bot_and_emotes(self) -> None:
        """소유자 방 이탈 및 타임아웃 대리 진행 시 외부 API 호출 없이 npc_bot·원한 상태·NPC 대사가 유지되는지 검증."""
        with tempfile.TemporaryDirectory() as tmp:
            clock = FakeLobbyClock(100.0)
            master_key = b"M" * 32
            device_key_bytes = b"D" * 32
            device_key = base64.b64encode(device_key_bytes).decode("ascii")
            store = JsonFileCredentialStore(master_key=master_key, path=Path(tmp) / "wallets.json")
            wallet = store.open_wallet(device_key=device_key_bytes)
            cred = store.add(
                wallet=wallet,
                alias="키",
                provider="gemini",
                secret="AIzaSyDummyKeyForNpcBotTest12345",
                public_meta={"hint": "…2345"},
                models=["gemini/gemini-4-hydrogen"],
            )
            store.set_default_connection(wallet, cred.id, "gemini/gemini-4-hydrogen")
            provider = FakeProvider()
            hooks = AiLobbyHooks(
                credential_store=store,
                provider_for=lambda _k: provider,
            )
            lobby = Lobby(rng=random.Random(77), clock=clock, hooks=hooks)
            hooks.build_runner(clock=clock)

            s_host, _ = lobby.hello("방장")
            s_owner, _ = lobby.hello("소유자")
            lobby.handle(s_owner, {"type": "ai_wallet_open", "device_key": device_key, "wallet_id": wallet.wallet_id})

            lobby.handle(s_host, {"type": "create_room", "name": "NPC통합방"})
            room_code = lobby.sessions[s_host].room
            lobby.handle(s_owner, {"type": "join_room", "code": room_code})
            lobby.handle(s_owner, {"type": "add_ai_seat", "npc_id": "raven"})
            lobby.handle(s_owner, {"type": "add_ai_seat", "npc_id": "cipher"})

            lobby.handle(s_host, {"type": "start_game"})
            room = lobby.rooms[room_code]

            raven_seat = room.seat_names.index("레이븐")
            cipher_seat = room.seat_names.index("사이퍼")

            # 초기 NPC 대국 상태 확인
            raven_state = hooks.get_npc_state(room_code, raven_seat)
            cipher_state = hooks.get_npc_state(room_code, cipher_seat)
            self.assertIsNotNone(raven_state)
            self.assertIsNotNone(cipher_state)
            self.assertIsNone(raven_state.revenge_target)
            self.assertIn(cipher_state.focus_target, [i for i in range(4) if i != cipher_seat])

            # 소유자가 게임 도중 방을 나감 -> 레이븐·사이퍼 좌석이 room.bots로 전환되고 외부 LLM 호출 중단
            lobby.handle(s_owner, {"type": "leave_room"})
            self.assertIn(raven_seat, room.bots)
            self.assertIn(cipher_seat, room.bots)

            # 말풍선 힌트에 시스템 문구("규칙 봇이 대신 판단하는 중…")가 없는지 확인
            fb_hint = compute_thinking_hint(room.game.view(raven_seat), AiSeatStatus.FALLBACK)
            self.assertNotIn("규칙 봇", fb_hint["hint_text"])

            # 레이븐 차례로 만들고 tick()으로 대리 진행 실행 -> TALK 이벤트(레이븐 고유 대사) 발생 및 API 미호출 확인
            room.game.active = raven_seat
            room.game.phase = Phase.PLAY
            room.acted_at = clock.now
            clock.advance(2.0)
            out = lobby.tick()

            self.assertEqual(len(provider.complete_calls), 0)
            talk_events = [
                msg["data"]
                for sid, msg in out
                if sid == s_host and msg.get("type") == "game_event" and msg.get("kind") == "TALK"
            ]
            self.assertEqual(len(talk_events), 1)
            self.assertEqual(talk_events[0]["player"], raven_seat)
            self.assertTrue(talk_events[0]["text"])

            # 이제 수신자가 판정(declare)하여 레이븐이 카드를 먹게 만들면 레이븐의 revenge_target이 수신자로 즉시 갱신됨
            t = room.game.transfer
            self.assertIsNotNone(t)
            receiver = t.receiver
            truth_match = t.card.virus == t.claim
            lobby._act(room, receiver, {"type": "declare", "says_true": truth_match})
            self.assertEqual(raven_state.revenge_target, receiver)


if __name__ == "__main__":
    unittest.main()
