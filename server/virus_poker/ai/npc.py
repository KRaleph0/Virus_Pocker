"""고정 NPC 6인 카탈로그와 진위 비누출 대사 사전 모듈.

설계 원칙 (docs/NPC_OPPONENT_DESIGN.md 2장·3.2절):
- NPC는 `npc_id`로 식별하며 이름·성향 라벨·소개는 고정 값이다. 사람 닉네임과 겹쳐도
  숫자 접미사를 붙이지 않고 항상 고정 이름을 그대로 쓴다.
- 한 방에서 같은 `npc_id`는 한 번만 배치할 수 있다 (중복 판정은 로비 Hook에서 수행).
- NPC 대사는 실제 카드의 참/거짓과 무관하게 같은 문장을 쓴다. 기존 `CLAIM_TRUTH`/`CLAIM_LIE`
  키가 들어와도 같은 중립 대사(`CLAIM`)로 합쳐지므로, 어떤 프리셋이 골라져도 공개 전 진위가 드러나지 않는다.
"""
from __future__ import annotations

from dataclasses import dataclass
from typing import Any, Iterable


@dataclass(frozen=True)
class NpcProfile:
    """고정 NPC 한 명의 공개 프로필."""
    npc_id: str
    name: str
    trait: str
    intro: str

    def to_dict(self) -> dict[str, Any]:
        return {
            "npc_id": self.npc_id,
            "name": self.name,
            "trait": self.trait,
            "intro": self.intro,
        }


# 캐러셀 순환 순서와 같은 고정 순서 (1번 사이퍼 ~ 6번 모카)
NPC_CATALOG: tuple[NpcProfile, ...] = (
    NpcProfile("cipher", "사이퍼", "집착형", "한 번 정한 표적을 끝까지 물고 늘어지는 집요한 사냥꾼"),
    NpcProfile("raven", "레이븐", "복수귀", "자신에게 격리소 카드를 먹인 상대에게 반드시 앙갚음하는 복수자"),
    NpcProfile("luke", "루크", "원칙주의자", "정직한 정공법과 확률 계산으로 승부하는 원칙주의자"),
    NpcProfile("byte", "바이트", "허풍쟁이", "능청스러운 거짓말과 연막으로 상대를 흔드는 블러퍼"),
    NpcProfile("jet", "제트", "판정광", "폭탄 돌리기보다 직접 진위를 가려야 직성이 풀리는 승부사"),
    NpcProfile("mocha", "모카", "편애꾼", "마음에 든 상대를 아끼고 다른 상대부터 노리는 편애꾼"),
)

NPC_IDS: tuple[str, ...] = tuple(p.npc_id for p in NPC_CATALOG)
_NPC_BY_ID: dict[str, NpcProfile] = {p.npc_id: p for p in NPC_CATALOG}

# 대리 진행(소유자 이탈·지속 대체) 중 좌석 부제에 덧붙는 표기
AUTO_PLAY_LABEL = "자동 대리"


def get_npc(npc_id: Any) -> NpcProfile | None:
    """npc_id(대소문자·앞뒤 공백 무시)에 해당하는 NPC를 반환한다. 없으면 None."""
    if not isinstance(npc_id, str):
        return None
    return _NPC_BY_ID.get(npc_id.strip().lower())


def require_npc(npc_id: Any) -> NpcProfile:
    """유효한 NPC를 반환하고, 알 수 없는 값이면 ValueError를 발생시킨다."""
    npc = get_npc(npc_id)
    if npc is None:
        raise ValueError(f"알 수 없는 NPC입니다: {npc_id} (허용: {', '.join(NPC_IDS)})")
    return npc


def first_available_npc(taken_ids: Iterable[str]) -> NpcProfile | None:
    """카탈로그 순서에서 아직 방에 없는 첫 NPC를 반환한다. 모두 참가 중이면 None."""
    taken = {str(t) for t in taken_ids}
    for npc in NPC_CATALOG:
        if npc.npc_id not in taken:
            return npc
    return None


def npc_subtitle(npc_id: str, auto_play: bool = False) -> str:
    """인게임 좌석 부제 문자열 (예: '집착형', 대리 진행 시 '집착형 · 자동 대리')."""
    trait = require_npc(npc_id).trait
    return f"{trait} · {AUTO_PLAY_LABEL}" if auto_play else trait


# ---- 진위 비누출 NPC 대사 사전 ----

# NPC 대사 프리셋 키. 모든 NPC가 같은 키 집합을 가진다.
NPC_EMOTE_KEYS: tuple[str, ...] = (
    "GREETING",
    "CLAIM",
    "TAUNT",
    "DOUBT",
    "TRUST",
    "PASS_THREAT",
    "OOPS",
)

# 기존(사람 기본) 프리셋 키 호환: 진위와 연결된 키는 중립 대사 CLAIM으로 합친다.
NPC_PRESET_ALIASES: dict[str, str] = {
    "CLAIM_TRUTH": "CLAIM",
    "CLAIM_LIE": "CLAIM",
}

