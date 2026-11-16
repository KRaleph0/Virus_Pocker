"""6인 고정 NPC 전용 규칙 봇(npc_bot) 및 판 단위 대국 상태 추적 모듈.

설계 원칙 (docs/NPC_OPPONENT_DESIGN.md 2장·3장):
- 모든 판단은 오직 해당 좌석에 허용된 `Game.view(seat)` 공개 정보와 본인 손패만 사용한다.
- 5단계 의사결정 우선순위를 따른다:
  1) 합법 행동 확인
  2) 명백한 무효 행동(방화벽 활성 대상 공격) 회피 및 자신의 즉각 패배 위기 방어
  3) 기본 게임 상황 판단(상대 확정 킬각, 미확인 카드 매수 카운팅)
  4) 6인 NPC 고유 성향 및 대국 단위 타깃(`focus_target`, `revenge_target`, `favorite_target`) 가중치 반영
  5) 최종 행동 및 진위 비누출 NPC 대사 프리셋(`preset_id`) 선택
- LLM 단건 실패, 연속 3회/인증 실패 영구 대체(`FALLBACK`), 소유자 방 이탈(`_auto_play`),
  익스플로잇 갈무리 선택(`CHOOSE_EXPLOIT`) 모두 이 모듈을 통해 일관된 NPC 정체성을 유지한다.
"""
from __future__ import annotations

from collections import Counter
from dataclasses import dataclass
import random
from typing import Any, Iterable

from ..cards import COPIES_PER_VIRUS, Virus
from ..game import Event
from .npc import require_npc

Message = dict[str, Any]

# NPC 초기 선호 확률 가중치 (docs/NPC_OPPONENT_DESIGN.md 2.2절)
CIPHER_FOCUS_PROB = 0.75
RAVEN_REVENGE_PROB = 0.75
LUKE_TRUTH_PROB = 0.80
BYTE_BLUFF_PROB = 0.80
JET_DECLARE_PROB = 0.85
MOCHA_AVOID_FAVORITE_PROB = 0.80


@dataclass
class NpcGameState:
    """한 판 동안 유지되는 NPC 좌석별 타깃 상태."""
    npc_id: str
    seat: int
    focus_target: int | None = None
    revenge_target: int | None = None
    favorite_target: int | None = None
    last_transfer_sender: int | None = None
    last_transfer_receiver: int | None = None

    def ensure_targets(self, view: dict[str, Any], rng: random.Random) -> None:
        """대국 중 유효한 상대 좌석 목록을 기준으로 고정 타깃(사이퍼·모카)을 초기화/보정한다."""
        you = int(view.get("you", self.seat))
        self.seat = you
        other_ids = [
            int(p["id"])
            for p in view.get("players", [])
            if isinstance(p, dict) and int(p.get("id", -1)) != you
        ]
        if not other_ids:
            return
        if self.npc_id == "cipher":
            if self.focus_target is None or self.focus_target not in other_ids:
                self.focus_target = rng.choice(other_ids)
        elif self.npc_id == "mocha":
            if self.favorite_target is None or self.favorite_target not in other_ids:
                self.favorite_target = rng.choice(other_ids)

    def on_event(self, kind: str, data: dict[str, Any], sender_hint: int | None = None) -> None:
        """공개 게임 이벤트 1건을 반영해 레이븐의 원한 대상(`revenge_target`)을 결정론적으로 갱신한다."""
        if kind in ("CARD_GIVEN", "CARD_PASSED"):
            s = data.get("sender")
            r = data.get("receiver")
            if isinstance(s, int) and not isinstance(s, bool):
                self.last_transfer_sender = s
            if isinstance(r, int) and not isinstance(r, bool):
                self.last_transfer_receiver = r
            return

        if self.npc_id != "raven":
            return

        if kind == "HOTFIX_MOVED":
            receiver = data.get("receiver")
            sender = data.get("sender")
            if (
                receiver == self.seat
                and isinstance(sender, int)
                and not isinstance(sender, bool)
                and sender != self.seat
            ):
                self.revenge_target = sender
            return

        if kind == "CARD_REVEALED":
            receiver = data.get("receiver", data.get("player"))
            sender = data.get("sender", sender_hint if sender_hint is not None else self.last_transfer_sender)
            correct = bool(data.get("correct"))
            if not isinstance(receiver, int) or isinstance(receiver, bool):
                return
            if not isinstance(sender, int) or isinstance(sender, bool):
                return
            eater = data.get("eater", sender if correct else receiver)
            if eater == self.seat:
                counterpart = sender if self.seat == receiver else receiver
                if isinstance(counterpart, int) and counterpart != self.seat:
                    self.revenge_target = counterpart

    def on_events(
        self,
        events: Iterable[Event | dict[str, Any]],
        sender_hint: int | None = None,
    ) -> None:
        """복수의 게임 이벤트를 순서대로 반영한다."""
        for ev in events:
            if isinstance(ev, Event):
                self.on_event(ev.kind, ev.data, sender_hint=sender_hint)
            elif isinstance(ev, dict):
                kind = str(ev.get("kind") or "")
                data = ev.get("data") if isinstance(ev.get("data"), dict) else ev
                self.on_event(kind, data, sender_hint=sender_hint)

    def to_prompt_dict(self, seat_names: list[str] | None = None) -> dict[str, Any]:
        """프롬프트에 주입할 현재 타깃 요약 정보를 반환한다."""
        names = seat_names or []

        def _fmt(tid: int | None) -> str | None:
            if tid is None:
                return None
            if 0 <= tid < len(names) and names[tid]:
                return f"{tid}번 ({names[tid]})"
            return f"{tid}번"

        info: dict[str, Any] = {"npc_id": self.npc_id}
        if self.npc_id == "cipher":
            info["focus_target"] = self.focus_target
            info["focus_target_label"] = _fmt(self.focus_target)
        elif self.npc_id == "raven":
            info["revenge_target"] = self.revenge_target
            info["revenge_target_label"] = _fmt(self.revenge_target)
        elif self.npc_id == "mocha":
            info["favorite_target"] = self.favorite_target
            info["favorite_target_label"] = _fmt(self.favorite_target)
        return info


