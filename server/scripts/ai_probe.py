r"""실제 공급자 API 키 / 서비스 계정으로 모델 탐색·단건 검증·게임 턴 추론을 점검하는 수동 CLI 스크립트.

사용 예시 (server 폴더에서 실행):
1) Google AI Studio (Gemini 무료/유료 키) - 모델 목록 조회 + 기본 게임 턴 1회 테스트:
   .\.venv\Scripts\python.exe scripts/ai_probe.py --provider gemini --key "AIza..." --mode turn

2) Google AI Studio - 특정 모델 3단계(low/medium/high) 전체 추론 검증 및 verified_at 갱신:
   .\.venv\Scripts\python.exe scripts/ai_probe.py --provider gemini --key "AIza..." --model gemini-3.8-flash --levels low,medium,high --update-verified

3) Vertex AI (서비스 계정 JSON 파일) - 단건 모델 Probe 및 1턴 추론 테스트:
   .\.venv\Scripts\python.exe scripts/ai_probe.py --provider vertex --sa-file "C:\\path\\to\\sa.json" --location global --model gemini-3.8-flash --mode turn

주의:
- 입력한 API 키나 서비스 계정 JSON은 디스크에 저장되지 않으며 콘솔 출력에서도 마스킹됩니다.
"""
from __future__ import annotations

import argparse
import asyncio
from datetime import date
import getpass
import json
import os
from pathlib import Path
import random
import sys
import time
from typing import Any

# server 루트를 sys.path에 추가
SERVER_DIR = Path(__file__).resolve().parents[1]
if str(SERVER_DIR) not in sys.path:
    sys.path.insert(0, str(SERVER_DIR))

from virus_poker.ai.catalog import ModelCatalog, ModelSpec, load_catalog
from virus_poker.ai.credentials import mask_hint
from virus_poker.ai.errors import AiError
from virus_poker.ai.legal import legal_actions
from virus_poker.ai.levels import ReasoningLevel
from virus_poker.ai.parse import parse_action
from virus_poker.ai.prompt import EMOTE_PRESETS, build_prompt
from virus_poker.ai.providers.base import ProviderRequest
from virus_poker.ai.providers.discovery import ProviderRegistry
from virus_poker.game import Game, Rules

ENV_KEY_BY_PROVIDER = {
    "gemini": "GEMINI_API_KEY",
    "openai": "OPENAI_API_KEY",
    "anthropic": "ANTHROPIC_API_KEY",
    "vertex": "GOOGLE_APPLICATION_CREDENTIALS",
}

DEFAULT_MODEL_BY_PROVIDER = {
    "gemini": "gemini-3.8-flash",
    "vertex": "gemini-3.8-flash",
    "openai": "gpt-6.1-sol",
    "anthropic": "claude-sonnet-5-5",
}


def load_dotenv_file(dotenv_path: Path | None = None, override: bool = False) -> dict[str, str]:
    """외부 패키지 없이 .env 파일을 읽어 os.environ에 안전하게 로드한다."""
    candidates = (
        [dotenv_path]
        if dotenv_path is not None
        else [SERVER_DIR / ".env", SERVER_DIR.parent / ".env"]
    )
    loaded: dict[str, str] = {}
    for path in candidates:
        if path is None or not path.is_file():
            continue
        for raw_line in path.read_text(encoding="utf-8").splitlines():
            line = raw_line.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            if line.startswith("export "):
                line = line[len("export ") :].strip()
            key, val = line.split("=", 1)
            key = key.strip()
            val = val.strip()
            if len(val) >= 2 and val[0] == val[-1] and val[0] in ("'", '"'):
                val = val[1:-1].strip()
            if not key or not val:
                continue
            loaded[key] = val
            if override or not os.environ.get(key):
                os.environ[key] = val
    return loaded


