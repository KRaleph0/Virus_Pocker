"""AI 참가자 무작위 닉네임 목록 및 중복 없는 배정 모듈."""
from __future__ import annotations

import random
from typing import Any, Iterable

AI_NICKNAME_POOL: tuple[str, ...] = (
    "Riki",
    "Nova",
    "Byte",
    "Zero",
    "Kira",
    "Vex",
    "Echo",
    "Pixel",
    "Ada",
    "Cipher",
    "Glitch",
    "Turing",
    "Nyx",
    "Orion",
    "Momo",
    "Zed",
)


def assign_nicknames(
    ai_seats: Iterable[Any],
    taken_names: Iterable[str] = (),
    rng: random.Random | None = None,
    pool: Iterable[str] = AI_NICKNAME_POOL,
) -> list[str]:
    """방 안의 사람 닉네임 및 다른 AI 닉네임과 겹치지 않도록 무작위 닉네임을 배정한다.
    
    후보 목록이 모두 소진되면 '이름2', '이름3' 형태로 숫자를 붙여 유일성을 보장한다.
    ai_seats의 각 원소가 nickname 속성을 가지면 직접 갱신하고, 배정된 닉네임 리스트를 반환한다.
    """
    if rng is None:
        rng = random.Random()

    used: set[str] = {str(name).strip() for name in taken_names if str(name).strip()}
    base_candidates = [str(name).strip() for name in pool if str(name).strip()]
    if not base_candidates:
        base_candidates = list(AI_NICKNAME_POOL)

    shuffled = list(base_candidates)
    rng.shuffle(shuffled)

    assigned: list[str] = []
    seat_list = list(ai_seats)
    for idx, seat in enumerate(seat_list):
        chosen: str | None = None
        for cand in shuffled:
            if cand not in used:
                chosen = cand
                break

        if chosen is None:
            base = shuffled[idx % len(shuffled)]
            suffix = 2
            while f"{base}{suffix}" in used:
                suffix += 1
            chosen = f"{base}{suffix}"

        used.add(chosen)
        assigned.append(chosen)
        if hasattr(seat, "nickname"):
            setattr(seat, "nickname", chosen)
        elif isinstance(seat, dict):
            seat["nickname"] = chosen

    return assigned