def init_npc_game_state(
    npc_id: str,
    seat: int,
    num_players: int,
    rng: random.Random,
) -> NpcGameState:
    """대국 시작 시 NPC 좌석의 초기 상태를 생성한다."""
    npc = require_npc(npc_id)
    state = NpcGameState(npc_id=npc.npc_id, seat=seat)
    others = [i for i in range(num_players) if i != seat]
    if others:
        if npc.npc_id == "cipher":
            state.focus_target = rng.choice(others)
        elif npc.npc_id == "mocha":
            state.favorite_target = rng.choice(others)
    return state


def decide(
    view: dict[str, Any],
    rng: random.Random,
    npc_id: str = "cipher",
    state: NpcGameState | None = None,
    include_emote: bool = True,
) -> Message:
    """`Game.view(seat)`와 NPC 성향·대국 상태를 바탕으로 합법 행동 1건을 결정한다."""
    npc = require_npc(npc_id)
    you = int(view.get("you", 0))
    if state is None:
        state = NpcGameState(npc_id=npc.npc_id, seat=you)
    state.ensure_targets(view, rng)

    phase = str(view.get("phase") or "PLAY").upper()
    if phase == "CHOOSE_EXPLOIT":
        return _choose_exploit(view, rng, npc.npc_id)
    if phase == "PLAY":
        exploit_msg = _exploit(view, rng, npc.npc_id, state)
        if exploit_msg is not None:
            return exploit_msg
        return _play(view, rng, npc.npc_id, state, include_emote=include_emote)

    transfer = view.get("transfer") or {}
    if transfer.get("card") is not None:
        return _pass(view, rng, npc.npc_id, state, include_emote=include_emote)
    return _respond(view, rng, npc.npc_id, state, include_emote=include_emote)


# ---- 내부 판단 헬퍼 ----

