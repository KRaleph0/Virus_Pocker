"""종료 결과의 판 식별·근거 출처·소유자 토큰 공개 경계를 검증한다."""
import json
from virus_poker.ai.runner import AiActionNotice
from virus_poker.lobby import _actor
from tests.test_ai_lobby import AiLobbyTestBase, last, msgs


class TestAiResults(AiLobbyTestBase):
    def start_match(self):
        owner, _, credential = self.connect_with_wallet("소유자")
        code = last(self.handle(owner, {"type": "create_room"}), owner, "room")["code"]
        self.handle(owner, {"type": "set_role", "role": "spectator"})
        observer, _ = self.lobby.hello("관전자")
        self.handle(observer, {"type": "join_room", "code": code})
        self.handle(observer, {"type": "set_role", "role": "spectator"})
        for _ in range(2):
            self.handle(owner, {"type": "add_ai_seat", "credential_id": credential,
                                "model_key": "gemini/gemini-4-hydrogen"})
        self.handle(owner, {"type": "start_game"})
        return owner, observer, self.lobby.rooms[code]

    def action(self, room):
        game = room.game
        seat = _actor(game)
        if game.pending_exploit is not None:
            msg = {"type": "choose_exploit", "keep_id": game.pending_exploit[1].id}
        elif game.transfer is None:
            card = game.players[seat].hand[0]
            from virus_poker.cards import Virus
            claim = next(v.value for v in Virus if v != card.virus)
            msg = {"type": "play", "card_id": card.id, "target": 1 - seat, "claim": claim}
        else:
            msg = {"type": "declare", "says_true": room.action_seq % 3 == 0}
        return seat, msg

    def test_finish_publishes_highlights_but_tokens_only_to_owner(self):
        owner, observer, room = self.start_match()
        final = []
        for _ in range(300):
            if room.game is None:
                break
            seat, action = self.action(room)
            final = self.lobby.submit_ai_action(room.seats[seat], room.action_seq, action,
                    AiActionNotice(ai_reason=f"좌석 {seat} 판단 근거", latency_ms=250))
            if room.game is not None:
                self.assertNotIn("highlight_reason", json.dumps(msgs(final, observer)))
        self.assertIsNone(room.game)
        result = last(final, observer, "room")["last_result"]
        usage = last(final, owner, "ai_usage")
        self.assertTrue(result["result_id"])
        self.assertEqual(result["result_id"], usage["result_id"])
        self.assertEqual(room.code, usage["room_code"])
        self.assertFalse(msgs(final, observer, "ai_usage"))
        for item in result["ai_stats"]:
            self.assertEqual("gemini", item["icon_key"])
            self.assertIn("highlight_reason", item)
            self.assertNotEqual("마지막 AI 판단", item["highlight_label"])
            self.assertIn(
                item["highlight_label"],
                {"상대를 속인 블러핑", "상대의 넘기기를 유도한 블러핑", "거짓말을 간파한 의심", "마지막 속마음"},
            )
            self.assertNotIn("input_tokens", item)
            self.assertNotIn("output_tokens", item)
            if item["highlight_label"] == "거짓말을 간파한 의심":
                self.assertGreater(item["challenge_hits"], 0)
        self.assertNotIn("SPEED_DEMON", {a["code"] for a in result["ai_awards"]})
        self.assertNotIn(self.SECRET_GEMINI, json.dumps(final))

    def test_illegal_action_restores_previous_reason(self):
        _, _, room = self.start_match()
        seat = _actor(room.game)
        tracker = self.hooks._room_trackers[room.code]
        tracker.ai_reasons[seat] = "이전 유효 근거"
        out = self.lobby.submit_ai_action(room.seats[seat], room.action_seq,
                {"type": "play", "card_id": -1, "target": 1 - seat, "claim": "MEMZ"},
                AiActionNotice(ai_reason="무효 근거"))
        self.assertEqual([], out)
        self.assertEqual("이전 유효 근거", tracker.ai_reasons[seat])

    def test_fallback_cannot_reuse_previous_reason(self):
        _, _, room = self.start_match()
        seat, action = self.action(room)
        tracker = self.hooks._room_trackers[room.code]
        tracker.ai_reasons[seat] = "이전 유효 근거"
        self.lobby.submit_ai_action(room.seats[seat], room.action_seq, action,
                AiActionNotice(fallback_reason="TEMPORARY", ai_reason="사용하지 않을 근거"))
        self.assertNotIn(seat, tracker.ai_reasons)

    def test_reason_is_single_line_and_bounded(self):
        _, _, room = self.start_match()
        seat, action = self.action(room)
        self.lobby.submit_ai_action(room.seats[seat], room.action_seq, action,
                AiActionNotice(ai_reason="판단\n" * 300))
        reason = self.hooks._room_trackers[room.code].ai_reasons[seat]
        self.assertLessEqual(len(reason), 240)
        self.assertNotIn("\n", reason)

    def test_direct_rule_bot_action_cannot_reuse_ai_reason(self):
        _, _, room = self.start_match()
        seat, action = self.action(room)
        tracker = self.hooks._room_trackers[room.code]
        tracker.ai_reasons[seat] = "대리 이전 AI 판단"
        self.lobby._act(room, seat, action)
        self.assertNotIn(seat, tracker.ai_reasons)

    def test_two_humans_four_npcs_surrender_records_recent_match_and_ai_result(self):
        """로그인 사람 2명 + NPC 4명 대국 중 1명 항복 시 결산·최근 전적이 모두 정상 기록된다."""
        import tempfile
        from pathlib import Path
        from virus_poker.accounts import AccountStore
        from virus_poker.ai.credentials import JsonFileCredentialStore
        from virus_poker.ai.hooks import AiLobbyHooks
        from virus_poker.lobby import Lobby

        with tempfile.TemporaryDirectory() as tmp:
            store = AccountStore(":memory:", clock=lambda: 1_800_000_000.0)
            clock_now = [100.0]
            hooks = AiLobbyHooks(
                catalog=self.hooks.catalog,
                credential_store=JsonFileCredentialStore(master_key=b"\x01" * 32, path=Path(tmp) / "wallets.json"),
                provider_for=self.hooks._custom_provider_for,
                registry=self.hooks.registry,
            )
            lobby = Lobby(hooks=hooks, accounts=store, clock=lambda: clock_now[0])
            hooks.build_runner()

            p1, _ = lobby.hello("호스트", google_sub="g-host")
            p2, _ = lobby.hello("팀원", google_sub="g-peer")
            lobby.handle(p1, {"type": "ai_wallet_open"})
            cred_out = lobby.handle(
                p1,
                {"type": "add_credential", "provider": "auto", "secret": self.SECRET_GEMINI, "alias": "키1"},
            )
            cred_id = last(cred_out, p1, "ai_wallet")["added_credential_id"]
            code = next(m for _, m in lobby.handle(p1, {"type": "create_room", "exploits": True}) if m["type"] == "room")["code"]
            lobby.handle(p2, {"type": "join_room", "code": code})
            for _ in range(4):
                lobby.handle(p1, {"type": "add_ai_seat", "credential_id": cred_id, "model_key": "gemini/gemini-4-hydrogen"})
            lobby.handle(p1, {"type": "start_game"})
            room = lobby.rooms[code]
            self.assertEqual(len(room.seats), 6)

            # 시간 경과 후 두 번째 사람이 항복
            clock_now[0] = 245.0
            final = lobby.handle(p2, {"type": "surrender"})
            self.assertIsNone(room.game)

            room_msg = last(final, p1, "room")
            self.assertEqual(room_msg["last_result"]["reason"], "SURRENDER")
            self.assertEqual(room_msg["last_result"]["nickname"], "팀원")
            self.assertEqual(len(room_msg["last_result"]["ai_stats"]), 4)
            self.assertTrue(last(final, p1, "ai_usage"))

            # 두 사람 모두 최근 5판 전적에 6인(사람 2 + NPC 4) 항복 경기가 각자 승/패 시점으로 기록된다.
            acc1 = store.get(lobby.sessions[p1].account_id)
            acc2 = store.get(lobby.sessions[p2].account_id)
            self.assertEqual((len(acc1.recent_matches), len(acc2.recent_matches)), (1, 1))
            m1, m2 = acc1.recent_matches[0], acc2.recent_matches[0]
            self.assertTrue(m1["won"])
            self.assertFalse(m2["won"])
            self.assertEqual(m1["loss_reason"], "SURRENDER")
            self.assertEqual(m1["duration_s"], 145)
            self.assertEqual(m1["num_players"], 6)
            self.assertEqual(sum(1 for p in m1["participants"] if p["kind"] == "npc"), 4)
            self.assertEqual(sum(1 for p in m1["participants"] if p["kind"] == "human"), 2)
            self.assertTrue(all(p["npc_id"] for p in m1["participants"] if p["kind"] == "npc"))
