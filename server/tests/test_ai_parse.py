"""ai/parse.py 단위 테스트 — LLM 응답 JSON 파싱, 합법성 검증, 대사 치환 검증."""
import unittest

from virus_poker.ai.legal import (
    LegalActions,
    LegalExploit,
    LegalPass,
    LegalPlay,
    LegalRespond,
)
from virus_poker.ai.parse import ParseError, extract_json_object, parse_action, render_emote_text


class TestAiParse(unittest.TestCase):
    def test_extract_json_object(self):
        # 순수 JSON
        self.assertEqual(extract_json_object('{"action": "peek"}'), {"action": "peek"})

        # 마크다운 코드 블록
        text_with_block = """여기 제 결정입니다:
```json
{
  "action": "play",
  "card_id": 5,
  "target": 2,
  "claim": "MEMZ"
}
```
감사합니다."""
        res = extract_json_object(text_with_block)
        self.assertEqual(res["action"], "play")
        self.assertEqual(res["card_id"], 5)

        # JSON이 아닌 경우
        with self.assertRaises(ParseError):
            extract_json_object("이건 JSON이 아닙니다.")

    def test_render_emote_text(self):
        # 템플릿 치환 검증
        t1 = render_emote_text("CLAIM_TRUTH", claim="WANNACRY")
        self.assertEqual(t1, "WANNACRY 맞아요. 진짜로요.")

        t2 = render_emote_text("TAUNT", target=2, seat_names=["Alice", "Bob", "Charlie"])
        self.assertEqual(t2, "Charlie님, 감당되시겠어요?")

        # 알 수 없는 프리셋 ID -> None
        self.assertIsNone(render_emote_text("UNKNOWN_EMOTE"))

    def test_parse_play_action(self):
        legal = LegalActions(play=LegalPlay(card_ids=[10, 11, 12], targets=[1, 2], claims=["MEMZ", "CIH"]))

        # 정상 play
        json_str = '{"action": "play", "card_id": 11, "target": 2, "claim": "MEMZ", "preset_id": "CLAIM_TRUTH", "reason": "의심 유도"}'
        act = parse_action(json_str, legal)
        self.assertEqual(act["type"], "play")
        self.assertEqual(act["card_id"], 11)
        self.assertEqual(act["target"], 2)
        self.assertEqual(act["claim"], "MEMZ")
        self.assertEqual(act["preset_id"], "CLAIM_TRUTH")
        self.assertEqual(act["talk_text"], "MEMZ 맞아요. 진짜로요.")
        self.assertEqual(act["reason"], "의심 유도")

        # 손패에 없는 카드 id -> ParseError
        with self.assertRaises(ParseError):
            parse_action('{"action": "play", "card_id": 99, "target": 2, "claim": "MEMZ"}', legal)

        # 허용되지 않은 타겟 -> ParseError
        with self.assertRaises(ParseError):
            parse_action('{"action": "play", "card_id": 11, "target": 0, "claim": "MEMZ"}', legal)

    def test_parse_declare_action(self):
        legal = LegalActions(respond=LegalRespond(can_declare=True, can_peek=True))

        # 정상 declare (says_true = false)
        act = parse_action('{"action": "declare", "says_true": false, "preset_id": "DOUBT"}', legal)
        self.assertEqual(act["type"], "declare")
        self.assertFalse(act["says_true"])
        self.assertEqual(act["preset_id"], "DOUBT")

        # says_true가 boolean이 아닌 경우 -> ParseError
        with self.assertRaises(ParseError):
            parse_action('{"action": "declare", "says_true": "거짓"}', legal)

    def test_parse_peek_action(self):
        legal_can_peek = LegalActions(respond=LegalRespond(can_declare=True, can_peek=True))
        act = parse_action('{"action": "peek"}', legal_can_peek)
        self.assertEqual(act["type"], "peek")

        # can_peek이 False인 경우 -> ParseError
        legal_cannot_peek = LegalActions(respond=LegalRespond(can_declare=True, can_peek=False))
        with self.assertRaises(ParseError):
            parse_action('{"action": "peek"}', legal_cannot_peek)

    def test_parse_pass_action(self):
        # 확인 후 상태 (pass만 가능)
        legal_pass = LegalActions(pass_card=LegalPass(targets=[2], claims=["WANNACRY"]))

        act = parse_action('{"action": "pass", "target": 2, "claim": "WANNACRY", "preset_id": "TAUNT"}', legal_pass, seat_names=["A", "B", "C"])
        self.assertEqual(act["type"], "pass")
        self.assertEqual(act["target"], 2)
        self.assertEqual(act["claim"], "WANNACRY")
        self.assertEqual(act["talk_text"], "C님, 감당되시겠어요?")

        # 확인 후 상태에서 declare 시도 -> ParseError
        with self.assertRaises(ParseError):
            parse_action('{"action": "declare", "says_true": true}', legal_pass)

        # 확인 전 상태(respond만 가능)에서 pass 시도 -> ParseError
        legal_respond = LegalActions(respond=LegalRespond(can_declare=True, can_peek=True))
        with self.assertRaises(ParseError):
            parse_action('{"action": "pass", "target": 2, "claim": "WANNACRY"}', legal_respond)

    def test_parse_exploit_action(self):
        legal = LegalActions(exploits=[LegalExploit(kind="FORCE_QUIT", targets=[1, 2])])
        act = parse_action('{"action": "use_exploit", "target": 1}', legal)
        self.assertEqual(act["type"], "use_exploit")
        self.assertEqual(act["target"], 1)

    def test_parse_choose_exploit_action(self):
        legal = LegalActions(choose_exploit=[101, 102])
        act = parse_action('{"action": "choose_exploit", "keep_id": 101}', legal)
        self.assertEqual(act["type"], "choose_exploit")
        self.assertEqual(act["keep_id"], 101)

        # 목록에 없는 keep_id -> ParseError
        with self.assertRaises(ParseError):
            parse_action('{"action": "choose_exploit", "keep_id": 999}', legal)

    def test_invalid_preset_id_is_ignored(self):
        legal = LegalActions(play=LegalPlay(card_ids=[1], targets=[2], claims=["MEMZ"]))
        # preset_id가 잘못되었지만 본 행동은 정상인 경우 -> 행동은 정상 리턴, preset_id는 제외
        act = parse_action('{"action": "play", "card_id": 1, "target": 2, "claim": "MEMZ", "preset_id": "BAD_EMOTE"}', legal)
        self.assertEqual(act["type"], "play")
        self.assertNotIn("preset_id", act)
        self.assertNotIn("talk_text", act)


if __name__ == "__main__":
    unittest.main()