def resolve_secret(
    provider: str,
    key_arg: str | None = None,
    sa_file_arg: str | None = None,
    interactive: bool = True,
    dotenv_path: Path | None = None,
) -> str:
    """CLI 인자, .env 파일, 환경 변수 또는 대화형 입력으로부터 비밀 값을 로드한다."""
    load_dotenv_file(dotenv_path=dotenv_path)
    prov = provider.strip().lower()
    if sa_file_arg:
        path = Path(sa_file_arg).expanduser().resolve()
        if not path.is_file():
            raise FileNotFoundError(f"서비스 계정 JSON 파일을 찾을 수 없습니다: {path}")
        return path.read_text(encoding="utf-8")

    if key_arg and key_arg.strip():
        candidate = key_arg.strip()
        # 혹시 --key에 JSON 파일 경로를 넣은 경우도 지원
        if prov == "vertex" and not candidate.startswith("{") and Path(candidate).is_file():
            return Path(candidate).read_text(encoding="utf-8")
        return candidate

    env_name = ENV_KEY_BY_PROVIDER.get(prov, "")
    env_val = os.environ.get(env_name, "").strip() if env_name else ""
    if env_val:
        if prov == "vertex" and not env_val.startswith("{") and Path(env_val).is_file():
            return Path(env_val).read_text(encoding="utf-8")
        return env_val

    if not interactive:
        raise ValueError(
            f"{prov} 인증 비밀 값이 제공되지 않았습니다. server/.env의 {env_name}= 항목에 키를 입력해 주세요."
        )

    if prov == "vertex":
        raw_input = input("Vertex AI 서비스 계정 JSON 파일 경로를 입력하세요: ").strip().strip('"')
        path = Path(raw_input).expanduser().resolve()
        return path.read_text(encoding="utf-8")

    return getpass.getpass(f"{prov.upper()} API 키를 입력하세요 (화면에 표시되지 않음): ").strip()


def build_sample_turn_context(exploits_enabled: bool = False) -> tuple[dict[str, Any], Any, str, str]:
    """실제 바이러스 포커 3인 게임 초기 상태를 생성하고 현재 차례 좌석의 프롬프트를 조립한다."""
    rng = random.Random(42)
    game = Game(
        num_players=3,
        rules=Rules(exploits_enabled=exploits_enabled),
        rng=rng,
    )
    seat = int(game.view(0)["active"])
    view = game.view(seat)
    legal = legal_actions(view)
    seat_names = ["나(테스트AI)", "알파", "베타"]
    history = ["게임이 시작되었습니다 (3인전)."]
    built = build_prompt(view, history, seat_names)
    return view, legal, built.system, built.user


def update_catalog_verified_at(
    model_key: str,
    verified_date: str | None = None,
    catalog_path: Path | None = None,
) -> bool:
    """정적 models.json에서 해당 model_key 항목의 verified_at 날짜를 갱신한다."""
    target_path = catalog_path if catalog_path is not None else (SERVER_DIR / "virus_poker" / "ai" / "models.json")
    raw_items = json.loads(target_path.read_text(encoding="utf-8"))
    today_str = verified_date or date.today().isoformat()
    updated = False
    for item in raw_items:
        if isinstance(item, dict) and item.get("key") == model_key:
            item["verified_at"] = today_str
            updated = True
    if updated:
        target_path.write_text(
            json.dumps(raw_items, ensure_ascii=False, indent=2) + "\n",
            encoding="utf-8",
        )
    return updated


