"""LLM 입력 프롬프트 생성 모듈."""
from __future__ import annotations

from collections import Counter
from dataclasses import dataclass
from typing import Any

from ..cards import COPIES_PER_VIRUS, Virus
from .exploit_rules import EXPLOIT_RULES
from .legal import LegalActions, legal_actions

# 인간 플레이어 기본 대사 프리셋 8종
EMOTE_PRESETS: dict[str, str] = {
    "CLAIM_TRUTH": "{claim} 맞아요. 진짜로요.",
    "CLAIM_LIE": "이건 {claim} 카드 절대 아니에요.",
    "TAUNT": "{target}님, 감당되시겠어요?",
    "DOUBT": "그 말은 못 믿겠는데요.",
    "TRUST": "좋아요, 이번엔 믿어 볼게요.",
    "PASS_THREAT": "더 위험한 카드로 넘겨 드릴게요.",
    "GREETING": "잘 부탁드립니다.",
    "OOPS": "아, 이건 제 실수네요.",
}

# AI 참가자 페르소나별 전용 대사 프리셋 8종 (인간 기본 대사와 차별화)
PERSONA_EMOTE_PRESETS: dict[str, dict[str, str]] = {
    "balanced": {
        "CLAIM_TRUTH": "제 계산대로라면 {claim} 카드가 맞습니다.",
        "CLAIM_LIE": "이 카드가 {claim}일 가능성은 낮아 보입니다.",
        "TAUNT": "{target}님, 이번 선택이 승부를 가를 겁니다.",
        "DOUBT": "앞뒤 맥락이 맞지 않네요. 거짓말로 보입니다.",
        "TRUST": "근거가 충분해 보이니 이번엔 믿어 보겠습니다.",
        "PASS_THREAT": "상황을 정리해서 다음 분께 넘기겠습니다.",
        "GREETING": "정정당당하게 좋은 승부 겨뤄 봅시다.",
        "OOPS": "예상치 못한 변수가 생겼네요.",
    },
    "bluffer": {
        "CLAIM_TRUTH": "제 눈을 봐요. 진짜 {claim} 카드 맞다니까요?",
        "CLAIM_LIE": "설마 이게 {claim} 카드겠어요? 한 번 열어 봐요.",
        "TAUNT": "{target}님, 슬슬 손이 떨리시나 본데요?",
        "DOUBT": "에이, 배짱 한 번 좋네요. 거짓말이죠?",
        "TRUST": "좋아요, 그 배짱 한 번 믿어 볼게요.",
        "PASS_THREAT": "폭탄 돌리기 시작합니다. 잘 받아 봐요!",
        "GREETING": "오늘 판 재밌겠는데요? 다들 긴장하세요.",
        "OOPS": "어라, 이건 계산 밖인데요…",
    },
    "detective": {
        "CLAIM_TRUTH": "제 계산상 이건 {claim} 카드가 확실합니다.",
        "CLAIM_LIE": "정황상 이게 {claim} 카드일 리는 없겠죠.",
        "TAUNT": "{target}님, 남은 패를 보면 답은 이미 나왔습니다.",
        "DOUBT": "남은 카드 수를 보면 방금 말은 거짓이네요.",
        "TRUST": "흐름을 보니 이번 말은 사실이겠군요.",
        "PASS_THREAT": "확인은 끝났습니다. 가장 위험한 쪽으로 넘기죠.",
        "GREETING": "패가 어떻게 돌아가는지 전부 지켜보겠습니다.",
        "OOPS": "계산에 작은 오차가 있었네요.",
    },
    "trickster": {
        "CLAIM_TRUTH": "진짜 {claim} 카드일까요, 아닐까요? 맞혀 봐요~",
        "CLAIM_LIE": "진짜인지 거짓말인지는 비밀이에요~ {claim} 카드 아닐까요?",
        "TAUNT": "{target}님, 이거 받으면 꽤 곤란하실걸요~?",
        "DOUBT": "에이~ 방금 속임수는 다 보였어요!",
        "TRUST": "이번엔 속아 주는 척 믿어 볼까요~",
        "PASS_THREAT": "열어 보니까 재밌는 카드네요! 다음 분께 선물로 드려요~",
        "GREETING": "누가 진짜고 누가 가짜일지 재밌게 섞어 봐요!",
        "OOPS": "앗, 제 꾀에 제가 넘어갔네요!",
    },
}


