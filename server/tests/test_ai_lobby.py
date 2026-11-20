"""2단계 로비 연동(ai/hooks.py, lobby.py, app.py) 통합 단위 테스트.

검증 범위 (구현 계획 2-1 ~ 2-8, 명세 14장, 블록 1):
- 2-2 & 블록 1: NPC 좌석 추가·수정·삭제, 고정 6인 카탈로그(npc_id 중복 방지), 방 단위 실행 연결(set_room_ai_connection),
                지갑 기본 연결(set_default_connection), 역할 전환, 대사 프리셋(talk 및 행동 preset_id)
- 2-3 & 블록 1: AI 포함 게임 시작 (사람 0명 + AI 2명 시작, 사람과 NPC 이름 겹쳐도 고정 이름 유지, action_seq 증가)
- 2-4: submit_ai_action 검증(순번·차례·이탈 여부·불법 행동 방어), AI_STATUS 브로드캐스트, 45초 AI_TIMEOUT 안전망
- 2-5: 관전자 메시지 및 전체 공개 (사람 참가 시 비공개 정보 원천 차단, AI 전용 판 진실/블러핑 배지 및 속마음 공개)
- 2-6: 게임 중 추론 수준·페르소나 변경(AI_REASONING_CHANGED), 소유자 이탈 시 규칙 봇 전환, 방 종료 시 태스크 취소
- 2-7: 지갑·인증 정보·원탭 추천·단건 모델 검증(probe_ai_model), 모든 Outbox 비밀 값 미노출 전수 검사,
       일시 연결 끊김(disconnect) 시 OpenWallet 유지 및 만료(_expire) 시 메모리 키 파기,
       판 종료 시 블러핑·의심·응답 시간 통계 및 하이라이트 칭호 배지(awards)·ai_usage 집계
- 2-8: app.py WebSocket(TestClient) 연동 — FakeProvider로 AI 3명 + 관전자 1명 판이 GAME_OVER까지 완주
"""
from __future__ import annotations

import base64
import json
from pathlib import Path
import random
import tempfile
import unittest
from typing import Any, Callable

from fastapi.testclient import TestClient

import app as server
from virus_poker import bot
from virus_poker.ai.catalog import load_catalog
from virus_poker.ai.credentials import JsonFileCredentialStore
from virus_poker.ai.errors import AiError
from virus_poker.ai.hooks import AiLobbyHooks
from virus_poker.ai.providers.base import DiscoveredModel, ProviderRequest, ProviderResult
from virus_poker.ai.providers.fake import FakeProvider
from virus_poker.ai.runner import AiActionNotice
from virus_poker.ai.usage import UsageTracker
from virus_poker.lobby import ROOM_GRACE_S, Lobby, Outbox, RoomState, _actor


class FakeClock:
    def __init__(self, initial: float = 1000.0) -> None:
        self.now = initial

    def __call__(self) -> float:
        return self.now


def msgs(out: Outbox, sid: str, kind: str | None = None) -> list[dict[str, Any]]:
    return [m for to, m in out if to == sid and (kind is None or m.get("type") == kind)]


def last(out: Outbox, sid: str, kind: str) -> dict[str, Any]:
    found = msgs(out, sid, kind)
    assert found, f"{sid}에게 {kind} 메시지가 없습니다: {out}"
    return found[-1]


def events(out: Outbox, sid: str, kind: str | None = None) -> list[dict[str, Any]]:
    return [
        m
        for to, m in out
        if to == sid
        and m.get("type") == "game_event"
        and (kind is None or m.get("kind") == kind)
    ]


class BotDecisionFakeProvider(FakeProvider):
    """수신한 프롬프트나 현재 게임 상태에서 합법적인 행동을 JSON으로 응답하는 테스트용 Provider."""

    def __init__(self, lobby_ref: Callable[[], Lobby], rng: random.Random | None = None) -> None:
        super().__init__()
        self._lobby_ref = lobby_ref
        self._rng = rng or random.Random(7)

    async def complete(self, req: ProviderRequest, secret: str) -> ProviderResult:
        self.complete_calls.append((req, secret))
        if self.responses:
            return await super().complete(req, secret)

        lobby = self._lobby_ref()
        for room in lobby.rooms.values():
            if room.game is not None:
                seat = _actor(room.game)
                if seat >= 0:
                    view = room.game.view(seat)
                    decision = dict(bot.decide(view, self._rng))
                    action_kind = decision.pop("type")
                    payload: dict[str, Any] = {
                        "action": action_kind,
                        **decision,
                        "preset_id": "CLAIM" if action_kind == "play" else "DOUBT",
                        "reason": f"{seat}번 좌석 테스트 판단 근거",
                    }
                    return ProviderResult(
                        text=json.dumps(payload, ensure_ascii=False),
                        model_id=req.model.model_id,
                        input_tokens=40,
                        output_tokens=20,
                    )
        raise RuntimeError("진행 중인 게임을 찾을 수 없습니다")


