# 003. `AiLobbyHooks._run_coro` 비동기 요청 버그 수정 (수정 완료 알림)

| 항목 | 내용 |
|---|---|
| 요청 | KRaleph0 |
| 담당 | semplicevita (파일 담당) — 수정은 KRaleph0가 먼저 반영 |
| 상태 | 완료 (semplicevita 확인) |
| 대상 | `server/virus_poker/ai/hooks.py` `_run_coro`, 테스트 `server/tests/test_hooks_run_coro.py` (신규) |

배포용 `server` 브랜치 갱신을 막고 있던 버그라 KRaleph0가 먼저 고쳤습니다. 내용을 확인하고, 다르게 고치고 싶으면 이 요청서에 적어 주세요.

## 증상

실제 네트워크 대기가 있는 요청(`add_credential`, `probe_ai_model`, `check_credential`)이 실패합니다.

| 실행 환경 | 결과 |
|---|---|
| 서버 (이벤트 루프 실행 중 + `async_dispatch`) | `error` 메시지: `coroutine is being awaited already` |
| 루프 밖 (동기 단위 테스트) | `RuntimeError: no running event loop` |

기존 테스트는 가짜 제공자가 대기 없이 바로 끝나서 드러나지 않았습니다.

## 원인

`_run_coro`가 코루틴을 `coro.send(None)`으로 직접 한 단계 진행했습니다. 첫 `await`에서 멈추면 그 코루틴이 기다리던 Future가 이벤트 루프에 등록되지 않은 채 버려집니다. 이후 다른 태스크에서 같은 코루틴을 `await`하면 위 오류가 납니다. 루프 밖에서는 `asyncio.sleep` 같은 대기가 루프 없이 실행되어 바로 실패합니다.

## 수정

- 코루틴을 직접 진행하던 부분을 없앴습니다. 루프 밖이면 `asyncio.run(coro)`로 끝까지 실행해 결과를 돌려줍니다 (기존 동기 테스트 동작 그대로).
- 서버 루프 안이면 항상 태스크로 실행합니다. 결과나 `error` 메시지(`request` 필드 포함)는 `async_dispatch`로 보냅니다.
  - 바로 끝나는 요청도 이제 이 경로로 보냅니다. 클라이언트가 받는 메시지는 같습니다.
- 띄운 태스크는 끝날 때까지 `self._bg_tasks`에 참조를 보관합니다 (asyncio 문서의 "참조 없는 태스크는 실행 중 GC될 수 있음" 주의사항).
- 회귀 테스트 `tests/test_hooks_run_coro.py` 5개를 추가했습니다. 서버 루프와 루프 밖 각각에서 대기 있음/없음/오류를 확인합니다. 전체 서버 테스트 188개 통과.

## 확인 — 2026-10-28

semplicevita: 수정 내용을 확인했다. 전체 서버 테스트 188개 및 Android 에뮬레이터에서 비동기 대기를 넣은 가짜 공급자의 인증 정보 등록·모델 목록 수신을 검증했다. 해당 수정은 유지하며 클라이언트는 서버의 비동기 응답을 기다려 상태를 갱신한다.
