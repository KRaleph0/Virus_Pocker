"""테스트용 가짜 AI Provider 구현."""
from __future__ import annotations

import asyncio
from dataclasses import dataclass, field
from typing import Any

from .base import DiscoveredModel, Provider, ProviderRequest, ProviderResult
from ..errors import AiError, AiErrorKind


@dataclass
class FakeProvider:
    """테스트용 가짜 Provider.
    
    미리 등록된 응답이나 예외, 지연을 순서대로 반환하며 수신한 모든 요청을 기록한다.
    """
    responses: list[Any] = field(default_factory=list)
    models: list[DiscoveredModel] = field(default_factory=list)
    probe_results: dict[str, Any] = field(default_factory=dict)
    default_delay_s: float = 0.0
    delays: list[float] = field(default_factory=list)

    # 호출 이력 기록
    complete_calls: list[tuple[ProviderRequest, str]] = field(default_factory=list)
    list_models_calls: list[tuple[str, dict[str, Any] | None]] = field(default_factory=list)
    probe_model_calls: list[tuple[str, str, dict[str, Any] | None]] = field(default_factory=list)

    def add_response(self, response: Any, delay_s: float = 0.0) -> None:
        """응답 큐에 새 응답(또는 예외)과 지연 시간을 추가한다."""
        self.responses.append(response)
        if delay_s > 0.0:
            self.delays.append(delay_s)

    def set_probe_result(self, model_id: str, result: Any) -> None:
        """특정 모델 ID에 대한 probe_model 결과를 사전 설정한다."""
        self.probe_results[model_id] = result

    async def complete(self, req: ProviderRequest, secret: str) -> ProviderResult:
        self.complete_calls.append((req, secret))

        # 지연 시뮬레이션
        delay = self.delays.pop(0) if self.delays else self.default_delay_s
        if delay > 0.0:
            await asyncio.sleep(delay)

        if not self.responses:
            raise AiError(
                AiErrorKind.TEMPORARY,
                "FakeProvider에 남은 응답이 없습니다.",
            )

        resp = self.responses.pop(0)
        if isinstance(resp, Exception):
            raise resp
        if isinstance(resp, ProviderResult):
            return resp
        if isinstance(resp, str):
            return ProviderResult(
                text=resp,
                model_id=req.model.model_id,
                input_tokens=15,
                output_tokens=15,
            )

        raise TypeError(f"지원하지 않는 응답 형식입니다: {type(resp)}")

    async def list_models(
        self,
        secret: str,
        meta: dict[str, Any] | None = None,
    ) -> list[DiscoveredModel]:
        self.list_models_calls.append((secret, meta))
        delay = self.default_delay_s
        if delay > 0.0:
            await asyncio.sleep(delay)
        return list(self.models)

    async def probe_model(
        self,
        model_id: str,
        secret: str,
        meta: dict[str, Any] | None = None,
    ) -> DiscoveredModel:
        self.probe_model_calls.append((model_id, secret, meta))
        delay = self.default_delay_s
        if delay > 0.0:
            await asyncio.sleep(delay)

        if model_id in self.probe_results:
            res = self.probe_results[model_id]
            if isinstance(res, Exception):
                raise res
            if isinstance(res, DiscoveredModel):
                return res
            raise TypeError(f"지원하지 않는 probe_result 형식: {type(res)}")

        # 사전 설정이 없으면 models 목록에서 탐색
        for m in self.models:
            if m.model_id == model_id:
                return m

        # 기본 성공 모델 반환
        return DiscoveredModel(
            model_id=model_id,
            display_name=None,
            supports_reasoning=True,
        )
