"""LLM 출력 JSON 해석 및 합법성 검증 모듈."""
from __future__ import annotations

import json
import re
from typing import Any

from .legal import LegalActions
from .npc import normalize_npc_preset, render_npc_emote
from .prompt import EMOTE_PRESETS, get_emote_presets_for_persona


class ParseError(Exception):
    """LLM 응답 해석 또는 합법성 검증 실패 시 발생하는 예외."""
    pass


def extract_json_object(text: str) -> dict[str, Any]:
    """텍스트에서 마크다운 코드블록이나 앞뒤 잡문을 제거하고 첫 번째 유효한 JSON 객체를 추출한다."""
    cleaned = text.strip()

    # 마크다운 코드 블록 제거 (```json ... ``` 또는 ``` ... ```)
    code_block_match = re.search(r"```(?:json)?\s*(\{.*?\})\s*```", cleaned, re.DOTALL)
    if code_block_match:
        cleaned = code_block_match.group(1).strip()
    else:
        # 가장 바깥쪽 첫 번째 { ... } 블록 추출
        first_brace = cleaned.find("{")
        last_brace = cleaned.rfind("}")
        if first_brace != -1 and last_brace != -1 and first_brace < last_brace:
            cleaned = cleaned[first_brace : last_brace + 1].strip()

    try:
        obj = json.loads(cleaned)
        if not isinstance(obj, dict):
            raise ParseError(f"JSON 결과가 객체(dict) 형식이 아닙니다: {type(obj)}")
        return obj
    except json.JSONDecodeError as e:
        raise ParseError(f"유효한 JSON을 파싱할 수 없습니다: {e}") from None


def render_emote_text(
    preset_id: str,
    claim: str | None = None,
    target: int | None = None,
    seat_names: list[str] | None = None,
    persona: str | Any | None = None,
    npc_id: str | None = None,
) -> str | None:
    """대사 프리셋 템플릿의 변수({claim}, {target})를 NPC/페르소나 전용 말투(미지정 시 인간 기본 대사)와 맥락 값으로 치환한다."""
    claim_val = claim or ""
    target_val = ""
    if target is not None:
        names = seat_names or []
        if 0 <= target < len(names) and names[target]:
            target_val = f"{names[target]}"
        else:
            target_val = f"{target}번"

    if npc_id:
        return render_npc_emote(
            npc_id,
            preset_id,
            claim=claim_val or None,
            target_name=target_val or None,
        )

    presets = get_emote_presets_for_persona(persona)
    template = presets.get(preset_id) or EMOTE_PRESETS.get(preset_id)
    if not template:
        return None

    rendered = template.replace("{claim}", claim_val).replace("{target}", target_val)
    return rendered


