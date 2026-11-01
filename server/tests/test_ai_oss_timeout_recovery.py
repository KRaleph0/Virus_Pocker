"""GPT OSS 타임아웃/재시도 한도 회귀 테스트. 실제 API 호출 없음."""
from pathlib import Path
import tempfile
import unittest

from virus_poker.ai.catalog import load_catalog
from virus_poker.ai.errors import AiError, AiErrorKind
from virus_poker.ai.levels import ReasoningLevel
from virus_poker.ai.limits import LimitConfig, UsageLimiter
from virus_poker.ai.runner import AiRunner
from virus_poker.ai.seat import AiSeat
from virus_poker.ai.providers.base import ProviderResult


class FakeClock:
    def __init__(self):
        self.now = 10_000.0
    def __call__(self):
        return self.now
    async def sleep(self, seconds):
        self.now += seconds


class SlowFailingProvider:
    def __init__(self, clock):
        self.clock = clock
        self.calls = []
    async def complete(self, req, secret):
        self.calls.append(req)
        self.clock.now += req.timeout_s
        raise AiError(AiErrorKind.TEMPORARY, "simulated timeout")


class TestOssTimeoutRecovery(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        self.tmpdir = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmpdir.cleanup)
        self.clock = FakeClock()
        self.provider = SlowFailingProvider(self.clock)
        self.limiter = UsageLimiter(
            storage_path=Path(self.tmpdir.name) / "usage.json",
            clock=self.clock,
            sleep=self.clock.sleep,
        )
        self.catalog = load_catalog()
        self.runner = AiRunner(
            submit=lambda *args: None,
            provider_for=lambda model: self.provider,
            open_secret=lambda *args: "test-only",
            limiter=self.limiter,
            catalog=self.catalog,
            clock=self.clock,
            sleep=self.clock.sleep,
        )
        self.seat = AiSeat(
            ai_id="oss-test", owner_sid="owner", owner_wallet="w",
            credential_id="credential", model_key="vertex/openai/gpt-oss-120b-maas",
            reasoning=ReasoningLevel.MEDIUM, nickname="Turing",
        )
        self.limits = LimitConfig(preset="custom", rpm=15, rpd=300, per_game=50)
        self.runner.register_seat(self.seat, game_id="game", limits=self.limits)
        self.state = self.runner._seats[self.seat.session_id]

    async def invoke(self, deadline_seconds):
        return await self.runner._invoke_with_fallback_and_retry(
            provider=self.provider, st=self.state,
            system="test", user="test", req_reasoning=ReasoningLevel.MEDIUM,
            reasoning_snapshot=ReasoningLevel.MEDIUM,
            secret="test-only", deadline=self.clock.now + deadline_seconds,
        )

    async def test_gpt_oss_medium_timeout_is_75_seconds(self):
        self.assertEqual(self.state.model_spec.timeout_s["medium"], 75)

    async def test_simulated_50_second_model_finishes_with_90_second_turn(self):
        # Synthetic provider time only; no network, no real 50-second wait.
        class DelayedSuccess:
            def __init__(self, clock):
                self.clock = clock
                self.calls = []
            async def complete(self, req, secret):
                self.calls.append(req)
                assert req.timeout_s >= 50
                self.clock.now += 50
                return ProviderResult(text='{"action":"declare","says_true":true}', model_id=req.model.model_id)

        delayed = DelayedSuccess(self.clock)
        self.provider = delayed
        outcome = await self.runner._invoke_with_fallback_and_retry(
            provider=delayed, st=self.state,
            system="test", user="test", req_reasoning=ReasoningLevel.MEDIUM,
            reasoning_snapshot=ReasoningLevel.MEDIUM,
            secret="test-only", deadline=self.clock.now + 87,
        )
        self.assertIn('"declare"', outcome.text)
        self.assertEqual(len(delayed.calls), 1)
        self.assertEqual(self.clock.now, 10050)

    async def test_35_second_timeout_never_starts_7_second_retry(self):
        # 42-second deadline; 35 sec attempt, 7 sec remain. No second paid request.
        self.state.model_spec.timeout_s["medium"] = 35
        with self.assertRaises(AiError) as ctx:
            await self.invoke(42)
        self.assertEqual(ctx.exception.kind, AiErrorKind.TEMPORARY)
        self.assertEqual(len(self.provider.calls), 1)

    async def test_retry_blocked_by_rpm_keeps_original_temporary_error(self):
        # First attempt exhausts single RPM slot, second is blocked by local RPM.
        self.state.model_spec.timeout_s["medium"] = 5
        self.state.limits = LimitConfig(preset="custom", rpm=1, rpd=300, per_game=50)
        allowed = await self.limiter.acquire(
            credential_id="credential", game_id="game", deadline=self.clock.now + 1,
            limits=self.state.limits,
        )
        self.assertNotEqual(type(allowed).__name__, "LimitReached")
        with self.assertRaises(AiError) as ctx:
            await self.invoke(42)
        self.assertEqual(ctx.exception.kind, AiErrorKind.TEMPORARY)
        self.assertEqual(len(self.provider.calls), 1)


if __name__ == "__main__":
    unittest.main()
