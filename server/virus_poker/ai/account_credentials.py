"""로그인 계정에 귀속되는 암호화 AI 지갑. 마스터 키는 DB와 별도로 보관한다."""
from __future__ import annotations

import base64
from contextlib import contextmanager
import hashlib
import hmac
import json
from pathlib import Path
import secrets
import sqlite3
import time

from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.kdf.hkdf import HKDF

from .credentials import (
    ALIAS_MAX_LEN, CredentialError, CredentialCryptoError, CredentialNotFoundError,
    DuplicateCredentialError, OpenWallet, StoredCredential, compute_key_fingerprint,
    encrypt, decrypt, validate_and_extract_meta,
    _new_default_connection, _normalize_default_connection,
)


class AccountWallet(OpenWallet):
    __slots__ = ("account_id",)

    def __init__(self, account_id, wallet_id, wallet_key, opened_at):
        super().__init__(wallet_id, wallet_key, opened_at)
        self.account_id = account_id


class AccountCredentialStore:
    """각 변경을 트랜잭션으로 저장하고 재접속 시 같은 계정의 지갑을 연다."""

    def __init__(self, master_key: bytes, path: Path | str, legacy=None, clock=time.time):
        if not isinstance(master_key, bytes) or len(master_key) != 32:
            raise CredentialCryptoError("서버 암호화 키가 올바르지 않습니다.")
        self._master_key = master_key
        self.path = Path(path)
        self.legacy = legacy
        self._clock = clock
        self.path.parent.mkdir(parents=True, exist_ok=True)
        with self._db() as db:
            db.executescript("""
                CREATE TABLE IF NOT EXISTS wallets (
                    wallet_id TEXT PRIMARY KEY, account_id TEXT UNIQUE NOT NULL,
                    verifier TEXT NOT NULL, key_version INTEGER NOT NULL);
                CREATE TABLE IF NOT EXISTS credentials (
                    id TEXT PRIMARY KEY, wallet_id TEXT NOT NULL REFERENCES wallets(wallet_id),
                    fingerprint TEXT NOT NULL, payload TEXT NOT NULL,
                    UNIQUE(wallet_id, fingerprint));
                CREATE TABLE IF NOT EXISTS migrations (
                    legacy_id TEXT PRIMARY KEY, wallet_id TEXT NOT NULL REFERENCES wallets(wallet_id),
                    imported_count INTEGER NOT NULL);
                CREATE TABLE IF NOT EXISTS wallet_settings (
                    wallet_id TEXT PRIMARY KEY REFERENCES wallets(wallet_id),
                    default_connection TEXT);
            """)

    @contextmanager
    def _db(self):
        db = None
        try:
            db = sqlite3.connect(self.path, timeout=10)
            db.execute("PRAGMA foreign_keys=ON")
            db.execute("BEGIN IMMEDIATE")
            yield db
            db.commit()
        except sqlite3.Error:
            if db is not None:
                db.rollback()
            raise CredentialError("AI 지갑 저장소를 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.") from None
        except BaseException:
            if db is not None:
                db.rollback()
            raise
        finally:
            if db is not None:
                db.close()

    def _key(self, account_id, wallet_id):
        return HKDF(algorithm=hashes.SHA256(), length=32,
                    salt=wallet_id.encode(),
                    info=b"vp-account-wallet-v1\x00" + account_id.encode()).derive(self._master_key)

    @staticmethod
    def _verifier(key):
        return hmac.new(key, b"vp-account-wallet-verify-v1", hashlib.sha256).hexdigest()

    def open_account_wallet(self, account_id: str):
        if not isinstance(account_id, str) or not account_id:
            raise CredentialCryptoError("로그인 계정이 필요합니다.")
        with self._db() as db:
            row = db.execute("SELECT wallet_id, verifier, key_version FROM wallets WHERE account_id=?",
                             (account_id,)).fetchone()
            if row is None:
                wid = "aw_" + secrets.token_urlsafe(18)
                key = self._key(account_id, wid)
                db.execute("INSERT INTO wallets VALUES (?,?,?,1)",
                           (wid, account_id, self._verifier(key)))
            else:
                wid, verifier, version = row
                key = self._key(account_id, wid)
                if version != 1 or not hmac.compare_digest(verifier, self._verifier(key)):
                    raise CredentialCryptoError("계정 지갑을 복호화할 수 없습니다.")
        return AccountWallet(account_id, wid, key, self._clock())

    def open_wallet(self, device_key, wallet_id=None):
        raise CredentialCryptoError("로그인 계정으로 지갑을 열어 주세요.")

    def _check(self, db, wallet):
        if not isinstance(wallet, AccountWallet) or wallet.is_closed:
            raise CredentialCryptoError("로그인 계정의 열린 지갑이 필요합니다.")
        row = db.execute("SELECT verifier, key_version FROM wallets WHERE wallet_id=? AND account_id=?",
                         (wallet.wallet_id, wallet.account_id)).fetchone()
        if row is None or row[1] != 1 or not hmac.compare_digest(row[0], self._verifier(wallet.wallet_key)):
            raise CredentialCryptoError("계정 지갑 소유권을 확인할 수 없습니다.")

    def _record(self, db, wallet, cid):
        row = db.execute("SELECT payload FROM credentials WHERE wallet_id=? AND id=?",
                         (wallet.wallet_id, cid)).fetchone()
        if row is None:
            raise CredentialNotFoundError("해당 인증 정보를 찾을 수 없습니다.")
        try:
            record = StoredCredential.from_storage_dict(json.loads(row[0]))
            if record.id != cid or record.wallet_id != wallet.wallet_id or record.key_version != 1:
                raise ValueError()
            return record
        except (ValueError, TypeError, KeyError):
            raise CredentialCryptoError("저장된 인증 정보가 손상되었습니다.") from None

    @staticmethod
    def _aad(wallet, record):
        # 공급자와 연결 위치도 인증하여 DB 변조로 비밀의 전송 대상을 바꿀 수 없게 한다.
        return json.dumps(["vp-account-credential", wallet.account_id, wallet.wallet_id,
                           record.id, record.key_version, record.provider, record.public_meta],
                          sort_keys=True, separators=(",", ":")).encode()

    def _write(self, db, record):
        db.execute("INSERT INTO credentials VALUES (?,?,?,?) ON CONFLICT(id) DO UPDATE SET payload=excluded.payload",
                   (record.id, record.wallet_id, record.key_fingerprint,
                    json.dumps(record.to_storage_dict(), ensure_ascii=False)))

    def _new_record(self, wallet, alias, provider, secret, public_meta, models, cid=None):
        alias = (alias or "").strip()[:ALIAS_MAX_LEN]
        if not alias:
            raise CredentialError("인증 정보 별칭을 입력해 주세요.")
        meta = validate_and_extract_meta(provider, secret, public_meta)
        record = StoredCredential(
            id=cid or "cred_" + secrets.token_urlsafe(18), wallet_id=wallet.wallet_id,
            alias=alias, provider=provider, key_fingerprint=compute_key_fingerprint(self._master_key, secret),
            public_meta=meta, models=list(models or []),
            ciphertext="", nonce="", created_at=self._clock())
        cipher, nonce = encrypt(wallet.wallet_key, secret.strip(), self._aad(wallet, record))
        record.ciphertext = base64.b64encode(cipher).decode("ascii")
        record.nonce = base64.b64encode(nonce).decode("ascii")
        return record

    def add(self, wallet, alias, provider, secret, public_meta, models):
        with self._db() as db:
            self._check(db, wallet)
            record = self._new_record(wallet, alias, provider, secret, public_meta, models)
            if db.execute("SELECT 1 FROM credentials WHERE wallet_id=? AND fingerprint=?",
                          (wallet.wallet_id, record.key_fingerprint)).fetchone():
                raise DuplicateCredentialError("이미 이 지갑에 등록된 동일한 인증 키가 있습니다.")
            self._write(db, record)
            return record.to_summary()

    def list(self, wallet):
        with self._db() as db:
            self._check(db, wallet)
            ids = db.execute("SELECT id FROM credentials WHERE wallet_id=? ORDER BY rowid", (wallet.wallet_id,)).fetchall()
            return [self._record(db, wallet, row[0]).to_summary() for row in ids]

    def get(self, wallet, credential_id):
        with self._db() as db:
            self._check(db, wallet)
            try:
                return self._record(db, wallet, credential_id).to_summary()
            except CredentialNotFoundError:
                return None

    def update(self, wallet, credential_id, alias=None, models=None, last_status=None):
        with self._db() as db:
            self._check(db, wallet)
            record = self._record(db, wallet, credential_id)
            if alias is not None:
                record.alias = alias.strip()[:ALIAS_MAX_LEN]
                if not record.alias:
                    raise CredentialError("인증 정보 별칭은 비워 둘 수 없습니다.")
            if models is not None:
                record.models = list(models)
            if last_status is not None:
                record.last_status = str(last_status)
            self._write(db, record)
            return record.to_summary()

    def remove(self, wallet, credential_id):
        with self._db() as db:
            self._check(db, wallet)
            self._record(db, wallet, credential_id)
            db.execute("DELETE FROM credentials WHERE wallet_id=? AND id=?", (wallet.wallet_id, credential_id))
            # 삭제한 인증 정보를 가리키던 기본 연결은 함께 해제한다.
            if (self._read_default(db, wallet) or {}).get("credential_id") == credential_id:
                db.execute("DELETE FROM wallet_settings WHERE wallet_id=?", (wallet.wallet_id,))

    @staticmethod
    def _read_default(db, wallet):
        row = db.execute("SELECT default_connection FROM wallet_settings WHERE wallet_id=?",
                         (wallet.wallet_id,)).fetchone()
        if row is None or not row[0]:
            return None
        try:
            return _normalize_default_connection(json.loads(row[0]))
        except ValueError:
            return None

    def get_default_connection(self, wallet):
        with self._db() as db:
            self._check(db, wallet)
            return self._read_default(db, wallet)

    def set_default_connection(self, wallet, credential_id, model_key=None):
        conn = _new_default_connection(credential_id, model_key)
        with self._db() as db:
            self._check(db, wallet)
            if conn is None:
                db.execute("DELETE FROM wallet_settings WHERE wallet_id=?", (wallet.wallet_id,))
                return None
            self._record(db, wallet, conn["credential_id"])
            db.execute("INSERT INTO wallet_settings VALUES (?,?) "
                       "ON CONFLICT(wallet_id) DO UPDATE SET default_connection=excluded.default_connection",
                       (wallet.wallet_id, json.dumps(conn, ensure_ascii=False)))
            return dict(conn)

    def open_secret(self, wallet, credential_id):
        with self._db() as db:
            self._check(db, wallet)
            record = self._record(db, wallet, credential_id)
            try:
                plain = decrypt(wallet.wallet_key, base64.b64decode(record.ciphertext, validate=True),
                                base64.b64decode(record.nonce, validate=True), self._aad(wallet, record))
            except (ValueError, TypeError):
                raise CredentialCryptoError("저장된 암호문이 손상되었습니다.") from None
            record.last_used_at = self._clock()
            self._write(db, record)
            return plain

    def migrate(self, wallet, legacy_id, device_key):
        if self.legacy is None or not isinstance(legacy_id, str) or not legacy_id.strip():
            raise CredentialError("가져올 기기 지갑이 없습니다.")
        # 구형 저장소도 ID 양끝 공백을 제거하므로 귀속 기록에 같은 정규형을 사용한다.
        legacy_id = legacy_id.strip()
        old = self.legacy.open_wallet(device_key, legacy_id)
        try:
            with self._db() as db:
                self._check(db, wallet)
                claimed = db.execute("SELECT wallet_id, imported_count FROM migrations WHERE legacy_id=?", (legacy_id,)).fetchone()
                if claimed:
                    if claimed[0] != wallet.wallet_id:
                        raise CredentialError("이미 다른 계정으로 가져온 기기 지갑입니다.")
                    return claimed[1]
                count = 0
                for summary in self.legacy.list(old):
                    secret = self.legacy.open_secret(old, summary.id)
                    record = self._new_record(wallet, summary.alias, summary.provider, secret,
                                              summary.public_meta, summary.models, summary.id)
                    # 이미 등록된 동일 키는 중복 등록하지 않는다.
                    if db.execute("SELECT 1 FROM credentials WHERE wallet_id=? AND fingerprint=?",
                                  (wallet.wallet_id, record.key_fingerprint)).fetchone():
                        continue
                    if db.execute("SELECT 1 FROM credentials WHERE id=?", (record.id,)).fetchone():
                        raise CredentialError("기존 인증 정보의 식별자가 충돌합니다.")
                    self._write(db, record)
                    count += 1
                db.execute("INSERT INTO migrations VALUES (?,?,?)", (legacy_id, wallet.wallet_id, count))
                return count
        finally:
            old.close()
