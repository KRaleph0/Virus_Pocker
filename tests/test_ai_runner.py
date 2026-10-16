"""AiRunner 비동기 실행 엔진 단위 테스트."""
import asyncio
import json
from pathlib import Path
import random
import tempfile
import unittest

from virus_poker.ai.catalog import load_catalog, synthesize_dynamic_model
from virus_poker.ai.errors import AiError, AiErrorKind
from virus_poker.ai.levels import ReasoningLevel
from virus_poker.ai.limits import LimitConfig, UsageLimiter
from virus_poker.ai.providers.fake import FakeProvider
from virus_poker.ai.runner import AiActionNotice, AiRunner
from virus_poker.ai.seat import AiSeat, AiSeatStatus
from virus_poker.cards import Virus
from virus_poker.game import Game, Rules


class FakeRunnerClock:
    def __init__(self, initial: float = 1000.0) -> None:
        self.now = initial
        self.sleeps: list[float] = []

    def __call__(self) -> float:
        return self.now

    async def sleep(self, seconds: float) -> None:
        self.sleeps.append(seconds)
        self.now += seconds
        await asyncio.sleep(0)


class TestAiRunner(unittest.IsolatedAsyncioTestCase):
    def setUp(self) -> None:
        self.tmpdir = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmpdir.cleanup)
        self.clock = FakeRunnerClock(initial=1000.0)
        self.catalog = load_catalog()
        self.limiter = UsageLimiter(
            storage_path=Path(self.tmpdir.name) / "ai_usage.json",
            clock=self.clock,
            sleep=self.clock.sleep,
        )
        self.provider = FakeProvider()
        self.submissions: list[tuple[str, int, dict, AiActionNotice | None]] = []

        def on_submit(
            ai_sid: str,
            seq: int,
            action: dict,
            notice: AiActionNotice | None,
        ) -> None:
            self.submissions.append((ai_sid, seq, action, notice))

        self.runner = AiRunner(
            submit=on_submit,
            provider_for=lambda _ep: self.provider,
            open_secret=lambda _wallet, _cred: "fake-secret-key-1234",
            limiter=self.limiter,
            catalog=self.catalog,
            clock=self.clock,
            sleep=self.clock.sleep,
            rng=random.Random(123),
            bot_delay_s=1.5,
            deadline_s=75.0,
        )

        self.seat0 = AiSeat(
            ai_id="a0",
            owner_sid="s_owner",
            owner_wallet="w_owner",
            model_key="gemini/gemini-3.8-flash",
            credential_id="cred_1",
            reasoning=ReasoningLevel.MEDIUM,
            nickname="Riki",
        )
        self.seat1 = AiSeat(
            ai_id="a1",
            owner_sid="s_owner",
            owner_wallet="w_owner",
            model_key="gemini/gemini-3.8-flash",
            credential_id="cred_1",
            reasoning=ReasoningLevel.MEDIUM,
            nickname="Nova",
        )
        self.limits = LimitConfig(preset="custom", rpm=60, rpd=500, per_game=100)
        self.runner.register_seat(self.seat0, game_id="g1", limits=self.limits)
        self.runner.register_seat(self.seat1, game_id="g1", limits=self.limits)

        self.game = Game(num_players=3, rules=Rules(exploits_enabled=False), rng=random.Random(10))

    def _make_state_msg(self, pid: int, seq: int, seconds_left: float = 75.0) -> dict:
        return {
            "type": "game_state",
            "seq": seq,
            "view": self.game.view(pid),
            "timer": {"seconds_left": seconds_left, "total_seconds": 75.0},
            "seats": [
                {"seat": 0, "nickname": "Riki"},
                {"seat": 1, "nickname": "Nova"},
                {"seat": 2, "nickname": "Byte"},
            ],
        }

    async def test_normal_response_respects_min_bot_delay(self) -> None:
        """정상 응답이 제출되고, 즉시 반환되어도 최소 bot_delay_s(1.5초) 경과 후 제출되는지 검증."""
        active = self.game.active
        seat = self.seat0 if active == 0 else self.seat1
        if active == 2:
            # active가 0 또는 1이 되도록 1수 진행
            c = self.game.players[2].hand[0]
            self.game.play(2, c.id, 0, Virus.MEMZ)
            active = 0
            seat = self.seat0

        view = self.game.view(active)
        card_id = view["hand"][0]["id"]
        target = (active + 1) % 3
        self.provider.add_response(
            json.dumps({
                "action": "play",
                "card_id": card_id,
                "target": target,
                "claim": "MEMZ",
                "preset_id": "CLAIM_TRUTH",
                "reason": "상대 반응 떠보기",
            })
        )

        t_start = self.clock.now
        task = self.runner.feed(seat.session_id, self._make_state_msg(active, seq=1))
        self.assertIsNotNone(task)
        if task is not None:
            await task

        self.assertGreaterEqual(self.clock.now - t_start, 1.5)
        self.assertEqual(len(self.submissions), 1)
        ai_sid, seq, action, notice = self.submissions[0]
        self.assertEqual(ai_sid, seat.session_id)
        self.assertEqual(seq, 1)
        self.assertEqual(
            action,
            {"type": "play", "card_id": card_id, "target": target, "claim": "MEMZ"},
        )
        self.assertIsNotNone(notice)
        if notice is not None:
            self.assertEqual(notice.ai_reason, "상대 반응 떠보기")
            self.assertEqual(notice.preset_id, "CLAIM_TRUTH")
            self.assertIn("MEMZ", notice.emote_text or "")

    async def test_duplicate_seq_game_state_ignored(self) -> None:
        """타 플레이어 재접속 등으로 동일 (ai_sid, seq)의 game_state가 중복 수신되어도 재호출하지 않는지 검증."""
        c = self.game.players[self.game.active].hand[0]
        self.game.play(self.game.active, c.id, 0, Virus.MEMZ)

        self.provider.add_response(
            '{"action": "declare", "says_true": true}',
            delay_s=0.02,
        )

        msg = self._make_state_msg(0, seq=5)
        task1 = self.runner.feed("ai:a0", msg)
        # 진행 중 동일 seq 재전송 -> 기존 태스크 유지, 중복 호출 없음
        task2 = self.runner.feed("ai:a0", msg)
        self.assertIs(task1, task2)
        if task1 is not None:
            await task1

        # 완료 후에도 동일 seq 재전송 -> 무시
        task3 = self.runner.feed("ai:a0", msg)
        self.assertIsNone(task3)

        self.assertEqual(len(self.provider.complete_calls), 1)
        self.assertEqual(len(self.submissions), 1)

    async def test_invalid_output_and_errors_trigger_bot_fallback(self) -> None:
        """잘못된 JSON 출력이나 오류가 발생하면 규칙 봇 행동과 AI_FALLBACK 알림이 제출되는지 검증."""
        c = self.game.players[self.game.active].hand[0]
        self.game.play(self.game.active, c.id, 0, Virus.WANNACRY)

        # JSON이 아닌 잘못된 응답
        self.provider.add_response("저는 카드를 믿겠습니다!")
        task = self.runner.feed("ai:a0", self._make_state_msg(0, seq=10))
        self.assertIsNotNone(task)
        if task is not None:
            await task

        self.assertEqual(len(self.submissions), 1)
        _, seq, action, notice = self.submissions[0]
        self.assertEqual(seq, 10)
        self.assertIn(action["type"], ("declare", "peek"))
        self.assertIsNotNone(notice)
        if notice is not None:
            self.assertEqual(notice.fallback_reason, "OUTPUT")
            self.assertFalse(notice.permanent_bot)

    async def test_reasoning_400_fallback_caches_only_on_param_error_and_200(self) -> None:
        """추론 파라미터 비호환 400 오류 시 파라미터 제거 재시도 및 성공 시 캐싱, 일반 400은 미캐싱 검증."""
        dyn_spec = synthesize_dynamic_model("gpt-5.5-custom", "openai")
        dyn_seat = AiSeat(
            ai_id="a_dyn",
            owner_sid="s_owner",
            owner_wallet="w_owner",
            model_key=dyn_spec.key,
            credential_id="cred_1",
            reasoning=ReasoningLevel.HIGH,
            nickname="Cipher",
        )
        self.runner.register_seat(dyn_seat, game_id="g1", limits=self.limits, model_spec=dyn_spec)

        c = self.game.players[self.game.active].hand[0]
        self.game.play(self.game.active, c.id, 0, Virus.ILOVEYOU)

        # 1) 일반 400 MODEL 오류(is_reasoning_param_error=False): 재시도하지 않고 supports_reasoning도 유지
        self.provider.add_response(
            AiError(AiErrorKind.MODEL, "컨텍스트 길이 초과 400 오류", is_reasoning_param_error=False)
        )
        task1 = self.runner.feed("ai:a_dyn", self._make_state_msg(0, seq=20))
        if task1 is not None:
            await task1
        self.assertTrue(dyn_spec.supports_reasoning)
        self.assertEqual(len(self.provider.complete_calls), 1)

        # 좌석 상태를 다시 READY로 복원하여 추론 파라미터 비호환 400 테스트
        dyn_seat.status = AiSeatStatus.READY
        self.provider.complete_calls.clear()
        self.submissions.clear()

        # 2) 추론 파라미터 비호환 400 오류(is_reasoning_param_error=True) -> reasoning='none'으로 자동 1회 재시도 -> 200 OK
        self.provider.add_response(
            AiError(
                AiErrorKind.MODEL,
                "Unknown parameter: reasoning.effort",
                is_reasoning_param_error=True,
            )
        )
        self.provider.add_response('{"action": "declare", "says_true": false}')

        task2 = self.runner.feed("ai:a_dyn", self._make_state_msg(0, seq=21))
        if task2 is not None:
            await task2

        self.assertEqual(len(self.provider.complete_calls), 2)
        self.assertEqual(self.provider.complete_calls[0][0].reasoning, ReasoningLevel.HIGH)
        self.assertEqual(self.provider.complete_calls[1][0].reasoning, "none")
        # 재시도가 200 OK로 성공했으므로 supports_reasoning=False가 런타임 캐싱되어야 함
        self.assertFalse(dyn_spec.supports_reasoning)
        self.assertFalse(dyn_seat.supports_reasoning)
        self.assertEqual(len(self.submissions), 1)
        self.assertEqual(self.submissions[0][3].reasoning_changed, "default")

        # 3) 다음 턴(seq=22)에서는 400 에러 없이 처음부터 즉시 reasoning='none'으로 1회만 호출
        self.provider.complete_calls.clear()
        self.provider.add_response('{"action": "declare", "says_true": true}')
        task3 = self.runner.feed("ai:a_dyn", self._make_state_msg(0, seq=22))
        if task3 is not None:
            await task3
        self.assertEqual(len(self.provider.complete_calls), 1)
        self.assertEqual(self.provider.complete_calls[0][0].reasoning, "none")

    async def test_seq_changed_mid_flight_discards_old_response(self) -> None:
        """호출 도중 더 큰 seq가 도착하면 진행 중이던 이전 호출은 취소되고 제출되지 않는지 검증."""
        c = self.game.players[self.game.active].hand[0]
        self.game.play(self.game.active, c.id, 0, Virus.MEMZ)

        self.provider.add_response(
            '{"action": "declare", "says_true": true}',
            delay_s=0.05,
        )
        task = self.runner.feed("ai:a0", self._make_state_msg(0, seq=30))
        self.assertIsNotNone(task)

        # 응답이 끝나기 전에 seq=31(다른 사람 차례인 상태)이 도착
        self.game.declare(0, True)
        # 이제 차례가 바뀜 -> seq=31 전달
        self.runner.feed("ai:a0", self._make_state_msg(0, seq=31))

        if task is not None:
            try:
                await task
            except asyncio.CancelledError:
                pass

        # seq=30의 응답은 절대 제출되지 않아야 함
        self.assertEqual(len(self.submissions), 0)

    async def test_two_step_bypass_peek_then_pass(self) -> None:
        """우회 2단계: 1차 호출에서 peek 제출 -> 카드가 보이는 다음 상태에서 2차 호출로 pass 제출 검증."""
        sender = self.game.active
        receiver = (sender + 1) % 3
        third_player = (sender + 2) % 3
        card = self.game.players[sender].hand[0]
        self.game.play(sender, card.id, receiver, Virus.MEMZ)

        seat = AiSeat(
            ai_id="a_recv",
            owner_sid="s_owner",
            owner_wallet="w_owner",
            model_key="gemini/gemini-3.8-flash",
            credential_id="cred_1",
            reasoning=ReasoningLevel.LOW,
            nickname="Kira",
        )
        self.runner.register_seat(seat, game_id="g1", limits=self.limits)

        # 1단계: peek 응답
        self.provider.add_response('{"action": "peek", "reason": "카드를 먼저 확인"}')
        t1 = self.runner.feed("ai:a_recv", self._make_state_msg(receiver, seq=40))
        if t1 is not None:
            await t1

        self.assertEqual(len(self.submissions), 1)
        self.assertEqual(self.submissions[0][2], {"type": "peek"})

        # 서버(Game)가 peek을 적용하면 receiver의 view에 실제 카드가 보이게 됨
        self.game.peek(receiver)

        # 2단계: 새 seq(41)의 game_state 전달 -> 두 번째 LLM 호출 -> pass 제출
        self.provider.add_response(
            json.dumps({
                "action": "pass",
                "target": third_player,
                "claim": "WANNACRY",
                "reason": "제3자에게 넘기기",
            })
        )
        t2 = self.runner.feed("ai:a_recv", self._make_state_msg(receiver, seq=41))
        if t2 is not None:
            await t2

        self.assertEqual(len(self.submissions), 2)
        self.assertEqual(
            self.submissions[1][2],
            {"type": "pass", "target": third_player, "claim": "WANNACRY"},
        )
        # 두 번째 호출 프롬프트에는 실제 확인한 카드의 바이러스 정보가 포함되어 있어야 함
        second_req = self.provider.complete_calls[1][0]
        self.assertIn(card.virus.value, second_req.user)

    async def test_reasoning_change_applies_to_next_call_not_in_flight(self) -> None:
        """호출 도중 추론 수준을 바꾸면 진행 중 호출은 이전 수준을 유지하고 다음 호출부터 새 수준이 적용되는지 검증."""
        c = self.game.players[self.game.active].hand[0]
        self.game.play(self.game.active, c.id, 0, Virus.MEMZ)

        self.seat0.reasoning = ReasoningLevel.LOW
        self.provider.add_response('{"action": "declare", "says_true": true}', delay_s=0.02)
        self.provider.add_response('{"action": "declare", "says_true": false}')

        # 1번째 호출 시작 (스냅샷: LOW)
        t1 = self.runner.feed("ai:a0", self._make_state_msg(0, seq=50))
        # 호출 진행 도중에 추론 수준을 HIGH로 변경
        self.runner.update_reasoning("ai:a0", ReasoningLevel.HIGH)
        if t1 is not None:
            await t1

        # 2번째 호출 시작 (새 수준: HIGH)
        t2 = self.runner.feed("ai:a0", self._make_state_msg(0, seq=51))
        if t2 is not None:
            await t2

        self.assertEqual(len(self.provider.complete_calls), 2)
        self.assertEqual(self.provider.complete_calls[0][0].reasoning, ReasoningLevel.LOW)
        self.assertEqual(self.provider.complete_calls[1][0].reasoning, ReasoningLevel.HIGH)

    async def test_three_consecutive_failures_demotes_to_permanent_bot(self) -> None:
        """연속 3회 실패 후에는 FALLBACK 상태가 되어 provider를 호출하지 않고 규칙 봇으로 제출하는지 검증."""
        c = self.game.players[self.game.active].hand[0]
        self.game.play(self.game.active, c.id, 0, Virus.MEMZ)

        # 3회 연속 잘못된 JSON 응답
        self.provider.add_response("잘못된 응답 1")
        self.provider.add_response("잘못된 응답 2")
        self.provider.add_response("잘못된 응답 3")
        self.provider.add_response('{"action": "declare", "says_true": true}')

        for seq in (60, 61, 62):
            task = self.runner.feed("ai:a0", self._make_state_msg(0, seq=seq))
            if task is not None:
                await task

        self.assertEqual(self.seat0.status, AiSeatStatus.FALLBACK)
        self.assertEqual(len(self.provider.complete_calls), 3)
        self.assertTrue(self.submissions[-1][3].permanent_bot)

        # 4번째 턴(seq=63): provider.complete를 전혀 부르지 않고 bot_delay_s 간격으로 규칙 봇 행동 제출
        t_before = self.clock.now
        task4 = self.runner.feed("ai:a0", self._make_state_msg(0, seq=63))
        if task4 is not None:
            await task4

        self.assertGreaterEqual(self.clock.now - t_before, 1.5)
        self.assertEqual(len(self.provider.complete_calls), 3)  # 여전히 3회 (추가 호출 없음)
        self.assertEqual(len(self.submissions), 4)
        self.assertEqual(self.submissions[3][1], 63)


if __name__ == "__main__":
    unittest.main()
