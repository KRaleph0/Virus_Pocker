"""AI 오류 분류 및 정책 정의 모듈."""
from __future__ import annotations

from dataclasses import dataclass
from enum import Enum
from typing import Any


class AiErrorKind(str, Enum):
    AUTH = "AUTH"          # 키 무효, 권한 없음, 모델 미활성화
    LIMIT = "LIMIT"        # 429 호출 제한, 크레딧/결제 한도, 하루/판 한도 도달
    MODEL = "MODEL"        # 모델 없음, 리전 미지원, 파라미터 비호환
    TEMPORARY = "TEMPORARY"  # 타임아웃, 네트워크 일시 단절, 5xx 과부하
    OUTPUT = "OUTPUT"      # JSON 형식 오류, 잡문, 규칙상 불가능한 행동


@dataclass(frozen=True)
class ErrorPolicy:
    retry_allowed: bool     # 남은 턴 시간 내 1회 재시도 허용 여부
    permanent_bot: bool     # 판 끝까지 규칙 봇 영구 전환 여부
    notify_all: bool        # 전원 대상 공개 이벤트(AI_FALLBACK) 전송 여부
    notify_owner: bool      # 소유자 전용 안내 메시지(ai_notice) 전송 여부


ERROR_POLICIES: dict[AiErrorKind, ErrorPolicy] = {
    AiErrorKind.AUTH: ErrorPolicy(
        retry_allowed=False,
        permanent_bot=True,
        notify_all=True,
        notify_owner=True,
    ),
    AiErrorKind.LIMIT: ErrorPolicy(
        retry_allowed=False,
        permanent_bot=True,
        notify_all=True,
        notify_owner=True,
    ),
    AiErrorKind.MODEL: ErrorPolicy(
        retry_allowed=False,
        permanent_bot=True,
        notify_all=True,
        notify_owner=True,
    ),
    AiErrorKind.TEMPORARY: ErrorPolicy(
        retry_allowed=True,
        permanent_bot=False,
        notify_all=True,
        notify_owner=False,
    ),
    AiErrorKind.OUTPUT: ErrorPolicy(
        retry_allowed=False,
        permanent_bot=False,
        notify_all=True,
        notify_owner=False,
    ),
}


class AiError(Exception):
    """AI 호출 및 처리 중 발생하는 표준화된 예외."""

    def __init__(
        self,
        kind: AiErrorKind,
        user_message: str,
        raw_error: Any = None,
        is_reasoning_param_error: bool = False,
    ) -> None:
        super().__init__(user_message)
        self.kind = kind
        self.user_message = user_message
        self.raw_error = raw_error
        self.is_reasoning_param_error = is_reasoning_param_error

    @property
    def policy(self) -> ErrorPolicy:
        return ERROR_POLICIES[self.kind]

    def __repr__(self) -> str:
        # 비밀값 누출을 방지하기 위해 raw_error는 repr에 포함하지 않고 kind와 user_message만 표시
        return f"AiError(kind={self.kind.value}, message={self.user_message!r}, reasoning_err={self.is_reasoning_param_error})"
