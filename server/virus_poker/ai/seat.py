"""AI 좌석 데이터 구조, 설정 검증 및 표시 문자열 생성 모듈."""
from __future__ import annotations

from dataclasses import dataclass
from enum import Enum
from typing import Any

from .catalog import (
    ModelCatalog,
    ModelSpec,
    load_catalog,
    synthesize_dynamic_model,
)
from .credentials import CredentialSummary
from .levels import ReasoningLevel
from .model_policy import model_allowed


class AiSeatStatus(str, Enum):
    READY = "READY"
    THINKING = "THINKING"
    WAITING_LIMIT = "WAITING_LIMIT"
    FALLBACK = "FALLBACK"


class AiPersona(str, Enum):
    """AI 참가자 플레이스타일 페르소나 태그 (명세 5.1)."""
    BALANCED = "balanced"
    BLUFFER = "bluffer"
    DETECTIVE = "detective"
    TRICKSTER = "trickster"

    @property
    def label(self) -> str:
        return _PERSONA_LABELS[self]

    @classmethod
    def from_str(cls, value: str | "AiPersona" | None) -> "AiPersona":
        if isinstance(value, cls):
            return value
        if value is None or (isinstance(value, str) and not value.strip()):
            return cls.BALANCED
        if not isinstance(value, str):
            raise ValueError(f"유효하지 않은 AI 페르소나입니다: {value}")
        norm = value.strip().lower()
        for item in cls:
            if item.value == norm:
                return item
        raise ValueError(f"지원하지 않는 AI 페르소나입니다: {value} (허용: balanced, bluffer, detective, trickster)")


_PERSONA_LABELS: dict[AiPersona, str] = {
    AiPersona.BALANCED: "정석파",
    AiPersona.BLUFFER: "승부사",
    AiPersona.DETECTIVE: "탐정",
    AiPersona.TRICKSTER: "교란꾼",
}


@dataclass
class AiSeat:
    """방에 추가된 AI 참가자 좌석 정보 (명세 5.1)."""
    ai_id: str
    owner_sid: str
    owner_wallet: str
    model_key: str
    credential_id: str
    reasoning: ReasoningLevel = ReasoningLevel.MEDIUM
    persona: AiPersona = AiPersona.BALANCED
    nickname: str = ""
    status: AiSeatStatus = AiSeatStatus.READY
    owner_nickname: str = ""
    model_label: str = ""
    icon_key: str = "generic"
    supports_reasoning: bool = True

    def __post_init__(self) -> None:
        if isinstance(self.reasoning, str) and not isinstance(self.reasoning, ReasoningLevel):
            self.reasoning = ReasoningLevel.from_str(self.reasoning)
        if not isinstance(self.persona, AiPersona):
            self.persona = AiPersona.from_str(self.persona)
        if isinstance(self.status, str) and not isinstance(self.status, AiSeatStatus):
            self.status = AiSeatStatus(self.status)

    @property
    def session_id(self) -> str:
        return f"ai:{self.ai_id}"

    def to_room_dict(self) -> dict[str, Any]:
        """대기실 room.ai_seats 직렬화 형식 (명세 9.2)."""
        return {
            "ai_id": self.ai_id,
            "model_key": self.model_key,
            "model_label": self.model_label,
            "icon_key": self.icon_key,
            "reasoning": "default" if not self.supports_reasoning else self.reasoning.value,
            "supports_reasoning": self.supports_reasoning,
            "persona": self.persona.value,
            "persona_label": self.persona.label,
            "owner": self.owner_sid,
            "owner_nickname": self.owner_nickname,
        }

    def to_game_seat_dict(self) -> dict[str, Any]:
        """인게임 game_state.seats[i].ai 직렬화 형식 (명세 9.2)."""
        return {
            "ai_id": self.ai_id,
            "nickname": self.nickname,
            "model_key": self.model_key,
            "model_label": self.model_label,
            "icon_key": self.icon_key,
            "reasoning": "default" if not self.supports_reasoning else self.reasoning.value,
            "supports_reasoning": self.supports_reasoning,
            "persona": self.persona.value,
            "persona_label": self.persona.label,
            "owner_nickname": self.owner_nickname,
            "status": self.status.value,
            "subtitle": display_subtitle(self),
        }


