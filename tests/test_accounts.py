import asyncio
import base64
import json
import random
import unittest

from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.asymmetric import padding, rsa

from virus_poker import Phase
from virus_poker.accounts import AccountStore
from virus_poker.google_auth import GoogleAuthError, GoogleIdVerifier
from virus_poker.lobby import Lobby, ProtocolError

CLIENT_ID = "test-client.apps.googleusercontent.com"
NOW = 1_800_000_000


def _b64(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode()


class FakeGoogle:
    """테스트용 구글: RSA 키로 ID 토큰을 서명하고 같은 키를 JWKS로 내준다."""

    def __init__(self, kid="k1"):
        self.kid = kid
        self.key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        self.fetches = 0

    async def jwks(self):
        self.fetches += 1
        pub = self.key.public_key().public_numbers()
        jwk = {"kty": "RSA", "kid": self.kid, "alg": "RS256",
               "n": _b64(pub.n.to_bytes((pub.n.bit_length() + 7) // 8, "big")),
               "e": _b64(pub.e.to_bytes(3, "big"))}
        return {"keys": [jwk]}, 3600.0

    def token(self, sub="google-123", aud=CLIENT_ID, iss="https://accounts.google.com", exp=NOW + 600,
              key=None, kid=None, alg="RS256", **extra):
        header = _b64(json.dumps({"alg": alg, "kid": kid or self.kid}).encode())
        claims = {"iss": iss, "aud": aud, "sub": sub, "iat": NOW - 10, "exp": exp,
                  "email": "someone@example.com", **extra}
        body = _b64(json.dumps(claims).encode())
        sig = (key or self.key).sign(f"{header}.{body}".encode(), padding.PKCS1v15(), hashes.SHA256())
        return f"{header}.{body}.{_b64(sig)}"


def verify(verifier, token):
    return asyncio.run(verifier.verify(token))


class GoogleIdVerifierTest(unittest.TestCase):
    def setUp(self):
        self.google = FakeGoogle()
        self.verifier = GoogleIdVerifier(CLIENT_ID, fetch_keys=self.google.jwks, clock=lambda: NOW)

    def test_valid_token_returns_sub_only(self):
        self.assertEqual(verify(self.verifier, self.google.token(sub="abc")), "abc")

    def test_keys_are_cached(self):
        verify(self.verifier, self.google.token())
        verify(self.verifier, self.google.token())
        self.assertEqual(self.google.fetches, 1)

    def test_rejects_bad_tokens(self):
        other = rsa.generate_private_key(public_exponent=65537, key_size=2048)
        bad = {
            "다른 앱": self.google.token(aud="other-app"),
            "다른 발급처": self.google.token(iss="https://evil.example.com"),
            "만료": self.google.token(exp=NOW - 120),
            "다른 키로 서명": self.google.token(key=other),
            "모르는 키": self.google.token(kid="unknown"),
            "서명 방식": self.google.token(alg="none"),
            "sub 없음": self.google.token(sub=""),
            "형식": "not-a-jwt",
        }
        for name, token in bad.items():
            with self.subTest(name), self.assertRaises(GoogleAuthError):
                verify(self.verifier, token)

    def test_key_server_down(self):
        async def down():
            raise OSError("no network")
        v = GoogleIdVerifier(CLIENT_ID, fetch_keys=down, clock=lambda: NOW)
        with self.assertRaises(GoogleAuthError):
            verify(v, self.google.token())


class AccountStoreTest(unittest.TestCase):
    def setUp(self):
        self.store = AccountStore(":memory:")

    def test_first_login_creates_account_then_reuses_it(self):
        a, created, t1 = self.store.login_google("sub-1", "철수")
        self.assertTrue(created)
        b, created, t2 = self.store.login_google("sub-1", "다른이름")
        self.assertFalse(created)
        self.assertEqual((a.id, b.nickname), (b.id, "철수"))  # 기존 계정은 닉네임을 덮어쓰지 않는다
        self.assertNotEqual(t1, t2)  # 기기마다 다른 로그인 유지 토큰

    def test_login_token_restores_and_revoke_logs_out_only_that_device(self):
        acc, _, t1 = self.store.login_google("sub-1", "철수")
        _, _, t2 = self.store.login_google("sub-1", "철수")
        self.assertEqual(self.store.by_login_token(t1).id, acc.id)
        self.store.revoke(t1)
        self.assertIsNone(self.store.by_login_token(t1))
        self.assertEqual(self.store.by_login_token(t2).id, acc.id)

    def test_tokens_stored_as_hash_only(self):
        _, _, token = self.store.login_google("sub-1", "철수")
        stored = [r[0] for r in self.store.db.execute("SELECT token_hash FROM login_tokens")]
        self.assertNotIn(token, stored)

    def test_record_game(self):
        a, _, _ = self.store.login_google("a", "A")
        b, _, _ = self.store.login_google("b", "B")
        self.store.record_game([a.id, b.id], b.id, "SAME_VIRUS")
        self.store.record_game([a.id, b.id], a.id, "HIGHLANDER")
        pa, pb = self.store.get(a.id).profile(), self.store.get(b.id).profile()
        self.assertEqual((pa["games"], pa["losses"], pa["loss_reasons"]["HIGHLANDER"]), (2, 1, 1))
        self.assertEqual((pb["games"], pb["losses"], pb["loss_reasons"]["SAME_VIRUS"]), (2, 1, 1))
        self.assertFalse(pa["guest"])

    def test_persists_across_restart(self):
        import tempfile, os
        with tempfile.TemporaryDirectory() as d:
            path = os.path.join(d, "sub", "accounts.db")
            store = AccountStore(path, clock=lambda: 1_800_000_000.0)
            acc, _, token = store.login_google("sub-1", "철수")
            store.record_game(
                [acc.id],
                None,
                "SAME_VIRUS",
                match={
                    "seat_accounts": {0: acc.id},
                    "duration_s": 95,
                    "room_name": "테스트 방",
                    "num_players": 2,
                    "turns": 11,
                    "exploits": True,
                    "loser_seat": 1,
                    "loss_reason": "SAME_VIRUS",
                    "participants": [
                        {"seat": 0, "nickname": "철수", "kind": "human", "npc_id": None,
                         "npc_trait": None, "left_bot": False, "hand_count": 5,
                         "quarantine": {"WANNACRY": 1}, "awards": []},
                        {"seat": 1, "nickname": "바이트", "kind": "npc", "npc_id": "byte",
                         "npc_trait": "허풍쟁이", "left_bot": False, "hand_count": 3,
                         "quarantine": {"ILOVEYOU": 4}, "awards": ["오늘의 사기꾼"]},
                    ],
                },
            )
            store.db.close()
            again = AccountStore(path, clock=lambda: 1_800_000_100.0)
            loaded = again.by_login_token(token)
            self.assertEqual(loaded.id, acc.id)
            self.assertEqual(len(loaded.recent_matches), 1)
            self.assertEqual(loaded.recent_matches[0]["room_name"], "테스트 방")
            self.assertTrue(loaded.recent_matches[0]["won"])
            self.assertEqual(loaded.recent_matches[0]["participants"][1]["npc_id"], "byte")
            again.db.close()

    def test_recent_matches_keeps_latest_five_and_cleans_orphans(self):
        now = [1_800_000_000.0]
        store = AccountStore(":memory:", clock=lambda: now[0])
        a, _, _ = store.login_google("g-a", "A")
        b, _, _ = store.login_google("g-b", "B")
        for i in range(7):
            now[0] += 60.0
            loser_seat = 0 if i % 2 == 0 else 1
            store.record_game(
                [a.id, b.id],
                a.id if loser_seat == 0 else b.id,
                "SAME_VIRUS",
                match={
                    "seat_accounts": {0: a.id, 1: b.id},
                    "duration_s": 30 + i,
                    "room_name": f"방 {i}",
                    "num_players": 2,
                    "turns": 5 + i,
                    "exploits": i % 2 == 1,
                    "loser_seat": loser_seat,
                    "loss_reason": "SAME_VIRUS",
                    "participants": [
                        {"seat": 0, "nickname": "A", "kind": "human", "npc_id": None,
                         "npc_trait": None, "left_bot": False, "hand_count": 4, "quarantine": {}, "awards": []},
                        {"seat": 1, "nickname": "B", "kind": "human", "npc_id": None,
                         "npc_trait": None, "left_bot": False, "hand_count": 4, "quarantine": {}, "awards": []},
                    ],
                },
            )
        pa = store.get(a.id).profile()
        pb = store.get(b.id).profile()
        self.assertEqual([m["room_name"] for m in pa["recent_matches"]], ["방 6", "방 5", "방 4", "방 3", "방 2"])
        self.assertEqual([m["room_name"] for m in pb["recent_matches"]], ["방 6", "방 5", "방 4", "방 3", "방 2"])
        # 같은 경기에서 A(좌석 0, 패배)와 B(좌석 1, 승리)가 각자 시점으로 기록된다.
        self.assertEqual((pa["recent_matches"][0]["my_seat"], pa["recent_matches"][0]["won"]), (0, False))
        self.assertEqual((pb["recent_matches"][0]["my_seat"], pb["recent_matches"][0]["won"]), (1, True))
        # 고아 matches 행도 정리되어 DB에는 5건만 남는다.
        total_matches = store.db.execute("SELECT COUNT(*) FROM matches").fetchone()[0]
        self.assertEqual(total_matches, 5)


class LobbyAccountTest(unittest.TestCase):
    def setUp(self):
        self.store = AccountStore(":memory:")
        self.lobby = Lobby(rng=random.Random(1), clock=lambda: 0.0, accounts=self.store)

    def welcome(self, out):
        return next(m for _, m in out if m["type"] == "welcome")

    def test_guest_has_guest_profile(self):
        sid, out = self.lobby.hello("손님")
        w = self.welcome(out)
        self.assertEqual(w["account"], {"guest": True, "nickname": "손님"})
        self.assertNotIn("account_token", w)

    def test_google_login_then_auto_login_with_account_token(self):
        _, out = self.lobby.hello("철수", google_sub="g-1")
        w = self.welcome(out)
        self.assertTrue(w["new_account"])
        self.assertFalse(w["account"]["guest"])
        token = w["account_token"]

        _, out = self.lobby.hello("아무거나", account_token=token)  # 앱 재실행·서버 재시작 후
        w2 = self.welcome(out)
        self.assertEqual(w2["nickname"], "철수")
        self.assertNotIn("account_token", w2)

    def test_expired_account_token_falls_back_to_guest(self):
        _, out = self.lobby.hello("손님", account_token="gone")
        w = self.welcome(out)
        self.assertTrue(w["account_expired"])
        self.assertTrue(w["account"]["guest"])

    def test_nickname_change_is_saved_to_account(self):
        sid, out = self.lobby.hello("철수", google_sub="g-1")
        token = self.welcome(out)["account_token"]
        self.lobby.handle(sid, {"type": "set_nickname", "nickname": "영희"})
        _, out = self.lobby.hello("x", account_token=token)
        self.assertEqual(self.welcome(out)["nickname"], "영희")

    def test_logout_revokes_and_turns_guest(self):
        sid, out = self.lobby.hello("철수", google_sub="g-1")
        token = self.welcome(out)["account_token"]
        out = self.lobby.handle(sid, {"type": "logout", "account_token": token})
        self.assertTrue(self.welcome(out)["account"]["guest"])
        _, out = self.lobby.hello("철수", account_token=token)
        self.assertTrue(self.welcome(out)["account_expired"])

    def test_google_login_without_store_is_rejected(self):
        with self.assertRaises(ProtocolError):
            Lobby(accounts=None).hello("철수", google_sub="g-1")

    def test_finished_game_records_stats_for_logged_in_players_only(self):
        a, out = self.lobby.hello("A", google_sub="g-a")
        b, _ = self.lobby.hello("B")  # 게스트
        room_code = next(m for _, m in self.lobby.handle(a, {"type": "create_room"}) if m["type"] == "room")["code"]
        self.lobby.handle(b, {"type": "join_room", "code": room_code})
        self.lobby.handle(a, {"type": "start_game"})
        room = self.lobby.rooms[room_code]
        game = room.game
        seat_a = room.seats.index(a)
        out = self._play_until_over(room)  # 무작위로 끝까지
        acc = self.store.get(self.lobby.sessions[a].account_id)
        self.assertEqual(acc.games, 1)
        self.assertEqual(acc.losses, 1 if game.loser == seat_a else 0)
        self.assertEqual(len(acc.recent_matches), 1)
        rec = acc.recent_matches[0]
        self.assertEqual(rec["num_players"], 2)
        self.assertEqual(rec["my_seat"], seat_a)
        self.assertEqual(rec["won"], game.loser != seat_a)
        self.assertEqual(rec["loss_reason"], game.loss_reason)
        self.assertEqual(len(rec["participants"]), 2)
        profiles = [(to, m) for to, m in out if m["type"] == "profile"]
        self.assertEqual([to for to, _ in profiles], [a])  # 게스트에게는 보내지 않는다
        self.assertEqual(len(profiles[0][1]["recent_matches"]), 1)

    def _play_until_over(self, room):
        rng = random.Random(3)
        out = []
        for _ in range(3000):
            game = room.game
            if game is None:
                return out
            if game.phase is Phase.CHOOSE_EXPLOIT:
                seat, drawn = game.pending_exploit
                msg = {"type": "choose_exploit", "keep_id": drawn.id}
            elif game.phase is Phase.RESPOND:
                seat = game.transfer.receiver
                msg = {"type": "declare", "says_true": rng.random() < 0.5}
            else:
                seat = game.active
                card = rng.choice(game.players[seat].hand)
                msg = {"type": "play", "card_id": card.id, "target": 1 - seat, "claim": card.virus.value}
            out = self.lobby.handle(room.seats[seat], msg)
        self.fail("판이 끝나지 않음")