def _unseen_counts(view: dict[str, Any]) -> dict[str, int]:
    hand_counts = Counter(c["virus"] for c in view.get("hand", []))
    quar_counts = Counter(
        c["virus"]
        for p in view.get("players", [])
        for c in p.get("quarantine", [])
    )
    transfer = view.get("transfer")
    peeked_virus = (
        transfer["card"]["virus"]
        if isinstance(transfer, dict) and isinstance(transfer.get("card"), dict)
        else None
    )
    out: dict[str, int] = {}
    for v in Virus:
        known = hand_counts[v.value] + quar_counts[v.value]
        if peeked_virus == v.value and view.get("phase") == "RESPOND":
            # 내 손패에 없고 방금 확인한 전달 카드도 알고 있는 카드에 포함
            known += 1
        out[v.value] = max(0, COPIES_PER_VIRUS - known)
    return out


def _public_unseen_counts(view: dict[str, Any]) -> dict[str, int]:
    """상대도 확인할 수 있는 공개 격리소만으로 남은 매수를 계산한다."""
    counts = Counter(c["virus"] for p in view.get("players", []) for c in p.get("quarantine", []))
    return {v.value: max(0, COPIES_PER_VIRUS - counts[v.value]) for v in Virus}


def _player_danger(player: dict[str, Any]) -> bool:
    counts = Counter(c["virus"] for c in player.get("quarantine", []))
    return bool(counts) and (max(counts.values()) >= 3 or len(counts) >= len(Virus) - 1)


def _would_eliminate_player(player: dict[str, Any], virus: str | None = None) -> bool:
    """해당 플레이어가 카드 1장(또는 특정 바이러스)을 더 먹으면 즉시 탈락할 위기인지 확인한다."""
    counts = Counter(c["virus"] for c in player.get("quarantine", []))
    if not counts:
        return False
    if virus is not None:
        if counts[virus] >= 3:
            return True
        if len(counts) >= len(Virus) - 1 and counts[virus] == 0:
            return True
        return False
    return max(counts.values()) >= 3 or len(counts) >= len(Virus) - 1


def _non_firewall_targets(
    candidate_ids: list[int],
    players_by_id: dict[int, dict[str, Any]],
) -> list[int]:
    """방화벽이 켜지지 않은 유효 대상 목록을 반환한다. 전원 방화벽이면 원래 후보를 유지한다."""
    safe = [
        tid
        for tid in candidate_ids
        if not players_by_id.get(tid, {}).get("firewall", False)
    ]
    return safe if safe else list(candidate_ids)


def _select_target(
    view: dict[str, Any],
    candidate_ids: list[int],
    rng: random.Random,
    npc_id: str,
    state: NpcGameState,
    virus_hint: str | None = None,
    respects_firewall: bool = True,
    guaranteed_transfer: bool = False,
) -> int:
    """행동별 방화벽 효과·실제 카드의 탈락 압박·NPC 선호도를 종합한다."""
    players_by_id = {int(p["id"]): p for p in view.get("players", [])}
    safe_targets = (_non_firewall_targets(candidate_ids, players_by_id)
                    if respects_firewall else list(candidate_ids))
    if len(safe_targets) == 1:
        return safe_targets[0]

    kill_targets = [
        tid
        for tid in safe_targets
        if virus_hint is not None and _would_eliminate_player(players_by_id.get(tid, {}), virus_hint)
    ]

    # HOTFIX처럼 실제 격리소 이동이 보장되는 행동만 확정 탈락으로 취급한다.
    if guaranteed_transfer and kill_targets:
        return rng.choice(kill_targets)

    if npc_id == "cipher":
        focus = state.focus_target
        focus_safe = (
            focus is not None
            and focus in safe_targets
        )
        # 실제 보낼 카드로 탈락을 압박할 수 있을 때만 표적 선호를 유예한다.
        other_kills = [tid for tid in kill_targets if tid != focus]
        if other_kills and focus not in kill_targets:
            return rng.choice(other_kills)
        if focus_safe and rng.random() < CIPHER_FOCUS_PROB:
            return int(focus)
        if kill_targets:
            return rng.choice(kill_targets)
        return rng.choice(safe_targets)

    if npc_id == "raven":
        rev = state.revenge_target
        rev_safe = (
            rev is not None
            and rev in safe_targets
        )
        other_kills = [tid for tid in kill_targets if tid != rev]
        if other_kills and rev not in kill_targets:
            return rng.choice(other_kills)
        if rev_safe and rng.random() < RAVEN_REVENGE_PROB:
            return int(rev)
        if kill_targets:
            return rng.choice(kill_targets)
        return rng.choice(safe_targets)

    if npc_id == "mocha":
        fav = state.favorite_target
        non_fav = [tid for tid in safe_targets if tid != fav]
        # 다인전에서 편애 대상 외의 유효 대상이 있을 때 약 80% 확률로 편애 대상 회피
        if non_fav:
            non_fav_kills = [tid for tid in kill_targets if tid != fav]
            if non_fav_kills:
                return rng.choice(non_fav_kills)
            if rng.random() < MOCHA_AVOID_FAVORITE_PROB:
                return rng.choice(non_fav)
        if kill_targets:
            return rng.choice(kill_targets)
        return rng.choice(safe_targets)

    # luke, byte, jet: 실제 카드의 탈락 압박 우선 후 안전 대상 중 선택
    if kill_targets and rng.random() < 0.75:
        return rng.choice(kill_targets)
    return rng.choice(safe_targets)


