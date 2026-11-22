"""계정 지갑의 소유권, 저장 무결성, 기본 연결, 이전 원자성 및 다중 세션 검증. 외부 호출은 가짜 공급자만 사용한다."""
from contextlib import closing
import base64
import json
from pathlib import Path
import sqlite3
import tempfile
import unittest
from unittest.mock import patch

from virus_poker.accounts import AccountStore
from virus_poker.ai.account_credentials import AccountCredentialStore
from virus_poker.ai.credentials import JsonFileCredentialStore, CredentialError
from virus_poker.ai.hooks import AiLobbyHooks
from virus_poker.ai.providers.fake import FakeProvider
from virus_poker.ai.usage import UsageTracker
from virus_poker.lobby import Lobby


def message(out, sid, kind):
    return next(item for to, item in out if to == sid and item.get('type') == kind)


class AccountWalletStorageTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.path = Path(self.tmp.name) / 'wallet.db'
        self.legacy = JsonFileCredentialStore(b'M' * 32, self.path.with_suffix('.json'))
        self.store = AccountCredentialStore(b'M' * 32, self.path, self.legacy)
        self.a = self.store.open_account_wallet('fake-account-a')
        self.b = self.store.open_account_wallet('fake-account-b')

    def add(self, wallet=None, secret='AIza_FAKE_ACCOUNT_KEY_12345678'):
        return self.store.add(wallet or self.a, '테스트 키', 'gemini', secret, {}, ['gemini/gemini-4-hydrogen'])

    def legacy_wallet(self):
        old = self.legacy.open_wallet(b'D' * 32)
        for n in range(2):
            self.legacy.add(old, '기존 키', 'gemini', f'AIza_FAKE_LEGACY_KEY_{n}', {}, ['gemini/gemini-4-hydrogen'])
        return old

    def test_restart_and_new_device_restore_same_account_only_and_default_connection(self):
        cred = self.add()
        saved_conn = self.store.set_default_connection(self.a, cred.id, 'gemini/gemini-4-hydrogen')
        self.assertEqual(saved_conn, {'credential_id': cred.id, 'model_key': 'gemini/gemini-4-hydrogen'})
        restarted = AccountCredentialStore(b'M' * 32, self.path)
        same = restarted.open_account_wallet('fake-account-a')
        self.assertEqual(self.a.wallet_id, same.wallet_id)
        self.assertEqual(cred.id, restarted.list(same)[0].id)
        self.assertEqual('AIza_FAKE_ACCOUNT_KEY_12345678', restarted.open_secret(same, cred.id))
        self.assertEqual(restarted.get_default_connection(same), saved_conn)
        self.assertIsNone(self.store.get(self.b, cred.id))
        for operation in (self.store.remove, self.store.update, self.store.open_secret):
            with self.assertRaises(CredentialError):
                operation(self.b, cred.id)
        self.assertNotIn(b'AIza_FAKE_ACCOUNT_KEY_12345678', self.path.read_bytes())

        restarted.remove(same, cred.id)
        self.assertIsNone(restarted.get_default_connection(same))

    def test_wrong_master_and_closed_or_forged_wallet_fail(self):
        self.add()
        with self.assertRaises(CredentialError):
            AccountCredentialStore(b'X' * 32, self.path).open_account_wallet('fake-account-a')
        self.b.wallet_id = self.a.wallet_id
        with self.assertRaises(CredentialError):
            self.store.list(self.b)
        self.a.close()
        with self.assertRaises(CredentialError):
            self.store.list(self.a)

    def test_database_account_swap_cannot_open_wallet(self):
        self.add()
        with closing(sqlite3.connect(self.path, isolation_level=None)) as db:
            db.execute('UPDATE wallets SET account_id=? WHERE wallet_id=?', ('fake-account-c', self.a.wallet_id))
        with self.assertRaises(CredentialError):
            self.store.open_account_wallet('fake-account-c')

    def test_ciphertext_and_provider_metadata_tampering_fails(self):
        cred = self.add()
        with closing(sqlite3.connect(self.path, isolation_level=None)) as db:
            original = db.execute('SELECT payload FROM credentials WHERE id=?', (cred.id,)).fetchone()[0]
        for field, value in [('ciphertext', 'AAAA'), ('nonce', 'AAAA'),
                             ('provider', 'openai'), ('public_meta', {'location': 'altered'})]:
            with self.subTest(field=field):
                payload = json.loads(original)
                payload[field] = value
                with closing(sqlite3.connect(self.path, isolation_level=None)) as db:
                    db.execute('UPDATE credentials SET payload=? WHERE id=?', (json.dumps(payload), cred.id))
                with self.assertRaises(CredentialError):
                    self.store.open_secret(self.a, cred.id)

    def test_ciphertext_swapped_between_credentials_fails(self):
        first = self.add()
        second = self.add(secret='AIza_FAKE_OTHER_KEY_12345678')
        with closing(sqlite3.connect(self.path, isolation_level=None)) as db:
            one = json.loads(db.execute('SELECT payload FROM credentials WHERE id=?', (first.id,)).fetchone()[0])
            two = json.loads(db.execute('SELECT payload FROM credentials WHERE id=?', (second.id,)).fetchone()[0])
            two.update(ciphertext=one['ciphertext'], nonce=one['nonce'])
            db.execute('UPDATE credentials SET payload=? WHERE id=?', (json.dumps(two), second.id))
        with self.assertRaises(CredentialError):
            self.store.open_secret(self.a, second.id)

    def test_migration_requires_key_and_is_claimed_once(self):
        old = self.legacy_wallet()
        with self.assertRaises(CredentialError):
            self.store.migrate(self.a, old.wallet_id, b'X' * 32)
        self.assertEqual([], self.store.list(self.a))
        self.assertEqual(2, self.store.migrate(self.a, old.wallet_id, b'D' * 32))
        self.assertEqual(2, self.store.migrate(self.a, old.wallet_id, b'D' * 32))
        self.assertEqual(2, len(self.store.list(self.a)))
        with self.assertRaises(CredentialError):
            self.store.migrate(self.b, old.wallet_id, b'D' * 32)
        with self.assertRaises(CredentialError):
            self.store.migrate(self.b, ' ' + old.wallet_id + ' ', b'D' * 32)
        for record in self.store.list(self.a):
            self.assertEqual(self.legacy.open_secret(old, record.id), self.store.open_secret(self.a, record.id))

    def test_migration_failure_rolls_back_all_records_and_claim(self):
        old = self.legacy_wallet()
        write = self.store._write
        calls = []
        def fail_second(db, record):
            calls.append(record.id)
            if len(calls) == 2:
                raise sqlite3.OperationalError('가짜 저장 실패')
            write(db, record)
        with patch.object(self.store, '_write', side_effect=fail_second):
            with self.assertRaises(CredentialError):
                self.store.migrate(self.a, old.wallet_id, b'D' * 32)
        self.assertEqual([], self.store.list(self.a))
        self.assertEqual(2, self.store.migrate(self.b, old.wallet_id, b'D' * 32))

    def test_duplicate_migration_skips_existing_key_and_add_failure_rolls_back(self):
        old = self.legacy_wallet()
        self.add(secret='AIza_FAKE_LEGACY_KEY_0')
        self.assertEqual(1, self.store.migrate(self.a, old.wallet_id, b'D' * 32))
        with patch.object(self.store, '_write', side_effect=sqlite3.OperationalError('가짜 실패')):
            with self.assertRaises(CredentialError):
                self.add(secret='AIza_FAKE_NEW_KEY_12345678')
        self.assertEqual(2, len(self.store.list(self.a)))


class AccountWalletLobbyTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        path = Path(self.tmp.name)
        self.accounts = AccountStore()
        self.addCleanup(self.accounts.db.close)
        self.provider = FakeProvider()
        self.hooks = AiLobbyHooks(credential_store=JsonFileCredentialStore(b'M' * 32, path / 'wallet.json'),
                                 usage_tracker=UsageTracker(),
                                 provider_for=lambda _: self.provider)
        self.lobby = Lobby(accounts=self.accounts, hooks=self.hooks)
        self.a = self.login('fake-account-a')
        self.a2 = self.login('fake-account-a')
        self.b = self.login('fake-account-b')

    def login(self, sub):
        sid, out = self.lobby.hello('테스트 참가자', google_sub=sub)
        self.assertEqual('account', message(out, sid, 'welcome')['ai_wallet_scope'])
        self.lobby.handle(sid, {'type': 'ai_wallet_open'})
        return sid

    def add(self):
        out = self.lobby.handle(self.a, {'type': 'add_credential', 'alias': '가짜 키',
                                        'provider': 'gemini', 'secret': 'AIza_FAKE_LOBBY_KEY_12345678'})
        return message(out, self.a, 'ai_wallet')['added_credential_id'], out

    def test_same_account_sync_other_account_isolation_and_spoofed_open(self):
        cid, out = self.add()
        self.assertEqual(cid, message(out, self.a2, 'ai_wallet')['credentials'][0]['id'])
        self.assertEqual(
            message(out, self.a, 'ai_wallet')['default_connection'],
            {'credential_id': cid, 'model_key': 'gemini/gemini-4-hydrogen'},
        )
        self.assertNotIn('added_credential_id', message(out, self.a2, 'ai_wallet'))
        self.assertFalse(any(sid == self.b for sid, _ in out))
        out = self.lobby.handle(self.b, {'type': 'ai_wallet_open', 'account_id': self.lobby.sessions[self.a].account_id,
                                       'wallet_id': self.hooks.get_open_wallet(self.a).wallet_id, 'device_key': 'invalid'})
        self.assertEqual([], message(out, self.b, 'ai_wallet')['credentials'])
        for kind in ('update_credential', 'remove_credential', 'check_credential'):
            out = self.lobby.handle(self.b, {'type': kind, 'id': cid, 'alias': '변조'})
            message(out, self.b, 'error')
        self.assertEqual([], self.provider.complete_calls)

    def test_guest_and_logged_out_session_cannot_open_or_migrate(self):
        cid, _ = self.add()
        self.lobby.handle(self.a, {'type': 'logout'})
        for kind in ('ai_wallet_open', 'ai_wallet_migrate', 'remove_credential'):
            message(self.lobby.handle(self.a, {'type': kind, 'id': cid}), self.a, 'error')
        out = self.lobby.handle(self.a2, {'type': 'ai_wallet_open'})
        self.assertEqual(cid, message(out, self.a2, 'ai_wallet')['credentials'][0]['id'])

    def test_other_device_cannot_delete_key_in_active_game(self):
        cid, _ = self.add()
        self.lobby.handle(self.a, {'type': 'create_room', 'max_players': 2})
        out = self.lobby.handle(self.a, {'type': 'add_ai_seat', 'credential_id': cid,
                                       'model_key': 'gemini/gemini-4-hydrogen'})
        self.assertFalse(any(m.get('type') == 'error' for _, m in out), out)
        self.lobby.handle(self.a, {'type': 'start_game'})
        out = self.lobby.handle(self.a2, {'type': 'remove_credential', 'id': cid})
        self.assertIn('진행 중', message(out, self.a2, 'error')['message'])

    def test_removal_updates_other_device_waiting_room_and_wallet(self):
        cid, _ = self.add()
        self.lobby.handle(self.a, {'type': 'create_room', 'max_players': 2})
        self.lobby.handle(self.a, {'type': 'add_ai_seat', 'credential_id': cid,
                                 'model_key': 'gemini/gemini-4-hydrogen'})
        room = self.lobby.sessions[self.a].room
        self.assertEqual(1, len(self.hooks.get_ai_seats(room)))
        out = self.lobby.handle(self.a2, {'type': 'remove_credential', 'id': cid})
        self.assertEqual([], message(out, self.a, 'ai_wallet')['credentials'])
        self.assertIsNone(message(out, self.a, 'ai_wallet')['default_connection'])
        self.assertEqual([], self.hooks.get_ai_seats(room))

    def test_migration_ack_only_to_requester_and_secrets_not_returned(self):
        store = self.hooks.credential_store
        old = store.legacy.open_wallet(b'D' * 32)
        store.legacy.add(old, '이전 키', 'gemini', 'AIza_FAKE_MIGRATION_KEY_1234', {}, ['gemini/gemini-4-hydrogen'])
        out = self.lobby.handle(self.a, {'type': 'ai_wallet_migrate', 'wallet_id': old.wallet_id,
                                       'device_key': base64.b64encode(b'D' * 32).decode()})
        self.assertTrue(message(out, self.a, 'ai_wallet')['migration_complete'])
        self.assertNotIn('migration_complete', message(out, self.a2, 'ai_wallet'))
        self.assertNotIn('AIza_FAKE_MIGRATION_KEY_1234', json.dumps(out))
        self.assertEqual([], self.provider.complete_calls)


if __name__ == '__main__':
    unittest.main()
