"""view 기반 합법적 행동(Legal Actions) 목록 생성 및 검증."""
from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any

from ..cards import Exploit, Virus

ALL_VIRUS_CLAIMS = [v.value for v in Virus]


@dataclass
class LegalPlay:
    card_ids: list[int]
    targets: list[int]
    claims: list[str] = field(default_factory=lambda: list(ALL_VIRUS_CLAIMS))


@dataclass
class LegalRespond:
    can_declare: bool = True
    can_peek: bool = False


@dataclass
class LegalPass:
    targets: list[int]
    claims: list[str] = field(default_factory=lambda: list(ALL_VIRUS_CLAIMS))


@dataclass
class LegalExploit:
    kind: str
    targets: list[int] = field(default_factory=list)
    card_ids: list[int] = field(default_factory=list)


@dataclass
class LegalActions:
    play: LegalPlay | None = None
    respond: LegalRespond | None = None
    pass_card: LegalPass | None = None
    exploits: list[LegalExploit] = field(default_factory=list)
    choose_exploit: list[int] = field(default_factory=list)

    @property
    def is_empty(self) -> bool:
        return (
            self.play is None
            and self.respond is None
            and self.pass_card is None
            and not self.exploits
            and not self.choose_exploit
        )


def legal_actions(view: dict[str, Any]) -> LegalActions:
    """view(pid)를 분석하여 지금 가능한 모든 행동 목록을 반환한다.
    내 차례가 아니면 비어 있는 LegalActions를 반환한다.
    """
    actions = LegalActions()
    you = view.get("you")
    phase = view.get("phase")

    if you is None or phase is None or phase == "GAME_OVER":
        return actions

    # 1. 턴 플레이어 행동 단계 (PLAY)
    if phase == "PLAY":
        if view.get("active") != you:
            return actions

        hand = view.get("hand", [])
        other_targets = [p["id"] for p in view.get("players", []) if p["id"] != you]

        if hand and other_targets:
            actions.play = LegalPlay(
                card_ids=[c["id"] for c in hand],
                targets=other_targets,
                claims=list(ALL_VIRUS_CLAIMS),
            )

        # 익스플로잇 사용 가능 여부 확인
        exploit = view.get("exploit")
        if exploit and not view.get("exploit_used", False):
            kind_str = exploit.get("kind")
            my_player = next((p for p in view.get("players", []) if p["id"] == you), None)
            my_quarantine = my_player.get("quarantine", []) if my_player else []

            if kind_str == Exploit.FORCE_QUIT.value:
                actions.exploits.append(LegalExploit(kind=kind_str, targets=other_targets))
            elif kind_str in (Exploit.CAPTCHA.value, Exploit.FIREWALL.value, Exploit.P2P_SHARE.value):
                actions.exploits.append(LegalExploit(kind=kind_str))
            elif kind_str == Exploit.HOTFIX.value:
                if my_quarantine and other_targets:
                    actions.exploits.append(
                        LegalExploit(
                            kind=kind_str,
                            targets=other_targets,
                            card_ids=[c["id"] for c in my_quarantine],
                        )
                    )
            elif kind_str == Exploit.SYSTEM_RESTORE.value:
                if my_quarantine:
                    actions.exploits.append(LegalExploit(kind=kind_str))

        return actions

    # 2. 카드 응답 단계 (RESPOND)
    if phase == "RESPOND":
        transfer = view.get("transfer")
        if not transfer or transfer.get("receiver") != you:
            return actions

        # 우회 2단계: 이미 확인한 상태 (transfer.card가 노출됨) -> pass만 가능
        if transfer.get("card") is not None:
            pass_targets = view.get("pass_targets", [])
            actions.pass_card = LegalPass(
                targets=list(pass_targets),
                claims=list(ALL_VIRUS_CLAIMS),
            )
            return actions

        # 우회 1단계: 확인 전 -> declare(신뢰/의심) 또는 peek(우회 확인)
        pass_targets = view.get("pass_targets", [])
        can_peek = bool(transfer.get("can_pass")) and len(pass_targets) > 0
        actions.respond = LegalRespond(
            can_declare=True,
            can_peek=can_peek,
        )
        return actions

    # 3. 익스플로잇 보유 한도 초과 선택 단계 (CHOOSE_EXPLOIT)
    if phase == "CHOOSE_EXPLOIT":
        pending = view.get("pending_exploit")
        if pending and isinstance(pending, list):
            actions.choose_exploit = [c["id"] for c in pending if isinstance(c, dict) and "id" in c]
        return actions

    return actions
