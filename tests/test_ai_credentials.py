"""AI 이중 키 암호화, 지갑, 기본 연결 및 자격증명 저장소 단위 테스트."""
import json
import os
from pathlib import Path
import tempfile
import unittest

from virus_poker.ai.credentials import (
    CredentialCryptoError,
    CredentialError,
    CredentialNotFoundError,
    CredentialStore,
    DuplicateCredentialError,
    JsonFileCredentialStore,
    build_aad,
    decode_key_bytes,
    decrypt,
    derive_wallet_auth_token,
    derive_wallet_key,
    encrypt,
    mask_hint,
    validate_and_extract_meta,
)


class TestAiCredentials(unittest.TestCase):
    def setUp(self) -> None:
        self.master_key = b"\x11" * 32
        self.other_master_key = b"\x22" * 32
        self.device_key = b"\xaa" * 32
        self.other_device_key = b"\xbb" * 32
        self.wallet_id = "w_test_wallet_01"
        self.other_wallet_id = "w_test_wallet_02"
        self.cred_id = "cred_001"
        self.other_cred_id = "cred_002"
        self.secret_api_key = "AIzaSyTestSecretKeyValue9876XyZ1"

    def test_hkdf_domain_separation_and_determinism(self) -> None:
        """동일 입력에 대해 결정론적 파생 및 암복호화 키와 인증 토큰 간 도메인 분리 검증."""
        enc_key_1 = derive_wallet_key(self.master_key, self.device_key, self.wallet_id)
        enc_key_2 = derive_wallet_key(self.master_key, self.device_key, self.wallet_id)
        auth_tok = derive_wallet_auth_token(self.master_key, self.device_key, self.wallet_id)

        self.assertEqual(len(enc_key_1), 32)
        self.assertEqual(enc_key_1, enc_key_2)
        self.assertNotEqual(enc_key_1, auth_tok)

        self.assertNotEqual(
            enc_key_1,
            derive_wallet_key(self.other_master_key, self.device_key, self.wallet_id),
        )
        self.assertNotEqual(
            enc_key_1,
            derive_wallet_key(self.master_key, self.other_device_key, self.wallet_id),
        )
        self.assertNotEqual(
            enc_key_1,
            derive_wallet_key(self.master_key, self.device_key, self.other_wallet_id),
        )

    def test_encrypt_decrypt_round_trip_and_isolation(self) -> None:
        """암호화 → 복호화 왕복 성공 및 다른 키/wallet_id/credential_id(AAD) 복호화 실패 검증."""
        wkey = derive_wallet_key(self.master_key, self.device_key, self.wallet_id)
        aad = build_aad(self.wallet_id, self.cred_id)

        ciphertext, nonce = encrypt(wkey, self.secret_api_key, aad)
        self.assertNotIn(self.secret_api_key.encode("utf-8"), ciphertext)

        recovered = decrypt(wkey, ciphertext, nonce, aad)
        self.assertEqual(recovered, self.secret_api_key)

        wrong_dev_key = derive_wallet_key(self.master_key, self.other_device_key, self.wallet_id)
        with self.assertRaises(CredentialCryptoError):
            decrypt(wrong_dev_key, ciphertext, nonce, aad)

        wrong_master_key = derive_wallet_key(self.other_master_key, self.device_key, self.wallet_id)
        with self.assertRaises(CredentialCryptoError):
            decrypt(wrong_master_key, ciphertext, nonce, aad)

        wrong_wallet_key = derive_wallet_key(self.master_key, self.device_key, self.other_wallet_id)
        with self.assertRaises(CredentialCryptoError):
            decrypt(wrong_wallet_key, ciphertext, nonce, aad)
        with self.assertRaises(CredentialCryptoError):
            decrypt(wkey, ciphertext, nonce, build_aad(self.other_wallet_id, self.cred_id))

        with self.assertRaises(CredentialCryptoError):
            decrypt(wkey, ciphertext, nonce, build_aad(self.wallet_id, self.other_cred_id))

    def test_store_lifecycle_default_connection_and_no_secret_in_file_or_repr(self) -> None:
        """JsonFileCredentialStore 수명주기, 기본 연결 저장·해제, 중복 등록 방지, 비밀 미노출 검증."""
        with tempfile.TemporaryDirectory() as tmpdir:
            store_path = Path(tmpdir) / "ai_wallets.json"
            clock_val = [1000.0]
            store = JsonFileCredentialStore(
                master_key=self.master_key,
                path=store_path,
                clock=lambda: clock_val[0],
            )
            self.assertIsInstance(store, CredentialStore)

            wallet = store.open_wallet(self.device_key)
            reopened = store.open_wallet(self.device_key, wallet_id=wallet.wallet_id)
            self.assertEqual(wallet.wallet_id, reopened.wallet_id)
            self.assertIsNone(store.get_default_connection(wallet))

            with self.assertRaises(CredentialCryptoError):
                store.open_wallet(self.other_device_key, wallet_id=wallet.wallet_id)

            summary = store.add(
                wallet=wallet,
                alias="내 제미나이 키",
                provider="gemini",
                secret=self.secret_api_key,
                public_meta=None,
                models=["gemini/gemini-3.8-flash"],
            )
            self.assertEqual(summary.alias, "내 제미나이 키")
            self.assertEqual(summary.public_meta.get("hint"), "…XyZ1")
            self.assertNotIn("limits", summary.to_dict())

            # 기본 연결 설정 및 조회
            saved_conn = store.set_default_connection(wallet, summary.id, "gemini/gemini-3.8-flash")
            self.assertEqual(
                saved_conn,
                {"credential_id": summary.id, "model_key": "gemini/gemini-3.8-flash"},
            )
            self.assertEqual(store.get_default_connection(wallet), saved_conn)

            with self.assertRaises(DuplicateCredentialError):
                store.add(
                    wallet=wallet,
                    alias="중복 키 별칭",
                    provider="gemini",
                    secret=self.secret_api_key,
                    public_meta=None,
                    models=["gemini/gemini-3.8-flash"],
                )

            raw_file_text = store_path.read_text(encoding="utf-8")
            self.assertNotIn(self.secret_api_key, raw_file_text)
            self.assertNotIn(self.master_key.hex(), raw_file_text)
            self.assertNotIn(self.device_key.hex(), raw_file_text)
            self.assertNotIn(wallet.wallet_key.hex(), raw_file_text)

            for obj_repr in (
                repr(wallet),
                str(wallet),
                repr(store),
                repr(summary),
                json.dumps(summary.to_dict()),
            ):
                self.assertNotIn(self.secret_api_key, obj_repr)
                self.assertNotIn(wallet.wallet_key.hex(), obj_repr)

            # 서버 재시작 시뮬레이션: 새 store 인스턴스에서 복호화 및 기본 연결 유지 확인
            clock_val[0] = 1050.0
            store2 = JsonFileCredentialStore(
                master_key=self.master_key,
                path=store_path,
                clock=lambda: clock_val[0],
            )
            wallet2 = store2.open_wallet(self.device_key, wallet_id=wallet.wallet_id)
            decrypted = store2.open_secret(wallet2, summary.id)
            self.assertEqual(decrypted, self.secret_api_key)
            self.assertEqual(store2.get_default_connection(wallet2), saved_conn)

            updated_info = store2.get(wallet2, summary.id)
            self.assertIsNotNone(updated_info)
            self.assertEqual(updated_info.last_used_at, 1050.0)

            wallet2.close()
            self.assertTrue(wallet2.is_closed)
            with self.assertRaises(CredentialCryptoError):
                store2.open_secret(wallet2, summary.id)

    def test_cross_wallet_isolation_and_default_connection_cleared_on_remove(self) -> None:
        """다른 지갑의 인증 정보 격리 및 기본 연결 참조 인증 정보 삭제 시 자동 해제 검증."""
        with tempfile.TemporaryDirectory() as tmpdir:
            store = JsonFileCredentialStore(
                master_key=self.master_key,
                path=Path(tmpdir) / "ai_wallets.json",
            )
            wallet_a = store.open_wallet(self.device_key)
            wallet_b = store.open_wallet(self.other_device_key)

            cred_a = store.add(
                wallet=wallet_a,
                alias="A의 키",
                provider="openai",
                secret="sk-proj-WalletASecretKey1234567890",
                public_meta=None,
                models=["openai/gpt-5.4-mini"],
            )
            store.set_default_connection(wallet_a, cred_a.id, "openai/gpt-5.4-mini")

            self.assertEqual(len(store.list(wallet_b)), 0)
            self.assertIsNone(store.get(wallet_b, cred_a.id))
            self.assertIsNone(store.get_default_connection(wallet_b))

            with self.assertRaises(CredentialNotFoundError):
                store.open_secret(wallet_b, cred_a.id)
            with self.assertRaises(CredentialNotFoundError):
                store.update(wallet_b, cred_a.id, alias="탈취 시도")
            with self.assertRaises(CredentialNotFoundError):
                store.remove(wallet_b, cred_a.id)
            with self.assertRaises(CredentialNotFoundError):
                store.set_default_connection(wallet_b, cred_a.id, "openai/gpt-5.4-mini")

            updated = store.update(wallet_a, cred_a.id, alias="A의 수정된 키")
            self.assertEqual(updated.alias, "A의 수정된 키")
            store.remove(wallet_a, cred_a.id)
            self.assertEqual(len(store.list(wallet_a)), 0)
            self.assertIsNone(store.get_default_connection(wallet_a))

    def test_vertex_service_account_validation_and_mask_hint(self) -> None:
        """Vertex 서비스 계정 JSON 형식 검증 및 private_key 미포함 확인."""
        valid_sa = json.dumps({
            "type": "service_account",
            "project_id": "my-gcp-proj-01",
            "private_key_id": "abcdef1234567890fedcba9876543210",
            "private_key": "-----BEGIN PRIVATE KEY-----\nMIIEvgIBADANBgkqhkiG9w0BAQEFAASCBKgwggSkAgEAAoIBAQC\n-----END PRIVATE KEY-----\n",
            "client_email": "vp-runner@my-gcp-proj-01.iam.gserviceaccount.com",
            "token_uri": "https://oauth2.googleapis.com/token",
        })
        meta = validate_and_extract_meta("vertex", valid_sa, {"location": "us-central1"})
        self.assertEqual(meta["project_id"], "my-gcp-proj-01")
        self.assertEqual(meta["client_email"], "vp-runner@my-gcp-proj-01.iam.gserviceaccount.com")
        self.assertEqual(meta["location"], "us-central1")
        self.assertEqual(meta["hint"], "…3210")
        self.assertNotIn("private_key", json.dumps(meta))

        invalid_sa = json.dumps({"type": "service_account", "project_id": "only-proj"})
        with self.assertRaises(CredentialError):
            validate_and_extract_meta("vertex", invalid_sa)

        self.assertEqual(mask_hint("short"), "…****")
        self.assertEqual(mask_hint("sk-1234567890abcd"), "…abcd")

    def test_decode_key_bytes(self) -> None:
        """hex 및 base64 키 문자열 디코딩 검증."""
        raw = os.urandom(32)
        self.assertEqual(decode_key_bytes(raw.hex()), raw)
        import base64
        b64 = base64.urlsafe_b64encode(raw).decode("ascii")
        self.assertEqual(decode_key_bytes(b64), raw)
        with self.assertRaises(CredentialError):
            decode_key_bytes("too_short")


if __name__ == "__main__":
    unittest.main()
