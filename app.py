"""바이러스 포커 WebSocket 서버.

실행:  uvicorn app:app --host 0.0.0.0 --port 8000   (서버 폴더에서)
접속:  ws://<주소>:8000/ws  — 메시지 형식은 PROTOCOL.md

이 파일은 전송과 타이머만 담당한다. 방/게임 판단은 전부 Lobby(virus_poker/lobby.py)가 한다.
uvicorn은 기본 20초 간격 ping으로 죽은 연결을 감지한다 (Cloudflare 유휴 끊김 방지에도 필요하므로 끄지 말 것).
"""
from __future__ import annotations

import asyncio
import json
import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI, WebSocket, WebSocketDisconnect

from virus_poker.lobby import Lobby, Outbox, ProtocolError

HELLO_TIMEOUT_S = 10
REPLACED_CLOSE_CODE = 4000  # 같은 세션이 다른 곳에서 다시 접속함
TICK_S = 0.5                # 재접속 유예 만료·AI 대리 행동 확인 간격

log = logging.getLogger("virus_poker")


async def ticker() -> None:
    while True:
        await asyncio.sleep(TICK_S)
        try:
            dispatch(lobby.tick())
        except Exception:
            log.exception("tick 실패")  # 한 번 실패해도 타이머는 계속 돈다


@asynccontextmanager
async def lifespan(_: FastAPI):
    task = asyncio.create_task(ticker())
    yield
    task.cancel()


app = FastAPI(title="Virus Poker", lifespan=lifespan)
lobby = Lobby()
connections: dict[str, "Connection"] = {}


class Connection:
    """세션 1개의 송신 큐. 보내는 순서를 지키기 위해 전송은 전용 태스크 하나가 맡는다."""

    def __init__(self, ws: WebSocket):
        self.ws = ws
        self.queue: asyncio.Queue[dict | None] = asyncio.Queue()

    async def writer(self) -> None:
        while (msg := await self.queue.get()) is not None:
            try:
                await self.ws.send_json(msg)
            except Exception:
                return

    def close(self) -> None:
        self.queue.put_nowait(None)


def dispatch(out: Outbox) -> None:
    for sid, msg in out:
        conn = connections.get(sid)
        if conn is not None:
            conn.queue.put_nowait(msg)


@app.get("/health")
def health() -> dict:
    return {"ok": True, "rooms": len(lobby.rooms), "sessions": len(lobby.sessions)}


@app.websocket("/ws")
async def ws_endpoint(ws: WebSocket) -> None:
    await ws.accept()
    try:
        first = json.loads(await asyncio.wait_for(ws.receive_text(), HELLO_TIMEOUT_S))
        if not isinstance(first, dict) or first.get("type") != "hello":
            raise ProtocolError("첫 메시지는 hello여야 합니다")
        sid, out = lobby.hello(first.get("nickname"), first.get("token"))
    except (ProtocolError, ValueError) as e:
        await ws.send_json({"type": "error", "request": "hello", "message": str(e)})
        await ws.close()
        return
    except (asyncio.TimeoutError, WebSocketDisconnect):
        return

    conn = Connection(ws)
    old = connections.get(sid)
    connections[sid] = conn
    if old is not None:
        old.close()
        asyncio.create_task(old.ws.close(code=REPLACED_CLOSE_CODE))
    writer = asyncio.create_task(conn.writer())
    dispatch(out)

    try:
        while True:
            text = await ws.receive_text()
            try:
                msg = json.loads(text)
            except ValueError:
                msg = None
            if not isinstance(msg, dict):
                conn.queue.put_nowait({"type": "error", "request": None, "message": "JSON 객체가 아닙니다"})
                continue
            dispatch(lobby.handle(sid, msg))
    except WebSocketDisconnect:
        pass
    finally:
        # 재접속으로 교체된 연결이 끊긴 것이면 세션은 그대로 둔다
        if connections.get(sid) is conn:
            del connections[sid]
            dispatch(lobby.disconnect(sid))
        conn.close()
        await asyncio.gather(writer, return_exceptions=True)
