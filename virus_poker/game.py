"""바이러스 포커 일반 모드 게임 로직.

UI·네트워크와 무관한 순수 상태 머신 (서버 권위형 구조의 서버 쪽 핵심).
서버는 클라이언트 액션을 public 메서드로 전달하고, 반환된 이벤트를 visible_to에 맞춰
브로드캐스트한 뒤 각 플레이어에게 view(pid)를 보낸다. 규칙 위반은 IllegalAction으로 거부되며,
거부된 액션은 상태를 바꾸지 않는다.
"""
from __future__ import annotations

import functools
import random
from collections import Counter
from dataclasses import dataclass, field
from enum import Enum
from typing import Callable

from .cards import Card, Exploit, ExploitCard, Virus, build_deck, build_exploit_deck


class IllegalAction(Exception):
    pass


class Phase(Enum):
    PLAY = "PLAY"                      # 턴 플레이어가 카드를 내거나 익스플로잇 사용
    RESPOND = "RESPOND"                # 카드를 받은 사람이 진짜/가짜/넘기기 중 선택
    CHOOSE_EXPLOIT = "CHOOSE_EXPLOIT"  # 보유 한도 초과 드로우 — 남길 1장 선택
    GAME_OVER = "GAME_OVER"


@dataclass(frozen=True)
class Event:
    kind: str
    data: dict
    visible_to: frozenset[int] | None = None  # None이면 전원 공개

    def visible(self, pid: int) -> bool:
        return self.visible_to is None or pid in self.visible_to


@dataclass
class Rules:
    exploits_enabled: bool = True
    # 격리소에 카드가 N장 쌓일 때마다 익스플로잇 1장 드로우. 수급량 미확정 — 임시로 2장마다.
    exploit_draw_every: int = 2
    exploit_copies: int = 3
    # 로테이션: 판 시작 시 익스플로잇 종류 중 이만큼(최소~최대)을 랜덤으로 빼고 진행
    exploit_bans: tuple[int, int] = (1, 2)
    firewall_turns: int = 3
    same_virus_limit: int = 4


@dataclass
class Player:
    id: int
    hand: list[Card] = field(default_factory=list)
    quarantine: list[Card] = field(default_factory=list)
    exploit: ExploitCard | None = None
    firewall_until: int | None = None  # 이 턴 번호까지 방화벽 유지
    quarantine_count: int = 0          # 드로우 주기 계산용 누적 격리 횟수


@dataclass
class Transfer:
    card: Card
    sender: int        # 마지막으로 주장한 사람 — 판정이 맞으면 이 사람이 먹는다
    receiver: int
    claim: Virus
    seen_by: set[int]  # 카드를 본 사람 — 넘길 대상에서 제외
    can_pass: bool = True
    peeked: bool = False  # 받은 사람이 넘기려고 몰래 확인함 — 이제 넘겨야만 한다


def card_json(card: Card) -> dict:
    return {"id": card.id, "virus": card.virus.value}


def exploit_json(card: ExploitCard) -> dict:
    return {"id": card.id, "kind": card.kind.value}


def _action(fn):
    @functools.wraps(fn)
    def wrapper(self: Game, *args, **kwargs) -> list[Event]:
        if self.phase is Phase.GAME_OVER:
            raise IllegalAction("게임이 끝났습니다")
        self._events = []
        fn(self, *args, **kwargs)
        return self._events
    return wrapper