class AiLobbyTestBase(unittest.TestCase):
    MASTER_KEY = b"M" * 32
    DEVICE_KEY_A = base64.urlsafe_b64encode(b"A" * 32).decode("ascii")
    DEVICE_KEY_B = base64.urlsafe_b64encode(b"B" * 32).decode("ascii")
    SECRET_GEMINI = "AIzaSy_SUPER_SECRET_GEMINI_KEY_999999"
    SECRET_OPENAI = "sk-proj-TOP_SECRET_OPENAI_KEY_888888"

    def setUp(self) -> None:
        self._tmpdir = tempfile.TemporaryDirectory()
        tmp_path = Path(self._tmpdir.name)
        self.clock = FakeClock()
        self.catalog = load_catalog()
        self.store = JsonFileCredentialStore(
            master_key=self.MASTER_KEY,
            path=tmp_path / "ai_wallets.json",
            clock=self.clock,
        )
        self.usage = UsageTracker()
        self.limiter = self.usage
        self.fake_provider = FakeProvider(
            models=[
                DiscoveredModel(
                    model_id="gemini-4-hydrogen",
                    display_name="Gemini 4 Hydrogen",
                    supports_reasoning=True,
                )
            ]
        )
        self.recorded_outboxes: list[Outbox] = []
        self.hooks = AiLobbyHooks(
            credential_store=self.store,
            usage_tracker=self.usage,
            catalog=self.catalog,
            provider_for=lambda _: self.fake_provider,
            async_dispatch=self.recorded_outboxes.append,
        )
        self.lobby = Lobby(
            rng=random.Random(42),
            clock=self.clock,
            hooks=self.hooks,
        )

    def tearDown(self) -> None:
        self._tmpdir.cleanup()

    def handle(self, sid: str, msg: dict[str, Any]) -> Outbox:
        out = self.lobby.handle(sid, msg)
        self.recorded_outboxes.append(out)
        return out

    def connect_with_wallet(
        self,
        nickname: str,
        device_key: str | None = None,
        secret: str | None = None,
    ) -> tuple[str, str, str]:
        """세션 접속 + 지갑 열기 + 기본 Gemini 인증 정보 등록 후 (sid, wallet_id, credential_id) 반환."""
        sid, out = self.lobby.hello(nickname)
        self.recorded_outboxes.append(out)
        dk = device_key or self.DEVICE_KEY_A
        w_out = self.handle(sid, {"type": "ai_wallet_open", "device_key": dk})
        wallet_id = last(w_out, sid, "ai_wallet")["wallet_id"]

        sec = secret or self.SECRET_GEMINI
        c_out = self.handle(
            sid,
            {
                "type": "add_credential",
                "provider": "auto",
                "alias": f"{nickname}의 키",
                "secret": sec,
            },
        )
        wallet_msg = last(c_out, sid, "ai_wallet")
        cred_id = wallet_msg["added_credential_id"]
        return sid, wallet_id, cred_id


