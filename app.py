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
import os
from contextlib import asynccontextmanager
from pathlib import Path

from fastapi import FastAPI, WebSocket, WebSocketDisconnect

from virus_poker.accounts import AccountStore
from virus_poker.google_auth import GoogleAuthError, GoogleIdVerifier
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
    runner = getattr(getattr(lobby, "hooks", None), "runner", None)
    for sid, msg in out:
        if isinstance(sid, str) and sid.startswith("ai:"):
            if runner is not None:
                runner.feed(sid, msg)
            continue
        conn = connections.get(sid)
        if conn is not None:
            conn.queue.put_nowait(msg)


def _create_accounts() -> AccountStore | None:
    """계정·전적 DB. 기본 위치는 서버 폴더의 data/accounts.db (git 제외), VP_DB_PATH로 바꿀 수 있다."""
    if os.environ.get("VP_NO_ACCOUNTS", "").strip().lower() in ("1", "true", "yes"):
        return None
    return AccountStore(os.environ.get("VP_DB_PATH") or Path(__file__).resolve().parent / "data" / "accounts.db")


def _create_google_verifier() -> GoogleIdVerifier | None:
    """VP_GOOGLE_CLIENT_ID(구글 OAuth 웹 클라이언트 ID)가 있을 때만 구글 로그인을 받는다."""
    client_id = os.environ.get("VP_GOOGLE_CLIENT_ID", "").strip()
    return GoogleIdVerifier(client_id) if client_id else None


def _create_default_lobby() -> Lobby:
    """AI 패키지와 환경 변수(VP_CREDENTIAL_KEY)가 준비된 경우에만 AI Hook과 실행기를 연결한다."""
    accounts = _create_accounts()
    try:
        from virus_poker.ai import AI_AVAILABLE

        if AI_AVAILABLE:
            from virus_poker.ai.credentials import load_master_key_from_env
            from virus_poker.ai.hooks import AiLobbyHooks

            master_key = load_master_key_from_env()
            if master_key is not None:
                # 라이브 QA 환경에서는 외부 MaaS 추론의 긴 tail latency를 허용할 수 있다.
                # 로비 AI_TIMEOUT과 Runner deadline은 항상 같은 값이어야 한다.
                try:
                    ai_deadline_s = float(os.environ.get("VP_AI_DEADLINE_S", "45"))
                except ValueError:
                    ai_deadline_s = 45.0
                if not 5.0 <= ai_deadline_s <= 120.0:
                    raise ValueError("VP_AI_DEADLINE_S는 5~120초여야 합니다.")
                hooks = AiLobbyHooks(
                    master_key=master_key,
                    ai_deadline_s=ai_deadline_s,
                    async_dispatch=dispatch,
                )
                inst = Lobby(hooks=hooks, accounts=accounts)
                hooks.build_runner()
                return inst
    except Exception:
        log.exception("AI 로비 초기화 실패 — 기본 로비로 동작합니다")
    return Lobby(accounts=accounts)


app = FastAPI(title="Virus Poker", lifespan=lifespan)
lobby = _create_default_lobby()
connections: dict[str, Connection] = {}
google_verifier = _create_google_verifier()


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
        google_sub = None
        if first.get("google_id_token") is not None:
            if google_verifier is None:
                raise ProtocolError("이 서버는 구글 로그인을 쓰지 않습니다")
            try:
                google_sub = await google_verifier.verify(first["google_id_token"])
            except GoogleAuthError as e:
                raise ProtocolError(str(e)) from None
        sid, out = lobby.hello(first.get("nickname"), first.get("token"), first.get("account_token"),
                               google_sub, first.get("logout_token"))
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
