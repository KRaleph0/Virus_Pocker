import random
import unittest

from virus_poker import bot
from virus_poker.lobby import (AUTO_PLAY_DELAY_S, BOT_DELAY_S, CODE_ALPHABET, CODE_LENGTH, ROOM_GRACE_S,
                               TURN_BASE_S, TURN_RESERVE_S, Lobby, RoomState, _actor)


class FakeClock:
    def __init__(self):
        self.now = 1000.0

    def __call__(self):
        return self.now


def msgs(out, sid, kind=None):
    return [m for to, m in out if to == sid and (kind is None or m["type"] == kind)]


def last(out, sid, kind):
    found = msgs(out, sid, kind)
    assert found, f"{sid}에게 {kind} 없음: {out}"
    return found[-1]


class LobbyTestBase(unittest.TestCase):
    def setUp(self):
        self.clock = FakeClock()
        self.lobby = Lobby(random.Random(0), clock=self.clock)

    def advance(self, seconds):
        self.clock.now += seconds
        return self.lobby.tick()

    def member(self, room_msg, sid):
        return next(m for m in room_msg["members"] if m["id"] == sid)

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
        self.assertTrue(room["exploits"])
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

    def test_waiting_room_disconnect_keeps_seat_until_grace_ends(self):
        code, (a, b) = self.room_with(2)
        out = self.lobby.disconnect(b)
        gone = self.member(last(out, a, "room"), b)
        self.assertEqual((gone["connected"], gone["reconnect_seconds"]), (False, ROOM_GRACE_S))
        self.assertEqual(self.advance(ROOM_GRACE_S - 1), [])
        out = self.advance(1)
        self.assertEqual([m["id"] for m in last(out, a, "room")["members"]], [a])
        self.assertNotIn(b, self.lobby.sessions)

    def test_waiting_room_reconnect_within_grace(self):
        code, (a, b) = self.room_with(2)
        token = self.lobby.sessions[b].token
        self.lobby.disconnect(b)
        self.advance(ROOM_GRACE_S - 1)
        sid, out = self.lobby.hello("b", token)
        self.assertEqual(sid, b)
        self.assertEqual(last(out, b, "room")["code"], code)
        self.assertEqual(self.advance(ROOM_GRACE_S * 2), [])  # 돌아왔으므로 만료되지 않음
        self.assertIn(b, self.lobby.rooms[code].members)

    def test_lobby_session_keeps_id_within_grace(self):
        a = self.connect("a")
        token = self.lobby.sessions[a].token
        self.lobby.disconnect(a)
        self.assertEqual(self.lobby.hello("a", token)[0], a)
        self.lobby.disconnect(a)
        self.advance(ROOM_GRACE_S)
        self.assertNotIn(a, self.lobby.sessions)
        self.assertNotEqual(self.lobby.hello("a", token)[0], a)  # 만료된 토큰은 새 세션

    def test_disconnected_host_hands_over_to_connected_member(self):
        code, (a, b, c) = self.room_with(3)
        self.lobby.disconnect(b)
        out = self.lobby.handle(a, {"type": "leave_room"})
        self.assertEqual(last(out, c, "room")["host"], c)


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

    def drive(self, code, rng=None, limit=20000):
        """판이 끝날 때까지 진행: 접속 중인 사람은 AI 로직으로 직접 두고, AI 자리·끊긴 사람은 시간을 흘려 대리 행동."""
        rng = rng or random.Random(2)
        room = self.lobby.rooms[code]
        for _ in range(limit):
            if room.state is RoomState.WAITING:
                return
            seat = _actor(room.game)
            s = self.lobby.sessions.get(room.seats[seat])
            if seat in room.bots or s is None or not s.connected:
                self.advance(AUTO_PLAY_DELAY_S)
            else:
                out = self.lobby.handle(s.id, bot.decide(room.game.view(seat), rng))
                self.assertFalse(msgs(out, s.id, "error"), out)
        self.fail("판이 끝나지 않음")

    def test_leaving_mid_game_hands_seat_to_ai(self):
        code, (a, b, c), _ = self.start(3)
        out = self.lobby.handle(b, {"type": "leave_room"})
        self.assertTrue(msgs(out, b, "left_room"))
        room = last(out, a, "room")
        self.assertEqual((room["state"], [m["id"] for m in room["members"]]), ("PLAYING", [a, c]))
        seat = last(out, a, "game_state")["seats"][1]
        self.assertEqual((seat["nickname"], seat["bot"], seat["connected"]), ("p1", True, False))
        self.assertFalse(msgs(out, b, "game_state"))  # 나간 사람에게는 더 이상 게임 정보를 보내지 않음

        self.drive(code)  # AI가 b 자리를 맡아 판이 끝까지 진행된다
        result = self.lobby.rooms[code].last_result
        self.assertIn(result["reason"], {"SAME_VIRUS", "HIGHLANDER", "NO_CARDS"})
        self.assertEqual(self.lobby.rooms[code].members, [a, c])

    def test_ai_seat_moves_after_bot_delay(self):
        code, (a, b), _ = self.start(2)
        room = self.lobby.rooms[code]
        leaver = room.seats[_actor(room.game)]
        stay = a if leaver == b else b
        self.lobby.handle(leaver, {"type": "leave_room"})
        self.assertEqual(self.advance(BOT_DELAY_S - 0.5), [])
        out = self.advance(0.5)
        self.assertTrue([m for m in msgs(out, stay, "game_event") if m["kind"] == "CARD_GIVEN"])

    def test_disconnected_turn_auto_played_after_delay(self):
        code, (a, b), _ = self.start(2)
        room = self.lobby.rooms[code]
        gone = room.seats[_actor(room.game)]
        stay = a if gone == b else b
        out = self.lobby.disconnect(gone)
        seat = [x for x in last(out, stay, "game_state")["seats"] if x["id"] == gone][0]
        self.assertEqual((seat["connected"], seat["bot"]), (False, False))
        self.assertIsNone(self.member(last(out, stay, "room"), gone)["reconnect_seconds"])  # 판 끝까지 자리 유지

        self.assertEqual(self.advance(AUTO_PLAY_DELAY_S - 1), [])
        out = self.advance(1)
        self.assertTrue([m for m in msgs(out, stay, "game_event") if m["kind"] == "CARD_GIVEN"])

    def test_reconnect_takes_back_control(self):
        code, (a, b), _ = self.start(2)
        room = self.lobby.rooms[code]
        gone = room.seats[_actor(room.game)]
        token = self.lobby.sessions[gone].token
        self.lobby.disconnect(gone)
        self.advance(AUTO_PLAY_DELAY_S - 1)
        sid, out = self.lobby.hello("x", token)
        self.assertEqual(last(out, gone, "game_state")["view"]["active"], room.seats.index(gone))
        self.assertEqual(self.advance(AUTO_PLAY_DELAY_S * 3), [])  # 돌아왔으므로 AI가 두지 않음

    def test_everyone_disconnects_game_continues_then_room_closes(self):
        # 서버 쪽 회선이 잠깐 끊기면 전원이 동시에 끊긴다 — 방이 바로 사라지면 안 된다
        code, (a, b), _ = self.start(2)
        self.lobby.disconnect(a)
        self.lobby.disconnect(b)
        self.advance(60)
        self.assertIn(code, self.lobby.rooms)
        self.drive(code)  # 아무도 안 돌아오면 AI끼리 판을 끝낸다
        self.advance(ROOM_GRACE_S)
        self.assertNotIn(code, self.lobby.rooms)
        self.assertEqual(self.lobby.sessions, {})

    def test_disconnected_player_gets_room_grace_after_game_ends(self):
        code, (a, b, c), _ = self.start(3)
        self.lobby.disconnect(c)
        self.drive(code)
        room = self.lobby.rooms[code]
        self.assertEqual(room.members, [a, b, c])
        out = self.advance(ROOM_GRACE_S)
        self.assertEqual([m["id"] for m in last(out, a, "room")["members"]], [a, b])

    def test_start_not_blocked_by_disconnected_member(self):
        # 대기실에서 끊겨도 시작은 막지 않는다 — 시작되면 자리에 앉고 게임 중 규칙을 따른다
        code, (a, b, c) = self.room_with(3)
        self.lobby.disconnect(c)
        self.advance(ROOM_GRACE_S - 5)
        out = self.lobby.handle(a, {"type": "start_game"})
        self.assertEqual(last(out, a, "room")["state"], "PLAYING")
        room = self.lobby.rooms[code]
        self.assertEqual(room.seats, [a, b, c])
        self.assertFalse(last(out, a, "game_state")["seats"][2]["connected"])
        self.advance(ROOM_GRACE_S)  # 대기실 퇴출 기한이 지나도 게임 중이므로 자리 유지
        self.assertIn(c, room.members)
        self.assertNotIn(2, room.bots)

    def test_waiting_room_disconnect_still_kicked_without_start(self):
        code, (a, b) = self.room_with(2)
        self.lobby.disconnect(b)
        self.advance(ROOM_GRACE_S)
        self.assertEqual(self.lobby.rooms[code].members, [a])

    def events(self, out, sid, kind):
        return [m["data"] for m in msgs(out, sid, "game_event") if m["kind"] == kind]

    def act_now(self, room):
        """지금 차례인 사람이 바로 행동."""
        seat = _actor(room.game)
        return seat, self.lobby.handle(room.seats[seat], bot.decide(room.game.view(seat), random.Random(0)))

    def test_game_state_carries_base_and_reserve_timer(self):
        full = TURN_BASE_S + TURN_RESERVE_S
        code, (a, b), out = self.start(2)
        room = self.lobby.rooms[code]
        seat = _actor(room.game)
        self.assertEqual(last(out, a, "game_state")["timer"],
                         {"seat": seat, "seconds_left": full, "reason": "TIMEOUT",
                          "base_left": TURN_BASE_S, "reserve_left": TURN_RESERVE_S})
        self.advance(TURN_BASE_S + 10)  # 기본 시간을 다 쓰고 예비 10초 사용 중
        self.assertEqual(self.lobby._timer(room),
                         {"seat": seat, "seconds_left": TURN_RESERVE_S - 10, "reason": "TIMEOUT",
                          "base_left": 0, "reserve_left": TURN_RESERVE_S - 10})
        out = self.lobby.disconnect(room.seats[seat])
        other = a if room.seats[seat] == b else b
        timer = last(out, other, "game_state")["timer"]
        self.assertEqual((timer["reason"], timer["seconds_left"], timer["base_left"]),
                         ("DISCONNECTED", AUTO_PLAY_DELAY_S, None))

    def test_acting_within_base_keeps_reserve(self):
        code, _, _ = self.start(2)
        room = self.lobby.rooms[code]
        self.advance(TURN_BASE_S - 5)
        seat, _ = self.act_now(room)
        self.assertEqual(room.reserve[seat], TURN_RESERVE_S)

    def test_time_beyond_base_is_taken_from_reserve(self):
        code, _, _ = self.start(2)
        room = self.lobby.rooms[code]
        self.advance(TURN_BASE_S + 20)
        seat, _ = self.act_now(room)
        self.assertEqual(room.reserve[seat], TURN_RESERVE_S - 20)
        # 다음 차례는 기본 시간이 새로 주어진다
        nxt = _actor(room.game)
        self.assertEqual(self.lobby._timer(room)["base_left"], TURN_BASE_S)
        self.assertEqual(self.lobby._timer(room)["reserve_left"], room.reserve[nxt])

    def test_idle_player_forced_once_after_base_plus_reserve(self):
        code, (a, b), _ = self.start(2)
        room = self.lobby.rooms[code]
        idle_seat = _actor(room.game)
        self.assertEqual(self.advance(TURN_BASE_S + TURN_RESERVE_S - 1), [])
        out = self.advance(1)
        for sid in (a, b):  # 모두에게 알림 + 실제 행동
            self.assertEqual(self.events(out, sid, "AUTO_PLAYED"), [{"player": idle_seat, "reason": "TIMEOUT"}])
            self.assertTrue(self.events(out, sid, "CARD_GIVEN"))
        self.assertEqual(room.reserve[idle_seat], 0)
        # 대신 둔 건 1번뿐 — 받은 사람은 자기 기본 + 예비를 새로 받는다
        self.assertEqual(self.advance(TURN_BASE_S + TURN_RESERVE_S - 1), [])
        self.assertTrue(self.events(self.advance(1), a, "AUTO_PLAYED"))
        # 이제 두 사람 다 예비가 없으므로 다음 차례는 기본 시간만
        self.assertEqual(room.reserve, [0, 0])
        self.assertEqual(self.advance(TURN_BASE_S - 1), [])
        self.assertTrue(self.events(self.advance(1), a, "AUTO_PLAYED"))

    def test_reconnect_does_not_restart_base_time(self):
        # 끊었다 다시 붙어서 기본 시간을 새로 받는 꼼수 방지
        code, _, _ = self.start(2)
        room = self.lobby.rooms[code]
        seat = _actor(room.game)
        sid = room.seats[seat]
        token = self.lobby.sessions[sid].token
        self.advance(TURN_BASE_S - 5)
        self.lobby.disconnect(sid)
        self.advance(2)
        self.lobby.hello("x", token)
        self.assertEqual(self.lobby._timer(room)["base_left"], 3)

    def test_disconnected_auto_play_keeps_reserve(self):
        code, _, _ = self.start(2)
        room = self.lobby.rooms[code]
        seat = _actor(room.game)
        self.lobby.disconnect(room.seats[seat])
        self.assertTrue(self.advance(AUTO_PLAY_DELAY_S))
        self.assertEqual(room.reserve[seat], TURN_RESERVE_S)

    def test_disconnected_auto_play_is_announced(self):
        code, (a, b), _ = self.start(2)
        room = self.lobby.rooms[code]
        seat = _actor(room.game)
        gone = room.seats[seat]
        stay = a if gone == b else b
        self.lobby.disconnect(gone)
        out = self.advance(AUTO_PLAY_DELAY_S)
        self.assertEqual(self.events(out, stay, "AUTO_PLAYED"), [{"player": seat, "reason": "DISCONNECTED"}])

    def test_left_seat_ai_moves_without_announcement(self):
        code, (a, b), _ = self.start(2)
        room = self.lobby.rooms[code]
        leaver = room.seats[_actor(room.game)]
        stay = a if leaver == b else b
        self.lobby.handle(leaver, {"type": "leave_room"})
        out = self.advance(BOT_DELAY_S)
        self.assertEqual(self.events(out, stay, "AUTO_PLAYED"), [])
        self.assertTrue(self.events(out, stay, "CARD_GIVEN"))

    def test_all_humans_leave_closes_room(self):
        code, (a, b), _ = self.start(2)
        self.lobby.handle(a, {"type": "leave_room"})
        self.lobby.handle(b, {"type": "leave_room"})
        self.assertNotIn(code, self.lobby.rooms)
        self.assertEqual(self.advance(60), [])

    def test_full_game_to_the_end_then_rematch(self):
        code, sids, out = self.start(4)
        room = self.lobby.rooms[code]
        rng = random.Random(1)
        for _ in range(5000):
            if room.state is RoomState.WAITING:
                break
            g = room.game
            if g.pending_exploit is not None:
                seat, drawn = g.pending_exploit
                m = {"type": "choose_exploit", "keep_id": drawn.id}
            elif g.transfer is not None:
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

    def test_surrender_immediately_finishes_game_and_returns_to_waiting(self):
        code, sids, _ = self.start(3)
        room = self.lobby.rooms[code]
        non_actor_seat = (room.game.active + 1) % 3
        surrenderer = room.seats[non_actor_seat]
        out = self.lobby.handle(surrenderer, {"type": "surrender"})
        self.assertFalse(msgs(out, surrenderer, "error"), out)
        for sid in sids:
            state = last(out, sid, "game_state")
            self.assertEqual(state["view"]["phase"], "GAME_OVER")
            self.assertEqual(state["view"]["loser"], non_actor_seat)
            self.assertEqual(state["view"]["loss_reason"], "SURRENDER")
            room_msg = last(out, sid, "room")
            self.assertEqual(room_msg["state"], "WAITING")
            self.assertEqual(room_msg["last_result"]["reason"], "SURRENDER")
            self.assertEqual(room_msg["last_result"]["loser"], surrenderer)
        self.assertEqual(self.lobby.handle(sids[0], {"type": "surrender"})[0][1]["type"], "error")


if __name__ == "__main__":
    unittest.main()