def _choose_claim(
    truth: str,
    target_player: dict[str, Any],
    me_player: dict[str, Any],
    unseen: dict[str, int],
    rng: random.Random,
    npc_id: str,
) -> str:
    """실제 카드(`truth`)와 NPC 성향(루크 정직 80%, 바이트 거짓 80%) 및 노출 현황을 고려해 주장할 바이러스를 고른다."""
    all_viruses = [v.value for v in Virus]
    target_q_counts = Counter(c["virus"] for c in target_player.get("quarantine", []))

    # 이미 8장이 모두 공개되어 거짓말이 100% 들통나는 바이러스는 거짓 후보에서 제외
    plausible_lies = [
        v for v in all_viruses
        if v != truth and unseen.get(v, 0) > 0
    ]
    # 먹는 카드 종류는 주장과 무관하다. 자기 격리소 위험만으로 거짓 주장을 강제하지 않는다.

    def _pick_lie() -> str:
        if not plausible_lies:
            return truth
        # 상대 격리소에 이미 쌓여 있어 압박이 되는 바이러스를 우선 고려
        pressuring = [v for v in plausible_lies if target_q_counts[v] >= 2]
        if pressuring and rng.random() < 0.6:
            return rng.choice(pressuring)
        return rng.choice(plausible_lies)

    if npc_id == "luke":
        # 원칙주의자: 실제 카드 위험과 별개로 약 80% 진실 주장을 유지한다.
        if rng.random() < LUKE_TRUTH_PROB or not plausible_lies:
            return truth
        return _pick_lie()

    if npc_id == "byte":
        # 허풍쟁이: 유효한 거짓 주장이 있으면 약 80% 확률로 거짓 주장
        if not plausible_lies:
            return truth
        if rng.random() < BYTE_BLUFF_PROB:
            return _pick_lie()
        return truth

    # 기타 NPC: 균형 잡힌 진실/블러핑
    if not plausible_lies or rng.random() < 0.5:
        return truth
    return _pick_lie()


def _select_play_or_pass_emote(
    kind: str,
    npc_id: str,
    target: int,
    num_players: int,
    state: NpcGameState,
    rng: random.Random,
) -> str:
    """실제 카드의 참/거짓(`truth`)을 전혀 참조하지 않고 행동 종류와 캐릭터 맥락만으로 대사 키를 고른다."""
    if kind == "pass":
        roll = rng.random()
        if roll < 0.65:
            return "PASS_THREAT"
        if roll < 0.85:
            return "CLAIM"
        return "TAUNT"

    # PLAY 단계
    if npc_id == "mocha" and (num_players <= 2 or target == state.favorite_target):
        return "TAUNT" if rng.random() < 0.6 else "CLAIM"
    if npc_id == "cipher" and target == state.focus_target:
        return "TAUNT" if rng.random() < 0.5 else "CLAIM"
    if npc_id == "raven" and target == state.revenge_target:
        return "TAUNT" if rng.random() < 0.6 else "CLAIM"
    return "CLAIM" if rng.random() < 0.7 else "TAUNT"


