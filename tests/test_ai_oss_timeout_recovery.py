"""장기 타임아웃(75초) 및 짧은 잔여 시간 재시도 억제 회귀 테스트. 실제 API 호출 없음."""
import unittest

from virus_poker.ai.catalog import ModelSpec, load_catalog
from virus_poker.ai.errors import AiError, AiErrorKind
from virus_poker.ai.levels import ReasoningLevel
from virus_poker.ai.providers.base import ProviderResult
from virus_poker.ai.runner import AiRunner
from virus_poker.ai.seat import AiSeat
from virus_poker.ai.usage import UsageTracker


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
        self.clock = FakeClock()
        self.provider = SlowFailingProvider(self.clock)
        self.usage = UsageTracker()
        self.catalog = load_catalog()
        # 장기 타임아웃 모델 스펙을 테스트 전용으로 등록하여 타임아웃·재시도 가드를 검증한다.
        self.catalog.add(
            ModelSpec(
                key="vertex/test/slow-75s-model",
                provider="vertex",
                endpoint="vertex",
                model_id="test/slow-75s-model",
                label="Slow 75s Test",
                icon_key="generic",
                api_style="openai_chat_completions",
                reasoning={"low": {}, "medium": {}, "high": {}},
                timeout_s={"low": 45, "medium": 75, "high": 75},
            )
        )
        self.runner = AiRunner(
            submit=lambda *args: None,
            provider_for=lambda model: self.provider,
            open_secret=lambda *args: "test-only",
            usage=self.usage,
            catalog=self.catalog,
            clock=self.clock,
            sleep=self.clock.sleep,
        )
        self.seat = AiSeat(
            ai_id="oss-test",
            owner_sid="owner",
            owner_wallet="w",
            credential_id="credential",
            model_key="vertex/test/slow-75s-model",
            npc_id="cipher",
            reasoning=ReasoningLevel.MEDIUM,
        )
        self.runner.register_seat(self.seat, game_id="game")
        self.state = self.runner._seats[self.seat.session_id]

    async def invoke(self, deadline_seconds):
        return await self.runner._invoke_with_fallback_and_retry(
            provider=self.provider, st=self.state,
            system="test", user="test", req_reasoning=ReasoningLevel.MEDIUM,
            reasoning_snapshot=ReasoningLevel.MEDIUM,
            secret="test-only", deadline=self.clock.now + deadline_seconds,
        )

    async def test_slow_model_medium_timeout_is_75_seconds(self):
        self.assertEqual(self.state.model_spec.timeout_s["medium"], 75)

    async def test_simulated_50_second_model_finishes_with_90_second_turn(self):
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
        self.state.model_spec.timeout_s["medium"] = 35
        with self.assertRaises(AiError) as ctx:
            await self.invoke(42)
        self.assertEqual(ctx.exception.kind, AiErrorKind.TEMPORARY)
        self.assertEqual(len(self.provider.calls), 1)


if __name__ == "__main__":
    unittest.main()
