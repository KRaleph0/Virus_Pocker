"""AI 좌석 검증, 표시 문자열 및 닉네임 배정 단위 테스트."""
import random
import unittest

from virus_poker.ai.catalog import load_catalog
from virus_poker.ai.credentials import CredentialSummary
from virus_poker.ai.levels import ReasoningLevel
from virus_poker.ai.nicknames import assign_nicknames
from virus_poker.ai.seat import (
    AiSeat,
    AiSeatStatus,
    display_subtitle,
    display_waiting_room_subtitle,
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
            models=[
                "gemini/gemini-3.8-flash",
                {
                    "key": "gemini/gemini-4.0-argon-preview",
                    "model_id": "gemini-4.0-argon-preview",
                    "label": "Gemini 4.0 Argon",
                    "supports_reasoning": True,
                },
            ],
            # 동적 모델 사용 성공은 무료 Flash 전용 프리셋과 분리해 검증한다.
            limits={"preset": "gemini_paid"},
        )

    def test_validate_new_seat_success_static_and_dynamic(self) -> None:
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
            "gemini/gemini-4.0-argon-preview",
            self.gemini_cred,
            ReasoningLevel.MEDIUM,
            catalog=self.catalog,
        )
        self.assertEqual(spec2.label, "Gemini 4.0 Argon")
        self.assertTrue(spec2.is_dynamic)
        self.assertEqual(level2, ReasoningLevel.MEDIUM)

    def test_validate_new_seat_rejects_invalid_inputs(self) -> None:
        """잘못된 모델 키, 인증 정보 없음, 잘못된 추론 수준 거부 검증."""
        # 1. 인증 정보 없음
        with self.assertRaises(ValueError):
            validate_new_seat("gemini/gemini-3.8-flash", None, "medium", catalog=self.catalog)

        # 2. 해당 인증 정보의 허용 모델 목록에 없는 모델 (다른 공급자 모델 등)
        with self.assertRaises(ValueError):
            validate_new_seat("openai/gpt-5.4-mini", self.gemini_cred, "medium", catalog=self.catalog)
        with self.assertRaises(ValueError):
            validate_new_seat("unknown/fake-model", self.gemini_cred, "medium", catalog=self.catalog)

        # 3. 잘못된 추론 수준 (max, minimal 등 비표준 값 거부)
        with self.assertRaises(ValueError):
            validate_new_seat("gemini/gemini-3.8-flash", self.gemini_cred, "max", catalog=self.catalog)

    def test_assign_nicknames_no_duplicates_and_overflow_suffix(self) -> None:
        """사람 닉네임 및 다른 AI와 겹치지 않게 배정되고 후보 소진 시 숫자가 붙는지 검증."""
        seats = [
            AiSeat(ai_id=f"a{i}", owner_sid="s1", owner_wallet="w1", model_key="gemini/gemini-3.8-flash", credential_id="c1")
            for i in range(6)
        ]
        taken = ["Riki", "Nova", "플레이어1"]
        names = assign_nicknames(seats, taken_names=taken, rng=random.Random(7))

        self.assertEqual(len(names), 6)
        self.assertEqual(len(set(names)), 6)
        for name in names:
            self.assertNotIn(name, taken)
        for seat, name in zip(seats, names):
            self.assertEqual(seat.nickname, name)

        # 후보 풀이 2개뿐이고 5명을 배정해야 하는 경우 '이름2', '이름3' 등으로 고유 배정
        small_pool = ["Riki", "Nova"]
        overflow_seats = [
            AiSeat(ai_id=f"b{i}", owner_sid="s1", owner_wallet="w1", model_key="gemini/gemini-3.8-flash", credential_id="c1")
            for i in range(5)
        ]
        overflow_names = assign_nicknames(
            overflow_seats,
            taken_names=["Riki"],
            rng=random.Random(1),
            pool=small_pool,
        )
        self.assertEqual(len(overflow_names), 5)
        self.assertEqual(len(set(overflow_names)), 5)
        self.assertNotIn("Riki", overflow_names)

    def test_display_subtitles_and_fallback_reasoning(self) -> None:
        """보조 설명 문자열 및 추론 미지원 폴백('모델명 · 기본') 표기 검증."""
        seat = AiSeat(
            ai_id="a1",
            owner_sid="s1",
            owner_wallet="w1",
            owner_nickname="semplicevita",
            model_key="gemini/gemini-3.8-flash",
            model_label="Gemini 3.8 Flash",
            icon_key="gemini",
            credential_id="c1",
            reasoning=ReasoningLevel.HIGH,
            nickname="Riki",
            status=AiSeatStatus.READY,
        )
        self.assertEqual(display_subtitle(seat), "Gemini 3.8 Flash · 높음")
        self.assertEqual(
            display_waiting_room_subtitle(seat),
            "Gemini 3.8 Flash · 높음 — semplicevita 추가",
        )

        # 추론 파라미터 비호환 폴백 시 '모델명 · 기본' 표시
        seat.supports_reasoning = False
        self.assertEqual(display_subtitle(seat), "Gemini 3.8 Flash · 기본")
        game_dict = seat.to_game_seat_dict()
        self.assertEqual(game_dict["reasoning"], "default")
        self.assertEqual(game_dict["subtitle"], "Gemini 3.8 Flash · 기본")


if __name__ == "__main__":
    unittest.main()
