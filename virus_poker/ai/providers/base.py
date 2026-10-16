"""AI Provider 추상 인터페이스 및 요청/응답 규격."""
from __future__ import annotations

from dataclasses import dataclass, field
from typing import Any, Protocol, runtime_checkable

from ..catalog import ModelSpec
from ..levels import ReasoningLevel


@dataclass
class ProviderRequest:
    """LLM Provider 호출 요청 데이터."""
    model: ModelSpec
    reasoning: ReasoningLevel | str
    system: str
    user: str
    timeout_s: float = 30.0


@dataclass
class ProviderResult:
    """LLM Provider 호출 성공 결과."""
    text: str
    model_id: str
    input_tokens: int = 0
    output_tokens: int = 0


@dataclass
class DiscoveredModel:
    """공급자 API 조회 또는 단건 탐색(Probe)으로 발견된 모델 정보."""
    model_id: str
    display_name: str | None = None
    supports_reasoning: bool = True


@runtime_checkable
class Provider(Protocol):
    """LLM 공급자 추상 인터페이스."""

    async def complete(self, req: ProviderRequest, secret: str) -> ProviderResult:
        """단일 턴 완성 요청을 비동기로 실행한다. 실패 시 AiError를 발생시킨다."""
        ...

    async def list_models(
        self,
        secret: str,
        meta: dict[str, Any] | None = None,
    ) -> list[DiscoveredModel]:
        """해당 자격증명으로 사용 가능한 모델 목록을 조회한다."""
        ...

    async def probe_model(
        self,
        model_id: str,
        secret: str,
        meta: dict[str, Any] | None = None,
    ) -> DiscoveredModel:
        """지정된 모델 ID에 대해 단건 검증 호출을 수행하여 정상 동작 여부를 확인한다."""
        ...