class TestAiSeatsAndRoles(AiLobbyTestBase):
    """2-2 & 2-3 & 블록 1: NPC 좌석 추가·수정·삭제, 중복 방지, 기본/방 단위 연결, 역할 전환, 대사 프리셋, 게임 시작."""

    def test_add_update_remove_ai_seat_and_permissions(self) -> None:
        host, _, host_cred = self.connect_with_wallet("방장", self.DEVICE_KEY_A, self.SECRET_GEMINI)
        guest, _, guest_cred = self.connect_with_wallet("손님", self.DEVICE_KEY_B, self.SECRET_OPENAI)

        out = self.handle(host, {"type": "create_room", "max_players": 4})
        code = last(out, host, "room")["code"]
        self.handle(guest, {"type": "join_room", "code": code})

        # 1. 다른 사람의 credential_id로 AI 추가 시도 -> 거부
        bad_out = self.handle(
            guest,
            {
                "type": "add_ai_seat",
                "npc_id": "cipher",
                "model_key": "gemini/gemini-4-hydrogen",
                "credential_id": host_cred,
                "reasoning": "high",
            },
        )
        self.assertIn("본인 지갑", last(bad_out, guest, "error")["message"])

        # 2. 방장과 손님이 각각 NPC와 페르소나를 지정해 AI 추가
        out1 = self.handle(
            host,
            {
                "type": "add_ai_seat",
                "npc_id": "cipher",
                "model_key": "gemini/gemini-4-hydrogen",
                "credential_id": host_cred,
                "reasoning": "high",
                "persona": "bluffer",
            },
        )
        room_msg = last(out1, host, "room")
        self.assertEqual(len(room_msg["ai_seats"]), 1)
        self.assertNotIn("estimated_wait_s", room_msg)
        ai1 = room_msg["ai_seats"][0]
        self.assertEqual(ai1["npc_id"], "cipher")
        self.assertEqual(ai1["npc_name"], "사이퍼")
        self.assertEqual(ai1["npc_trait"], "집착형")
        self.assertEqual(ai1["nickname"], "사이퍼")
        self.assertEqual(ai1["persona"], "bluffer")
        self.assertEqual(ai1["persona_label"], "승부사")
        self.assertEqual(ai1["owner"], host)

        # 같은 방에서 이미 참가 중인 npc_id('cipher') 중복 배치 시도 -> 거부
        dup_npc = self.handle(
            guest,
            {
                "type": "add_ai_seat",
                "npc_id": "cipher",
                "model_key": "openai/gpt-6-luna",
                "credential_id": guest_cred,
            },
        )
        self.assertIn("이미 방에 참가 중인 NPC", last(dup_npc, guest, "error")["message"])

        # 손님은 관전자로 전환한 뒤에도 AI 좌석을 추가할 수 있어야 함 (R1-1)
        self.handle(guest, {"type": "set_role", "role": "spectator"})
        out2 = self.handle(
            guest,
            {
                "type": "add_ai_seat",
                "npc_id": "raven",
                "model_key": "openai/gpt-6-luna",
                "credential_id": guest_cred,
                "reasoning": "medium",
                "persona": "detective",
            },
        )
        room_msg2 = last(out2, guest, "room")
        self.assertEqual(len(room_msg2["ai_seats"]), 2)
        ai2 = room_msg2["ai_seats"][1]
        self.assertEqual(ai2["owner"], guest)
        self.assertEqual(ai2["npc_id"], "raven")
        self.assertEqual(ai2["nickname"], "레이븐")
        self.assertEqual(ai2["persona"], "detective")

        # 3. 방장이라도 손님의 AI 설정은 수정할 수 없음 (R1-3)
        forbid_edit = self.handle(
            host,
            {
                "type": "update_ai_seat",
                "ai_id": ai2["ai_id"],
                "reasoning": "low",
            },
        )
        self.assertIn("소유자만", last(forbid_edit, host, "error")["message"])

        # 4. 소유자 본인은 자기 AI 수정 가능 (대기실 npc_id 변경 포함, 중복 npc_id는 거부)
        dup_edit = self.handle(
            guest,
            {
                "type": "update_ai_seat",
                "ai_id": ai2["ai_id"],
                "npc_id": "cipher",
            },
        )
        self.assertIn("이미 방에 참가 중인 NPC", last(dup_edit, guest, "error")["message"])

        ok_edit = self.handle(
            guest,
            {
                "type": "update_ai_seat",
                "ai_id": ai2["ai_id"],
                "npc_id": "luke",
                "reasoning": "high",
                "persona": "trickster",
            },
        )
        edited_ai2 = last(ok_edit, guest, "room")["ai_seats"][1]
        self.assertEqual(edited_ai2["npc_id"], "luke")
        self.assertEqual(edited_ai2["nickname"], "루크")
        self.assertEqual(edited_ai2["reasoning"], "high")
        self.assertEqual(edited_ai2["persona"], "trickster")

        # 5. 손님이 방장의 AI를 삭제하려고 하면 거부되지만, 방장은 손님의 AI를 삭제 가능 (R1-3)
        forbid_del = self.handle(guest, {"type": "remove_ai_seat", "ai_id": ai1["ai_id"]})
        self.assertIn("소유자 또는 방장", last(forbid_del, guest, "error")["message"])

        ok_del = self.handle(host, {"type": "remove_ai_seat", "ai_id": ai2["ai_id"]})
        self.assertEqual(len(last(ok_del, host, "room")["ai_seats"]), 1)

    def test_default_connection_and_set_room_ai_connection_bulk_update(self) -> None:
        """set_default_connection 저장 및 set_room_ai_connection이 호출자의 NPC만 일괄 변경하는지 검증."""
        host, _, host_cred = self.connect_with_wallet("방장", self.DEVICE_KEY_A, self.SECRET_OPENAI)
        guest, _, guest_cred = self.connect_with_wallet("손님", self.DEVICE_KEY_B, self.SECRET_GEMINI)

        # 기본 연결을 openai/gpt-6-luna로 변경
        def_out = self.handle(
            host,
            {
                "type": "set_default_connection",
                "credential_id": host_cred,
                "model_key": "openai/gpt-6-luna",
            },
        )
        self.assertEqual(
            last(def_out, host, "ai_wallet")["default_connection"],
            {"credential_id": host_cred, "model_key": "openai/gpt-6-luna"},
        )

        out = self.handle(host, {"type": "create_room", "max_players": 4})
        code = last(out, host, "room")["code"]
        self.handle(guest, {"type": "join_room", "code": code})
        self.handle(host, {"type": "set_role", "role": "spectator"})
        self.handle(guest, {"type": "set_role", "role": "spectator"})

        # credential_id/model_key 생략 시 지갑 default_connection으로 NPC 배치됨
        r1 = self.handle(host, {"type": "add_ai_seat", "npc_id": "cipher"})
        self.assertEqual(last(r1, host, "room")["ai_seats"][0]["model_key"], "openai/gpt-6-luna")
        self.handle(host, {"type": "add_ai_seat", "npc_id": "raven"})
        self.handle(
            guest,
            {
                "type": "add_ai_seat",
                "npc_id": "luke",
                "credential_id": guest_cred,
                "model_key": "gemini/gemini-4-hydrogen",
            },
        )

        # 방장이 set_room_ai_connection으로 openai/gpt-6-luna로 변경 -> 방장의 NPC 2명만 바뀌고 손님 NPC는 유지
        bulk_out = self.handle(
            host,
            {
                "type": "set_room_ai_connection",
                "credential_id": host_cred,
                "model_key": "openai/gpt-6-luna",
            },
        )
        seats_after = last(bulk_out, host, "room")["ai_seats"]
        self.assertEqual(seats_after[0]["model_key"], "openai/gpt-6-luna")
        self.assertEqual(seats_after[1]["model_key"], "openai/gpt-6-luna")
        self.assertEqual(seats_after[2]["model_key"], "gemini/gemini-4-hydrogen")

        # 게임 시작 후에는 set_room_ai_connection 거부
        self.handle(host, {"type": "start_game"})
        playing_err = self.handle(
            host,
            {
                "type": "set_room_ai_connection",
                "credential_id": host_cred,
                "model_key": "openai/gpt-6-luna",
            },
        )
        self.assertIn("게임 중에는 AI 모델", last(playing_err, host, "error")["message"])

    def test_spectator_excluded_from_capacity_and_owner_leave_removes_ai_in_waiting(self) -> None:
        host, _, host_cred = self.connect_with_wallet("방장", self.DEVICE_KEY_A, self.SECRET_GEMINI)
        guest, _, guest_cred = self.connect_with_wallet("손님", self.DEVICE_KEY_B, self.SECRET_OPENAI)

        out = self.handle(host, {"type": "create_room", "max_players": 2})
        code = last(out, host, "room")["code"]
        self.handle(guest, {"type": "join_room", "code": code})

        full_err = self.handle(
            host,
            {
                "type": "add_ai_seat",
                "model_key": "gemini/gemini-4-hydrogen",
                "credential_id": host_cred,
                "reasoning": "medium",
            },
        )
        self.assertIn("가득", last(full_err, host, "error")["message"])

        self.handle(host, {"type": "set_role", "role": "spectator"})
        ok_add = self.handle(
            guest,
            {
                "type": "add_ai_seat",
                "model_key": "openai/gpt-6-luna",
                "credential_id": guest_cred,
                "reasoning": "high",
            },
        )
        self.assertEqual(len(last(ok_add, host, "room")["ai_seats"]), 1)

        full_role = self.handle(host, {"type": "set_role", "role": "player"})
        self.assertIn("가득", last(full_role, host, "error")["message"])

        leave_out = self.handle(guest, {"type": "leave_room"})
        self.assertEqual(len(last(leave_out, host, "room")["ai_seats"]), 0)

    def test_zero_humans_with_two_ais_can_start_and_fixed_npc_names_used(self) -> None:
        # 사람 닉네임이 NPC 이름("사이퍼")과 겹쳐도 NPC 고정 이름은 숫자 접미사 없이 그대로 "사이퍼"를 유지한다
        host, _, host_cred = self.connect_with_wallet("사이퍼", self.DEVICE_KEY_A, self.SECRET_GEMINI)
        out = self.handle(host, {"type": "create_room", "max_players": 4})
        code = last(out, host, "room")["code"]

        self.handle(host, {"type": "set_role", "role": "spectator"})
        for npc_id, persona in (("cipher", "bluffer"), ("raven", "detective")):
            self.handle(
                host,
                {
                    "type": "add_ai_seat",
                    "npc_id": npc_id,
                    "model_key": "gemini/gemini-4-hydrogen",
                    "credential_id": host_cred,
                    "reasoning": "high",
                    "persona": persona,
                },
            )

        start_out = self.handle(host, {"type": "start_game"})
        spec_state = last(start_out, host, "spectator_state")
        self.assertEqual(spec_state["seq"], 1)
        self.assertEqual(len(spec_state["seats"]), 2)

        ai_nicks = [s["nickname"] for s in spec_state["seats"]]
        self.assertEqual(ai_nicks, ["사이퍼", "레이븐"])
        self.assertEqual(spec_state["seats"][0]["ai"]["npc_id"], "cipher")
        self.assertEqual(spec_state["seats"][0]["ai"]["subtitle"], "집착형")

        room = self.lobby.rooms[code]
        ai_sid_0 = room.seats[0]
        ai_state_0 = last(start_out, ai_sid_0, "game_state")
        self.assertEqual(ai_state_0["seq"], 1)
        self.assertEqual(ai_state_0["view"]["you"], 0)
        self.assertEqual(ai_state_0["timer"]["reason"], "AI_TIMEOUT")
        self.assertEqual(ai_state_0["timer"]["seconds_left"], 45)

    def test_talk_preset_does_not_change_acted_at_or_seq(self) -> None:
        host, _, host_cred = self.connect_with_wallet("방장", self.DEVICE_KEY_A, self.SECRET_GEMINI)
        out = self.handle(host, {"type": "create_room"})
        code = last(out, host, "room")["code"]
        self.handle(
            host,
            {
                "type": "add_ai_seat",
                "model_key": "gemini/gemini-4-hydrogen",
                "credential_id": host_cred,
                "reasoning": "medium",
            },
        )
        self.handle(host, {"type": "start_game"})
        room = self.lobby.rooms[code]
        self.clock.now += 5.0
        before_acted_at = room.acted_at
        before_seq = room.action_seq

        talk_out = self.handle(host, {"type": "talk", "preset_id": "GREETING"})
        self.assertEqual(room.acted_at, before_acted_at)
        self.assertEqual(room.action_seq, before_seq)
        talk_evs = events(talk_out, host, "TALK")
        self.assertEqual(len(talk_evs), 1)
        self.assertEqual(talk_evs[0]["data"]["preset_id"], "GREETING")
        self.assertIn("부탁", talk_evs[0]["data"]["text"])


