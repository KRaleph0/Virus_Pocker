"""이탈·연결 끊김 플레이어 대신 두는 단순 AI.

그 좌석의 view(보여도 되는 정보)만 보고 결정하므로 남의 손패를 훔쳐보지 않는다.
클라이언트가 보내는 것과 같은 형식의 메시지를 돌려주고, 서버는 이를 사람의 행동과 똑같이 처리한다.
익스플로잇은 쓰지 않는다 (보유 한도 초과 시 고르기만 함).
"""
from __future__ import annotations

import random

from .cards import COPIES_PER_VIRUS, Virus

Message = dict


def decide(view: dict, rng: random.Random) -> Message:
    phase = view["phase"]
    if phase == "CHOOSE_EXPLOIT":
        return {"type": "choose_exploit", "keep_id": rng.choice(view["pending_exploit"])["id"]}
    if phase == "PLAY":
        return _play(view, rng)
    if view["transfer"]["card"] is not None:  # 우회하려고 이미 확인함 → 넘겨야 한다
        return _pass(view, rng)
    return _respond(view, rng)


def _play(view: dict, rng: random.Random) -> Message:
    card = rng.choice(view["hand"])
    target = rng.choice([p["id"] for p in view["players"] if p["id"] != view["you"]])
    return {"type": "play", "card_id": card["id"], "target": target, "claim": _maybe_lie(card["virus"], rng)}


def _respond(view: dict, rng: random.Random) -> Message:
    claim = view["transfer"]["claim"]
    # 내 손패와 공개된 격리소에서 확인되는 장수 — 다 보이면 주장은 거짓일 수밖에 없다
    known = sum(c["virus"] == claim for c in view["hand"])
    known += sum(c["virus"] == claim for p in view["players"] for c in p["quarantine"])
    unseen = COPIES_PER_VIRUS - known
    if unseen <= 0:
        return {"type": "declare", "says_true": False}
    if view["pass_targets"] and rng.random() < 0.3:
        return {"type": "peek"}
    return {"type": "declare", "says_true": rng.random() < (0.3 if unseen <= 2 else 0.5)}


def _pass(view: dict, rng: random.Random) -> Message:
    return {"type": "pass", "target": rng.choice(view["pass_targets"]),
            "claim": _maybe_lie(view["transfer"]["card"]["virus"], rng)}


def _maybe_lie(truth: str, rng: random.Random) -> str:
    return truth if rng.random() < 0.5 else rng.choice(list(Virus)).value
