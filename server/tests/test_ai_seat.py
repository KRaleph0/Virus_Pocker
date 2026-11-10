"""AI 좌석(NPC) 검증, 표시 문자열 및 연결 검증 단위 테스트."""
import unittest

from virus_poker.ai.catalog import load_catalog
from virus_poker.ai.credentials import CredentialSummary
from virus_poker.ai.levels import ReasoningLevel
from virus_poker.ai.npc import NPC_CATALOG, NPC_IDS, first_available_npc, get_npc, require_npc
from virus_poker.ai.seat import (
    AiSeat,
    AiSeatStatus,
    display_subtitle,
    display_waiting_room_subtitle,
    validate_connection,
    validate_new_seat,
)


class TestAiSeat(unittest.TestCase):
    def setUp(self) -> None:
        self.catalog = load_catalog()
        self.gemini_cred = CredentialSummary(
            id="cred_gem_1",
            wallet_id="w_1",
            alias="내 제미나이 키",
            provider="gemini",
            public_meta={"hint": "…1234"},
            models=["gemini/gemini-3.8-flash"],
        )
        self.vertex_cred = CredentialSummary(
            id="cred_vtx_1",
            wallet_id="w_1",
            alias="내 Vertex 키",
            provider="vertex",
            public_meta={"hint": "…5678"},
            models=[
                "vertex/gemini-4-argon",
                {
                    "key": "vertex/gemini-4.0-argon-preview",
                    "model_id": "gemini-4.0-argon-preview",
                    "label": "Gemini 4.0 Argon",
                    "supports_reasoning": True,
                },
            ],
        )

    def test_validate_new_seat_and_connection_static_and_dynamic(self) -> None:
        """정적 카탈로그 모델 및 인증 정보에 등록된 동적 모델 검증 성공."""
        spec1, level1 = validate_new_seat(
            "gemini/gemini-3.8-flash",
            self.gemini_cred,
            "high",
            catalog=self.catalog,
        )
        self.assertEqual(spec1.label, "Gemini 3.8 Flash")
        self.assertEqual(level1, ReasoningLevel.HIGH)

        spec2, level2 = validate_new_seat(
            "vertex/gemini-4.0-argon-preview",
            self.vertex_cred,
            ReasoningLevel.MEDIUM,
            catalog=self.catalog,
        )
        self.assertEqual(spec2.label, "Gemini 4.0 Argon")
        self.assertTrue(spec2.is_dynamic)
        self.assertEqual(level2, ReasoningLevel.MEDIUM)

        conn_spec = validate_connection(
            "vertex/gemini-4.0-argon-preview",
            self.vertex_cred,
            catalog=self.catalog,
        )
        self.assertEqual(conn_spec.key, "vertex/gemini-4.0-argon-preview")

    def test_validate_new_seat_rejects_invalid_inputs(self) -> None:
        """잘못된 모델 키, 인증 정보 없음, 잘못된 추론 수준 거부 검증."""
        with self.assertRaises(ValueError):
            validate_new_seat("gemini/gemini-3.8-flash", None, "medium", catalog=self.catalog)

        with self.assertRaises(ValueError):
            validate_new_seat("openai/gpt-5.4-mini", self.gemini_cred, "medium", catalog=self.catalog)
        with self.assertRaises(ValueError):
            validate_new_seat("unknown/fake-model", self.gemini_cred, "medium", catalog=self.catalog)

        with self.assertRaises(ValueError):
            validate_new_seat("gemini/gemini-3.8-flash", self.gemini_cred, "max", catalog=self.catalog)

    def test_npc_catalog_and_fixed_seat_identity(self) -> None:
        """고정 NPC 6인 카탈로그와 좌석 고정 이름·성향 라벨·자동 대리 부제 검증."""
        self.assertEqual(
            NPC_IDS,
            ("cipher", "raven", "luke", "byte", "jet", "mocha"),
        )
        self.assertEqual(len(NPC_CATALOG), 6)
        self.assertEqual(require_npc("CIPHER").name, "사이퍼")
        self.assertIsNone(get_npc("unknown_npc"))
        with self.assertRaises(ValueError):
            require_npc("unknown_npc")

        first_free = first_available_npc(["cipher", "raven"])
        self.assertIsNotNone(first_free)
        if first_free is not None:
            self.assertEqual(first_free.npc_id, "luke")
        self.assertIsNone(first_available_npc(NPC_IDS))

        seat = AiSeat(
            ai_id="a1",
            owner_sid="s1",
            owner_wallet="w1",
            owner_nickname="semplicevita",
            model_key="gemini/gemini-3.8-flash",
            model_label="Gemini 3.8 Flash",
            icon_key="gemini",
            credential_id="c1",
            npc_id="cipher",
            reasoning=ReasoningLevel.HIGH,
            status=AiSeatStatus.READY,
        )
        self.assertEqual(seat.nickname, "사이퍼")
        self.assertEqual(display_subtitle(seat), "집착형")
        self.assertEqual(
            display_waiting_room_subtitle(seat),
            "집착형 — semplicevita 추가",
        )
        room_dict = seat.to_room_dict()
        self.assertEqual(room_dict["npc_id"], "cipher")
        self.assertEqual(room_dict["npc_name"], "사이퍼")
        self.assertEqual(room_dict["npc_trait"], "집착형")
        self.assertEqual(room_dict["nickname"], "사이퍼")

        # 대리 진행(FALLBACK) 시 '성향 · 자동 대리' 표시
        seat.status = AiSeatStatus.FALLBACK
        self.assertEqual(display_subtitle(seat), "집착형 · 자동 대리")

        # 추론 파라미터 비호환 폴백 시에도 인게임 부제는 NPC 성향 라벨 유지
        seat.status = AiSeatStatus.READY
        seat.supports_reasoning = False
        game_dict = seat.to_game_seat_dict()
        self.assertEqual(game_dict["reasoning"], "default")
        self.assertEqual(game_dict["subtitle"], "집착형")
        self.assertEqual(game_dict["npc_id"], "cipher")
        self.assertEqual(game_dict["npc_name"], "사이퍼")
        self.assertEqual(game_dict["npc_trait"], "집착형")


if __name__ == "__main__":
    unittest.main()
