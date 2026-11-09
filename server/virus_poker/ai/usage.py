"""AI 호출 사용량(호출 수·토큰) 집계 모듈.

애플리케이션 자체의 호출 횟수 제한(분당·일별·판당)은 두지 않는다 (docs/NPC_OPPONENT_DESIGN.md 4.1절).
이 모듈은 판 종료 시 소유자에게 보내는 사용량 요약(`ai_usage`)에 필요한 판 단위 호출 수와
입출력 토큰만 메모리에서 집계하며, 어떤 호출도 거부하거나 지연시키지 않는다.
"""
from __future__ import annotations

from dataclasses import dataclass


@dataclass
class GameUsageSummary:
    """판 단위 호출 수 및 입출력 토큰 집계."""
    calls: int = 0
    input_tokens: int = 0
    output_tokens: int = 0

    @property
    def total_tokens(self) -> int:
        return self.input_tokens + self.output_tokens

    def to_dict(self) -> dict[str, int]:
        return {
            "calls": self.calls,
            "input_tokens": self.input_tokens,
            "output_tokens": self.output_tokens,
            "total_tokens": self.total_tokens,
        }


class UsageTracker:
    """인증 정보·판 단위 외부 API 호출 수와 토큰 사용량 집계기 (제한 없음)."""

    def __init__(self) -> None:
        self._game_usage: dict[tuple[str, str], GameUsageSummary] = {}

    def _entry(self, credential_id: str, game_id: str) -> GameUsageSummary:
        key = (credential_id, game_id)
        usage = self._game_usage.get(key)
        if usage is None:
            usage = GameUsageSummary()
            self._game_usage[key] = usage
        return usage

    def record_call(self, credential_id: str, game_id: str | None) -> None:
        """외부 API 요청 1건을 기록한다. 게임 밖 호출(연결 확인 등, game_id=None)은 집계하지 않는다."""
        if game_id is None:
            return
        self._entry(credential_id, game_id).calls += 1

    def record_tokens(
        self,
        credential_id: str,
        game_id: str | None,
        input_tokens: int,
        output_tokens: int,
    ) -> None:
        """호출 완료 후 실제 입출력 토큰 사용량을 판 집계에 더한다."""
        if game_id is None:
            return
        usage = self._entry(credential_id, game_id)
        usage.input_tokens += max(0, int(input_tokens))
        usage.output_tokens += max(0, int(output_tokens))

    def get_game_usage(self, credential_id: str, game_id: str) -> GameUsageSummary:
        """특정 판에서 해당 인증 정보의 누적 호출 수 및 토큰 요약(복사본)을 반환한다."""
        usage = self._game_usage.get((credential_id, game_id))
        if usage is None:
            return GameUsageSummary()
        return GameUsageSummary(
            calls=usage.calls,
            input_tokens=usage.input_tokens,
            output_tokens=usage.output_tokens,
        )

    def clear_game(self, game_id: str) -> None:
        """판 종료 후 메모리에서 해당 판의 집계 데이터를 정리한다."""
        for key in [k for k in self._game_usage if k[1] == game_id]:
            del self._game_usage[key]
