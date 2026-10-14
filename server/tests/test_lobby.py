import random
import unittest

from virus_poker.lobby import CODE_ALPHABET, CODE_LENGTH, Lobby, RoomState


def msgs(out, sid, kind=None):
    return [m for to, m in out if to == sid and (kind is None or m["type"] == kind)]


def last(out, sid, kind):
    found = msgs(out, sid, kind)
    assert found, f"{sid}에게 {kind} 없음: {out}"
    return found[-1]


class LobbyTestBase(unittest.TestCase):
    def setUp(self):
        self.lobby = Lobby(random.Random(0))

    def connect(self, nickname):
        sid, _ = self.lobby.hello(nickname)
        return sid

    def room_with(self, n, **options):
        """n명이 들어간 방. 첫 번째가 방장."""
        sids = [self.connect(f"p{i}") for i in range(n)]
        out = self.lobby.handle(sids[0], {"type": "create_room", **options})
        code = last(out, sids[0], "room")["code"]
        for sid in sids[1:]:
            self.lobby.handle(sid, {"type": "join_room", "code": code})
        return code, sids

    def error(self, out, sid):
        return last(out, sid, "error")["message"]


class SessionTest(LobbyTestBase):
    def test_hello_issues_id_and_token(self):
        sid, out = self.lobby.hello("  철수  ")
        welcome = last(out, sid, "welcome")
        self.assertEqual((welcome["id"], welcome["nickname"]), (sid, "철수"))
        self.assertTrue(welcome["token"])

    def test_empty_nickname_rejected(self):
        with self.assertRaises(Exception):
            self.lobby.hello("   ")

    def test_unknown_message_returns_error(self):
        sid = self.connect("a")
        out = self.lobby.handle(sid, {"type": "dance"})
        self.assertIn("알 수 없는 메시지", self.error(out, sid))


class RoomTest(LobbyTestBase):
    def test_create_room_defaults_private_with_code(self):
        sid = self.connect("a")
        room = last(self.lobby.handle(sid, {"type": "create_room"}), sid, "room")
        self.assertEqual(len(room["code"]), CODE_LENGTH)
        self.assertTrue(set(room["code"]) <= set(CODE_ALPHABET))
        self.assertFalse(room["public"])
        self.assertEqual(room["host"], sid)
        self.assertEqual(room["name"], "a의 방")

    def test_join_by_code_case_insensitive_and_everyone_notified(self):
        code, (a,) = self.room_with(1)
        b = self.connect("b")
        out = self.lobby.handle(b, {"type": "join_room", "code": f" {code.lower()} "})
        self.assertEqual(len(last(out, a, "room")["members"]), 2)
        self.assertEqual(len(last(out, b, "room")["members"]), 2)

    def test_lobby_lists_only_public_waiting_rooms_with_space(self):
        code, (host,) = self.room_with(1)
        viewer = self.connect("v")
        listed = lambda: [r["code"] for r in last(self.lobby.handle(viewer, {"type": "list_rooms"}), viewer, "room_list")["rooms"]]
        self.assertEqual(listed(), [])  # 기본 비공개
        self.lobby.handle(host, {"type": "update_room", "public": True, "max_players": 2})
        self.assertEqual(listed(), [code])
        guest = self.connect("g")
        self.lobby.handle(guest, {"type": "join_room", "code": code})
        self.assertEqual(listed(), [])  # 가득 참

    def test_private_room_still_joinable_by_code(self):
        code, _ = self.room_with(1)
        b = self.connect("b")
        out = self.lobby.handle(b, {"type": "join_room", "code": code})
        self.assertEqual(last(out, b, "room")["code"], code)

    def test_only_host_can_update_or_start(self):
        code, (host, guest) = self.room_with(2)
        self.assertIn("방장", self.error(self.lobby.handle(guest, {"type": "update_room", "public": True}), guest))
        self.assertIn("방장", self.error(self.lobby.handle(guest, {"type": "start_game"}), guest))

    def test_invalid_update_changes_nothing(self):
        code, (host, _) = self.room_with(2)
        out = self.lobby.handle(host, {"type": "update_room", "public": True, "max_players": 1})
        self.assertTrue(self.error(out, host))
        self.assertFalse(self.lobby.rooms[code].public)

    def test_room_full_and_unknown_code(self):
        code, _ = self.room_with(2, max_players=2)
        c = self.connect("c")
        self.assertIn("가득", self.error(self.lobby.handle(c, {"type": "join_room", "code": code}), c))
        self.assertIn("찾을 수 없", self.error(self.lobby.handle(c, {"type": "join_room", "code": "ZZZZZZ"}), c))

    def test_host_leaves_host_passes_and_empty_room_closes(self):
        code, (a, b) = self.room_with(2)
        out = self.lobby.handle(a, {"type": "leave_room"})
        self.assertTrue(msgs(out, a, "left_room"))
        self.assertEqual(last(out, b, "room")["host"], b)
        self.lobby.handle(b, {"type": "leave_room"})
        self.assertNotIn(code, self.lobby.rooms)

    def test_disconnect_in_waiting_room_removes_member(self):
        code, (a, b) = self.room_with(2)
        out = self.lobby.disconnect(b)
        self.assertEqual(len(last(out, a, "room")["members"]), 1)
        self.assertNotIn(b, self.lobby.sessions)


