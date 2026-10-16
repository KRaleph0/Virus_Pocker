"""FakeProvider 및 Provider 인터페이스 검증 단위 테스트."""
import asyncio
import time
import unittest

from virus_poker.ai.catalog import ModelSpec
from virus_poker.ai.errors import AiError, AiErrorKind
from virus_poker.ai.levels import ReasoningLevel
from virus_poker.ai.providers import (
    DiscoveredModel,
    FakeProvider,
    Provider,
    ProviderRequest,
    ProviderResult,
)


class TestFakeProvider(unittest.IsolatedAsyncioTestCase):
    def setUp(self) -> None:
        self.model = ModelSpec(
            key="test-model",
            provider="gemini",
            endpoint="gemini",
            model_id="gemini-test-01",
            label="테스트 모델",
            icon_key="gemini",
        )
        self.req = ProviderRequest(
            model=self.model,
            reasoning=ReasoningLevel.MEDIUM,
            system="시스템 프롬프트",
            user="사용자 입력",
            timeout_s=10.0,
        )

    def test_protocol_conformance(self) -> None:
        """FakeProvider가 Provider 프로토콜을 올바르게 충족하는지 검증."""
        provider = FakeProvider()
        self.assertIsInstance(provider, Provider)

    async def test_complete_fifo_order_and_recording(self) -> None:
        """미리 넣은 응답이 FIFO 순서로 반환되고 호출 이력이 기록되는지 검증."""
        provider = FakeProvider(
            responses=[
                '{"action": "play", "card_id": 1, "target": 2, "claim": "MEMZ"}',
                ProviderResult(
                    text='{"action": "pass", "target": 3, "claim": "WANNACRY"}',
                    model_id="custom-model-id",
                    input_tokens=100,
                    output_tokens=50,
                ),
            ]
        )

        res1 = await provider.complete(self.req, secret="secret-key-1")
        self.assertEqual(res1.model_id, "gemini-test-01")
        self.assertIn('"action": "play"', res1.text)
        self.assertGreater(res1.input_tokens, 0)

        res2 = await provider.complete(self.req, secret="secret-key-2")
        self.assertEqual(res2.model_id, "custom-model-id")
        self.assertEqual(res2.input_tokens, 100)
        self.assertEqual(res2.output_tokens, 50)

        self.assertEqual(len(provider.complete_calls), 2)
        self.assertEqual(provider.complete_calls[0][1], "secret-key-1")
        self.assertEqual(provider.complete_calls[1][1], "secret-key-2")

    async def test_complete_injected_error(self) -> None:
        """주입된 AiError가 발생하고 호출 이력이 기록되는지 검증."""
        provider = FakeProvider(
            responses=[
                AiError(AiErrorKind.AUTH, "인증에 실패했습니다."),
            ]
        )

        with self.assertRaises(AiError) as ctx:
            await provider.complete(self.req, secret="bad-key")

        self.assertEqual(ctx.exception.kind, AiErrorKind.AUTH)
        self.assertIn("인증에 실패했습니다.", ctx.exception.user_message)
        self.assertEqual(len(provider.complete_calls), 1)

    async def test_complete_delay(self) -> None:
        """지연 시간이 정상적으로 시뮬레이션되는지 검증."""
        provider = FakeProvider(
            responses=["응답 1"],
            delays=[0.05],
        )

        start = time.perf_counter()
        await provider.complete(self.req, secret="key")
        elapsed = time.perf_counter() - start

        self.assertGreaterEqual(elapsed, 0.04)

    async def test_complete_empty_queue_raises(self) -> None:
        """남은 응답이 없을 때 AiError(TEMPORARY)를 발생하는지 검증."""
        provider = FakeProvider()
        with self.assertRaises(AiError) as ctx:
            await provider.complete(self.req, secret="key")
        self.assertEqual(ctx.exception.kind, AiErrorKind.TEMPORARY)

    async def test_list_models(self) -> None:
        """list_models 조회 및 호출 기록 검증."""
        discovered = [
            DiscoveredModel(model_id="model-a", display_name="Model A"),
            DiscoveredModel(model_id="model-b", display_name="Model B", supports_reasoning=False),
        ]
        provider = FakeProvider(models=discovered)

        models = await provider.list_models("test-secret", meta={"project": "proj-1"})
        self.assertEqual(len(models), 2)
        self.assertEqual(models[0].model_id, "model-a")
        self.assertFalse(models[1].supports_reasoning)

        self.assertEqual(len(provider.list_models_calls), 1)
        self.assertEqual(provider.list_models_calls[0][0], "test-secret")
        self.assertEqual(provider.list_models_calls[0][1], {"project": "proj-1"})

    async def test_probe_model(self) -> None:
        """probe_model 동작 및 실패/폴백/기록 검증."""
        provider = FakeProvider(
            models=[
                DiscoveredModel(model_id="listed-model", display_name="Listed"),
            ],
            probe_results={
                "custom-probed": DiscoveredModel(
                    model_id="custom-probed",
                    display_name="Probed Model",
                ),
                "failing-model": AiError(AiErrorKind.MODEL, "존재하지 않는 모델입니다."),
            },
        )

        # 1. 사전 정의된 probe_result
        probed1 = await provider.probe_model("custom-probed", "sec1")
        self.assertEqual(probed1.display_name, "Probed Model")

        # 2. 사전 정의된 실패 에러
        with self.assertRaises(AiError) as ctx:
            await provider.probe_model("failing-model", "sec1")
        self.assertEqual(ctx.exception.kind, AiErrorKind.MODEL)

        # 3. models 목록에서 탐색
        probed2 = await provider.probe_model("listed-model", "sec1")
        self.assertEqual(probed2.display_name, "Listed")

        # 4. 목록에 없는 기본 모델
        probed3 = await provider.probe_model("unknown-new-model", "sec1")
        self.assertEqual(probed3.model_id, "unknown-new-model")
        self.assertTrue(probed3.supports_reasoning)

        self.assertEqual(len(provider.probe_model_calls), 4)


if __name__ == "__main__":
    unittest.main()
