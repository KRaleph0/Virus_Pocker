# 002. 저장소 공개 전 커밋 작성자 정보 확인

| 항목 | 내용 |
|---|---|
| 요청 | semplicevita |
| 담당 | KRaleph0 |
| 상태 | 요청 |
| 급한 정도 | 저장소를 공개로 바꾸기 전까지 |
| 관련 문서 | `AGENTS.md` 1장 (실명·개인정보 규칙) |

## 배경

저장소를 GitHub 공개 저장소로 운영할 예정이라, 팀 규칙으로 실명을 쓰지 않고 GitHub 닉네임만 쓰기로 했습니다 (`AGENTS.md` 1장).
커밋 작성자 이메일도 공개되기 때문에 GitHub noreply 주소를 쓰기로 했습니다.

## 요청 사항

1. 지금까지의 커밋 작성자 이메일이 개인 메일 주소로 되어 있습니다. 공개 전에 그대로 둘지 정리할지 정해 주세요.
   - 정리하려면 히스토리를 다시 써야 해서(`git filter-repo` 등) 모두가 다시 clone해야 합니다. 공개 전에 하는 것이 제일 부담이 적습니다.
   - 그대로 두는 경우에도 앞으로의 커밋은 noreply 주소로 부탁드립니다.
2. 앞으로의 커밋 설정 (각자)
   - GitHub → Settings → Emails에서 "Keep my email addresses private" 켜기, 표시되는 `숫자+닉네임@users.noreply.github.com` 주소 확인
   - 같은 화면의 "Block command line pushes that expose my email" 켜기
   - 저장소에서 `git config user.name "<GitHub 닉네임>"`, `git config user.email "<noreply 주소>"`
