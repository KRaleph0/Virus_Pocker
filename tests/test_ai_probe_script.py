"""3-6단계: scripts/ai_probe.py 워크플로 및 verified_at 갱신 단위 테스트."""
from __future__ import annotations

import io
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import httpx

from scripts.ai_probe import (
    build_sample_turn_context,
    resolve_secret,
    run_probe_workflow,
    update_catalog_verified_at,
)
from virus_poker.ai.catalog import load_catalog
from virus_poker.ai.levels import ReasoningLevel
from virus_poker.ai.providers.discovery import ProviderRegistry


class AiProbeScriptTests(unittest.IsolatedAsyncioTestCase):
    """ai_probe.py의 워크플로(list + probe + turn 3단계) 및 카탈로그 갱신 검증."""

    async def test_probe_workflow_end_to_end_with_mock_transport(self) -> None:
        """MockTransport 환경에서 ai_probe의 전체 모드(all)가 합법 행동을 파싱하는지 검증한다."""
        _, legal, _, _ = build_sample_turn_context()
        assert legal.play is not None
        # 첫 번째 합법 카드와 대상 추출
        first_card = legal.play.card_ids[0]
        first_target = legal.play.targets[0]
        first_claim = legal.play.claims[0]

        def handler(request: httpx.Request) -> httpx.Response:
            if request.method == "GET":
                return httpx.Response(
                    200,
                    json={
                        "models": [
                            {
                                "name": "models/gemini-4-hydrogen",
                                "displayName": "Gemini 4 Hydrogen",
                                "supportedGenerationMethods": ["generateContent"],
                            }
                        ]
                    },
                )
            resp_json = {
                "action": "play",
                "card_id": first_card,
                "target": first_target,
                "claim": first_claim,
                "preset_id": "CLAIM_TRUTH",
                "reason": "초기 탐색을 위해 정직하게 주장",
            }
            return httpx.Response(
                200,
                json={
                    "candidates": [
                        {
                            "content": {
                                "parts": [{"text": json.dumps(resp_json, ensure_ascii=False)}],
                            },
                            "finishReason": "STOP",
                        }
                    ],
                    "usageMetadata": {
                        "promptTokenCount": 300,
                        "candidatesTokenCount": 40,
                        "thoughtsTokenCount": 50,
                    },
                },
            )

        client = httpx.AsyncClient(transport=httpx.MockTransport(handler))
        self.addAsyncCleanup(client.aclose)

        reg = ProviderRegistry(catalog=load_catalog(), http_client=client)
        with patch("sys.stdout", new_callable=io.StringIO):
            summary = await run_probe_workflow(
                registry=reg,
                provider="gemini",
                secret="AIzaSyFAKE_TEST_KEY",
                model_id_or_key="gemini-4-hydrogen",
                mode="all",
                levels=[ReasoningLevel.LOW, ReasoningLevel.MEDIUM, ReasoningLevel.HIGH],
                delay_s=0.0,
                update_verified=False,
            )

        self.assertIn("gemini/gemini-4-hydrogen", summary["discovered_keys"])
        self.assertEqual(len(summary["turn_results"]), 3)
        self.assertEqual(summary["turn_results"][0]["action"]["type"], "play")
        self.assertEqual(summary["turn_results"][0]["output_tokens"], 90)

    def test_update_catalog_verified_at_writes_date(self) -> None:
        """update_catalog_verified_at이 지정된 모델 키의 verified_at을 갱신하는지 검증한다."""
        sample_models = [
            {
                "key": "gemini/gemini-4-hydrogen",
                "verified_at": "2026-01-01",
            }
        ]
        with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False, encoding="utf-8") as f:
            json.dump(sample_models, f)
            tmp_path = Path(f.name)

        try:
            ok = update_catalog_verified_at(
                "gemini/gemini-4-hydrogen",
                verified_date="2026-11-19",
                catalog_path=tmp_path,
            )
            self.assertTrue(ok)
            updated = json.loads(tmp_path.read_text(encoding="utf-8"))
            self.assertEqual(updated[0]["verified_at"], "2026-11-19")
        finally:
            tmp_path.unlink(missing_ok=True)

    def test_resolve_secret_loads_from_dotenv_file(self) -> None:
        """.env 파일에서 GEMINI_API_KEY를 안전하게 읽어오는지 검증한다."""
        with tempfile.NamedTemporaryFile("w", suffix=".env", delete=False, encoding="utf-8") as f:
            f.write("# 주석 라인\nGEMINI_API_KEY='AIzaSyFAKE_DOTENV_KEY_123'\n")
            env_path = Path(f.name)

        try:
            with patch.dict("os.environ", {}, clear=True):
                loaded = resolve_secret(
                    provider="gemini",
                    interactive=False,
                    dotenv_path=env_path,
                )
                self.assertEqual(loaded, "AIzaSyFAKE_DOTENV_KEY_123")
        finally:
            env_path.unlink(missing_ok=True)


if __name__ == "__main__":
    unittest.main()