def get_emote_presets_for_persona(persona: str | Any | None = None) -> dict[str, str]:
    """페르소나가 지정된 경우 AI 페르소나별 전용 대사 사전을, 미지정(인간 기본)인 경우 EMOTE_PRESETS를 반환한다."""
    if persona is None:
        return EMOTE_PRESETS
    persona_key = getattr(persona, "value", persona)
    persona_key = str(persona_key or "").strip().lower()
    if not persona_key:
        return EMOTE_PRESETS
    return PERSONA_EMOTE_PRESETS.get(persona_key, PERSONA_EMOTE_PRESETS["balanced"])


PERSONA_GUIDELINES: dict[str, str] = {
    "balanced": (
        "[플레이스타일: 정석파(balanced)] 손패와 격리소 확률을 균형 있게 계산하여 "
        "진실과 블러핑을 적절히 섞고, 상대의 주장 신빙성을 통계적으로 판단하십시오."
    ),
    "bluffer": (
        "[플레이스타일: 승부사(bluffer)] 과감한 거짓 주장(블러핑)과 우회(peek -> pass)로 "
        "상대의 격리소 약점을 집요하게 찌르며, 대사 프리셋(CLAIM_TRUTH, TAUNT, PASS_THREAT)으로 "
        "심리전을 적극적으로 거십시오."
    ),
    "detective": (
        "[플레이스타일: 탐정(detective)] 공개된 격리소 카드 수와 내 손패 매수를 철저히 카운팅하여 "
        "상대의 거짓말 확률이 높을 때 날카롭게 의심(declare says_true=false, DOUBT)으로 간파하고, "
        "내 턴에는 안전한 진실 위주로 리스크를 관리하십시오."
    ),
    "trickster": (
        "[플레이스타일: 교란꾼(trickster)] 상대가 패턴을 읽지 못하도록 진실인데도 거짓말인 척 "
        "대사(CLAIM_LIE)를 치거나 우회(peek -> pass)로 폭탄을 돌리는 등 변칙적인 심리전을 구사하십시오."
    ),
}


@dataclass
class PromptParts:
    system: str
    user: str


SYSTEM_PROMPT_TEMPLATE = """당신은 블러핑 심리전 보드게임 '바이러스 포커'의 플레이어입니다.
규칙 요약:
1. 플레이어는 8종류의 바이러스 카드(종류당 8장, 총 64장)를 들고 게임을 시작합니다.
   바이러스 종류: ILOVEYOU, MEMZ, BEN_DROWNED, YOU_ARE_AN_IDIOT, WANNACRY, BONZI_BUDDY, CIH, NO_ESCAPE
2. [PLAY 단계] 내 차례가 되면 손패 1장을 골라 바이러스 종류 1가지를 주장하며 다른 플레이어에게 전달합니다(진실 또는 블러핑).
3. [RESPOND 단계] 전달받은 플레이어는:
   - 신뢰(declare says_true=true) 또는 의심(declare says_true=false)을 선택해 카드를 열어 판정합니다. 판정이 틀린 사람(거짓말을 들킨 발신자 또는 잘못 의심/신뢰한 수신자)이 해당 카드를 격리소(quarantine)에 먹습니다.
   - 또는 우회 가능(can_pass=true)하고 아직 카드를 보지 않은 다른 상대가 있다면, 우회 1단계(peek)를 선택해 카드를 몰래 확인한 뒤 우회 2단계(pass)에서 다른 사람에게 새 주장을 붙여 넘길 수 있습니다.
4. [익스플로잇 특수카드 6종 (보유 시 내 PLAY 차례에 use_exploit으로 1턴에 1장 사용 가능)]
{exploit_rules}
5. 패배 조건:
   - 한 종류의 바이러스를 4장 모은 경우 (SAME_VIRUS 패배)
   - 8종류의 바이러스를 1장씩 모두 모은 경우 (HIGHLANDER 패배)
   - 손패가 0장인데 내 턴이 돌아온 경우 (NO_CARDS 패배)
6. [출력 형식]
   반드시 마크다운 코드블록이나 설명 없이 오직 유효한 단일 JSON 객체 하나만 출력하십시오.
   JSON에는 가능한 행동 목록에 명시된 후보 값(card_id, target, claim)만 사용해야 합니다.
   선택 필드로 preset_id(대사 프리셋 키)와 reason(관전자 중계용 속마음 해설 1문장: 남은 카드 매수나 상대의 심리 노림수를 재치 있게 요약)을 포함하십시오.

출력 JSON 예시:
{"action": "play", "card_id": 12, "target": 2, "claim": "MEMZ", "preset_id": "CLAIM_TRUTH", "reason": "2번 격리소에 MEMZ가 이미 2장이라 겁먹고 의심하게 만들 미끼로 딱이네"}
{"action": "declare", "says_true": false, "preset_id": "DOUBT", "reason": "내 손패와 격리소에 이미 6장이 깔려 있는데 또 나왔다고? 명백한 블러핑이다"}
{"action": "peek", "reason": "섣불리 열었다가 당할 수 있으니 일단 카드를 몰래 확인하고 폭탄을 돌리자"}
{"action": "pass", "target": 3, "claim": "WANNACRY", "preset_id": "TAUNT", "reason": "확인해 보니 위험한 카드다. 격리소가 꽉 찬 3번에게 WANNACRY로 속여 넘긴다"}
{"action": "use_exploit", "target": 1, "card_id": 5}
{"action": "choose_exploit", "keep_id": 101}
""".replace("{exploit_rules}", "\n".join(
    f"   - {kind}: {effect}" for kind, effect in EXPLOIT_RULES.items()
))