def _play(
    view: dict[str, Any],
    rng: random.Random,
    npc_id: str,
    state: NpcGameState,
    include_emote: bool = True,
) -> Message:
    you = int(view["you"])
    players = view.get("players", [])
    players_by_id = {int(p["id"]): p for p in players}
    me = players_by_id[you]
    candidate_ids = [int(p["id"]) for p in players if int(p["id"]) != you]

    hand = list(view.get("hand", []))
    # 내가 되받아 먹어도 즉시 패배하지 않는 실물 카드가 있으면 먼저 선택한다.
    safe_hand = [c for c in hand if not _would_eliminate_player(me, c["virus"])]
    card = rng.choice(safe_hand or hand)
    target = _select_target(view, candidate_ids, rng, npc_id, state, virus_hint=card["virus"])
    target_player = players_by_id.get(target, {})

    unseen = _public_unseen_counts(view)
    claim = _choose_claim(card["virus"], target_player, me, unseen, rng, npc_id)
    msg: Message = {
        "type": "play",
        "card_id": card["id"],
        "target": target,
        "claim": claim,
    }
    if include_emote:
        msg["preset_id"] = _select_play_or_pass_emote(
            "play", npc_id, target, len(players), state, rng
        )
    return msg


def _pass(
    view: dict[str, Any],
    rng: random.Random,
    npc_id: str,
    state: NpcGameState,
    include_emote: bool = True,
) -> Message:
    you = int(view["you"])
    players = view.get("players", [])
    players_by_id = {int(p["id"]): p for p in players}
    me = players_by_id[you]
    pass_targets = [int(t) for t in view.get("pass_targets", [])]
    truth = str(view["transfer"]["card"]["virus"])

    target = _select_target(view, pass_targets, rng, npc_id, state, virus_hint=truth)
    target_player = players_by_id.get(target, {})
    unseen = _public_unseen_counts(view)
    claim = _choose_claim(truth, target_player, me, unseen, rng, npc_id)

    msg: Message = {
        "type": "pass",
        "target": target,
        "claim": claim,
    }
    if include_emote:
        msg["preset_id"] = _select_play_or_pass_emote(
            "pass", npc_id, target, len(players), state, rng
        )
    return msg


def _respond(
    view: dict[str, Any],
    rng: random.Random,
    npc_id: str,
    state: NpcGameState,
    include_emote: bool = True,
) -> Message:
    _ = state
    you = int(view["you"])
    players_by_id = {int(p["id"]): p for p in view.get("players", [])}
    me = players_by_id[you]
    claim = str(view["transfer"]["claim"])
    pass_targets = list(view.get("pass_targets") or [])

    unseen = _unseen_counts(view).get(claim, 0)
    # 1. 내 손패와 공개 격리소에 해당 바이러스 8장이 모두 드러나 있으면 100% 거짓말 간파
    if unseen <= 0:
        msg: Message = {"type": "declare", "says_true": False}
        if include_emote:
            msg["preset_id"] = "DOUBT"
        return msg

    # 2. 오판 시 즉시 패배하는 고위험 상황(동종 3장 보유 또는 7종 보유)에서는 넘기기(peek)가 가능하면 우선 회피
    # 다른 종류 3장 보유만으로 모든 판정을 회피하지 않는다.
    # 주장 종류가 위험하거나, 가능한 실물 종류 전부가 치명적일 때만 성격을 유예한다.
    possible = [v for v, count in _unseen_counts(view).items() if count > 0]
    high_risk_loss = _would_eliminate_player(me, claim) or (
        bool(possible) and all(_would_eliminate_player(me, v) for v in possible)
    )
    if pass_targets and high_risk_loss:
        return {"type": "peek"}

    # 3. 제트(판정광): 고위험 상황이 아니면 다인전에서도 약 85% 확률로 직접 판정(declare) 선택
    if pass_targets:
        if npc_id == "jet":
            if rng.random() >= JET_DECLARE_PROB:
                return {"type": "peek"}
        else:
            if rng.random() < 0.30:
                return {"type": "peek"}

    # 4. 루크·모카를 포함한 모든 NPC는 상대 주장을 맹신하지 않고 미확인 매수 확률로 방어
    trust_prob = 0.30 if unseen <= 2 else 0.50
    says_true = rng.random() < trust_prob
    msg = {"type": "declare", "says_true": says_true}
    if include_emote:
        msg["preset_id"] = "TRUST" if says_true else "DOUBT"
    return msg