class TestAiActionSubmissionAndSafetyNet(AiLobbyTestBase):
    """2-4 & 2-6: submit_ai_action 검증, 마이크로 상태(AI_STATUS), 45초 안전망, 중도 추론 변경 및 소유자 이탈."""

    def test_submit_ai_action_seq_validation_illegal_action_and_45s_timeout(self) -> None:
        host, _, host_cred = self.connect_with_wallet("방장", self.DEVICE_KEY_A, self.SECRET_GEMINI)
        out = self.handle(host, {"type": "create_room"})
        code = last(out, host, "room")["code"]
        self.handle(host, {"type": "set_role", "role": "spectator"})
        for _ in range(2):
            self.handle(
                host,
                {
                    "type": "add_ai_seat",
                    "model_key": "gemini/gemini-4-hydrogen",
                    "credential_id": host_cred,
                    "reasoning": "high",
                },
            )
        self.handle(host, {"type": "start_game"})
        room = self.lobby.rooms[code]
        active = _actor(room.game)
        active_sid = room.seats[active]
        other_sid = room.seats[1 - active]
        valid_action = bot.decide(room.game.view(active), random.Random(0))

        self.assertEqual(self.lobby.submit_ai_action(active_sid, 999, valid_action), [])
        self.assertEqual(room.action_seq, 1)

        self.assertEqual(self.lobby.submit_ai_action(other_sid, 1, valid_action), [])
        self.assertEqual(room.action_seq, 1)

        illegal = {"type": "play", "card_id": 99999, "target": 1 - active, "claim": "MEMZ"}
        self.assertEqual(self.lobby.submit_ai_action(active_sid, 1, illegal), [])
        self.assertEqual(room.action_seq, 1)

        st_out = self.hooks.on_ai_status_change(
            active_sid,
            {"status": "THINKING", "hint_code": "SCANNING_HAND", "hint_text": "손패를 스캔하며 타깃을 고르는 중…"},
        )
        st_evs = events(st_out, host, "AI_STATUS")
        self.assertEqual(len(st_evs), 1)
        self.assertEqual(st_evs[0]["data"]["hint_code"], "SCANNING_HAND")

        notice = AiActionNotice(
            preset_id="CLAIM_TRUTH",
            ai_reason="상대 격리소 압박용 블러핑",
            latency_ms=420,
        )
        ok_out = self.lobby.submit_ai_action(active_sid, 1, valid_action, notice)
        self.assertEqual(room.action_seq, 2)
        self.assertTrue(events(ok_out, host, "CARD_GIVEN"))
        talk_events = events(ok_out, host, "TALK")
        self.assertTrue(talk_events)
        # NPC 대사는 CLAIM_TRUTH가 들어와도 진위 비누출 중립 키 CLAIM으로 정규화됨
        self.assertEqual(talk_events[0]["data"]["preset_id"], "CLAIM")

        self.clock.now += 44.0
        self.assertEqual(self.lobby.tick(), [])
        self.clock.now += 1.0
        timeout_out = self.lobby.tick()
        fb_evs = events(timeout_out, host, "AI_FALLBACK")
        self.assertEqual(len(fb_evs), 1)
        self.assertEqual(fb_evs[0]["data"]["reason"], "AI_TIMEOUT")

    def test_mid_game_reasoning_change_and_owner_leave_converts_ai_to_rule_bot(self) -> None:
        host, _, host_cred = self.connect_with_wallet("방장", self.DEVICE_KEY_A, self.SECRET_GEMINI)
        guest, _, guest_cred = self.connect_with_wallet("손님", self.DEVICE_KEY_B, self.SECRET_OPENAI)

        out = self.handle(host, {"type": "create_room"})
        code = last(out, host, "room")["code"]
        self.handle(guest, {"type": "join_room", "code": code})
        add_out = self.handle(
            guest,
            {
                "type": "add_ai_seat",
                "model_key": "openai/gpt-6-luna",
                "credential_id": guest_cred,
                "reasoning": "low",
            },
        )
        ai_id = last(add_out, guest, "room")["ai_seats"][0]["ai_id"]
        self.handle(host, {"type": "start_game"})
        room = self.lobby.rooms[code]
        ai_seat_idx = 2

        bad_mod = self.handle(
            guest,
            {"type": "update_ai_seat", "ai_id": ai_id, "model_key": "gemini/gemini-4-hydrogen"},
        )
        self.assertIn("게임 중에는 모델", last(bad_mod, guest, "error")["message"])

        chg_out = self.handle(
            guest,
            {"type": "update_ai_seat", "ai_id": ai_id, "reasoning": "high", "persona": "bluffer"},
        )
        rc_evs = events(chg_out, host, "AI_REASONING_CHANGED")
        self.assertEqual(len(rc_evs), 1)
        self.assertEqual(rc_evs[0]["data"]["reasoning"], "high")
        self.assertEqual(rc_evs[0]["data"]["persona"], "bluffer")

        self.handle(guest, {"type": "leave_room"})
        self.assertIn(ai_seat_idx, room.bots)

        ai_sid = room.seats[ai_seat_idx]
        self.assertEqual(
            self.lobby.submit_ai_action(ai_sid, room.action_seq, {"type": "peek"}),
            [],
        )