class Game:
    def __init__(self, num_players: int, rules: Rules | None = None, rng: random.Random | None = None):
        if not 2 <= num_players <= 6:
            raise ValueError("플레이어 수는 2~6명")
        self.rules = rules or Rules()
        self.rng = rng or random.Random()
        self.players = [Player(i) for i in range(num_players)]
        self.phase = Phase.PLAY
        self.active = 0
        self.turn = 0
        self.transfer: Transfer | None = None
        self.loser: int | None = None
        self.loss_reason: str | None = None
        self.exploit_used = False
        self.captcha_armed = False
        self.pending_exploit: tuple[int, ExploitCard] | None = None
        self._resume: Callable[[], None] | None = None
        self._events: list[Event] = []

        # 남는 카드도 버리지 않고 전부 분배 (기본 카드 보존 원칙) — 일부는 1장 더 받는다
        deck = build_deck()
        self.rng.shuffle(deck)
        offset = self.rng.randrange(num_players)
        for i, card in enumerate(deck):
            self.players[(i + offset) % num_players].hand.append(card)

        self.exploit_deck: list[ExploitCard] = []
        self.exploit_discard: list[ExploitCard] = []
        self.exploit_kinds: list[Exploit] = []   # 이번 판에 쓰는 종류
        self.banned_exploits: list[Exploit] = []  # 로테이션으로 빠진 종류 (2인 판의 방화벽은 제외 대상이라 여기 없음)
        if self.rules.exploits_enabled:
            # 방화벽은 피해 갈 대상이 있어야 의미가 있어 2인 판에서 제외
            pool = [k for k in Exploit if not (k is Exploit.FIREWALL and num_players == 2)]
            lo, hi = self.rules.exploit_bans
            banned = set(self.rng.sample(pool, min(self.rng.randint(lo, hi), len(pool) - 1)))
            self.exploit_kinds = [k for k in pool if k not in banned]
            self.banned_exploits = [k for k in pool if k in banned]
            self.exploit_deck = build_exploit_deck(self.rules.exploit_copies, set(Exploit) - set(self.exploit_kinds))
            self.rng.shuffle(self.exploit_deck)
            self._emit("EXPLOIT_ROTATION", kinds=[k.value for k in self.exploit_kinds],
                       banned=[k.value for k in self.banned_exploits])

        self._start_turn(self.rng.randrange(num_players))
        self.initial_events = self._events

    # ---- 액션 ----

    @_action
    def play(self, pid: int, card_id: int, target: int, claim: Virus) -> None:
        """턴 플레이어가 손패 1장을 주장과 함께 target에게 준다."""
        self._require_active(pid)
        me = self.players[pid]
        card = self._find(me.hand, card_id)
        self._check_other(pid, target)
        me.hand.remove(card)
        t = Transfer(card, pid, target, claim, {pid}, can_pass=not self.captcha_armed)
        self.captcha_armed = False
        self._emit("CARD_GIVEN", sender=pid, receiver=target, claim=claim.value, can_pass=t.can_pass)
        self._deliver(t)

    @_action
    def declare(self, pid: int, says_true: bool) -> None:
        """진짜(says_true=True) / 가짜(False) 선언. 카드를 열어 판정한다."""
        t = self._require_receiver(pid)
        if t.peeked:
            raise IllegalAction("확인한 카드는 넘겨야 합니다")
        correct = says_true == (t.card.virus is t.claim)
        eater = t.sender if correct else t.receiver
        self.transfer = None
        self._emit("CARD_REVEALED", player=pid, card=card_json(t.card), claim=t.claim.value,
                   says_true=says_true, correct=correct)
        self._quarantine(eater, t.card, then=lambda: self._start_turn(eater))

    @_action
    def peek(self, pid: int) -> None:
        """넘기기 1단계: 받은 카드를 몰래 확인한다. 확인한 뒤에는 진짜/가짜 선언 없이 반드시 넘겨야 한다.
        (넘길 때 붙일 주장은 카드를 본 뒤에 정해야 하므로 확인과 넘기기를 나눈다)"""
        t = self._require_receiver(pid)
        if t.peeked:
            raise IllegalAction("이미 확인한 카드입니다")
        if not t.can_pass:
            raise IllegalAction("캡차: 이 카드는 넘길 수 없습니다")
        if not self.pass_targets():
            raise IllegalAction("넘길 수 있는 상대가 없습니다")
        t.peeked = True
        t.seen_by.add(pid)
        self._emit("CARD_PEEKED", to={pid}, card=card_json(t.card))

    @_action
    def pass_card(self, pid: int, target: int, claim: Virus) -> None:
        """넘기기 2단계: 새 주장을 붙여 아직 보지 않은 사람에게 넘긴다."""
        t = self._require_receiver(pid)
        if not t.peeked:
            raise IllegalAction("먼저 카드를 확인해야 합니다")
        if target not in self.pass_targets():
            raise IllegalAction("넘길 수 없는 대상입니다")
        t.sender, t.receiver, t.claim, t.peeked = pid, target, claim, False
        self._emit("CARD_PASSED", sender=pid, receiver=target, claim=claim.value)
        self._deliver(t)

    @_action
    def use_exploit(self, pid: int, target: int | None = None, card_id: int | None = None) -> None:
        """자기 턴에 본인만, 1턴에 1장. target/card_id는 카드 종류에 따라 필요."""
        self._require_active(pid)
        me = self.players[pid]
        if self.exploit_used:
            raise IllegalAction("이번 턴에 이미 익스플로잇을 사용했습니다")
        if me.exploit is None:
            raise IllegalAction("보유한 익스플로잇이 없습니다")
        apply = self._prepare_exploit(me, me.exploit.kind, target, card_id)
        self._emit("EXPLOIT_USED", player=pid, exploit=exploit_json(me.exploit))
        self.exploit_discard.append(me.exploit)
        me.exploit = None
        self.exploit_used = True
        apply()

    @_action
    def choose_exploit(self, pid: int, keep_id: int) -> None:
        """보유 한도(1장) 초과 시 남길 카드를 고르고 나머지는 폐기."""
        if self.phase is not Phase.CHOOSE_EXPLOIT or self.pending_exploit[0] != pid:
            raise IllegalAction("지금은 익스플로잇을 고를 수 없습니다")
        me = self.players[pid]
        options = {me.exploit.id: me.exploit, self.pending_exploit[1].id: self.pending_exploit[1]}
        if keep_id not in options:
            raise IllegalAction("고를 수 없는 카드입니다")
        me.exploit = options.pop(keep_id)
        self.exploit_discard.extend(options.values())
        self.pending_exploit = None
        resume, self._resume = self._resume, None
        resume()

    @_action
    def surrender(self, pid: int) -> None:
        """참가자가 항복한다. 차례와 무관하게 즉시 해당 좌석 패배로 게임이 종료된다."""
        if not 0 <= pid < len(self.players):
            raise IllegalAction("잘못된 좌석입니다")
        self._lose(pid, "SURRENDER")

    # ---- 조회 ----

    def pass_targets(self) -> list[int]:
        t = self.transfer
        if self.phase is not Phase.RESPOND or not t.can_pass:
            return []
        return [p.id for p in self.players if p.id != t.receiver and p.id not in t.seen_by]

    def view(self, pid: int) -> dict:
        """pid에게 보여도 되는 정보만 담은 상태."""
        me = self.players[pid]
        t = self.transfer
        return {
            "you": pid,
            "phase": self.phase.value,
            "turn": self.turn,
            "active": self.active,
            "hand": [card_json(c) for c in me.hand],
            "exploit": exploit_json(me.exploit) if me.exploit else None,
            "exploit_used": self.exploit_used,
            "captcha_armed": self.captcha_armed,
            "exploit_kinds": [k.value for k in self.exploit_kinds],
            "banned_exploits": [k.value for k in self.banned_exploits],
            "players": [
                {
                    "id": p.id,
                    "hand_count": len(p.hand),
                    "quarantine": [card_json(c) for c in p.quarantine],
                    "has_exploit": p.exploit is not None,
                    "firewall": p.firewall_until is not None,
                    "firewall_turns": self._firewall_turns_left(p),
                }
                for p in self.players
            ],
            "transfer": None if t is None else {
                "sender": t.sender,
                "receiver": t.receiver,
                "claim": t.claim.value,
                "can_pass": t.can_pass,
                "seen_by": sorted(t.seen_by),
                "card": card_json(t.card) if pid in t.seen_by else None,
            },
            "pass_targets": self.pass_targets() if t and t.receiver == pid else [],
            "pending_exploit": (
                [exploit_json(me.exploit), exploit_json(self.pending_exploit[1])]
                if self.pending_exploit and self.pending_exploit[0] == pid else None
            ),
            "loser": self.loser,
            "loss_reason": self.loss_reason,
        }

    def _firewall_turns_left(self, p) -> int:
        """방화벽이 앞으로 지켜 주는 턴 수 (설치한 턴에는 전체 턴 수, 없으면 0)."""
        if p.firewall_until is None:
            return 0
        return min(p.firewall_until - self.turn + 1, self.rules.firewall_turns)

    # ---- 진행 ----

    def _start_turn(self, pid: int) -> None:
        self.turn += 1
        self.active = pid
        self.exploit_used = False
        self.captcha_armed = False
        for p in self.players:
            if p.firewall_until is not None and self.turn > p.firewall_until:
                p.firewall_until = None
                self._emit("FIREWALL_EXPIRED", player=p.id)
        self._emit("TURN_STARTED", player=pid, turn=self.turn)
        if not self.players[pid].hand:
            self._lose(pid, "NO_CARDS")
            return
        self.phase = Phase.PLAY

    def _back_to_play(self) -> None:
        self.phase = Phase.PLAY

    def _deliver(self, t: Transfer) -> None:
        receiver = self.players[t.receiver]
        if receiver.firewall_until is None:
            self.transfer = t
            self.phase = Phase.RESPOND
            return
        # 방화벽: 공개 후 진위와 상관없이 낸 사람 손패로 반송, 1회 발동 시 소멸
        receiver.firewall_until = None
        self.transfer = None
        self.players[t.sender].hand.append(t.card)
        self._emit("FIREWALL_TRIGGERED", player=receiver.id, sender=t.sender,
                   card=card_json(t.card), claim=t.claim.value)
        if t.sender == self.active:
            self._back_to_play()
        else:
            self._start_turn(t.sender)

    def _quarantine(self, pid: int, card: Card, then: Callable[[], None]) -> None:
        p = self.players[pid]
        p.quarantine.append(card)
        self._emit("CARD_QUARANTINED", player=pid, card=card_json(card))
        counts = Counter(c.virus for c in p.quarantine)
        if max(counts.values()) >= self.rules.same_virus_limit:
            self._lose(pid, "SAME_VIRUS")
            return
        if len(counts) == len(Virus):
            self._lose(pid, "HIGHLANDER")
            return
        p.quarantine_count += 1
        if self.rules.exploits_enabled and p.quarantine_count % self.rules.exploit_draw_every == 0:
            self._draw_exploit(p, then)
        else:
            then()

    def _draw_exploit(self, p: Player, then: Callable[[], None]) -> None:
        if not self.exploit_deck and self.exploit_discard:
            self.exploit_deck, self.exploit_discard = self.exploit_discard, []
            self.rng.shuffle(self.exploit_deck)
        if not self.exploit_deck:
            then()
            return
        card = self.exploit_deck.pop()
        self._emit("EXPLOIT_DRAWN", player=p.id)
        self._emit("EXPLOIT_RECEIVED", to={p.id}, exploit=exploit_json(card))
        if p.exploit is None:
            p.exploit = card
            then()
            return
        self.pending_exploit = (p.id, card)
        self._resume = then
        self.phase = Phase.CHOOSE_EXPLOIT

    def _lose(self, pid: int, reason: str) -> None:
        self.phase = Phase.GAME_OVER
        self.transfer = None
        self.pending_exploit = None
        self._resume = None
        self.loser = pid
        self.loss_reason = reason
        self._emit("GAME_OVER", loser=pid, reason=reason)

    # ---- 익스플로잇 ----

    def _prepare_exploit(self, me: Player, kind: Exploit, target: int | None,
                         card_id: int | None) -> Callable[[], None]:
        """검증만 하고 실제 효과는 반환된 함수에서 적용 (검증 실패 시 카드 소모 없음)."""
        if kind is Exploit.FORCE_QUIT:
            # 카드를 내지 않고 내 턴을 즉시 종료, 원하는 상대에게 턴을 넘김
            self._check_other(me.id, target)
            return lambda: self._start_turn(target)

        if kind is Exploit.CAPTCHA:
            # 이번에 내는 카드는 받는 사람이 넘기기 불가
            def apply():
                self.captcha_armed = True
            return apply

        if kind is Exploit.FIREWALL:
            def apply():
                me.firewall_until = self.turn + self.rules.firewall_turns
                self._emit("FIREWALL_INSTALLED", player=me.id)
            return apply

        if kind is Exploit.HOTFIX:
            # 내 격리소 카드 1장을 다른 사람 격리소로
            card = self._find(me.quarantine, card_id)
            self._check_other(me.id, target)

            def apply():
                me.quarantine.remove(card)
                self._emit("HOTFIX_MOVED", sender=me.id, receiver=target, card=card_json(card))
                self._quarantine(target, card, then=self._back_to_play)
            return apply

        if kind is Exploit.SYSTEM_RESTORE:
            # 내 격리소 카드 1장을 랜덤으로 손패로 회수
            if not me.quarantine:
                raise IllegalAction("격리소가 비어 있습니다")

            def apply():
                card = self.rng.choice(me.quarantine)
                me.quarantine.remove(card)
                me.hand.append(card)
                self._emit("SYSTEM_RESTORED", player=me.id, card=card_json(card))
            return apply

        if kind is Exploit.P2P_SHARE:
            # 모든 손패를 모아 섞은 뒤 각자 원래 매수만큼 재분배
            def apply():
                pool = [c for p in self.players for c in p.hand]
                self.rng.shuffle(pool)
                for p in self.players:
                    n = len(p.hand)
                    p.hand, pool = pool[:n], pool[n:]
                self._emit("P2P_SHARED", player=me.id)
            return apply

        raise IllegalAction(f"구현되지 않은 익스플로잇: {kind.value}")

    # ---- 검증 헬퍼 ----

    def _require_active(self, pid: int) -> None:
        if self.phase is not Phase.PLAY or pid != self.active:
            raise IllegalAction("지금은 당신의 턴이 아닙니다")

    def _require_receiver(self, pid: int) -> Transfer:
        if self.phase is not Phase.RESPOND or pid != self.transfer.receiver:
            raise IllegalAction("지금은 응답할 수 없습니다")
        return self.transfer

    def _check_other(self, pid: int, target: int | None) -> None:
        if target is None or not 0 <= target < len(self.players) or target == pid:
            raise IllegalAction("잘못된 대상입니다")

    @staticmethod
    def _find(cards: list[Card], card_id: int | None) -> Card:
        for c in cards:
            if c.id == card_id:
                return c
        raise IllegalAction("해당 카드가 없습니다")

    def _emit(self, kind: str, to: set[int] | None = None, **data) -> None:
        self._events.append(Event(kind, data, frozenset(to) if to is not None else None))