class GameFlowTest(LobbyTestBase):
    def start(self, n=3):
        code, sids = self.room_with(n)
        out = self.lobby.handle(sids[0], {"type": "start_game"})
        return code, sids, out

    def test_cannot_start_alone(self):
        code, (a,) = self.room_with(1)
        self.assertIn("이상", self.error(self.lobby.handle(a, {"type": "start_game"}), a))

    def test_start_sends_each_player_own_view(self):
        code, sids, out = self.start(3)
        for seat, sid in enumerate(sids):
            state = last(out, sid, "game_state")
            self.assertEqual(state["view"]["you"], seat)
            self.assertEqual([s["id"] for s in state["seats"]], sids)
        self.assertEqual(last(out, sids[0], "room")["state"], "PLAYING")

    def test_cannot_join_while_playing(self):
        code, sids, _ = self.start(2)
        late = self.connect("late")
        self.assertIn("진행 중", self.error(self.lobby.handle(late, {"type": "join_room", "code": code}), late))

    def test_play_and_declare_round_trip(self):
        code, sids, out = self.start(3)
        view = last(out, sids[0], "game_state")["view"]
        actor = sids[view["active"]]
        my_view = last(out, actor, "game_state")["view"]
        card = my_view["hand"][0]
        target_seat = (my_view["you"] + 1) % 3
        out = self.lobby.handle(actor, {"type": "play", "card_id": card["id"], "target": target_seat,
                                        "claim": card["virus"]})
        given = [m for m in msgs(out, sids[target_seat], "game_event") if m["kind"] == "CARD_GIVEN"]
        self.assertEqual(given[0]["data"]["claim"], card["virus"])
        self.assertIsNone(last(out, sids[target_seat], "game_state")["view"]["transfer"]["card"])

        out = self.lobby.handle(sids[target_seat], {"type": "declare", "says_true": True})
        revealed = [m for m in msgs(out, sids[0], "game_event") if m["kind"] == "CARD_REVEALED"]
        self.assertTrue(revealed[0]["data"]["correct"])

    def test_peek_event_only_to_peeker(self):
        code, sids, out = self.start(3)
        game = self.lobby.rooms[code].game
        a = game.active
        b, c = (a + 1) % 3, (a + 2) % 3
        card = game.players[a].hand[0]
        self.lobby.handle(sids[a], {"type": "play", "card_id": card.id, "target": b, "claim": card.virus.value})
        out = self.lobby.handle(sids[b], {"type": "peek"})
        self.assertTrue([m for m in msgs(out, sids[b], "game_event") if m["kind"] == "CARD_PEEKED"])
        self.assertFalse([m for m in msgs(out, sids[c], "game_event") if m["kind"] == "CARD_PEEKED"])

    def test_bad_action_fields_rejected(self):
        code, sids, out = self.start(2)
        game = self.lobby.rooms[code].game
        actor = sids[game.active]
        card = game.players[game.active].hand[0]
        bad = [
            {"type": "play", "card_id": "x", "target": 1, "claim": "CIH"},
            {"type": "play", "card_id": card.id, "target": 1 - game.active, "claim": "NOT_A_VIRUS"},
            {"type": "declare", "says_true": "yes"},
        ]
        for m in bad:
            self.assertTrue(self.error(self.lobby.handle(actor, m), actor), m)
        not_actor = sids[1 - game.active]
        self.assertIn("턴", self.error(self.lobby.handle(not_actor, {
            "type": "play", "card_id": card.id, "target": game.active, "claim": "CIH"}), not_actor))

    def test_leaving_mid_game_forfeits_and_returns_room_to_waiting(self):
        code, (a, b, c), _ = self.start(3)
        out = self.lobby.handle(b, {"type": "leave_room"})
        over = [m for m in msgs(out, a, "game_event") if m["kind"] == "GAME_OVER"]
        self.assertEqual(over[0]["data"]["reason"], "LEFT")
        room = last(out, a, "room")
        self.assertEqual(room["state"], "WAITING")
        self.assertEqual(room["last_result"], {"loser": b, "reason": "LEFT"})
        self.assertEqual([m["id"] for m in room["members"]], [a, c])

    def test_reconnect_restores_seat_with_token(self):
        code, (a, b), out = self.start(2)
        token = self.lobby.sessions[b].token
        out = self.lobby.disconnect(b)
        self.assertFalse([m for m in last(out, a, "room")["members"] if m["id"] == b][0]["connected"])

        sid, out = self.lobby.hello("whatever", token)
        self.assertEqual(sid, b)
        self.assertEqual(last(out, b, "game_state")["view"]["you"], 1)
        self.assertTrue([m for m in last(out, a, "room")["members"] if m["id"] == b][0]["connected"])

    def test_disconnected_player_dropped_when_game_ends(self):
        code, (a, b, c), _ = self.start(3)
        self.lobby.disconnect(c)
        room = self.lobby.rooms[code]
        room.game.forfeit(0)  # 아무 이유로 판이 끝났다고 가정
        out = self.lobby._finish(room)
        self.assertEqual([m["id"] for m in last(out, a, "room")["members"]], [a, b])
        self.assertNotIn(c, self.lobby.sessions)

    def test_everyone_disconnects_closes_room(self):
        code, (a, b), _ = self.start(2)
        self.lobby.disconnect(a)
        self.lobby.disconnect(b)
        self.assertNotIn(code, self.lobby.rooms)
        self.assertEqual(self.lobby.sessions, {})

    def test_full_game_to_the_end_then_rematch(self):
        code, sids, out = self.start(4)
        room = self.lobby.rooms[code]
        rng = random.Random(1)
        for _ in range(5000):
            if room.state is RoomState.WAITING:
                break
            g = room.game
            if g.transfer is not None:
                seat = g.transfer.receiver
                targets = g.pass_targets()
                if g.transfer.peeked:
                    m = {"type": "pass", "target": rng.choice(targets), "claim": "CIH"}
                elif targets and rng.random() < 0.3:
                    m = {"type": "peek"}
                else:
                    m = {"type": "declare", "says_true": rng.random() < 0.5}
            else:
                seat = g.active
                others = [i for i in range(4) if i != seat]
                m = {"type": "play", "card_id": rng.choice(g.players[seat].hand).id,
                     "target": rng.choice(others), "claim": "MEMZ"}
            out = self.lobby.handle(sids[seat], m)
            self.assertFalse(msgs(out, sids[seat], "error"), out)
        self.assertEqual(room.state, RoomState.WAITING)
        self.assertIsNotNone(room.last_result)
        out = self.lobby.handle(sids[0], {"type": "start_game"})
        self.assertEqual(last(out, sids[0], "room")["state"], "PLAYING")


if __name__ == "__main__":
    unittest.main()