def parse_action(
    text: str,
    legal: LegalActions,
    seat_names: list[str] | None = None,
    persona: str | Any | None = None,
    npc_id: str | None = None,
) -> dict[str, Any]:
    """LLM 응답 텍스트를 파싱하고 합법적 행동 목록과 대조하여 클라이언트 메시지 형식으로 변환한다."""
    raw = extract_json_object(text)

    # action 또는 type 키 확인
    action_type = raw.get("action") or raw.get("type")
    if not isinstance(action_type, str):
        raise ParseError("행동 종류(action)가 누락되었거나 문자열이 아닙니다")

    action_type = action_type.strip().lower()
    res: dict[str, Any] = {}

    # 1. play 행동 검증
    if action_type == "play":
        if legal.play is None:
            raise ParseError("현재는 카드를 낼 수 있는(play) 단계가 아닙니다")

        try:
            card_id = int(raw.get("card_id"))  # type: ignore
        except (TypeError, ValueError):
            raise ParseError("play 행동의 card_id는 정수여야 합니다") from None

        if card_id not in legal.play.card_ids:
            raise ParseError(f"손패에 없는 카드 id입니다: {card_id} (가능: {legal.play.card_ids})")

        try:
            target = int(raw.get("target"))  # type: ignore
        except (TypeError, ValueError):
            raise ParseError("play 행동의 target은 정수여야 합니다") from None

        if target not in legal.play.targets:
            raise ParseError(f"유효하지 않은 전달 대상 좌석입니다: {target} (가능: {legal.play.targets})")

        claim = raw.get("claim")
        if not isinstance(claim, str) or claim not in legal.play.claims:
            raise ParseError(f"유효하지 않은 바이러스 주장입니다: {claim}")

        res = {"type": "play", "card_id": card_id, "target": target, "claim": claim}

    # 2. declare (신뢰/의심) 행동 검증
    elif action_type == "declare":
        if legal.respond is None or not legal.respond.can_declare:
            raise ParseError("현재는 신뢰/의심을 선언할 수 있는 상태가 아닙니다")

        says_true = raw.get("says_true")
        if not isinstance(says_true, bool):
            raise ParseError("declare 행동의 says_true는 boolean(true/false)이어야 합니다")

        res = {"type": "declare", "says_true": says_true}

    # 3. peek (우회 1단계 확인) 행동 검증
    elif action_type == "peek":
        if legal.respond is None or not legal.respond.can_peek:
            raise ParseError("현재는 카드를 확인할 수 있는(peek) 상태가 아닙니다 (우회 불가 또는 대상 없음)")

        res = {"type": "peek"}

    # 4. pass (우회 2단계 넘기기) 행동 검증
    elif action_type == "pass":
        if legal.pass_card is None:
            raise ParseError("현재는 카드를 넘길 수 있는(pass) 상태가 아닙니다 (확인 전이거나 대상 없음)")

        try:
            target = int(raw.get("target"))  # type: ignore
        except (TypeError, ValueError):
            raise ParseError("pass 행동의 target은 정수여야 합니다") from None

        if target not in legal.pass_card.targets:
            raise ParseError(f"유효하지 않은 우회 대상 좌석입니다: {target} (가능: {legal.pass_card.targets})")

        claim = raw.get("claim")
        if not isinstance(claim, str) or claim not in legal.pass_card.claims:
            raise ParseError(f"유효하지 않은 바이러스 주장입니다: {claim}")

        res = {"type": "pass", "target": target, "claim": claim}

    # 5. use_exploit 행동 검증
    elif action_type == "use_exploit":
        if not legal.exploits:
            raise ParseError("현재 사용할 수 있는 익스플로잇이 없습니다")

        target = raw.get("target")
        card_id = raw.get("card_id")
        target_int = int(target) if target is not None and str(target).isdigit() else None
        card_id_int = int(card_id) if card_id is not None and str(card_id).isdigit() else None

        res = {"type": "use_exploit", "target": target_int, "card_id": card_id_int}

    # 6. choose_exploit 행동 검증
    elif action_type == "choose_exploit":
        if not legal.choose_exploit:
            raise ParseError("현재 익스플로잇을 선택하는 상태가 아닙니다")

        try:
            keep_id = int(raw.get("keep_id"))  # type: ignore
        except (TypeError, ValueError):
            raise ParseError("choose_exploit 행동의 keep_id는 정수여야 합니다") from None

        if keep_id not in legal.choose_exploit:
            raise ParseError(f"선택 가능한 keep_id가 아닙니다: {keep_id} (가능: {legal.choose_exploit})")

        res = {"type": "choose_exploit", "keep_id": keep_id}

    else:
        raise ParseError(f"알 수 없는 행동 종류입니다: {action_type}")

    # 부가 선택 필드 1: preset_id 및 치환 대사 (잘못된 경우 무시하고 행동은 유지)
    preset_id = raw.get("preset_id")
    if isinstance(preset_id, str):
        if npc_id:
            norm_key = normalize_npc_preset(preset_id)
            if norm_key is not None:
                talk_text = render_emote_text(
                    norm_key,
                    claim=res.get("claim"),
                    target=res.get("target"),
                    seat_names=seat_names,
                    persona=persona,
                    npc_id=npc_id,
                )
                if talk_text:
                    res["preset_id"] = norm_key
                    res["talk_text"] = talk_text
        elif preset_id in EMOTE_PRESETS:
            talk_text = render_emote_text(
                preset_id,
                claim=res.get("claim"),
                target=res.get("target"),
                seat_names=seat_names,
                persona=persona,
            )
            if talk_text:
                res["preset_id"] = preset_id
                res["talk_text"] = talk_text

    # 부가 선택 필드 2: 판단 근거 요약 reason (전체 공개 관전용)
    reason = raw.get("reason")
    if isinstance(reason, str) and reason.strip():
        res["reason"] = reason.strip()[:100]

    return res
