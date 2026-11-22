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