NPC_EMOTE_PRESETS: dict[str, dict[str, str]] = {
    "cipher": {
        "GREETING": "누굴 노릴지는 이미 정했어.",
        "CLAIM": "{claim} 카드야. 피해 갈 생각 마.",
        "TAUNT": "{target}, 끝까지 네 차례만 보고 있어.",
        "DOUBT": "방금 그 말, 끝까지 확인해 볼게.",
        "TRUST": "이번 한 번만 그냥 넘어갈게.",
        "PASS_THREAT": "이 카드는 결국 갈 곳으로 가게 돼 있어.",
        "OOPS": "이번엔 빗나갔네. 다음엔 안 놓쳐.",
    },
    "raven": {
        "GREETING": "나한테 카드 넘긴 사람은 끝까지 기억해.",
        "CLAIM": "{claim} 카드야. 누가 보냈는지만 기억해 둬.",
        "TAUNT": "{target}, 아까 준 건 그대로 돌려줄게.",
        "DOUBT": "내가 그 말에 또 속을 줄 알았어?",
        "TRUST": "좋아, 이번 한 번은 믿어 줄게.",
        "PASS_THREAT": "받은 건 이자까지 쳐서 돌려줘야지.",
        "OOPS": "좋아, 누구 덕분인지 똑똑히 기억해 둘게.",
    },
    "luke": {
        "GREETING": "원칙대로, 깔끔하게 승부해 봅시다.",
        "CLAIM": "{claim} 카드입니다. 판단해 보시죠.",
        "TAUNT": "{target}님, 남은 카드 수를 보면 답은 정해져 있습니다.",
        "DOUBT": "앞뒤가 맞지 않네요. 확인해 보겠습니다.",
        "TRUST": "충분히 납득이 가는군요. 믿어 보겠습니다.",
        "PASS_THREAT": "계산은 끝났습니다. 다음 분께 넘기죠.",
        "OOPS": "계산 밖의 변수가 있었네요.",
    },
    "byte": {
        "GREETING": "자자, 오늘도 재밌게 속고 속여 봐요~",
        "CLAIM": "{claim} 카드예요~ 믿든 말든 자유지만요!",
        "TAUNT": "{target}님, 지금 표정 관리 안 되시는데요?",
        "DOUBT": "에이~ 방금 연기는 좀 티 났어요.",
        "TRUST": "오케이, 이번 한 번만 속아 드릴게요~",
        "PASS_THREAT": "깜짝 선물 배달 왔습니다~ 잘 받아 보세요!",
        "OOPS": "어라, 이건 계산에 없던 건데요?",
    },
    "jet": {
        "GREETING": "질질 끌지 말고 화끈하게 열어 보자고!",
        "CLAIM": "{claim} 카드야. 돌리지 말고 바로 열어 봐!",
        "TAUNT": "{target}, 폭탄 돌리지 말고 여기서 끝내자!",
        "DOUBT": "못 참지, 지금 바로 열어 본다!",
        "TRUST": "좋아, 이번엔 시원하게 믿어 준다!",
        "PASS_THREAT": "딱 이번만 넘긴다. 다음엔 무조건 열 거야.",
        "OOPS": "아, 완전히 빗나갔네. 다음 판에 두고 봐!",
    },
    "mocha": {
        "GREETING": "다들 반가워요~ 오늘 누구 편을 들어 줄지 정했어요.",
        "CLAIM": "{claim} 카드예요. 제가 드리는 건데 받아 주실 거죠?",
        "TAUNT": "{target}님, 미안해요~ 아끼는 분은 따로 있거든요.",
        "DOUBT": "미안하지만 방금 그 말은 믿기 어렵네요.",
        "TRUST": "그 말씀은 믿어 드릴게요. 우리 사이잖아요~",
        "PASS_THREAT": "이 카드는 다른 분께 보낼게요~",
        "OOPS": "앗, 이러려던 게 아니었는데… 너무하네요.",
    },
}


def normalize_npc_preset(preset_id: Any) -> str | None:
    """프리셋 키를 NPC 대사 키로 정규화한다. 진위 연결 키는 CLAIM으로 합치고, 모르는 키는 None."""
    if not isinstance(preset_id, str):
        return None
    key = NPC_PRESET_ALIASES.get(preset_id.strip().upper(), preset_id.strip().upper())
    return key if key in NPC_EMOTE_KEYS else None


def render_npc_emote(
    npc_id: str,
    preset_id: Any,
    claim: str | None = None,
    target_name: str | None = None,
) -> str | None:
    """NPC 고유 대사를 맥락 값({claim}, {target})으로 치환해 반환한다. 렌더링할 수 없으면 None."""
    npc = get_npc(npc_id)
    key = normalize_npc_preset(preset_id)
    if npc is None or key is None:
        return None
    template = NPC_EMOTE_PRESETS[npc.npc_id][key]
    if "{claim}" in template and not claim:
        return None
    if "{target}" in template and not target_name:
        return None
    return template.replace("{claim}", claim or "").replace("{target}", target_name or "")
