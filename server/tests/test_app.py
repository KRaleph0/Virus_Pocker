"""실제 WebSocket 연결로 app.py를 확인 (FastAPI TestClient — 서버를 띄우지 않고 메모리에서 실행)."""
import unittest

from fastapi.testclient import TestClient

import app as server
from virus_poker.lobby import Lobby


def recv_until(ws, kind):
    while True:
        msg = ws.receive_json()
        if msg["type"] == kind:
            return msg


class AppTest(unittest.TestCase):
    def setUp(self):
        server.lobby = Lobby()
        server.connections.clear()
        self.client = TestClient(server.app)

    def test_health(self):
        self.assertTrue(self.client.get("/health").json()["ok"])

    def test_first_message_must_be_hello(self):
        with self.client.websocket_connect("/ws") as ws:
            ws.send_json({"type": "list_rooms"})
            self.assertEqual(ws.receive_json()["type"], "error")

    def test_invalid_json_returns_error_and_keeps_connection(self):
        with self.client.websocket_connect("/ws") as ws:
            ws.send_json({"type": "hello", "nickname": "a"})
            recv_until(ws, "welcome")
            ws.send_text("{not json")
            self.assertEqual(ws.receive_json()["type"], "error")
            ws.send_json({"type": "list_rooms"})
            self.assertEqual(ws.receive_json()["type"], "room_list")

    def test_two_players_create_join_start(self):
        with self.client.websocket_connect("/ws") as a, self.client.websocket_connect("/ws") as b:
            a.send_json({"type": "hello", "nickname": "철수"})
            recv_until(a, "welcome")
            b.send_json({"type": "hello", "nickname": "영희"})
            recv_until(b, "welcome")

            a.send_json({"type": "create_room", "name": "테스트"})
            code = recv_until(a, "room")["code"]
            b.send_json({"type": "join_room", "code": code})
            self.assertEqual(len(recv_until(b, "room")["members"]), 2)
            self.assertEqual(len(recv_until(a, "room")["members"]), 2)

            a.send_json({"type": "start_game"})
            state_a = recv_until(a, "game_state")
            state_b = recv_until(b, "game_state")
            self.assertEqual((state_a["view"]["you"], state_b["view"]["you"]), (0, 1))
            self.assertEqual(len(state_a["view"]["hand"]) + len(state_b["view"]["hand"]), 64)

            # 턴 플레이어가 카드를 내면 상대에게 전달된다
            active = state_a["view"]["active"]
            actor, other = (a, b) if active == 0 else (b, a)
            hand = (state_a if active == 0 else state_b)["view"]["hand"]
            actor.send_json({"type": "play", "card_id": hand[0]["id"], "target": 1 - active,
                             "claim": hand[0]["virus"]})
            given = recv_until(other, "game_event")
            while given["kind"] != "CARD_GIVEN":
                given = recv_until(other, "game_event")
            self.assertEqual(given["data"]["receiver"], 1 - active)

    def test_reconnect_with_token(self):
        with self.client.websocket_connect("/ws") as a:
            a.send_json({"type": "hello", "nickname": "a"})
            welcome = recv_until(a, "welcome")
            with self.client.websocket_connect("/ws") as b:
                b.send_json({"type": "hello", "nickname": "b"})
                recv_until(b, "welcome")
                a.send_json({"type": "create_room"})
                code = recv_until(a, "room")["code"]
                b.send_json({"type": "join_room", "code": code})
                recv_until(a, "room")
                a.send_json({"type": "start_game"})
                recv_until(a, "game_state")
                recv_until(b, "game_state")
                a.close()
                self.assertFalse(recv_until(b, "room")["members"][0]["connected"])

                with self.client.websocket_connect("/ws") as a2:
                    a2.send_json({"type": "hello", "nickname": "a", "token": welcome["token"]})
                    self.assertEqual(recv_until(a2, "welcome")["id"], welcome["id"])
                    self.assertEqual(recv_until(a2, "game_state")["view"]["you"], 0)
                    self.assertTrue(recv_until(b, "room")["members"][0]["connected"])


if __name__ == "__main__":
    unittest.main()
