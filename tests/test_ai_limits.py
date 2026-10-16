"""AI 사용 한도(UsageLimiter) 및 일일 집계 영속화 단위 테스트."""
from pathlib import Path
import tempfile
import unittest

from virus_poker.ai.limits import (
    Allowed,
    LimitConfig,
    LimitReached,
    UsageLimiter,
    estimate_wait,
    load_presets,
    resolve_limits,
)


class FakeAsyncClock:
    def __init__(self, initial: float = 100000.0) -> None:
        self.now = initial
        self.slept_durations: list[float] = []

    def __call__(self) -> float:
        return self.now

    async def sleep(self, seconds: float) -> None:
        self.slept_durations.append(seconds)
        self.now += seconds


class TestAiLimits(unittest.IsolatedAsyncioTestCase):
    def test_load_presets_and_resolve(self) -> None:
        """5종 기본 프리셋 로드 및 사용자 한도 설정 병합 검증."""
        presets = load_presets()
        for key in ("gemini_free", "gemini_paid", "openai_default", "anthropic_default", "custom"):
            self.assertIn(key, presets)

        cfg_free = resolve_limits({"preset": "gemini_free"}, provider="gemini", presets=presets)
        self.assertEqual(cfg_free.rpm, 10)
        self.assertEqual(cfg_free.rpd, 250)
        self.assertEqual(cfg_free.per_game, 40)
        self.assertEqual(cfg_free.reset_utc_hour, 8)

        cfg_custom = resolve_limits(
            {"preset": "custom", "rpm": 5, "rpd": 50, "per_game": 15},
            provider="vertex",
            presets=presets,
        )
        self.assertEqual(cfg_custom.rpm, 5)
        self.assertEqual(cfg_custom.rpd, 50)
        self.assertEqual(cfg_custom.per_game, 15)

    async def test_rpm_within_limit_and_wait_or_deadline_exceeded(self) -> None:
        """분당 한도 내 즉시 허용, 초과 시 마감 내 대기 후 허용, 마감 초과 시 LimitReached 검증."""
        with tempfile.TemporaryDirectory() as tmpdir:
            clock = FakeAsyncClock(initial=1000.0)
            limiter = UsageLimiter(
                storage_path=Path(tmpdir) / "ai_usage.json",
                clock=clock,
                sleep=clock.sleep,
            )
            cfg = LimitConfig(preset="custom", rpm=2, rpd=100, per_game=20)

            # 1, 2번째 호출은 대기 없이 즉시 허용 (t=1000.0, t=1010.0)
            r1 = await limiter.acquire("cred1", "game1", deadline=1070.0, limits=cfg)
            self.assertIsInstance(r1, Allowed)
            self.assertEqual(r1.waited_s, 0.0)

            clock.now = 1010.0
            r2 = await limiter.acquire("cred1", "game1", deadline=1080.0, limits=cfg)
            self.assertIsInstance(r2, Allowed)
            self.assertEqual(r2.waited_s, 0.0)

            # 3번째 호출 (t=1020.0): 첫 호출 만료 시각은 1060.0 (40초 대기 필요)
            # 마감 시각이 1040.0이면 대기 불가 -> 즉시 LimitReached(kind='rpm')
            clock.now = 1020.0
            r_exceed = await limiter.acquire("cred1", "game1", deadline=1040.0, limits=cfg)
            self.assertIsInstance(r_exceed, LimitReached)
            if isinstance(r_exceed, LimitReached):
                self.assertEqual(r_exceed.kind, "rpm")
                self.assertEqual(r_exceed.reset_at, 1060.0)

            # 마감 시각이 1075.0으로 충분하면 40초 대기 후 허용
            r3 = await limiter.acquire("cred1", "game1", deadline=1075.0, limits=cfg)
            self.assertIsInstance(r3, Allowed)
            if isinstance(r3, Allowed):
                self.assertAlmostEqual(r3.waited_s, 40.0)
            self.assertEqual(clock.now, 1060.0)

    async def test_per_game_and_daily_limits_with_bypass_and_probe(self) -> None:
        """판 한도·하루 한도 도달(우회 2단계·재시도 포함) 및 게임 밖 호출(game_id=None) 산정 검증."""
        with tempfile.TemporaryDirectory() as tmpdir:
            clock = FakeAsyncClock(initial=2000.0)
            limiter = UsageLimiter(
                storage_path=Path(tmpdir) / "ai_usage.json",
                clock=clock,
                sleep=clock.sleep,
            )
            cfg = LimitConfig(preset="custom", rpm=20, rpd=4, per_game=2)

            # 1) 설정 화면의 단건 모델 검증(game_id=None): 일일 한도는 +1 차감되지만 판 한도는 차감 안 됨
            res_probe = await limiter.acquire("cred1", None, deadline=2030.0, limits=cfg)
            self.assertIsInstance(res_probe, Allowed)
            self.assertEqual(limiter.get_daily_usage("cred1")["daily_calls"], 1)
            self.assertEqual(limiter.get_game_usage("cred1", "gameA").calls, 0)

            # 2) gameA에서 우회 1단계(peek) + 2단계(pass) 두 번 호출 -> 판 한도(2회) 도달
            res_peek = await limiter.acquire("cred1", "gameA", deadline=2030.0, limits=cfg)
            res_pass = await limiter.acquire("cred1", "gameA", deadline=2030.0, limits=cfg)
            self.assertIsInstance(res_peek, Allowed)
            self.assertIsInstance(res_pass, Allowed)
            self.assertEqual(limiter.get_game_usage("cred1", "gameA").calls, 2)
            self.assertEqual(limiter.get_daily_usage("cred1")["daily_calls"], 3)

            # gameA에서 추가 호출 시 판 한도 초과(LimitReached kind='per_game')
            res_game_over = await limiter.acquire("cred1", "gameA", deadline=2030.0, limits=cfg)
            self.assertIsInstance(res_game_over, LimitReached)
            if isinstance(res_game_over, LimitReached):
                self.assertEqual(res_game_over.kind, "per_game")

            # 3) 새 판(gameB)에서는 판 한도가 새로 시작되나, 1번 더 호출하면 하루 한도(4회)에 도달
            res_game_b1 = await limiter.acquire("cred1", "gameB", deadline=2030.0, limits=cfg)
            self.assertIsInstance(res_game_b1, Allowed)
            self.assertEqual(limiter.get_daily_usage("cred1")["daily_calls"], 4)

            res_daily_over = await limiter.acquire("cred1", "gameB", deadline=2030.0, limits=cfg)
            self.assertIsInstance(res_daily_over, LimitReached)
            if isinstance(res_daily_over, LimitReached):
                self.assertEqual(res_daily_over.kind, "rpd")
                self.assertIsNotNone(res_daily_over.reset_at)

    async def test_daily_reset_at_configured_utc_hour(self) -> None:
        """프리셋의 초기화 시각(reset_utc_hour) 경과 시 하루 집계가 0으로 초기화되는지 검증."""
        with tempfile.TemporaryDirectory() as tmpdir:
            # reset_utc_hour=8 (예: 8 * 3600 = 28800초 경계)
            # 초기 시각: 28700초 (초기화 100초 전)
            clock = FakeAsyncClock(initial=28700.0)
            limiter = UsageLimiter(
                storage_path=Path(tmpdir) / "ai_usage.json",
                clock=clock,
                sleep=clock.sleep,
            )
            cfg = LimitConfig(preset="gemini_free", rpm=10, rpd=1, per_game=10, reset_utc_hour=8)

            r1 = await limiter.acquire("cred_gem", "g1", deadline=28750.0, limits=cfg)
            self.assertIsInstance(r1, Allowed)

            # 초기화 전에는 하루 한도 도달
            r_blocked = await limiter.acquire("cred_gem", "g1", deadline=28750.0, limits=cfg)
            self.assertIsInstance(r_blocked, LimitReached)

            # 초기화 시각(28800.0) 경과 후에는 하루 집계가 0으로 리셋되어 다시 허용됨
            clock.now = 28801.0
            daily = limiter.get_daily_usage("cred_gem", limits=cfg)
            self.assertEqual(daily["daily_calls"], 0)

            r_after_reset = await limiter.acquire("cred_gem", "g1", deadline=28850.0, limits=cfg)
            self.assertIsInstance(r_after_reset, Allowed)
            self.assertEqual(limiter.get_daily_usage("cred_gem", limits=cfg)["daily_calls"], 1)

    async def test_pre_increment_persistence_across_restart(self) -> None:
        """acquire 승인 직후 프로세스 재시작 시에도 선차감된 당일 누적 호출 수와 토큰이 유지되는지 검증."""
        with tempfile.TemporaryDirectory() as tmpdir:
            usage_file = Path(tmpdir) / "ai_usage.json"
            clock = FakeAsyncClock(initial=50000.0)
            cfg = LimitConfig(preset="custom", rpm=10, rpd=2, per_game=10, reset_utc_hour=0)

            limiter1 = UsageLimiter(storage_path=usage_file, clock=clock, sleep=clock.sleep)
            res = await limiter1.acquire("cred_persist", "g1", deadline=50060.0, limits=cfg)
            self.assertIsInstance(res, Allowed)
            limiter1.record_tokens("cred_persist", "g1", input_tokens=120, output_tokens=45)

            # 프로세스 비정상 종료 및 재시작을 가정하여 새 UsageLimiter 생성
            limiter2 = UsageLimiter(storage_path=usage_file, clock=clock, sleep=clock.sleep)
            daily_info = limiter2.get_daily_usage("cred_persist", limits=cfg)
            self.assertEqual(daily_info["daily_calls"], 1)
            self.assertEqual(daily_info["daily_input_tokens"], 120)
            self.assertEqual(daily_info["daily_output_tokens"], 45)

            # 남은 1회 호출 후 하루 한도(2회) 정상 차단 확인
            res2 = await limiter2.acquire("cred_persist", "g2", deadline=50060.0, limits=cfg)
            self.assertIsInstance(res2, Allowed)
            res3 = await limiter2.acquire("cred_persist", "g2", deadline=50060.0, limits=cfg)
            self.assertIsInstance(res3, LimitReached)
            if isinstance(res3, LimitReached):
                self.assertEqual(res3.kind, "rpd")

    def test_estimate_wait(self) -> None:
        """대기실 예상 대기 시간 계산 검증."""
        self.assertEqual(estimate_wait(10, 0), 0.0)
        self.assertEqual(estimate_wait(60, 1), 0.0)
        wait_4_ais = estimate_wait(10, 4)
        self.assertGreater(wait_4_ais, 0.0)
        self.assertGreater(estimate_wait(5, 4), wait_4_ais)


if __name__ == "__main__":
    unittest.main()
