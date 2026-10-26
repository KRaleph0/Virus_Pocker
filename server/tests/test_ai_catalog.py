"""ai/catalog.py 및 ai/levels.py 단위 테스트."""
import json
import tempfile
import unittest
from pathlib import Path

from virus_poker.ai.levels import ReasoningLevel
from virus_poker.ai.catalog import (
    ModelCatalog,
    ModelSpec,
    load_catalog,
    synthesize_dynamic_model,
    clean_model_label,
    determine_icon_key,
)


class TestAiCatalog(unittest.TestCase):
    def test_reasoning_levels(self):
        self.assertEqual(ReasoningLevel.LOW.value, "low")
        self.assertEqual(ReasoningLevel.MEDIUM.value, "medium")
        self.assertEqual(ReasoningLevel.HIGH.value, "high")
        self.assertEqual(ReasoningLevel.LOW.label, "낮음")
        self.assertEqual(ReasoningLevel.MEDIUM.label, "중간")
        self.assertEqual(ReasoningLevel.HIGH.label, "높음")
        self.assertEqual(ReasoningLevel.from_str("LOW"), ReasoningLevel.LOW)
        self.assertEqual(ReasoningLevel.from_str("medium"), ReasoningLevel.MEDIUM)
        with self.assertRaises(ValueError):
            ReasoningLevel.from_str("ultra")

    def test_load_default_catalog(self):
        catalog = load_catalog()
        self.assertGreaterEqual(len(catalog), 15)

        gemini = catalog.get("gemini/gemini-3.8-flash")
        self.assertIsNotNone(gemini)
        self.assertEqual(gemini.provider, "gemini")
        self.assertEqual(gemini.icon_key, "gemini")
        self.assertIn("low", gemini.reasoning)
        self.assertIn("medium", gemini.reasoning)
        self.assertIn("high", gemini.reasoning)
        self.assertFalse(gemini.is_dynamic)

        claude = catalog.get("anthropic/claude-sonnet-5-5")
        self.assertIsNotNone(claude)
        self.assertEqual(claude.icon_key, "claude")

        fable = catalog.get("anthropic/claude-fable-5-1")
        self.assertIsNotNone(fable)
        self.assertEqual(fable.icon_key, "claude")

        gpt = catalog.get("openai/gpt-6.1-sol")
        self.assertIsNotNone(gpt)
        self.assertEqual(gpt.icon_key, "gpt")

        astra = catalog.get("openai/gpt-6-astra")
        self.assertIsNotNone(astra)
        self.assertEqual(astra.icon_key, "gpt")

        grok = catalog.get("vertex/grok-4.7")
        self.assertIsNotNone(grok)
        self.assertEqual(grok.icon_key, "grok")

        deepseek = catalog.get("vertex/deepseek-v4.1-flash-1017")
        self.assertIsNotNone(deepseek)
        self.assertEqual(deepseek.icon_key, "deepseek")

        by_anthropic = catalog.by_provider("anthropic")
        self.assertGreaterEqual(len(by_anthropic), 4)

    def test_catalog_validation_duplicate_key(self):
        data = [
            {
                "key": "test/dup",
                "provider": "openai",
                "endpoint": "openai",
                "model_id": "dup-1",
                "label": "Dup 1",
                "icon_key": "gpt",
                "reasoning": {"low": {}, "medium": {}, "high": {}},
            },
            {
                "key": "test/dup",
                "provider": "openai",
                "endpoint": "openai",
                "model_id": "dup-2",
                "label": "Dup 2",
                "icon_key": "gpt",
                "reasoning": {"low": {}, "medium": {}, "high": {}},
            },
        ]
        with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False, encoding="utf-8") as f:
            json.dump(data, f)
            temp_path = f.name

        try:
            with self.assertRaises(ValueError) as ctx:
                load_catalog(temp_path)
            self.assertIn("중복된 모델 키", str(ctx.exception))
        finally:
            Path(temp_path).unlink(missing_ok=True)

    def test_catalog_validation_missing_reasoning_level(self):
        data = [
            {
                "key": "test/missing-level",
                "provider": "openai",
                "endpoint": "openai",
                "model_id": "model-1",
                "label": "Model 1",
                "icon_key": "gpt",
                "reasoning": {"low": {}, "medium": {}},  # "high" missing
            }
        ]
        with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False, encoding="utf-8") as f:
            json.dump(data, f)
            temp_path = f.name

        try:
            with self.assertRaises(ValueError) as ctx:
                load_catalog(temp_path)
            self.assertIn("필수 추론 단계", str(ctx.exception))
        finally:
            Path(temp_path).unlink(missing_ok=True)

    def test_catalog_validation_invalid_icon_or_provider(self):
        data = [
            {
                "key": "test/bad-icon",
                "provider": "openai",
                "endpoint": "openai",
                "model_id": "model-1",
                "label": "Model 1",
                "icon_key": "unknown_icon",
                "reasoning": {"low": {}, "medium": {}, "high": {}},
            }
        ]
        with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False, encoding="utf-8") as f:
            json.dump(data, f)
            temp_path = f.name

        try:
            with self.assertRaises(ValueError) as ctx:
                load_catalog(temp_path)
            self.assertIn("icon_key", str(ctx.exception))
        finally:
            Path(temp_path).unlink(missing_ok=True)

    def test_clean_model_label(self):
        self.assertEqual(clean_model_label("gemini-4.0-argon-preview"), "Gemini 4.0 Argon")
        self.assertEqual(clean_model_label("claude-3-7-sonnet-20250219"), "Claude 3.7 Sonnet")
        self.assertEqual(clean_model_label("gpt-4o-mini-2024-07-18"), "GPT 4o Mini")
        self.assertEqual(clean_model_label("o3-mini"), "O3 Mini")
        self.assertEqual(
            clean_model_label("deepseek-ai/deepseek-v4.1-flash-1017-maas"),
            "DeepSeek V4.1 Flash 1017",
        )

    def test_determine_icon_key(self):
        self.assertEqual(determine_icon_key("gemini-3.8-flash", "gemini"), "gemini")
        self.assertEqual(determine_icon_key("claude-opus-5-5", "vertex"), "claude")
        self.assertEqual(determine_icon_key("gpt-6-astra", "openai"), "gpt")
        self.assertEqual(determine_icon_key("o1-mini", "openai"), "gpt")
        self.assertEqual(determine_icon_key("deepseek-ai/deepseek-v4.1-flash-1017-maas", "vertex"), "deepseek")
        self.assertEqual(determine_icon_key("custom-llm-1", "vertex"), "generic")

    def test_synthesize_dynamic_model_with_display_name(self):
        spec = synthesize_dynamic_model(
            model_id="gemini-4.0-argon-preview",
            provider="gemini",
            display_name="Google Gemini 4.0 Argon Official",
        )
        self.assertEqual(spec.key, "gemini/gemini-4.0-argon-preview")
        self.assertEqual(spec.label, "Google Gemini 4.0 Argon Official")
        self.assertEqual(spec.icon_key, "gemini")
        self.assertTrue(spec.is_dynamic)
        self.assertTrue(spec.supports_reasoning)
        self.assertIn("thinking_level", spec.reasoning["high"]["thinking_config"])

    def test_synthesize_dynamic_model_without_display_name(self):
        spec = synthesize_dynamic_model(
            model_id="claude-3-7-sonnet-20250219",
            provider="anthropic",
        )
        self.assertEqual(spec.key, "anthropic/claude-3-7-sonnet-20250219")
        self.assertEqual(spec.label, "Claude 3.7 Sonnet")
        self.assertEqual(spec.icon_key, "claude")
        self.assertTrue(spec.is_dynamic)
        self.assertIn("type", spec.reasoning["medium"]["thinking"])

    def test_synthesize_dynamic_model_openai(self):
        spec = synthesize_dynamic_model(
            model_id="o3-mini",
            provider="openai",
        )
        self.assertEqual(spec.key, "openai/o3-mini")
        self.assertEqual(spec.label, "O3 Mini")
        self.assertEqual(spec.icon_key, "gpt")
        self.assertEqual(spec.reasoning["low"]["reasoning"]["effort"], "low")

    def test_synthesize_dynamic_model_invalid_provider(self):
        with self.assertRaises(ValueError):
            synthesize_dynamic_model("some-model", provider="invalid_provider")


if __name__ == "__main__":
    unittest.main()