class TestSpectatorAlwaysOpenAndActionGuard(AiLobbyTestBase):
    """2-5(블록 11 개편): 비공개 옵션·ai_reasons 폐지 후 관전자 항상 전체 공개 및 행동 차단 검증."""

    def test_spectator_sees_full_board_without_ai_reasons_even_with_human_player(self) -> None:
        host, _, host_cred = self.connect_with_wallet("사람참가자", self.DEVICE_KEY_A, self.SECRET_GEMINI)
        spec_user = self.lobby.hello("관전자")[0]

        out = self.handle(host, {"type": "create_room"})
        code = last(out, host, "room")["code"]
        self.handle(spec_user, {"type": "join_room", "code": code, "role": "spectator"})

        for _ in range(2):
            self.handle(
                host,
                {
                    "type": "add_ai_seat",
                    "model_key": "gemini/gemini-4-hydrogen",
                    "credential_id": host_cred,
                    "reasoning": "medium",
                },
            )

        start_out = self.handle(host, {"type": "start_game"})
        room = self.lobby.rooms[code]
        spec_state = last(start_out, spec_user, "spectator_state")
        self.assertTrue(spec_state["reveal"])
        self.assertNotIn("ai_reasons", spec_state)
        for p in spec_state["view"]["players"]:
            self.assertIn("hand", p)
            self.assertEqual(len(p["hand"]), p["hand_count"])
            self.assertIn("exploit", p)

        err_out = self.handle(spec_user, {"type": "peek"})
        self.assertIn("관전자는 행동할 수 없습니다", last(err_out, spec_user, "error")["message"])

        actor = _actor(room.game)
        actor_sid = room.seats[actor]
        receiver = (actor + 1) % 3
        card = room.game.players[actor].hand[0]
        play_msg = {"type": "play", "card_id": card.id, "target": receiver, "claim": card.virus.value}
        if actor_sid == host:
            play_out = self.handle(host, play_msg)
        else:
            play_out = self.lobby.submit_ai_action(
                actor_sid,
                room.action_seq,
                play_msg,
                AiActionNotice(ai_reason="결산용 근거는 관전 상태에 노출하지 않음"),
            )

        spec_after_play = last(play_out, spec_user, "spectator_state")
        self.assertEqual(spec_after_play["view"]["transfer"]["card"]["id"], card.id)
        self.assertIn("verdict_badge", spec_after_play["view"]["transfer"])
        self.assertNotIn("ai_reasons", spec_after_play)

        recv_sid = room.seats[receiver]
        if recv_sid == host:
            peek_out = self.handle(host, {"type": "peek"})
        else:
            peek_out = self.lobby.submit_ai_action(recv_sid, room.action_seq, {"type": "peek"})

        spec_after_peek = last(peek_out, spec_user, "spectator_state")
        self.assertEqual(spec_after_peek["view"]["transfer"]["card"]["id"], card.id)

        leave_out = self.handle(spec_user, {"type": "leave_room"})
        self.assertTrue(msgs(leave_out, spec_user, "left_room"))
        self.assertEqual(room.bots, set())

    def test_ai_only_game_shows_hands_verdict_badge_without_ai_reasons(self) -> None:
        host, _, host_cred = self.connect_with_wallet("관전방장", self.DEVICE_KEY_A, self.SECRET_GEMINI)
        out = self.handle(host, {"type": "create_room"})
        code = last(out, host, "room")["code"]
        self.handle(host, {"type": "set_role", "role": "spectator"})
        for _ in range(2):
            self.handle(
                host,
                {
                    "type": "add_ai_seat",
                    "model_key": "gemini/gemini-4-hydrogen",
                    "credential_id": host_cred,
                    "reasoning": "high",
                },
            )

        start_out = self.handle(host, {"type": "start_game"})
        room = self.lobby.rooms[code]
        spec_state = last(start_out, host, "spectator_state")
        self.assertTrue(spec_state["reveal"])
        self.assertNotIn("ai_reasons", spec_state)
        for p in spec_state["view"]["players"]:
            self.assertIn("hand", p)
            self.assertEqual(len(p["hand"]), p["hand_count"])

        actor = _actor(room.game)
        actor_sid = room.seats[actor]
        card = room.game.players[actor].hand[0]
        fake_claim = "MEMZ" if card.virus.value != "MEMZ" else "CIH"
        play_out = self.lobby.submit_ai_action(
            actor_sid,
            room.action_seq,
            {"type": "play", "card_id": card.id, "target": 1 - actor, "claim": fake_claim},
            AiActionNotice(ai_reason="과감한 블러핑 시도!"),
        )
        spec_after = last(play_out, host, "spectator_state")
        transfer_view = spec_after["view"]["transfer"]
        self.assertEqual(transfer_view["card"]["id"], card.id)
        self.assertTrue(transfer_view["is_bluff"])
        self.assertEqual(transfer_view["verdict_badge"], "BLUFF")
        self.assertNotIn("ai_reasons", spec_after)


