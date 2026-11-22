"""AiRunner 비동기 실행 엔진 단위 테스트."""
import asyncio
import json
import os
from pathlib import Path
import random
import tempfile
import unittest
from unittest.mock import patch

from virus_poker.ai.catalog import load_catalog, synthesize_dynamic_model
from virus_poker.ai.errors import AiError, AiErrorKind
from virus_poker.ai.levels import ReasoningLevel
from virus_poker.ai.providers.fake import FakeProvider
from virus_poker.ai.runner import AiActionNotice, AiRunner
from virus_poker.ai.seat import AiSeat, AiSeatStatus
from virus_poker.ai.usage import UsageTracker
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
        self.clock = FakeRunnerClock(initial=1000.0)
        self.catalog = load_catalog()
        self.usage = UsageTracker()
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
            usage=self.usage,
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
            model_key="gemini/gemini-4-hydrogen",
            credential_id="cred_1",
            npc_id="cipher",
            reasoning=ReasoningLevel.LOW,
        )
        self.seat1 = AiSeat(
            ai_id="a1",
            owner_sid="s_owner",
            owner_wallet="w_owner",
            model_key="gemini/gemini-4-hydrogen",
            credential_id="cred_1",
            npc_id="raven",
            reasoning=ReasoningLevel.LOW,
        )
        self.runner.register_seat(self.seat0, game_id="g1")
        self.runner.register_seat(self.seat1, game_id="g1")

        self.game = Game(num_players=3, rules=Rules(exploits_enabled=False), rng=random.Random(10))

    def _make_state_msg(self, pid: int, seq: int, seconds_left: float = 75.0) -> dict:
        return {
            "type": "game_state",
            "seq": seq,
            "view": self.game.view(pid),
            "timer": {"seconds_left": seconds_left, "total_seconds": 75.0},
            "seats": [
                {"seat": 0, "nickname": "사이퍼"},
                {"seat": 1, "nickname": "레이븐"},
                {"seat": 2, "nickname": "바이트"},
            ],
        }

    async def test_normal_response_respects_min_bot_delay(self) -> None:
        """정상 응답이 제출되고, 즉시 반환되어도 최소 bot_delay_s(1.5초) 경과 후 제출되는지 검증."""
        active = self.game.active
        seat = self.seat0 if active == 0 else self.seat1
        if active == 2:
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
            self.assertEqual(notice.preset_id, "CLAIM")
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
        task2 = self.runner.feed("ai:a0", msg)
        self.assertIs(task1, task2)
        if task1 is not None:
            await task1

        task3 = self.runner.feed("ai:a0", msg)
        self.assertIsNone(task3)

        self.assertEqual(len(self.provider.complete_calls), 1)
        self.assertEqual(len(self.submissions), 1)

    async def test_invalid_output_and_errors_trigger_bot_fallback(self) -> None:
        """잘못된 JSON 출력이나 오류가 발생하면 규칙 봇 행동과 AI_FALLBACK 알림이 제출되는지 검증."""
        c = self.game.players[self.game.active].hand[0]
        self.game.play(self.game.active, c.id, 0, Virus.WANNACRY)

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
            npc_id="luke",
            reasoning=ReasoningLevel.HIGH,
        )
        self.runner.register_seat(dyn_seat, game_id="g1", model_spec=dyn_spec)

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

        self.game.declare(0, True)
        self.runner.feed("ai:a0", self._make_state_msg(0, seq=31))

        if task is not None:
            try:
                await task
            except asyncio.CancelledError:
                pass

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
            model_key="gemini/gemini-4-hydrogen",
            credential_id="cred_1",
            npc_id="byte",
            reasoning=ReasoningLevel.LOW,
        )
        self.runner.register_seat(seat, game_id="g1")

        # 1단계: peek 응답
        self.provider.add_response('{"action": "peek", "reason": "카드를 먼저 확인"}')
        t1 = self.runner.feed("ai:a_recv", self._make_state_msg(receiver, seq=40))
        if t1 is not None:
            await t1

        self.assertEqual(len(self.submissions), 1)
        self.assertEqual(self.submissions[0][2], {"type": "peek"})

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
        second_req = self.provider.complete_calls[1][0]
        self.assertIn(card.virus.value, second_req.user)

    async def test_reasoning_change_applies_to_next_call_not_in_flight(self) -> None:
        """호출 도중 추론 수준을 바꾸면 진행 중 호출은 이전 수준을 유지하고 다음 호출부터 새 수준이 적용되는지 검증."""
        c = self.game.players[self.game.active].hand[0]
        self.game.play(self.game.active, c.id, 0, Virus.MEMZ)

        self.seat0.reasoning = ReasoningLevel.LOW
        self.provider.add_response('{"action": "declare", "says_true": true}', delay_s=0.02)
        self.provider.add_response('{"action": "declare", "says_true": false}')

        t1 = self.runner.feed("ai:a0", self._make_state_msg(0, seq=50))
        self.runner.update_reasoning("ai:a0", ReasoningLevel.HIGH)
        if t1 is not None:
            await t1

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

        t_before = self.clock.now
        task4 = self.runner.feed("ai:a0", self._make_state_msg(0, seq=63))
        if task4 is not None:
            await task4

        self.assertGreaterEqual(self.clock.now - t_before, 1.5)
        self.assertEqual(len(self.provider.complete_calls), 3)
        self.assertEqual(len(self.submissions), 4)
        self.assertEqual(self.submissions[3][1], 63)

    async def test_default_random_jitter_pacing_and_jsonl_telemetry(self) -> None:
        """블록 13: 기본 3.0~4.0초 랜덤 지터, CHOOSE_EXPLOIT 1.5초, JSONL 텔레메트리(비밀값 비포함) 검증."""
        from virus_poker.cards import Exploit, ExploitCard
        from virus_poker.game import Phase

        with tempfile.TemporaryDirectory() as tmp:
            log_path = Path(tmp) / "npc_turns.jsonl"
            clock = FakeRunnerClock(initial=5000.0)
            provider = FakeProvider()
            subs: list[tuple[str, int, dict, AiActionNotice | None]] = []

            runner = AiRunner(
                submit=lambda sid, seq, act, n: subs.append((sid, seq, act, n)),
                provider_for=lambda _ep: provider,
                open_secret=lambda _w, _c: "SUPER_SECRET_SHOULD_NOT_LOG",
                usage=UsageTracker(),
                catalog=self.catalog,
                clock=clock,
                sleep=clock.sleep,
                rng=random.Random(2026),
                turn_log_path=str(log_path),
            )
            seat = AiSeat(
                ai_id="jitter",
                owner_sid="s_owner",
                owner_wallet="w_owner",
                model_key="vertex/deepseek-v4.1-flash-1017",
                credential_id="cred_1",
                npc_id="cipher",
            )
            runner.register_seat(seat, game_id="g_jitter")

            game = Game(num_players=3, rules=Rules(exploits_enabled=True), rng=random.Random(3))
            c = game.players[game.active].hand[0]
            receiver = (game.active + 1) % 3
            game.play(game.active, c.id, receiver, Virus.MEMZ)

            # 1) 일반 RESPOND 턴 3회 — 모두 [3.0, 4.0] 구간이며 매 턴 값이 미세하게 달라진다.
            delays: list[float] = []
            for seq in (10, 11, 12):
                provider.add_response('{"action": "declare", "says_true": true, "reason": "의심 테스트"}')
                t0 = clock.now
                with patch.dict(os.environ, {"VP_DEEPSEEK_REASONING": "low"}):
                    task = runner.feed(
                        seat.session_id,
                        {"type": "game_state", "seq": seq, "view": game.view(receiver), "timer": {"seconds_left": 45.0}},
                    )
                    assert task is not None
                    await task
                elapsed = clock.now - t0
                self.assertGreaterEqual(elapsed, 3.0)
                self.assertLessEqual(elapsed, 4.0)
                delays.append(round(elapsed, 4))
            self.assertGreater(len(set(delays)), 1)

            # 2) CHOOSE_EXPLOIT 내부 선택 — 1.5초 고정 대기
            game.players[receiver].exploit = ExploitCard(id=10, kind=Exploit.P2P_SHARE)
            game.pending_exploit = (receiver, ExploitCard(id=11, kind=Exploit.SYSTEM_RESTORE))
            game.phase = Phase.CHOOSE_EXPLOIT
            t_exp = clock.now
            task_exp = runner.feed(
                seat.session_id,
                {"type": "game_state", "seq": 13, "view": game.view(receiver), "timer": {"seconds_left": 45.0}},
            )
            assert task_exp is not None
            await task_exp
            self.assertAlmostEqual(clock.now - t_exp, 1.5, places=3)

            # 3) JSONL 로그에 구조화 계측이 기록되며 비밀값/프롬프트는 절대 포함되지 않는다.
            raw = log_path.read_text(encoding="utf-8")
            self.assertNotIn("SUPER_SECRET_SHOULD_NOT_LOG", raw)
            records = [json.loads(line) for line in raw.splitlines() if line.strip()]
            self.assertEqual(len(records), 4)
            self.assertEqual(records[0]["model_id"], "deepseek-ai/deepseek-v4.1-flash-1017-maas")
            self.assertEqual(records[0]["reasoning"], "low")
            self.assertEqual(records[0]["deepseek_override"], "low")
            self.assertEqual(records[0]["outcome"], "llm_ok")
            self.assertEqual(records[3]["outcome"], "exploit_choice")

    async def test_thinking_status_persists_until_jitter_delay_finishes(self) -> None:
        """블록 14: 빠른 모델 응답 뒤 지터 대기 중에도 THINKING이 유지되고, 제출 직전에만 READY가 방출된다."""
        clock = FakeRunnerClock(initial=6000.0)
        provider = FakeProvider()
        status_events: list[dict[str, Any]] = []
        observed_during_sleep: list[tuple[AiSeatStatus, str]] = []
        submissions: list[tuple[str, int, dict[str, Any], AiActionNotice | None]] = []

        seat = AiSeat(
            ai_id="think_sync",
            owner_sid="s_owner",
            owner_wallet="w_owner",
            model_key="vertex/deepseek-v4.1-flash-1017",
            credential_id="cred_1",
            npc_id="cipher",
        )

        async def spy_sleep(dt: float) -> None:
            last_status = status_events[-1]["status"] if status_events else ""
            observed_during_sleep.append((seat.status, last_status))
            await clock.sleep(dt)

        runner = AiRunner(
            submit=lambda sid, seq, act, notice: submissions.append((sid, seq, act, notice)),
            provider_for=lambda _ep: provider,
            open_secret=lambda _w, _c: "secret",
            usage=UsageTracker(),
            catalog=self.catalog,
            clock=clock,
            sleep=spy_sleep,
            bot_delay_s=3.5,
            on_status_change=lambda _sid, hint: status_events.append(hint),
        )
        runner.register_seat(seat, game_id="g_think")

        game = Game(num_players=3, rules=Rules(exploits_enabled=False), rng=random.Random(11))
        c = game.players[game.active].hand[0]
        receiver = (game.active + 1) % 3
        game.play(game.active, c.id, receiver, Virus.MEMZ)

        # 1) 정상 LLM 응답 (0초에 즉시 응답하더라도 3.5초 대기 동안 THINKING 유지)
        provider.add_response('{"action": "declare", "says_true": true, "reason": "진위 판단"}')
        task = runner.feed(
            seat.session_id,
            {"type": "game_state", "seq": 1, "view": game.view(receiver), "timer": {"seconds_left": 45.0}},
        )
        assert task is not None
        await task

        self.assertEqual(len(observed_during_sleep), 1)
        self.assertEqual(observed_during_sleep[0], (AiSeatStatus.THINKING, "THINKING"))
        self.assertEqual(seat.status, AiSeatStatus.READY)
        self.assertEqual(status_events[-1]["status"], "READY")
        self.assertEqual(status_events[-1]["hint_code"], "READY")

        # 2) 영구 FALLBACK 좌석도 대기 중에는 THINKING 힌트를 유지하고 제출 직전에 FALLBACK 유휴 상태로 전환
        observed_during_sleep.clear()
        status_events.clear()
        seat.status = AiSeatStatus.FALLBACK
        task2 = runner.feed(
            seat.session_id,
            {"type": "game_state", "seq": 2, "view": game.view(receiver), "timer": {"seconds_left": 45.0}},
        )
        assert task2 is not None
        await task2

        self.assertEqual(len(observed_during_sleep), 1)
        self.assertEqual(observed_during_sleep[0], (AiSeatStatus.FALLBACK, "THINKING"))
        self.assertEqual(seat.status, AiSeatStatus.FALLBACK)
        self.assertEqual(status_events[-1]["status"], "FALLBACK")
        self.assertEqual(status_events[-1]["hint_code"], "READY")


if __name__ == "__main__":
    unittest.main()
