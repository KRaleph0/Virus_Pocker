"""AI(NPC) 좌석 데이터 구조, 설정 검증 및 표시 문자열 생성 모듈.

각 AI 좌석은 고정 NPC(`npc_id`)를 1급 필드로 가진다. 좌석 이름은 NPC 고정 이름을 그대로 쓰며
(숫자 접미사 없음), 인게임 부제는 NPC 성향 라벨(대리 진행 시 '· 자동 대리')로 표시한다.
"""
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
from .model_policy import MODEL_NOT_ALLOWED_MESSAGE, model_allowed
from .npc import NpcProfile, npc_subtitle, require_npc


class AiSeatStatus(str, Enum):
    READY = "READY"
    THINKING = "THINKING"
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
    """방에 추가된 AI(NPC) 참가자 좌석 정보 (명세 5.1, NPC 설계 2.1절)."""
    ai_id: str
    owner_sid: str
    owner_wallet: str
    model_key: str
    credential_id: str
    npc_id: str
    reasoning: ReasoningLevel = ReasoningLevel.MEDIUM
    persona: AiPersona = AiPersona.BALANCED
    status: AiSeatStatus = AiSeatStatus.READY
    owner_nickname: str = ""
    model_label: str = ""
    icon_key: str = "generic"
    supports_reasoning: bool = True

    def __post_init__(self) -> None:
        self.npc_id = require_npc(self.npc_id).npc_id
        if isinstance(self.reasoning, str) and not isinstance(self.reasoning, ReasoningLevel):
            self.reasoning = ReasoningLevel.from_str(self.reasoning)
        if not isinstance(self.persona, AiPersona):
            self.persona = AiPersona.from_str(self.persona)
        if isinstance(self.status, str) and not isinstance(self.status, AiSeatStatus):
            self.status = AiSeatStatus(self.status)

    @property
    def session_id(self) -> str:
        return f"ai:{self.ai_id}"

    @property
    def npc(self) -> NpcProfile:
        return require_npc(self.npc_id)

    @property
    def nickname(self) -> str:
        """좌석 표시 이름. 사람 닉네임과 겹쳐도 NPC 고정 이름을 그대로 쓴다."""
        return self.npc.name

    def _npc_fields(self) -> dict[str, Any]:
        npc = self.npc
        return {"npc_id": npc.npc_id, "npc_name": npc.name, "npc_trait": npc.trait}

    def to_room_dict(self) -> dict[str, Any]:
        """대기실 room.ai_seats 직렬화 형식 (명세 9.2)."""
        return {
            "ai_id": self.ai_id,
            "nickname": self.nickname,
            **self._npc_fields(),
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
            **self._npc_fields(),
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


def display_subtitle(seat: AiSeat) -> str:
    """인게임 좌석 부제를 생성한다 (예: '집착형', 지속 대리 진행 시 '집착형 · 자동 대리').

    모델명·추론 수준 같은 기술 정보는 부제에 넣지 않는다.
    """
    return npc_subtitle(seat.npc_id, auto_play=seat.status is AiSeatStatus.FALLBACK)


def display_waiting_room_subtitle(seat: AiSeat) -> str:
    """대기실 NPC 좌석 표시 문자열을 생성한다 (예: '집착형 — semplicevita 추가')."""
    trait = seat.npc.trait
    if seat.owner_nickname:
        return f"{trait} — {seat.owner_nickname} 추가"
    return trait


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


def validate_connection(
    model_key: str,
    credential: CredentialSummary | None,
    catalog: ModelCatalog | None = None,
) -> ModelSpec:
    """실행 연결(인증 정보 × 모델)이 사용 가능한지 검증하고 ModelSpec을 반환한다."""
    if credential is None or not isinstance(credential, CredentialSummary):
        raise ValueError("유효한 AI 인증 정보가 필요합니다.")
    if credential.last_status not in ("ok", "ready", ""):
        raise ValueError("사용할 수 없는 상태의 인증 정보입니다.")
    if not isinstance(model_key, str) or not model_key.strip():
        raise ValueError("model_key가 필요합니다.")
    if not model_allowed(credential.provider, model_key.strip()):
        raise ValueError(MODEL_NOT_ALLOWED_MESSAGE)

    if catalog is None:
        catalog = load_catalog()

    spec = _resolve_model_from_credential(model_key, credential, catalog)
    if spec is None:
        raise ValueError(f"해당 인증 정보에서 사용할 수 없는 모델입니다: {model_key}")
    return spec


def validate_new_seat(
    model_key: str,
    credential: CredentialSummary | None,
    reasoning: str | ReasoningLevel,
    catalog: ModelCatalog | None = None,
    persona: str | AiPersona | None = None,
) -> tuple[ModelSpec, ReasoningLevel]:
    """새 AI 좌석 생성 시 실행 연결·추론 수준(및 선택적 페르소나)이 유효한지 검증한다."""
    spec = validate_connection(model_key, credential, catalog)

    if isinstance(reasoning, ReasoningLevel):
        level = reasoning
    elif isinstance(reasoning, str):
        level = ReasoningLevel.from_str(reasoning)
    else:
        raise ValueError("유효하지 않은 추론 수준입니다.")

    if persona is not None:
        AiPersona.from_str(persona)

    return spec, level