class TestWalletSecurityStatsAndLifecycle(AiLobbyTestBase):
    """2-7: 비밀 값 비노출 전수 검사, 지갑 격리, 재접속 유예 OpenWallet 유지 및 만료 파기, 판 종료 통계/칭호."""

    def test_no_secret_ever_leaks_in_any_outbox_and_wallet_lifecycle(self) -> None:
        host, wallet_id, cred_id = self.connect_with_wallet(
            "보안테스터", self.DEVICE_KEY_A, self.SECRET_GEMINI
        )
        other = self.lobby.hello("외부인")[0]

        no_wallet_err = self.handle(
            other,
            {"type": "add_credential", "provider": "gemini", "alias": "키", "secret": self.SECRET_OPENAI},
        )
        self.assertIn("지갑을 열어야", last(no_wallet_err, other, "error")["message"])

        oai_out = self.handle(
            host,
            {"type": "add_credential", "provider": "openai", "alias": "OAI키", "secret": self.SECRET_OPENAI},
        )
        oai_cred_id = last(oai_out, host, "ai_wallet")["added_credential_id"]
        probe_out = self.handle(
            host,
            {"type": "probe_ai_model", "credential_id": oai_cred_id, "model_id": "gpt-6.5-ultra-exp"},
        )
        probed_msg = last(probe_out, host, "ai_model_probed")
        self.assertEqual(probed_msg["model"]["key"], "openai/gpt-6.5-ultra-exp")
        self.assertTrue(probed_msg["model"]["is_dynamic"])

        self.handle(host, {"type": "check_credential", "id": cred_id})
        self.handle(
            host,
            {
                "type": "update_credential",
                "id": cred_id,
                "alias": "검증된 메인 키",
            },
        )

        token = self.lobby.sessions[host].token
        disc_out = self.lobby.disconnect(host)
        self.recorded_outboxes.append(disc_out)
        open_wallet = self.hooks.get_open_wallet(host)
        self.assertIsNotNone(open_wallet)
        self.assertFalse(open_wallet.is_closed)
        self.assertEqual(self.hooks.open_secret(wallet_id, cred_id), self.SECRET_GEMINI)

        self.clock.now += ROOM_GRACE_S - 5.0
        self.recorded_outboxes.append(self.lobby.tick())
        re_sid, re_out = self.lobby.hello("보안테스터", token)
        self.recorded_outboxes.append(re_out)
        self.assertEqual(re_sid, host)
        self.assertFalse(self.hooks.get_open_wallet(host).is_closed)

        wallet_ref = self.hooks.get_open_wallet(host)
        self.lobby.disconnect(host)
        self.clock.now += ROOM_GRACE_S + 1.0
        exp_out = self.lobby.tick()
        self.recorded_outboxes.append(exp_out)
        self.assertTrue(wallet_ref.is_closed)
        self.assertIsNone(self.hooks.get_open_wallet(host))
        with self.assertRaises(AiError):
            self.hooks.open_secret(wallet_id, cred_id)

        serialized = json.dumps(self.recorded_outboxes, ensure_ascii=False)
        self.assertNotIn(self.SECRET_GEMINI, serialized)
        self.assertNotIn(self.SECRET_OPENAI, serialized)
        self.assertNotIn(self.DEVICE_KEY_A, serialized)

    def test_post_game_ai_stats_awards_and_usage_summary(self) -> None:
        host, _, host_cred = self.connect_with_wallet("방장", self.DEVICE_KEY_A, self.SECRET_GEMINI)
        out = self.handle(host, {"type": "create_room", "reveal_to_spectators": True})
        code = last(out, host, "room")["code"]
        self.handle(host, {"type": "set_role", "role": "spectator"})
        for npc_id, persona in (("cipher", "bluffer"), ("luke", "detective")):
            self.handle(
                host,
                {
                    "type": "add_ai_seat",
                    "npc_id": npc_id,
                    "model_key": "gemini/gemini-4-hydrogen",
                    "credential_id": host_cred,
                    "reasoning": "high",
                    "persona": persona,
                },
            )
        self.handle(host, {"type": "start_game"})
        room = self.lobby.rooms[code]

        step = 0
        play_count = 0
        declare_count = 0
        final_out: Outbox = []
        while room.state is RoomState.PLAYING and step < 500:
            step += 1
            g = room.game
            seat = _actor(g)
            ai_sid = room.seats[seat]
            if g.pending_exploit is not None:
                action = {"type": "choose_exploit", "keep_id": g.pending_exploit[1].id}
            elif g.transfer is None:
                play_count += 1
                card = g.players[seat].hand[0]
                target = 1 - seat
                if play_count % 2 == 0:
                    claim = "MEMZ" if card.virus.value != "MEMZ" else "CIH"
                else:
                    claim = card.virus.value
                action = {"type": "play", "card_id": card.id, "target": target, "claim": claim}
            else:
                declare_count += 1
                action = {"type": "declare", "says_true": (declare_count % 3 == 0)}

            self.usage.record_tokens(host_cred, f"{code}:1", input_tokens=30, output_tokens=15)
            final_out = self.lobby.submit_ai_action(
                ai_sid,
                room.action_seq,
                action,
                AiActionNotice(latency_ms=300 + seat * 100),
            )

        self.assertEqual(room.state, RoomState.WAITING)
        self.assertIsNotNone(room.last_result)
        self.assertTrue(room.last_result["ai"])
        ai_stats = room.last_result["ai_stats"]
        self.assertEqual(len(ai_stats), 2)
        self.assertEqual(ai_stats[0]["npc_id"], "cipher")
        self.assertEqual(ai_stats[0]["nickname"], "사이퍼")
        total_bluffs = sum(s["bluff_attempts"] for s in ai_stats)
        total_challenges = sum(s["challenge_attempts"] for s in ai_stats)
        self.assertGreater(total_bluffs, 0)
        self.assertGreater(total_challenges, 0)
        self.assertTrue(room.last_result["ai_awards"])

        usage_msg = last(final_out, host, "ai_usage")
        self.assertEqual(len(usage_msg["items"]), 2)
        self.assertEqual(usage_msg["items"][0]["npc_id"], "cipher")
        self.assertTrue(usage_msg["awards"])