def format_seat_name(seat: int, seat_names: list[str]) -> str:
    if 0 <= seat < len(seat_names) and seat_names[seat]:
        return f"{seat}번 ({seat_names[seat]})"
    return f"{seat}번"


def build_prompt(
    view: dict[str, Any],
    history: list[str] | list[dict[str, Any]] | None = None,
    seat_names: list[str] | None = None,
    persona: str | Any = "balanced",
) -> PromptParts:
    """view(pid)와 공개 기록 및 페르소나를 바탕으로 LLM용 시스템/사용자 프롬프트를 조립한다."""
    names = seat_names or []
    hist = history or []
    you = view.get("you", 0)
    phase = view.get("phase", "PLAY")
    turn = view.get("turn", 0)
    active = view.get("active", 0)
    persona_key = getattr(persona, "value", persona)
    persona_key = str(persona_key or "balanced").strip().lower()
    persona_guide = PERSONA_GUIDELINES.get(persona_key, PERSONA_GUIDELINES["balanced"])

    # 1. 합법적 행동 추출
    legal = legal_actions(view)

    # 2. 내 손패 정보
    hand = view.get("hand", [])
    hand_str = ", ".join(f"[ID:{c['id']}] {c['virus']}" for c in hand) if hand else "없음"

    # 3. 각 플레이어 상태 (손패 장수, 격리소, 방화벽, 익스플로잇 유무)
    players_info: list[str] = []
    quarantine_counts: Counter[str] = Counter()

    for p in view.get("players", []):
        pid = p["id"]
        pname = format_seat_name(pid, names)
        hcount = p.get("hand_count", 0)
        quar = p.get("quarantine", [])
        quar_str = ", ".join(f"{c['virus']}" for c in quar) if quar else "없음"
        for c in quar:
            quarantine_counts[c["virus"]] += 1

        extras: list[str] = []
        if p.get("firewall"):
            extras.append("방화벽 활성")
        if p.get("has_exploit"):
            extras.append("익스플로잇 보유")
        extra_str = f" ({', '.join(extras)})" if extras else ""

        players_info.append(f"- {pname}: 손패 {hcount}장, 격리소 [{quar_str}]{extra_str}")

    # 4. 확인 가능한 바이러스 현황 (내 손패 + 전체 격리소)
    my_hand_counts = Counter(c["virus"] for c in hand)
    known_counts = my_hand_counts + quarantine_counts
    known_summary = [
        f"{v.value}: 확인 {known_counts[v.value]}/{COPIES_PER_VIRUS}장 (미확인 {COPIES_PER_VIRUS - known_counts[v.value]}장)"
        for v in Virus
    ]

    # 5. 전달 중인 카드 정보 (transfer)
    t = view.get("transfer")
    transfer_str = "없음"
    if t:
        sender_str = format_seat_name(t["sender"], names)
        receiver_str = format_seat_name(t["receiver"], names)
        card_info = f"실제 카드 [{t['card']['virus']}]" if t.get("card") else "비공개 (미확인)"
        can_pass_str = "가능" if t.get("can_pass") else "불가 (캡차)"
        seen_str = ", ".join(format_seat_name(s, names) for s in t.get("seen_by", []))
        transfer_str = (
            f"발신자 {sender_str} -> 수신자 {receiver_str}\n"
            f"  - 주장된 바이러스: {t['claim']}\n"
            f"  - 카드 실체: {card_info}\n"
            f"  - 우회 가능 여부: {can_pass_str}\n"
            f"  - 이미 본 사람: [{seen_str}]"
        )

    # 6. 최근 공개 기록 (최대 30개)
    recent_history = hist[-30:] if hist else ["(기록 없음)"]
    history_str = "\n".join(f"  {line}" for line in recent_history)

    # 7. 가능한 행동 목록 텍스트 구성
    legal_lines: list[str] = []
    if legal.play:
        legal_lines.append(
            f"1. play: 손패 카드 ID 목록 {legal.play.card_ids}, "
            f"전달 대상 좌석 {legal.play.targets}, 주장 가능한 바이러스 8종"
        )
    if legal.respond:
        opts = []
        if legal.respond.can_declare:
            opts.append("declare(says_true=true 또는 false)")
        if legal.respond.can_peek:
            opts.append("peek(카드 몰래 확인)")
        legal_lines.append(f"1. respond: {', '.join(opts)}")
    if legal.pass_card:
        legal_lines.append(
            f"1. pass: 넘길 대상 좌석 {legal.pass_card.targets}, 주장 가능한 바이러스 8종"
        )
    if legal.exploits:
        for ex in legal.exploits:
            extra = []
            if ex.targets:
                extra.append(f"대상 좌석 {ex.targets}")
            if ex.card_ids:
                extra.append(f"대상 카드 ID {ex.card_ids}")
            extra_desc = f" ({', '.join(extra)})" if extra else ""
            legal_lines.append(f"1. use_exploit: {ex.kind}{extra_desc}")
    if legal.choose_exploit:
        legal_lines.append(f"1. choose_exploit: 남길 카드 keep_id 후보 {legal.choose_exploit}")
        for card in view.get("pending_exploit") or []:
            legal_lines.append(f"   ID:{card['id']} {card['kind']}: {EXPLOIT_RULES.get(card['kind'], '')}")

    if not legal_lines:
        legal_lines.append("(현재 행동할 수 있는 차례가 아닙니다)")

    # 8. 대사 프리셋 목록 (AI 페르소나별 전용 말투 적용)
    persona_presets = get_emote_presets_for_persona(persona_key)
    preset_lines = [f"- {pid}: \"{tmpl}\"" for pid, tmpl in persona_presets.items()]

    user_prompt = f"""현재 게임 상황:
- 내 좌석: {format_seat_name(you, names)}
- 내 플레이스타일 지침: {persona_guide}
- 현재 턴: {turn}턴, 현재 단계: {phase}, 활성 플레이어: {format_seat_name(active, names)}
- 내 손패: {hand_str}
- 플레이어 현황:
{chr(10).join(players_info)}

- 확인 가능한 바이러스 현황 (내 손패 + 전체 격리소):
  {', '.join(known_summary)}

- 전달 중인 카드:
  {transfer_str}

- 최근 공개 게임 기록:
{history_str}

========================================
[지금 당신이 선택할 수 있는 합법적 행동 목록]
{chr(10).join(legal_lines)}

[사용 가능한 대사 프리셋 키 (preset_id)]
{chr(10).join(preset_lines)}
========================================
위 합법적 행동 목록 중 1개를 선택하여 유효한 JSON 형식으로 출력하십시오.
"""

    system_prompt = f"{SYSTEM_PROMPT_TEMPLATE.strip()}\n\n6. [페르소나 지침]\n   {persona_guide}"
    return PromptParts(system=system_prompt, user=user_prompt.strip())