async def run_probe_workflow(
    registry: ProviderRegistry,
    provider: str,
    secret: str,
    model_id_or_key: str | None = None,
    location: str = "global",
    mode: str = "turn",
    levels: list[ReasoningLevel] | None = None,
    delay_s: float = 1.0,
    update_verified: bool = False,
) -> dict[str, Any]:
    """지정된 모드(list / probe / turn / all)에 따라 공급자 연동 점검을 수행하고 결과 요약을 반환한다."""
    prov = provider.strip().lower()
    meta = {"location": location} if prov == "vertex" else {}
    summary: dict[str, Any] = {
        "provider": prov,
        "location": location if prov == "vertex" else None,
        "discovered_keys": [],
        "probed_model": None,
        "turn_results": [],
        "verified_updated": False,
    }

    env_model = os.environ.get("AI_PROBE_MODEL", "").strip()
    target_model = (
        model_id_or_key
        or env_model
        or DEFAULT_MODEL_BY_PROVIDER.get(prov, "gemini-3.8-flash")
    ).strip()
    full_key = target_model if "/" in target_model else f"{prov}/{target_model}"

    # 1. 모델 탐색 (list 또는 all)
    if mode in ("list", "all"):
        specs = await registry.discover_models(prov, secret=secret, meta=meta)
        summary["discovered_keys"] = [s.key for s in specs]
        print(f"\n[1] {prov.upper()} 사용 가능 모델 탐색 완료 (총 {len(specs)}개):")
        for s in specs:
            tag = "동적 감지" if s.is_dynamic else "정적 추천"
            r_tag = "추론 3단계" if s.supports_reasoning else "기본(추론 미지원)"
            print(f"  - {s.key:<36} | {s.label:<26} | [{tag}, {r_tag}]")

    # 2. 단건 모델 검증 (probe 또는 all)
    spec: ModelSpec | None = registry.catalog.get(full_key)
    if spec is None:
        spec = next((m for m in registry.catalog.all()
                     if m.endpoint == prov and m.model_id == target_model), None)
    if mode in ("probe", "all") or spec is None:
        print(f"\n[2] 단건 모델 직접 검증(Probe) 실행 중: {full_key} ...")
        t0 = time.perf_counter()
        spec = await registry.probe_and_register_model(
            provider=prov,
            model_id=target_model,
            secret=secret,
            meta=meta,
        )
        elapsed_ms = int((time.perf_counter() - t0) * 1000)
        summary["probed_model"] = {
            "key": spec.key,
            "label": spec.label,
            "supports_reasoning": spec.supports_reasoning,
            "latency_ms": elapsed_ms,
        }
        print(
            f"  -> 검증 성공! key={spec.key}, label={spec.label!r}, "
            f"supports_reasoning={spec.supports_reasoning} ({elapsed_ms}ms)"
        )

    # 3. 실제 바이러스 포커 게임 턴 추론 점검 (turn 또는 all)
    if mode in ("turn", "all"):
        assert spec is not None
        test_levels = levels if levels else [ReasoningLevel.MEDIUM]
        _, legal, sys_prompt, user_prompt = build_sample_turn_context()
        adapter = registry.provider_for(spec.key)

        print(f"\n[3] 실제 바이러스 포커 턴 의사결정 테스트 (모델: {spec.key}):")
        all_passed = True
        for idx, lv in enumerate(test_levels):
            if idx > 0 and delay_s > 0:
                await asyncio.sleep(delay_s)

            req = ProviderRequest(
                model=spec,
                reasoning=lv if spec.supports_reasoning else "none",
                system=sys_prompt,
                user=user_prompt,
                timeout_s=float(spec.timeout_s.get(lv.value, 45)),
            )
            t0 = time.perf_counter()
            try:
                res = await adapter.complete(req, secret=secret, meta=meta)
            except AiError as err:
                if err.is_reasoning_param_error:
                    print(f"  [!] {lv.value}: 추론 파라미터 400 감지 -> 일반 호출로 자동 폴백 재시도...")
                    spec.supports_reasoning = False
                    fallback_req = ProviderRequest(
                        model=spec,
                        reasoning="none",
                        system=sys_prompt,
                        user=user_prompt,
                        timeout_s=45.0,
                    )
                    res = await adapter.complete(fallback_req, secret=secret, meta=meta)
                else:
                    all_passed = False
                    raise

            latency_ms = int((time.perf_counter() - t0) * 1000)
            parsed = parse_action(res.text, legal, seat_names=["나(테스트AI)", "알파", "베타"])
            preset_id = parsed.get("preset_id")
            emote_str = parsed.get("talk_text") or (EMOTE_PRESETS.get(preset_id, "") if preset_id else "")
            reason_str = parsed.get("reason")
            action_msg = {
                k: v
                for k, v in parsed.items()
                if k not in ("preset_id", "talk_text", "reason")
            }

            turn_entry = {
                "level": lv.value,
                "action": action_msg,
                "preset_id": preset_id,
                "emote_text": emote_str,
                "reason": reason_str,
                "input_tokens": res.input_tokens,
                "output_tokens": res.output_tokens,
                "latency_ms": latency_ms,
            }
            summary["turn_results"].append(turn_entry)
            print(
                f"  - 추론 [{lv.label}({lv.value})] ({latency_ms}ms | 입력 {res.input_tokens} tok, 출력 {res.output_tokens} tok):"
            )
            print(f"    행동: {json.dumps(action_msg, ensure_ascii=False)}")
            if preset_id:
                print(f"    대사: [{preset_id}] {emote_str}")
            if reason_str:
                print(f"    근거: {reason_str}")

        if update_verified and all_passed and len(test_levels) == 3:
            if update_catalog_verified_at(spec.key):
                summary["verified_updated"] = True
                print(f"\n[4] models.json 내 {spec.key}의 verified_at 날짜를 오늘로 갱신했습니다.")

    return summary


