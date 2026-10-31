"""AI Studio 이용 프리셋의 등록·재확인·수정·직접 검증 경계."""
from test_ai_lobby import AiLobbyTestBase, last
from virus_poker.ai.credentials import JsonFileCredentialStore, detect_provider_from_secret
from virus_poker.ai.model_policy import model_allowed
from virus_poker.ai.providers.base import DiscoveredModel
from virus_poker.ai.seat import validate_new_seat


FLASH = "gemini/gemini-3.8-flash"
ARGON = "gemini/gemini-4-argon"


class TestAiStudioPreset(AiLobbyTestBase):
    def registered(self):
        self.fake_provider.models.append(DiscoveredModel("gemini-extra", "추가 모델", True))
        sid, _, cid = self.connect_with_wallet("프리셋검증", secret="AQ.FakeStudioKey123456789012345")
        return sid, cid, self.hooks.get_open_wallet(sid)

    def test_aq_and_legacy_prefixes_are_detected(self):
        self.assertEqual(detect_provider_from_secret("AQ.FakeStudioKey123456789012345"), "gemini")
        self.assertEqual(detect_provider_from_secret(self.SECRET_GEMINI), "gemini")
        self.assertIsNone(detect_provider_from_secret("AQ-without-dot"))

    def test_free_registration_check_and_restart_keep_flash_only(self):
        sid, cid, wallet = self.registered()
        self.assertEqual(self.store.get(wallet, cid).models, [FLASH])
        result = self.handle(sid, {"type": "check_credential", "id": cid})
        self.assertEqual(last(result, sid, "ai_wallet")["credentials"][0]["models"], [FLASH])
        reopened = JsonFileCredentialStore(self.MASTER_KEY, self.store.path, self.clock)
        from virus_poker.ai.credentials import decode_key_bytes
        reopened_wallet = reopened.open_wallet(decode_key_bytes(self.DEVICE_KEY_A), wallet.wallet_id)
        self.assertEqual(reopened.get(reopened_wallet, cid).models, [FLASH])
        self.assertEqual(reopened.get(reopened_wallet, cid).limits["preset"], "gemini_free")
        reopened_wallet.close()

    def test_editing_counts_keeps_plan_and_explicit_paid_unlocks_argon(self):
        sid, cid, wallet = self.registered()
        self.handle(sid, {"type": "update_credential", "id": cid, "alias": "새 별칭",
                          "limits": {"preset": "custom", "rpm": 1, "rpd": 2, "per_game": 3}})
        cred = self.store.get(wallet, cid)
        self.assertEqual(cred.models, [FLASH])
        self.assertEqual(cred.limits["preset"], "gemini_free")
        self.assertEqual(cred.limits["rpm"], 1)
        self.handle(sid, {"type": "update_credential", "id": cid, "limits": {"preset": "gemini_paid"}})
        self.assertIn(ARGON, self.store.get(wallet, cid).models)
        self.handle(sid, {"type": "update_credential", "id": cid,
                          "limits": {"preset": "custom", "rpm": 4}})
        self.assertEqual(self.store.get(wallet, cid).limits["preset"], "gemini_paid")
        self.assertIn(ARGON, self.store.get(wallet, cid).models)
        self.handle(sid, {"type": "update_credential", "id": cid, "limits": {"preset": "gemini_free"}})
        self.assertEqual(self.store.get(wallet, cid).models, [FLASH])

    def test_free_probe_rejected_before_provider_call(self):
        sid, cid, _ = self.registered()
        for model_id in ("gemini-4-argon", ARGON, "models/gemini-4-argon", "gemini-extra"):
            out = self.handle(sid, {"type": "probe_ai_model", "credential_id": cid, "model_id": model_id})
            self.assertIn("무료 프리셋", last(out, sid, "error")["message"])
        self.assertEqual(self.fake_provider.probe_model_calls, [])
        self.handle(sid, {"type": "update_credential", "id": cid, "limits": {"preset": "gemini_paid"}})
        out = self.handle(sid, {"type": "probe_ai_model", "credential_id": cid, "model_id": "gemini-4-argon"})
        self.assertEqual(last(out, sid, "ai_model_probed")["model"]["key"], ARGON)

    def test_old_free_wallet_cannot_expose_or_use_paid_model(self):
        sid, cid, wallet = self.registered()
        self.store.update(wallet, cid, models=[FLASH, ARGON])
        summary = self.hooks._wallet_msg(sid, wallet)[1]
        self.assertEqual(summary["credentials"][0]["models"], [FLASH])
        with self.assertRaisesRegex(ValueError, "무료 프리셋"):
            validate_new_seat(ARGON, self.store.get(wallet, cid), "medium", self.catalog)

    def test_other_providers_are_not_subject_to_studio_plan(self):
        for provider in ("vertex", "openai", "anthropic"):
            self.assertTrue(model_allowed(provider, {"preset": "gemini_free"}, provider + "/test-model"))

    def test_plan_change_does_not_invalidate_existing_seat(self):
        sid, cid, wallet = self.registered()
        self.handle(sid, {"type": "update_credential", "id": cid, "limits": {"preset": "gemini_paid"}})
        self.handle(sid, {"type": "create_room", "max_players": 4})
        self.handle(sid, {"type": "add_ai_seat", "credential_id": cid, "model_key": ARGON})
        out = self.handle(sid, {"type": "update_credential", "id": cid, "limits": {"preset": "gemini_free"}})
        self.assertIn("좌석", last(out, sid, "error")["message"])
        self.assertEqual(self.store.get(wallet, cid).limits["preset"], "gemini_paid")
