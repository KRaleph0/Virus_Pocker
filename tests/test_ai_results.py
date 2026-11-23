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
            # 0장 격리소 즉시 항복 시 철벽 방어(IRON_DEFENSE)가 남발되지 않아야 한다.
            self.assertEqual(len(room_msg["last_result"]["player_stats"]), 6)
            self.assertNotIn("IRON_DEFENSE", {a["code"] for a in room_msg["last_result"]["awards"]})

    def test_human_and_npc_equal_awards_and_account_award_accumulation(self):
        """블록 17: 사람·NPC 동등 통계·칭호(철벽 방어 포함) 산출 및 계정의 누적 칭호 횟수 집계를 검증한다."""
        import tempfile
        from pathlib import Path
        from virus_poker.accounts import AccountStore
        from virus_poker.ai.credentials import JsonFileCredentialStore
        from virus_poker.ai.hooks import AiLobbyHooks
        from virus_poker.cards import Virus
        from virus_poker.lobby import Lobby

        with tempfile.TemporaryDirectory() as tmp:
            store = AccountStore(":memory:", clock=lambda: 1_800_000_000.0)
            hooks = AiLobbyHooks(
                catalog=self.hooks.catalog,
                credential_store=JsonFileCredentialStore(master_key=b"\x02" * 32, path=Path(tmp) / "wallets.json"),
                provider_for=self.hooks._custom_provider_for,
                registry=self.hooks.registry,
            )
            lobby = Lobby(hooks=hooks, accounts=store)
            hooks.build_runner()

            p1, _ = lobby.hello("사람1", google_sub="g-p1")
            p2, _ = lobby.hello("사람2", google_sub="g-p2")
            code = next(m for _, m in lobby.handle(p1, {"type": "create_room", "exploits": False}) if m["type"] == "room")["code"]
            lobby.handle(p2, {"type": "join_room", "code": code})

            # 2판 연속 플레이해 누적 칭호 횟수가 +1씩 쌓이는지 검증
            for _round in range(2):
                lobby.handle(p1, {"type": "start_game"})
                room = lobby.rooms[code]
                game = room.game
                s1 = room.seats.index(p1)
                s2 = room.seats.index(p2)

                # s1이 두 번 블러핑에 성공하게 유도 (POKER_FACE + BEST_BLUFFER) + s2가 격리소 2장 누적, s1은 0장(IRON_DEFENSE)
                for _ in range(2):
                    if game.active != s1:
                        # s2 차례면 진실 카드 → s1이 진짜 선언해 s2가 격리소 회수 후 s1이 차례 잡도록 유도할 필요 없이
                        # s2가 블러핑 → s1이 가짜 선언(SHARP_DETECTIVE) → s2가 먹고 s2 차례 반복,
                        # 또는 s2가 진실 → s1이 가짜 선언하면 s1이 먹으므로 여기서는 s1이 직접 블러핑하도록 active 맞춤
                        game.active = s1
                    c = game.players[s1].hand[0]
                    fake = next(v.value for v in Virus if v != c.virus)
                    lobby.handle(p1, {"type": "play", "card_id": c.id, "target": s2, "claim": fake})
                    lobby.handle(p2, {"type": "declare", "says_true": True})

                # s2가 블러핑하면 s1이 가짜 선언으로 간파 (SHARP_DETECTIVE)
                game.active = s2
                c2 = game.players[s2].hand[0]
                fake2 = next(v.value for v in Virus if v != c2.virus)
                lobby.handle(p2, {"type": "play", "card_id": c2.id, "target": s1, "claim": fake2})
                lobby.handle(p1, {"type": "declare", "says_true": False})

                # s2 항복으로 종료 (격리소 카드가 이미 존재하므로 s1은 IRON_DEFENSE 획득)
                final = lobby.handle(p2, {"type": "surrender"})
                lr = last(final, p1, "room")["last_result"]
                self.assertEqual(len(lr["player_stats"]), 2)
                self.assertEqual(len(lr["ai_stats"]), 0)
                p1_stat = next(s for s in lr["player_stats"] if s["seat"] == s1)
                self.assertEqual(p1_stat["kind"], "human")
                self.assertEqual(p1_stat["bluff_attempts"], 2)
                self.assertEqual(p1_stat["bluff_successes"], 2)
                self.assertEqual(p1_stat["challenge_hits"], 1)
                earned_codes = {a["code"] for a in p1_stat["awards"]}
                self.assertEqual(earned_codes, {"BEST_BLUFFER", "SHARP_DETECTIVE", "POKER_FACE", "IRON_DEFENSE"})

            acc1 = store.get(lobby.sessions[p1].account_id)
            award_counts = {a["code"]: a["count"] for a in acc1.profile()["awards"]}
            self.assertEqual(award_counts.get("BEST_BLUFFER"), 2)
            self.assertEqual(award_counts.get("SHARP_DETECTIVE"), 2)
            self.assertEqual(award_counts.get("POKER_FACE"), 2)
            self.assertEqual(award_counts.get("IRON_DEFENSE"), 2)
            # 최근 전적 참가자 항목에도 사람 칭호가 저장된다.
            m_latest = acc1.recent_matches[0]
            me_part = next(p for p in m_latest["participants"] if p["seat"] == m_latest["my_seat"])
            self.assertIn("오늘의 사기꾼", me_part["awards"])
            self.assertIn("철벽 방어", me_part["awards"])

    def test_block18_mindgame_truth_bait_true_declare_and_finisher_award(self):
        """블록 18: 진실 역심리전·진짜 판정 적중·정상 결판 결정타(FINISHER) 칭호(일반/핫픽스)를 검증한다."""
        import tempfile
        from pathlib import Path
        from virus_poker.accounts import AccountStore
        from virus_poker.ai.credentials import JsonFileCredentialStore
        from virus_poker.ai.hooks import AiLobbyHooks
        from virus_poker.cards import Card, Exploit, ExploitCard, Virus
        from virus_poker.lobby import Lobby

        with tempfile.TemporaryDirectory() as tmp:
            store = AccountStore(":memory:", clock=lambda: 1_800_000_000.0)
            hooks = AiLobbyHooks(
                catalog=self.hooks.catalog,
                credential_store=JsonFileCredentialStore(master_key=b"\x03" * 32, path=Path(tmp) / "wallets.json"),
                provider_for=self.hooks._custom_provider_for,
                registry=self.hooks.registry,
            )
            lobby = Lobby(hooks=hooks, accounts=store)
            hooks.build_runner()

            p1, _ = lobby.hello("캐리플레이어", google_sub="g-carry")
            p2, _ = lobby.hello("바이트역", google_sub="g-victim")
            code = next(m for _, m in lobby.handle(p1, {"type": "create_room", "exploits": True}) if m["type"] == "room")["code"]
            lobby.handle(p2, {"type": "join_room", "code": code})

            # 시나리오 1: 진실 역심리전(거짓 0회) + '진짜' 선언 적중 + 마지막 치명타(SAME_VIRUS 4장)로 종료
            lobby.handle(p1, {"type": "start_game"})
            room = lobby.rooms[code]
            game = room.game
            s1 = room.seats.index(p1)
            s2 = room.seats.index(p2)

            # 1) s2가 진실 카드를 내고, s1이 '진짜' 선언으로 정확히 적중 → s2가 먹음 (declare_hits +1)
            game.active = s2
            c_truth = game.players[s2].hand[0]
            lobby.handle(p2, {"type": "play", "card_id": c_truth.id, "target": s1, "claim": c_truth.virus.value})
            lobby.handle(p1, {"type": "declare", "says_true": True})

            # 2) s2의 격리소에 CIH 3장을 미리 두고, s1이 CIH 카드를 '진실'로 제출 → s2가 '가짜' 오판해 4장째 즉사!
            game.players[s2].quarantine = [Card(901, Virus.CIH), Card(902, Virus.CIH), Card(903, Virus.CIH)]
            kill_card = Card(904, Virus.CIH)
            game.players[s1].hand.append(kill_card)
            game.active = s1
            lobby.handle(p1, {"type": "play", "card_id": kill_card.id, "target": s2, "claim": Virus.CIH.value})
            final1 = lobby.handle(p2, {"type": "declare", "says_true": False})

            lr1 = last(final1, p1, "room")["last_result"]
            p1_s = next(s for s in lr1["player_stats"] if s["seat"] == s1)
            self.assertEqual(p1_s["bluff_attempts"], 0)
            self.assertEqual(p1_s["mindgame_attempts"], 1)
            self.assertEqual(p1_s["mindgame_successes"], 1)
            self.assertEqual(p1_s["declare_attempts"], 1)
            self.assertEqual(p1_s["declare_hits"], 1)
            self.assertTrue(p1_s["finisher"])
            codes1 = {a["code"] for a in p1_s["awards"]}
            self.assertIn("BEST_BLUFFER", codes1)
            self.assertIn("SHARP_DETECTIVE", codes1)
            self.assertIn("IRON_DEFENSE", codes1)
            self.assertIn("FINISHER", codes1)

            # 시나리오 2: 핫픽스로 4장째 치명타를 떠넘겨 종료 시에도 FINISHER 부여
            lobby.handle(p1, {"type": "start_game"})
            room = lobby.rooms[code]
            game = room.game
            s1 = room.seats.index(p1)
            s2 = room.seats.index(p2)
            hf_card = Card(910, Virus.MEMZ)
            game.players[s1].quarantine = [hf_card]
            game.players[s2].quarantine = [Card(911, Virus.MEMZ), Card(912, Virus.MEMZ), Card(913, Virus.MEMZ)]
            game.players[s1].exploit = ExploitCard(999, Exploit.HOTFIX)
            game.active = s1
            final2 = lobby.handle(p1, {"type": "use_exploit", "target": s2, "card_id": hf_card.id})
            lr2 = last(final2, p1, "room")["last_result"]
            p1_s2 = next(s for s in lr2["player_stats"] if s["seat"] == s1)
            self.assertTrue(p1_s2["finisher"])
            self.assertIn("FINISHER", {a["code"] for a in p1_s2["awards"]})

            acc1 = store.get(lobby.sessions[p1].account_id)
            award_counts = {a["code"]: a["count"] for a in acc1.profile()["awards"]}
            self.assertEqual(award_counts.get("FINISHER"), 2)
            me_latest = next(p for p in acc1.recent_matches[0]["participants"] if p["seat"] == acc1.recent_matches[0]["my_seat"])
            self.assertIn("결정타", me_latest["awards"])