def _exploit(
    view: dict[str, Any],
    rng: random.Random,
    npc_id: str,
    state: NpcGameState,
) -> Message | None:
    """보유 중인 익스플로잇이 현재 상황과 NPC 성향에 유리할 때 사용 메시지를 반환한다."""
    ex = view.get("exploit")
    if ex is None or view.get("exploit_used"):
        return None
    you = int(view["you"])
    players = view.get("players", [])
    players_by_id = {int(p["id"]): p for p in players}
    me = players_by_id[you]
    other_ids = [int(p["id"]) for p in players if int(p["id"]) != you]
    counts = Counter(c["virus"] for c in me.get("quarantine", []))
    danger = _player_danger(me)
    kind = str(ex.get("kind") or "")

    if kind == "FIREWALL":
        return {"type": "use_exploit"}
    if kind == "CAPTCHA":
        use_prob = 0.65 if npc_id in ("cipher", "raven", "byte", "jet") else 0.45
        return {"type": "use_exploit"} if rng.random() < use_prob else None
    if kind == "FORCE_QUIT" and len(view.get("hand", [])) <= 3 and other_ids:
        target = _select_target(view, other_ids, rng, npc_id, state, respects_firewall=False)
        return {"type": "use_exploit", "target": target}
    if kind == "SYSTEM_RESTORE" and danger and me.get("quarantine"):
        return {"type": "use_exploit"}
    if kind == "HOTFIX" and counts and other_ids and (danger or rng.random() < 0.40):
        virus = max(counts, key=counts.get)
        card = next(c for c in me["quarantine"] if c["virus"] == virus)
        target = _select_target(view, other_ids, rng, npc_id, state, virus_hint=virus,
                                respects_firewall=False, guaranteed_transfer=True)
        return {"type": "use_exploit", "target": target, "card_id": card["id"]}
    if kind == "P2P_SHARE":
        if len(view.get("hand", [])) <= 2 or (npc_id == "byte" and rng.random() < 0.40):
            return {"type": "use_exploit"}
    return None


def _choose_exploit(
    view: dict[str, Any],
    rng: random.Random,
    npc_id: str,
) -> Message:
    """보유 한도 초과 드로우(`CHOOSE_EXPLOIT`) 시 위기 상황과 NPC 성향에 맞는 카드를 선택한다."""
    options = list(view.get("pending_exploit") or [])
    if not options:
        raise ValueError("pending_exploit 후보가 없습니다")
    if len(options) == 1:
        return {"type": "choose_exploit", "keep_id": int(options[0]["id"])}

    you = int(view.get("you", 0))
    players_by_id = {int(p["id"]): p for p in view.get("players", [])}
    me = players_by_id.get(you, {})
    danger = _player_danger(me)
    low_hand = len(view.get("hand", [])) <= 3

    def _score(card: dict[str, Any]) -> tuple[int, float]:
        kind = str(card.get("kind") or "")
        s = 0
        if danger and kind in ("SYSTEM_RESTORE", "HOTFIX", "FIREWALL"):
            s += 50
        if low_hand and kind in ("FORCE_QUIT", "P2P_SHARE"):
            s += 40
        if npc_id in ("cipher", "raven"):
            s += {"HOTFIX": 30, "CAPTCHA": 25, "FIREWALL": 15, "FORCE_QUIT": 10}.get(kind, 5)
        elif npc_id == "luke":
            s += {"FIREWALL": 30, "SYSTEM_RESTORE": 25, "HOTFIX": 20, "FORCE_QUIT": 15}.get(kind, 5)
        elif npc_id == "byte":
            s += {"CAPTCHA": 30, "P2P_SHARE": 25, "HOTFIX": 20, "FIREWALL": 15}.get(kind, 5)
        elif npc_id == "jet":
            s += {"HOTFIX": 30, "CAPTCHA": 25, "SYSTEM_RESTORE": 20, "FIREWALL": 15}.get(kind, 5)
        elif npc_id == "mocha":
            s += {"FIREWALL": 30, "SYSTEM_RESTORE": 25, "FORCE_QUIT": 20, "HOTFIX": 10}.get(kind, 5)
        return (s, rng.random())

    best = max(options, key=_score)
    return {"type": "choose_exploit", "keep_id": int(best["id"])}