def display_subtitle(
    seat: AiSeat,
    model_spec: ModelSpec | None = None,
    include_default_persona: bool = False,
) -> str:
    """인게임 보조 설명 문자열을 생성한다 (예: 'Gemini 3.8 Flash · 높음', 특화 페르소나 시 '… · 타짜 블러퍼')."""
    label = (model_spec.label if model_spec is not None else seat.model_label) or seat.model_key
    supports_reasoning = (
        model_spec.supports_reasoning if model_spec is not None else seat.supports_reasoning
    )
    if not supports_reasoning:
        base = f"{label} · 기본"
    else:
        level = (
            seat.reasoning
            if isinstance(seat.reasoning, ReasoningLevel)
            else ReasoningLevel.from_str(str(seat.reasoning))
        )
        base = f"{label} · {level.label}"

    persona = (
        seat.persona
        if isinstance(seat.persona, AiPersona)
        else AiPersona.from_str(str(seat.persona))
    )
    if include_default_persona or persona is not AiPersona.BALANCED:
        return f"{base} · {persona.label}"
    return base


def display_waiting_room_subtitle(
    seat: AiSeat,
    model_spec: ModelSpec | None = None,
    include_default_persona: bool = False,
) -> str:
    """대기실 AI 좌석 표시 문자열을 생성한다 (예: 'Claude Opus 5.5 · 낮음 — semplicevita 추가')."""
    sub = display_subtitle(seat, model_spec, include_default_persona=include_default_persona)
    if seat.owner_nickname:
        return f"{sub} — {seat.owner_nickname} 추가"
    return sub


def _resolve_model_from_credential(
    model_key: str,
    credential: CredentialSummary,
    catalog: ModelCatalog,
) -> ModelSpec | None:
    """카탈로그 및 인증 정보에 등록된 사용 가능 모델 목록에서 ModelSpec을 확인한다."""
    if not isinstance(model_key, str) or not model_key.strip():
        return None
    target_key = model_key.strip()

    # 인증 정보의 허용 모델 목록에 포함되어 있는지 먼저 확인
    matched_entry: Any = None
    for entry in credential.models:
        if isinstance(entry, str) and entry == target_key:
            matched_entry = entry
            break
        if isinstance(entry, dict) and entry.get("key") == target_key:
            matched_entry = entry
            break
        if isinstance(entry, ModelSpec) and entry.key == target_key:
            matched_entry = entry
            break

    if matched_entry is None:
        return None

    if isinstance(matched_entry, ModelSpec):
        spec = matched_entry
    else:
        spec = catalog.get(target_key)
        if spec is None and isinstance(matched_entry, dict):
            model_id = str(matched_entry.get("model_id") or target_key.split("/", 1)[-1])
            display_name = matched_entry.get("label") or matched_entry.get("display_name")
            spec = synthesize_dynamic_model(
                model_id=model_id,
                provider=credential.provider,
                display_name=str(display_name) if display_name else None,
            )
            spec.supports_reasoning = bool(matched_entry.get("supports_reasoning", True))
        elif spec is None and isinstance(matched_entry, str):
            # "provider/model_id" 형식의 동적 모델 키인 경우
            if "/" in target_key:
                prefix, model_id = target_key.split("/", 1)
                if prefix in {credential.provider, "vertex"} and model_id.strip():
                    spec = synthesize_dynamic_model(
                        model_id=model_id.strip(),
                        provider=credential.provider,
                    )

    if spec is None:
        return None

    # 공급자/엔드포인트 일치 확인 (Vertex 자격증명은 endpoint=='vertex' 또는 provider=='vertex' 허용)
    if credential.provider == "vertex":
        if spec.endpoint != "vertex" and spec.provider != "vertex":
            return None
    elif spec.provider != credential.provider:
        return None

    return spec


def validate_new_seat(
    model_key: str,
    credential: CredentialSummary | None,
    reasoning: str | ReasoningLevel,
    catalog: ModelCatalog | None = None,
    persona: str | AiPersona | None = None,
) -> tuple[ModelSpec, ReasoningLevel]:
    """새 AI 좌석 생성 시 모델·인증 정보·추론 수준(및 선택적 페르소나)이 유효한지 검증한다."""
    if credential is None or not isinstance(credential, CredentialSummary):
        raise ValueError("유효한 AI 인증 정보가 필요합니다.")
    if credential.last_status not in ("ok", "ready", ""):
        raise ValueError("사용할 수 없는 상태의 인증 정보입니다.")
    if not model_allowed(credential.provider, credential.limits, model_key):
        raise ValueError("AI Studio 무료 프리셋에서는 Gemini 3.8 Flash만 사용할 수 있습니다.")

    if isinstance(reasoning, ReasoningLevel):
        level = reasoning
    elif isinstance(reasoning, str):
        level = ReasoningLevel.from_str(reasoning)
    else:
        raise ValueError("유효하지 않은 추론 수준입니다.")

    if persona is not None:
        AiPersona.from_str(persona)

    if catalog is None:
        catalog = load_catalog()

    spec = _resolve_model_from_credential(model_key, credential, catalog)
    if spec is None:
        raise ValueError(f"해당 인증 정보에서 사용할 수 없는 모델입니다: {model_key}")

    return spec, level

