# 001. 로비에 AI 좌석·관전자 연결 지점 추가

| 항목 | 내용 |
|---|---|
| 요청 | semplicevita |
| 담당 | KRaleph0 |
| 상태 | 요청 |
| 급한 정도 | 높음 — AI 기능 2단계(로비 연동)가 이 작업에 막혀 있습니다 |
| 관련 문서 | `docs/AI_FEATURE_SPEC.md`, `docs/AI_IMPLEMENTATION_PLAN.md` 2단계 |

## 배경

지난번에 이야기한 AI 참가자 기능(빈자리에 Gemini·Claude·GPT를 넣는 기능)과 관전자 모드를 진행하고 있습니다.
AI·관전 관련 판단은 전부 새 모듈(`server/virus_poker/ai/`)에서 하고, `lobby.py`와 `app.py`에는 "연결 지점(hook)" 몇 군데만 추가하는 방식으로 설계했습니다.
hook을 넘기지 않으면 지금과 완전히 같은 동작이 되도록 해서, 기존 테스트는 손대지 않아도 통과하는 것을 기준으로 잡았습니다.

AI 모듈 자체(카탈로그, 프롬프트, 암호화, 호출 관리 등)는 기존 파일을 건드리지 않고 먼저 만들고 있습니다. 로비와 연결하는 단계부터 아래 수정이 필요합니다.

## 요청 사항

### A. `lobby.py` 연결 지점

| # | 위치 | 내용 |
|---|---|---|
| 1 | `Lobby.__init__` | `hooks` 인자 추가 (기본값 `None` → 아무것도 안 하는 `NullHooks`). hook이 주는 메시지 핸들러(`probe_ai_model`, `talk` 포함)를 `_handlers`에 등록 |
| 2 | `Room`, `_state_msg` | `Room`에 `action_seq: int = 0` 필드 추가 (`_start_game` 및 `_act`에서 행동이 적용될 때마다 1씩 단조 증가). `_state_msg`에 `"seq": room.action_seq` 포함 (늦게 온 AI 응답 폐기 및 중복 `game_state` 구분 용도) |
| 3 | `_start_game` | 좌석 = 관전자가 아닌 멤버 + hook이 주는 AI 좌석(`ai:<id>` 형태의 가상 id). 최소 인원 검사는 둘을 합친 수로, 연결 끊김 검사(`self.sessions[m].connected`)는 사람 멤버만 수행하고, `room.seat_names`는 사람은 `self.sessions[m].nickname`, AI 좌석은 hook에서 배정한 AI 닉네임을 사용 (`ai:` 좌석 `KeyError` 방지) |
| 4 | `_ai_wait` | AI 좌석이면 `self.sessions` 조회를 건너뛰고 hook이 정한 사유·대기 시간 사용 (예: `AI_TIMEOUT`, 75초) |
| 5 | `_auto_play` | AI 좌석을 규칙 봇이 대신 둘 때 알림 이벤트를 hook에서 받기 (`AI_FALLBACK`) |
| 6 | `_receivers` | `self.sessions`에 있는 멤버 외에 AI 좌석(`ai:` 주소)도 받는 대상에 포함 — AI가 같은 좌석의 사람과 똑같은 메시지만 받게 하려는 목적 |
| 7 | `_broadcast`, `_states` | 끝에 hook이 만든 관전자용 메시지 추가 |
| 8 | `_seat` | AI 좌석이면 `connected: true`, `bot: false`, 추가 필드 `ai` (hook이 채움) |
| 9 | `_room_update` | hook이 주는 추가 필드 합치기 (`ai_seats`, `members[].role`, `reveal_to_spectators`) |
| 10 | `_join_room`, `_list_rooms`, `_apply_options` | 정원 계산을 "사람 플레이어 + AI 좌석"으로 (관전자 제외) |
| 11 | `_leave` | `if s.id in room.seats:` 일 때만 대리 진행 자리(`room.bots.add`)로 전환 (관전자 중도 퇴장 시 `ValueError` 방지). hook에 이탈 알림 (남은 사람이 없어 방이 닫히면 진행 중인 AI 태스크도 함께 취소) |
| 12 | `_game_message` | `room.seats.index(s.id)` 호출 전에 `if s.id not in room.seats:`를 먼저 검사하여 관전자가 게임 행동을 보내면 `ValueError` 대신 `ProtocolError("관전자는 행동할 수 없습니다")` 반환 |
| 13 | `_finish` | hook에 판 종료 알림. `last_result`에 `ai` 여부 및 `ai_stats`(요약 통계) 추가 |
| 14 | `_expire` | hook에 세션 종료 알림 (세션에 귀속된 지갑 키·메모리 정보를 지우는 용도) |
| 15 | 새 공개 메서드 | `submit_ai_action(ai_sid, seq, msg, notice)` — 진행 중 게임 여부·`action_seq == seq`·현재 차례 좌석을 확인한 뒤 `_act`로 적용 |

### B. `app.py`

- AI 기능이 켜진 경우(패키지 설치 + 환경 변수 있음)에만 hook과 AI 실행기를 만들어 `Lobby`에 넘기기
- `dispatch`에서 받는 주소가 `ai:`로 시작하면 WebSocket 대신 AI 실행기(`AiRunner.feed`)로 넘기기 (`AiRunner`는 비동기 태스크 분리, `action_seq` 일치 검증, 중복 `seq` 무시, 구버전 태스크 취소로 동시성 안전성 보장)

### C. 문서

- `PROTOCOL.md`: AI·관전 메시지 추가분(`docs/AI_FEATURE_SPEC.md` 9장)을 어떤 버전으로, 누가 반영할지 정하고 싶습니다.
- 확정 결정사항 문서에 "AI 참가자·관전자" 항목을 넣을지 의견 부탁드립니다.

## 진행 방법 제안

둘 중 편한 쪽으로 정해 주세요.

1. 제가 위 내용으로 PR을 올리고 리뷰를 받는 방식 (기존 테스트 통과 확인 후 올리겠습니다)
2. 직접 반영해 주시는 방식 (구조를 제일 잘 아시니 이름이나 위치는 편하게 바꾸셔도 됩니다. 바뀐 이름만 알려 주시면 맞추겠습니다)

로비 쪽을 계속 수정하고 계실 테니, 충돌이 덜 나는 시점을 알려 주시면 그에 맞추겠습니다.

## 함께 여쭤볼 것

- 클라이언트 WebSocket 연결과 로비·대기실 화면은 언제쯤 생길 예정인지 대략적인 일정이 궁금합니다. AI 추가 버튼과 관전 화면을 그 위에 붙여야 해서, 일정에 맞춰 서버 쪽을 먼저 끝내 두려고 합니다.
- 계정·DB를 만드실 때, 세션에서 계정 id를 얻는 방법과 AI 인증 정보 테이블을 둘 위치를 같이 정했으면 합니다. 그 전까지는 AI 키를 암호화된 파일로 따로 보관하고, 나중에 DB로 옮기기 쉽게 만들어 두겠습니다.
