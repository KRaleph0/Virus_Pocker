from __future__ import annotations

from dataclasses import dataclass
from enum import Enum


class Virus(Enum):
    ILOVEYOU = "ILOVEYOU"
    MEMZ = "MEMZ"
    BEN_DROWNED = "BEN_DROWNED"
    YOU_ARE_AN_IDIOT = "YOU_ARE_AN_IDIOT"
    WANNACRY = "WANNACRY"
    BONZI_BUDDY = "BONZI_BUDDY"
    CIH = "CIH"
    NO_ESCAPE = "NO_ESCAPE"


COPIES_PER_VIRUS = 8


@dataclass(frozen=True)
class Card:
    id: int
    virus: Virus


def build_deck() -> list[Card]:
    """기본 8종 x 8장 = 64장."""
    return [
        Card(i * COPIES_PER_VIRUS + j, virus)
        for i, virus in enumerate(Virus)
        for j in range(COPIES_PER_VIRUS)
    ]


class Exploit(Enum):
    FORCE_QUIT = "FORCE_QUIT"          # 강제종료
    CAPTCHA = "CAPTCHA"                # 캡차
    HOTFIX = "HOTFIX"                  # 핫픽스
    ROOTKIT = "ROOTKIT"                # 루트킷
    SYSTEM_RESTORE = "SYSTEM_RESTORE"  # 시스템복원
    P2P_SHARE = "P2P_SHARE"            # P2P공유
    FIREWALL = "FIREWALL"              # 방화벽업그레이드
    # 무료백신체험판 / 랜섬협상 / 좀비PC는 효과 세부가 미정이라 아직 구현하지 않음


@dataclass(frozen=True)
class ExploitCard:
    id: int
    kind: Exploit


def build_exploit_deck(copies: int, excluded: set[Exploit]) -> list[ExploitCard]:
    kinds = [k for k in Exploit if k not in excluded]
    return [ExploitCard(i, kind) for i, kind in enumerate(k for k in kinds for _ in range(copies))]