class TestAppWebSocketAiIntegration(unittest.TestCase):
    """2-8: app.py WebSocket(TestClient)에서 FakeProvider로 AI 3명 + 관전자 1명 판을 GAME_OVER까지 진행."""

    def setUp(self) -> None:
        self._tmpdir = tempfile.TemporaryDirectory()
        tmp_path = Path(self._tmpdir.name)
        master_key = b"W" * 32
        self.device_key = base64.urlsafe_b64encode(b"D" * 32).decode("ascii")
        self.secret = "AIzaSy_WEBSOCKET_TEST_FAKE_KEY_123456"

        catalog = load_catalog()
        store = JsonFileCredentialStore(master_key=master_key, path=tmp_path / "ws_wallets.json")
        usage = UsageTracker()
        self.provider = BotDecisionFakeProvider(lobby_ref=lambda: server.lobby)

        hooks = AiLobbyHooks(
            credential_store=store,
            usage_tracker=usage,
            catalog=catalog,
            provider_for=lambda _: self.provider,
            async_dispatch=server.dispatch,
        )
        server.lobby = Lobby(rng=random.Random(123), bot_delay=0.001, hooks=hooks)
        hooks.build_runner(bot_delay_s=0.001)
        server.connections.clear()
        self.client = TestClient(server.app)

    def tearDown(self) -> None:
        server.connections.clear()
        self._tmpdir.cleanup()

    def test_three_ai_and_one_spectator_full_game_over_websocket(self) -> None:
        def recv_until(ws: Any, target_types: set[str]) -> dict[str, Any]:
            for _ in range(2000):
                msg = ws.receive_json()
                if msg.get("type") in target_types:
                    return msg
            self.fail(f"{target_types} 메시지를 받지 못했습니다")

        with self.client.websocket_connect("/ws") as ws:
            ws.send_json({"type": "hello", "nickname": "관전호스트"})
            recv_until(ws, {"welcome"})

            ws.send_json({"type": "ai_wallet_open", "device_key": self.device_key})
            recv_until(ws, {"ai_wallet"})

            ws.send_json(
                {
                    "type": "add_credential",
                    "provider": "gemini",
                    "alias": "WS키",
                    "secret": self.secret,
                }
            )
            wallet_msg = recv_until(ws, {"ai_wallet"})
            cred_id = wallet_msg["added_credential_id"]

            ws.send_json({"type": "create_room", "name": "AI대전방", "reveal_to_spectators": True})
            recv_until(ws, {"room"})

            ws.send_json({"type": "set_role", "role": "spectator"})
            recv_until(ws, {"room"})

            for npc_id, persona in (("cipher", "balanced"), ("raven", "bluffer"), ("luke", "detective")):
                ws.send_json(
                    {
                        "type": "add_ai_seat",
                        "npc_id": npc_id,
                        "model_key": "gemini/gemini-4-hydrogen",
                        "credential_id": cred_id,
                        "reasoning": "high",
                        "persona": persona,
                    }
                )
                room_msg = recv_until(ws, {"room"})
            self.assertEqual(len(room_msg["ai_seats"]), 3)

            ws.send_json({"type": "start_game"})

            finished_room = None
            usage_received = None
            for _ in range(4000):
                msg = ws.receive_json()
                if msg.get("type") == "room" and msg.get("state") == "WAITING" and msg.get("last_result"):
                    finished_room = msg
                elif msg.get("type") == "ai_usage":
                    usage_received = msg
                if finished_room is not None and usage_received is not None:
                    break

            self.assertIsNotNone(finished_room)
            self.assertIsNotNone(usage_received)
            self.assertTrue(finished_room["last_result"]["ai"])
            self.assertEqual(len(finished_room["last_result"]["ai_stats"]), 3)
            self.assertEqual(len(usage_received["items"]), 3)
            self.assertGreater(len(self.provider.complete_calls), 0)


if __name__ == "__main__":
    unittest.main()
