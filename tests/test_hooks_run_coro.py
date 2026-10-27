"""AiLobbyHooks._run_coro — 실제 서버처럼 이벤트 루프가 도는 중에 실제 대기가 있는 요청을 처리하는지.

동기 단위 테스트는 실행 중인 루프가 없어 asyncio.run 경로로만 가므로, 서버 경로(루프 + async_dispatch)는 여기서 따로 확인한다.
"""
import asyncio
import unittest

from virus_poker.ai.hooks import AiLobbyHooks
from virus_poker.lobby import ProtocolError


async def _slow(result):
    await asyncio.sleep(0.01)  # 네트워크 응답 대기처럼 Future에서 멈춘다
    return result


async def _fast(result):
    return result


async def _slow_fail():
    await asyncio.sleep(0.01)
    raise ProtocolError("키가 올바르지 않습니다")


class ServerLoopTest(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        self.out = []
        self.hooks = AiLobbyHooks(async_dispatch=self.out.extend)

    async def _settle(self):
        for _ in range(20):
            if self.out:
                return
            await asyncio.sleep(0.01)

    async def test_awaiting_request_result_is_dispatched(self):
        msg = ("s1", {"type": "ai_wallet", "ok": True})
        self.assertEqual(self.hooks._run_coro("s1", "add_credential", _slow([msg])), [])
        await self._settle()
        self.assertEqual(self.out, [msg])

    async def test_immediate_request_result_is_dispatched(self):
        msg = ("s1", {"type": "ai_wallet"})
        self.hooks._run_coro("s1", "check_credential", _fast([msg]))
        await self._settle()
        self.assertEqual(self.out, [msg])

    async def test_error_after_await_becomes_error_message(self):
        self.hooks._run_coro("s1", "probe_ai_model", _slow_fail())
        await self._settle()
        self.assertEqual(self.out, [("s1", {"type": "error", "request": "probe_ai_model",
                                            "message": "키가 올바르지 않습니다"})])


class NoLoopTest(unittest.TestCase):
    """루프 밖(동기 테스트)에서는 지금처럼 결과를 바로 돌려준다."""

    def test_returns_result_synchronously(self):
        hooks = AiLobbyHooks()
        msg = ("s1", {"type": "ai_wallet"})
        self.assertEqual(hooks._run_coro("s1", "add_credential", _slow([msg])), [msg])
        self.assertEqual(hooks._run_coro("s1", "add_credential", _fast([msg])), [msg])

    def test_error_is_raised(self):
        with self.assertRaises(ProtocolError):
            AiLobbyHooks()._run_coro("s1", "add_credential", _slow_fail())
