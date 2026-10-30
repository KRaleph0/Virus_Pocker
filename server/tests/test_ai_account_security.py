"""계정 만료·로그아웃·AI 요청 취소 경계. 외부 인증 및 AI 호출은 사용하지 않는다."""
import asyncio
import base64
import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock, patch

from virus_poker.accounts import AccountStore, LOGIN_TOKEN_TTL_S
from virus_poker.lobby import Lobby
from virus_poker.ai.credentials import JsonFileCredentialStore
from virus_poker.ai.hooks import AiLobbyHooks
from virus_poker.ai.providers.fake import FakeProvider
from virus_poker.ai.seat import AiSeatStatus


def welcome(out, sid):
    return next(m for target, m in out if target == sid and m['type'] == 'welcome')


class AccountSecurityTest(unittest.TestCase):
    def setUp(self):
        self.now = 1000.0
        self.store = AccountStore(clock=lambda: self.now)
        self.lobby = Lobby(accounts=self.store)
        self.addCleanup(self.store.db.close)

    def login(self, sub='fake-account-a'):
        sid, out = self.lobby.hello('테스트 참가자', google_sub=sub)
        return sid, welcome(out, sid)

    def test_expiry_applies_to_existing_database_and_exact_boundary(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / 'accounts.db'
            first = AccountStore(path, clock=lambda: self.now)
            _, _, token = first.login_google('fake-sub', '테스트')
            first.db.close()
            reopened = AccountStore(path, clock=lambda: self.now)
            try:
                self.now += LOGIN_TOKEN_TTL_S - 1
                self.assertIsNotNone(reopened.by_login_token(token))
                self.now += 1
                self.assertIsNone(reopened.by_login_token(token))
            finally:
                reopened.db.close()

    def test_resume_requires_matching_live_account_token(self):
        sid, original = self.login()
        other, other_welcome = self.login('fake-account-b')
        for token in (None, 'invalid', other_welcome['account_token']):
            with self.subTest(token=bool(token)):
                resumed, _ = self.lobby.hello('다시 접속', token=original['token'], account_token=token)
                self.assertNotEqual(resumed, sid)
        resumed, _ = self.lobby.hello('다시 접속', token=original['token'], account_token=original['account_token'])
        self.assertEqual(resumed, sid)

    def test_expired_session_cannot_write_profile_before_next_tick(self):
        sid, original = self.login()
        account_id = self.lobby.sessions[sid].account_id
        self.now += LOGIN_TOKEN_TTL_S
        out = self.lobby.handle(sid, {'type': 'set_nickname', 'nickname': '만료 후 변경'})
        self.assertTrue(welcome(out, sid)['account_expired'])
        self.assertEqual(self.store.get(account_id).nickname, '테스트 참가자')
        self.assertNotIn(original['token'], self.lobby.tokens)

    def test_tick_revokes_active_session_without_waiting_for_input(self):
        sid, original = self.login()
        self.store.revoke(original['account_token'])
        self.assertTrue(welcome(self.lobby.tick(), sid)['identity_reset'])
        self.assertIsNone(self.lobby.sessions[sid].account_id)

    def test_logout_does_not_revoke_another_devices_token(self):
        sid, first = self.login()
        other, second = self.login()
        out = self.lobby.handle(sid, {'type': 'logout', 'account_token': second['account_token']})
        self.assertIsNone(self.store.by_login_token(first['account_token']))
        self.assertIsNotNone(self.store.by_login_token(second['account_token']))
        self.assertNotEqual(welcome(out, sid)['token'], first['token'])

    def test_offline_logout_replayed_in_hello_is_idempotent(self):
        sid, old = self.login()
        for _ in range(2):
            new_sid, out = self.lobby.hello('게스트', logout_token=old['account_token'])
            response = welcome(out, new_sid)
            self.assertTrue(response['logout_ack'])
            self.assertTrue(response['account']['guest'])
        self.assertIsNone(self.lobby.sessions[sid].account_id)
        self.assertNotIn(old['token'], self.lobby.tokens)
        self.assertIsNone(self.store.by_login_token(old['account_token']))

    def test_offline_logout_restarts_cleanup_deadline_for_old_game_session(self):
        sid, old = self.login()
        session = self.lobby.sessions[sid]
        session.connected = False
        session.deadline = None
        self.lobby.hello('게스트', logout_token=old['account_token'])
        self.assertIsNotNone(session.deadline)
        self.lobby.clock = lambda: session.deadline + 1
        self.lobby.tick()
        self.assertNotIn(sid, self.lobby.sessions)


class AiAccountLifecycleTest(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.accounts = AccountStore()
        self.addCleanup(self.accounts.db.close)
        self.store = JsonFileCredentialStore(master_key=b'M' * 32, path=Path(self.tmp.name) / 'wallet.json')
        self.sent = []
        self.hooks = AiLobbyHooks(credential_store=self.store, provider_for=lambda _: FakeProvider(),
                                 async_dispatch=self.sent.extend)
        self.lobby = Lobby(accounts=self.accounts, hooks=self.hooks)
        self.sid, self.out = self.lobby.hello('테스트', google_sub='fake-sub')
        self.lobby.handle(self.sid, {'type': 'ai_wallet_open', 'device_key': base64.b64encode(b'D' * 32).decode()})

    async def test_guest_cannot_reopen_wallet_after_logout(self):
        wallet = self.hooks.get_open_wallet(self.sid)
        self.lobby.handle(self.sid, {'type': 'logout'})
        self.assertTrue(wallet.is_closed)
        out = self.lobby.handle(self.sid, {'type': 'ai_wallet_open', 'device_key': base64.b64encode(b'D' * 32).decode()})
        self.assertEqual(out[0][1]['type'], 'error')

    async def test_logout_cancels_pending_credential_request_and_late_response(self):
        started, cancelled = asyncio.Event(), asyncio.Event()
        async def pending():
            started.set()
            try:
                await asyncio.Event().wait()
            finally:
                cancelled.set()
            return [(self.sid, {'type': 'ai_wallet', 'credentials': ['stale']})]
        self.hooks._run_coro(self.sid, 'add_credential', pending())
        await started.wait()
        self.lobby.handle(self.sid, {'type': 'logout'})
        await asyncio.wait_for(cancelled.wait(), 1)
        await asyncio.sleep(0)
        self.assertEqual(self.sent, [])
        self.assertNotIn(self.sid, self.hooks._session_tasks)

    async def test_logout_cancels_not_yet_started_request(self):
        called = []
        async def pending():
            called.append(True)
            return []
        self.hooks._run_coro(self.sid, 'add_credential', pending())
        self.lobby.handle(self.sid, {'type': 'logout'})
        await asyncio.sleep(0)
        await asyncio.sleep(0)
        self.assertEqual(called, [])
        self.assertFalse(self.hooks._bg_tasks)

    def test_logout_leaves_room_and_turns_owned_ai_into_rule_bot(self):
        from test_ai_lobby import AiLobbyTestBase, last
        fixture = AiLobbyTestBase()
        fixture.setUp()
        try:
            owner, _, credential = fixture.connect_with_wallet('소유자')
            friend, _ = fixture.lobby.hello('다른 참가자')
            out = fixture.handle(owner, {'type': 'create_room'})
            code = last(out, owner, 'room')['code']
            fixture.handle(friend, {'type': 'join_room', 'code': code})
            fixture.handle(owner, {'type': 'add_ai_seat', 'credential_id': credential,
                                   'model_key': 'gemini/gemini-3.8-flash', 'reasoning': 'medium'})
            fixture.handle(owner, {'type': 'start_game'})
            room = fixture.lobby.rooms[code]
            seat = fixture.hooks.get_ai_seats(code)[0]
            runner = Mock()
            fixture.hooks.runner = runner
            fixture.handle(owner, {'type': 'logout'})
            self.assertNotIn(owner, room.members)
            self.assertEqual(seat.status, AiSeatStatus.FALLBACK)
            self.assertIn(room.seats.index(seat.session_id), room.bots)
            runner.cancel_seat.assert_any_call(seat.session_id)
            self.assertIsNotNone(room.game)
        finally:
            fixture.tearDown()


class AccountWireTest(unittest.TestCase):
    def test_websocket_offline_logout_ack_and_guest_reconnect(self):
        import app as server
        from fastapi.testclient import TestClient
        class FakeVerifier:
            async def verify(self, token):
                return 'fake-wire-sub'
        accounts = AccountStore()
        self.addCleanup(accounts.db.close)
        lobby = Lobby(accounts=accounts)
        with patch.object(server, 'lobby', lobby), patch.object(server, 'google_verifier', FakeVerifier()):
            with TestClient(server.app) as client:
                with client.websocket_connect('/ws') as ws:
                    ws.send_json({'type': 'hello', 'nickname': '검증 참가자', 'google_id_token': 'fake-id-token'})
                    original = ws.receive_json()
                    self.assertFalse(original['account']['guest'])
                with client.websocket_connect('/ws') as ws:
                    ws.send_json({'type': 'hello', 'nickname': '검증 참가자', 'logout_token': original['account_token']})
                    guest = ws.receive_json()
                    self.assertTrue(guest['logout_ack'])
                    self.assertTrue(guest['account']['guest'])
                    self.assertNotEqual(guest['id'], original['id'])
                with client.websocket_connect('/ws') as ws:
                    ws.send_json({'type': 'hello', 'nickname': '검증 참가자', 'token': original['token'],
                                  'account_token': original['account_token']})
                    rejected = ws.receive_json()
                    self.assertTrue(rejected['account']['guest'])
                    self.assertTrue(rejected['account_expired'])
