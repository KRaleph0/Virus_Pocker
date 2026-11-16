# 015. AI 관전 화면 방화벽 남은 턴 표시 (수정 확인 요청)

| 항목 | 내용 |
|---|---|
| 요청 | KRaleph0 |
| 담당 | semplicevita (확인) |
| 상태 | 요청 (브랜치 `ai-spectator-firewall-turns`, main 병합 전 확인) |
| 기준 | 방화벽 아이콘·남은 턴 표시 14bad9a |

## 배경

인게임 방화벽 표시를 "방화벽" 글자 대신 방패 아이콘 + 남은 턴 숫자로 바꿨다 (14bad9a).
게임 상태 `players[].firewall_turns`(앞으로 지켜 주는 턴 수, 설치한 턴에는 전체 턴 수, 없으면 0)를 추가했고,
AI 관전 화면은 이 값을 받지 않아 아이콘만 나오고 숫자가 빠진다.

## 변경 범위 (semplicevita 담당 파일)

- `server/virus_poker/ai/spectate.py`: 관전 뷰 `players[]`에 `firewall_turns` 추가 (`Game.firewall_turns_left` 사용).
- `server/tests/test_ai_spectator_shared.py`: 관전 뷰의 `firewall_turns` 공개 여부 테스트 추가.
- `client/.../ai/model/SpectatorStateView.java`: `PlayerSpectatorView.firewallTurns` 추가, `firewall_turns` 파싱 (없으면 -1).
  기존 생성자는 그대로 두고 7개 인자 생성자를 더했다.
- `client/.../ai/spectator/SpectatorSnapshot.java`: 관전 시점 `GameView.PlayerView`에 남은 턴 전달.

방화벽 정보는 원래 공개 정보(`firewall`)라 공개 범위는 바뀌지 않는다. 관전 표시 방식은 인게임과 같은 `FirewallBadge`를 그대로 쓴다.

## 확인 항목

- 일반 관전·전체 공개 관전 모두 방패 아이콘 옆에 남은 턴이 나오는지.
- 남은 턴을 보내지 않는 이전 서버와 붙어도 아이콘만 나오고 오류가 없는지.
