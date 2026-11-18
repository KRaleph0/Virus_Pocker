"""관전자 상태(spectator_view) 생성 모듈.

설계 원칙 (블록 11 개편):
- game.py를 수정하지 않고 Game 상태로부터 관전자 전용 뷰를 생성한다.
- 관전 비공개 제한과 실시간 속마음(ai_reasons) 노출은 폐지되어, 관전자는 항상 모든
  플레이어의 손패(hand), 보유 익스플로잇 상세(exploit), 전달 중인 카드의 실제 정체
  (transfer.card + 진실/블러핑 배지), 공개·비공개 이벤트를 그대로 관전한다.
"""
from __future__ import annotations

from typing import Any

from ..game import Event, Game, card_json, exploit_json

PRIVATE_EVENT_KINDS = frozenset({"CARD_PEEKED", "EXPLOIT_RECEIVED"})


def can_reveal_to_spectators(human_player_count: int = 0, reveal_requested: bool = True) -> bool:
    """하위 호환용 진입점: 관전자는 인원 구성·방 옵션과 무관하게 항상 전체 공개로 관전한다."""
    return True


def event_visible_to_spectator(event: Event, reveal: bool = True) -> bool:
    """관전자에게 해당 게임 이벤트를 전송해도 되는지 판별한다 (항상 공개)."""
    return True


def spectator_view(
    game: Game,
    reveal: bool = True,
    ai_reasons: dict[int, str] | None = None,
) -> dict[str, Any]:
    """관전자에게 전달할 전체 공개 게임 상태 뷰를 생성한다 (`ai_reasons` 미포함)."""
    players_out: list[dict[str, Any]] = []
    for p in game.players:
        p_info: dict[str, Any] = {
            "id": p.id,
            "hand_count": len(p.hand),
            "quarantine": [card_json(c) for c in p.quarantine],
            "has_exploit": p.exploit is not None,
            "firewall": p.firewall_until is not None,
            "hand": [card_json(c) for c in p.hand],
            "exploit": exploit_json(p.exploit) if p.exploit else None,
        }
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
            "card": card_json(t.card),
        }
        if t.card is not None:
            is_bluff = t.card.virus != t.claim
            transfer_out["is_bluff"] = is_bluff
            transfer_out["verdict_badge"] = "BLUFF" if is_bluff else "TRUTH"
            transfer_out["verdict_label"] = "블러핑!" if is_bluff else "진실"

    return {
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
