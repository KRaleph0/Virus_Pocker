"""AI 추론 수준 정의."""
from __future__ import annotations

from enum import Enum


class ReasoningLevel(str, Enum):
    LOW = "low"
    MEDIUM = "medium"
    HIGH = "high"

    @property
    def label(self) -> str:
        return {
            ReasoningLevel.LOW: "낮음",
            ReasoningLevel.MEDIUM: "중간",
            ReasoningLevel.HIGH: "높음",
        }[self]

    @classmethod
    def from_str(cls, value: str) -> ReasoningLevel:
        try:
            return cls(value.lower())
        except ValueError:
            raise ValueError(f"유효하지 않은 추론 수준: {value}") from None