def parse_cli_args(argv: list[str] | None = None) -> argparse.Namespace:
    parser = argparse.ArgumentParser(
        description="바이러스 포커 AI 공급자 실제 키 연동 및 모델 검증 CLI 도구",
    )
    parser.add_argument(
        "--provider",
        choices=["gemini", "vertex", "openai", "anthropic"],
        default="gemini",
        help="점검할 공급자 종류 (기본값: gemini)",
    )
    parser.add_argument(
        "--key",
        default=None,
        help="API 키 문자열 (생략 시 환경 변수 또는 대화형 프롬프트 사용)",
    )
    parser.add_argument(
        "--sa-file",
        default=None,
        help="Vertex AI 서비스 계정 JSON 파일 경로",
    )
    parser.add_argument(
        "--location",
        default="global",
        help="Vertex AI 리전 (기본값: global, 예: us-central1, us-east5)",
    )
    parser.add_argument(
        "--model",
        default=None,
        help="점검할 모델 ID 또는 카탈로그 키 (예: gemini-3.8-flash, claude-opus-5-5)",
    )
    parser.add_argument(
        "--mode",
        choices=["list", "probe", "turn", "all"],
        default="turn",
        help="실행 모드: list(목록 조회), probe(단건 검증), turn(게임 1턴 추론), all(전체)",
    )
    parser.add_argument(
        "--levels",
        default="medium",
        help="turn 모드에서 시험할 추론 단계 (쉼표 구분: low,medium,high 또는 all, 기본값: medium)",
    )
    parser.add_argument(
        "--delay",
        type=float,
        default=2.0,
        help="다단계 호출 사이 대기 시간(초) — 무료 티어 분당 한도 보호용 (기본값: 2.0)",
    )
    parser.add_argument(
        "--update-verified",
        action="store_true",
        help="3단계 추론이 모두 성공하면 models.json의 verified_at 날짜를 갱신",
    )
    return parser.parse_args(argv)


def _parse_levels(levels_str: str) -> list[ReasoningLevel]:
    raw = levels_str.strip().lower()
    if raw == "all":
        return [ReasoningLevel.LOW, ReasoningLevel.MEDIUM, ReasoningLevel.HIGH]
    parts = [p.strip() for p in raw.split(",") if p.strip()]
    return [ReasoningLevel.from_str(p) for p in parts]


async def _async_main(argv: list[str] | None = None) -> int:
    args = parse_cli_args(argv)
    try:
        secret = resolve_secret(
            provider=args.provider,
            key_arg=args.key,
            sa_file_arg=args.sa_file,
            interactive=True,
        )
    except Exception as exc:
        print(f"[오류] 인증 정보를 준비하지 못했습니다: {exc}", file=sys.stderr)
        return 1

    print(
        f"=== 바이러스 포커 AI 연동 점검 시작 (provider={args.provider}, "
        f"credential={mask_hint(secret)}) ==="
    )
    registry = ProviderRegistry(catalog=load_catalog())
    levels = _parse_levels(args.levels)

    try:
        await run_probe_workflow(
            registry=registry,
            provider=args.provider,
            secret=secret,
            model_id_or_key=args.model,
            location=args.location,
            mode=args.mode,
            levels=levels,
            delay_s=args.delay,
            update_verified=args.update_verified,
        )
    except AiError as err:
        print(
            f"\n[AI 오류 발생] 종류={err.kind.value} | 메시지={err.user_message}",
            file=sys.stderr,
        )
        return 2
    except Exception as exc:
        print(f"\n[예외 발생] {type(exc).__name__}", file=sys.stderr)
        return 3

    print("\n=== 점검이 정상적으로 완료되었습니다! ===")
    return 0


def main() -> None:
    raise SystemExit(asyncio.run(_async_main()))


if __name__ == "__main__":
    main()
