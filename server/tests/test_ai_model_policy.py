"""AI Studio 모델 정책(Gemini 4 Hydrogen 고정) 및 타 공급자 허용 경계 검증."""
from test_ai_lobby import AiLobbyTestBase, last
from virus_poker.ai.credentials import JsonFileCredentialStore, detect_provider_from_secret
from virus_poker.ai.model_policy import MODEL_NOT_ALLOWED_MESSAGE, filter_model_keys, model_allowed
from virus_poker.ai.providers.base import DiscoveredModel
from virus_poker.ai.seat import validate_new_seat


HYDROGEN = "gemini/gemini-4-hydrogen"
ARGON = "gemini/gemini-4-argon"


class TestAiStudioPolicy(AiLobbyTestBase):
    def registered(self):
        self.fake_provider.models.append(DiscoveredModel("gemini-extra", "추가 모델", True))
        sid, _, cid = self.connect_with_wallet("정책검증", secret="AQ.FakeStudioKey123456789012345")
        return sid, cid, self.hooks.get_open_wallet(sid)

    def test_aq_and_legacy_prefixes_are_detected(self):
        self.assertEqual(detect_provider_from_secret("AQ.FakeStudioKey123456789012345"), "gemini")
        self.assertEqual(detect_provider_from_secret(self.SECRET_GEMINI), "gemini")
        self.assertIsNone(detect_provider_from_secret("AQ-without-dot"))

    def test_registration_check_and_restart_keep_hydrogen_only_for_studio(self):
        sid, cid, wallet = self.registered()
        self.assertEqual(self.store.get(wallet, cid).models, [HYDROGEN])
        result = self.handle(sid, {"type": "check_credential", "id": cid})
        self.assertEqual(last(result, sid, "ai_wallet")["credentials"][0]["models"], [HYDROGEN])
        reopened = JsonFileCredentialStore(self.MASTER_KEY, self.store.path, self.clock)
        from virus_poker.ai.credentials import decode_key_bytes
        reopened_wallet = reopened.open_wallet(decode_key_bytes(self.DEVICE_KEY_A), wallet.wallet_id)
        self.assertEqual(reopened.get(reopened_wallet, cid).models, [HYDROGEN])
        reopened_wallet.close()

    def test_studio_probe_rejects_non_hydrogen_before_provider_call(self):
        sid, cid, _ = self.registered()
        for model_id in ("gemini-4-argon", ARGON, "models/gemini-4-argon", "gemini-extra"):
            out = self.handle(sid, {"type": "probe_ai_model", "credential_id": cid, "model_id": model_id})
            self.assertEqual(last(out, sid, "error")["message"], MODEL_NOT_ALLOWED_MESSAGE)
        self.assertEqual(self.fake_provider.probe_model_calls, [])

    def test_old_studio_wallet_cannot_expose_or_use_non_hydrogen_model(self):
        sid, cid, wallet = self.registered()
        self.store.update(wallet, cid, models=[HYDROGEN, ARGON])
        summary = self.hooks._wallet_msg(sid, wallet)[1]
        self.assertEqual(summary["credentials"][0]["models"], [HYDROGEN])
        with self.assertRaisesRegex(ValueError, "Gemini 4 Hydrogen"):
            validate_new_seat(ARGON, self.store.get(wallet, cid), "low", self.catalog)

    def test_other_providers_allow_all_models(self):
        for provider in ("vertex", "openai", "anthropic"):
            self.assertTrue(model_allowed(provider, provider + "/test-model"))
        self.assertTrue(model_allowed("gemini", HYDROGEN))
        self.assertFalse(model_allowed("gemini", ARGON))
        self.assertEqual(filter_model_keys("gemini", [HYDROGEN, ARGON]), [HYDROGEN])
