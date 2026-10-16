"""ai/errors.py 단위 테스트 — 오류 분류 및 처리 정책 검증."""
import unittest

from virus_poker.ai.errors import AiError, AiErrorKind, ERROR_POLICIES


class TestAiErrors(unittest.TestCase):
    def test_error_policies(self):
        # 1. AUTH: 재시도 불가, 영구 봇, 소유자 알림
        p_auth = ERROR_POLICIES[AiErrorKind.AUTH]
        self.assertFalse(p_auth.retry_allowed)
        self.assertTrue(p_auth.permanent_bot)
        self.assertTrue(p_auth.notify_owner)

        # 2. LIMIT: 재시도 불가, 영구 봇, 소유자 알림
        p_limit = ERROR_POLICIES[AiErrorKind.LIMIT]
        self.assertFalse(p_limit.retry_allowed)
        self.assertTrue(p_limit.permanent_bot)
        self.assertTrue(p_limit.notify_owner)

        # 3. MODEL: 재시도 불가, 영구 봇, 소유자 알림
        p_model = ERROR_POLICIES[AiErrorKind.MODEL]
        self.assertFalse(p_model.retry_allowed)
        self.assertTrue(p_model.permanent_bot)
        self.assertTrue(p_model.notify_owner)

        # 4. TEMPORARY: 1회 재시도 허용, 이번 턴만 봇, 소유자 개별 알림 없음
        p_temp = ERROR_POLICIES[AiErrorKind.TEMPORARY]
        self.assertTrue(p_temp.retry_allowed)
        self.assertFalse(p_temp.permanent_bot)
        self.assertFalse(p_temp.notify_owner)

        # 5. OUTPUT: 재시도 불가, 이번 턴만 봇, 소유자 개별 알림 없음
        p_output = ERROR_POLICIES[AiErrorKind.OUTPUT]
        self.assertFalse(p_output.retry_allowed)
        self.assertFalse(p_output.permanent_bot)
        self.assertFalse(p_output.notify_owner)

    def test_ai_error_creation_and_repr(self):
        secret_leak = "sk-proj-super-secret-api-key-12345"
        err = AiError(
            kind=AiErrorKind.AUTH,
            user_message="인증에 실패했습니다.",
            raw_error={"sensitive_header": secret_leak},
            is_reasoning_param_error=False,
        )

        self.assertEqual(err.kind, AiErrorKind.AUTH)
        self.assertEqual(err.user_message, "인증에 실패했습니다.")
        self.assertFalse(err.is_reasoning_param_error)
        self.assertTrue(err.policy.permanent_bot)

        # repr에 raw_error나 비밀키가 누출되지 않는지 확인
        repr_str = repr(err)
        self.assertNotIn(secret_leak, repr_str)
        self.assertIn("AUTH", repr_str)

    def test_reasoning_param_error_flag(self):
        err = AiError(
            kind=AiErrorKind.MODEL,
            user_message="추론 파라미터가 지원되지 않습니다.",
            is_reasoning_param_error=True,
        )
        self.assertTrue(err.is_reasoning_param_error)


if __name__ == "__main__":
    unittest.main()
