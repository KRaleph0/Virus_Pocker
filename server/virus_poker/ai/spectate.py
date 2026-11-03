"""관전자 상태(spectator_view) 생성 및 비공개 정보 필터링 모듈.

설계 원칙 (명세 10.1 ~ 10.2):
- game.py를 수정하지 않고 Game 상태와 AI 판단 근거 기록으로부터 관전자 전용 뷰를 생성한다.
- 일반 관전(reveal=False)에서는 플레이어 손패(hand), 보유 익스플로잇 상세(exploit),
  전달 중인 카드의 실제 정체(transfer.card), AI 판단 근거(ai_reasons), 비공개 이벤트를
  철저히 차단한다(우회 1단계 peek 직후에도 절대 노출하지 않음).
- 전체 공개 관전(reveal=True, 사람 플레이어가 0명인 AI 전용 대전에서만 허용)에서는
  모든 손패, 전달 중인 카드, 보유 익스플로잇, 비공개 이벤트 및 AI 판단 근거 요약을 포함한다.
"""
from __future__ import annotations

from typing import Any

from ..game import Event, Game, card_json, exploit_json

PRIVATE_EVENT_KINDS = frozenset({"CARD_PEEKED", "EXPLOIT_RECEIVED"})


def can_reveal_to_spectators(human_player_count: int, reveal_requested: bool) -> bool:
    """방 설정이 전체 공개를 요청했더라도 인간 플레이어가 0명일 때만 전체 공개를 허용한다."""
    return bool(reveal_requested) and human_player_count == 0


def event_visible_to_spectator(event: Event, reveal: bool) -> bool:
    """관전자에게 해당 게임 이벤트를 전송해도 되는지 판별한다."""
    if reveal:
        return True
    if event.visible_to is not None:
        return False
    if event.kind in PRIVATE_EVENT_KINDS:
        return False
    return True


def spectator_view(
    game: Game,
    reveal: bool,
    ai_reasons: dict[int, str] | None = None,
) -> dict[str, Any]:
    """관전자에게 전달할 게임 상태 뷰를 생성한다."""
    players_out: list[dict[str, Any]] = []
    for p in game.players:
        p_info: dict[str, Any] = {
            "id": p.id,
            "hand_count": len(p.hand),
            "quarantine": [card_json(c) for c in p.quarantine],
            "has_exploit": p.exploit is not None,
            "firewall": p.firewall_until is not None,
            "firewall_turns": game.firewall_turns_left(p),
        }
        if reveal:
            p_info["hand"] = [card_json(c) for c in p.hand]
            p_info["exploit"] = exploit_json(p.exploit) if p.exploit else None
        players_out.append(p_info)

    t = game.transfer
    transfer_out: dict[str, Any] | None = None
    if t is not None:
        transfer_out = {
            "sender": t.sender,
            "receiver": t.receiver,
            "claim": t.claim.value,
            "can_pass": t.can_pass,
            "seen_by": sorted(t.seen_by),
            "card": card_json(t.card) if reveal else None,
        }
        if reveal and t.card is not None:
            is_bluff = t.card.virus != t.claim
            transfer_out["is_bluff"] = is_bluff
            transfer_out["verdict_badge"] = "BLUFF" if is_bluff else "TRUTH"
            transfer_out["verdict_label"] = "블러핑!" if is_bluff else "진실"


    out: dict[str, Any] = {
        "phase": game.phase.value,
        "turn": game.turn,
        "active": game.active,
        "players": players_out,
        "transfer": transfer_out,
        "loser": game.loser,
        "loss_reason": game.loss_reason,
        "exploit_kinds": [kind.value for kind in game.exploit_kinds],
        "banned_exploits": [kind.value for kind in game.banned_exploits],
        "captcha_armed": game.captcha_armed,
    }
    if reveal:
        out["ai_reasons"] = {int(k): str(v) for k, v in (ai_reasons or {}).items()}
    return out
