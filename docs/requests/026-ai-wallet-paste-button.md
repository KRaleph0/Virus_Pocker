# 작업 요청서 026: AI 지갑 [붙여넣기] 버튼 추가 · 가로 화면 키보드 가림 수정 (수정 완료 알림)

| 항목 | 내용 |
|---|---|
| 번호 | 026 |
| 제목 | AI 지갑 [붙여넣기] 버튼 추가 · 가로 화면 키보드 가림 수정 |
| 요청 | KRaleph0 |
| 담당 | KRaleph0 (수정), semplicevita (확인) |
| 상태 | 완료 (semplicevita 확인 대기) |

---

## 1. 배경

내 AI 지갑의 "빠른 AI 키 등록"에서 키를 넣으려면 입력칸을 길게 눌러 시스템 붙여넣기 메뉴를 써야 했다. API 키는 보통 다른 앱에서 복사해 오므로 한 번에 붙여넣는 버튼이 있으면 편하다.

또 가로 화면에서 입력칸을 누르면 키보드가 화면 전체를 덮는 전체 화면 입력 모드로 떠서, 지금 무엇을 입력하는지 화면이 보이지 않았다. AI 지갑은 키보드가 아래에만 떠도 화면이 줄어들지 않아 키 입력칸이 키보드 뒤로 숨었다.

## 2. 변경 내용

### `client/app/src/main/java/com/viruspoker/ai/settings/AiSettingsActivity.java`
- 키 입력칸과 [JSON 파일] 버튼 사이에 [붙여넣기] 버튼(청록)을 추가했다.
- `pasteSecretFromClipboard()`: 클립보드 첫 항목을 글자로 바꾸고 앞뒤 공백을 지운 뒤 키 입력칸에 넣는다. 이후 처리는 기존 입력칸 감시자(`controller.onSecretInputChanged`)가 하므로 공급자·추천 모델 자동 감지가 그대로 이어진다.
- 클립보드가 비어 있거나 공백뿐이면 다른 확인 창과 같은 `AlertDialog` 팝업으로 알린다("붙여넣을 키가 없습니다").
- 키 값은 화면에 보이지 않는 기존 비밀번호 형식 입력칸에만 들어가며, 로그나 다른 곳에 남기지 않는다.
- `noFullscreenKeyboard(EditText)`: 이 화면과 확인 창의 입력칸 6개에 `IME_FLAG_NO_EXTRACT_UI | IME_FLAG_NO_FULLSCREEN`을 붙여, 키보드가 화면 전체를 덮지 않고 아래쪽에만 뜨게 했다.
- 창 인셋 처리(`applyFullscreen`)에서 키보드(ime) 높이만큼 아래 여백을 줘 화면이 줄어들게 했다. 전체 화면(시스템 바 숨김)에서는 `adjustResize`만으로는 줄어들지 않았다.

### `res/layout/activity_title.xml` · `activity_online.xml` · `activity_profile.xml`
- 닉네임·방 코드 입력칸의 `imeOptions`에 `flagNoExtractUi|flagNoFullscreen`을 더했다 (KRaleph0 담당 화면).

## 3. 확인 결과
- 에뮬레이터에서 가짜 키(`sk-proj-FAKE…`)를 복사한 뒤 [붙여넣기]를 누르면 입력칸에 들어가고 "자동 감지: OpenAI"가 표시된다.
- 공백만 복사한 상태에서 누르면 안내 팝업이 뜬다.
- 온라인 방 코드 입력칸과 AI 지갑 키 입력칸에서 키보드가 아래쪽에만 뜬다 (`mIsFullscreen=false`). AI 지갑 키 입력칸과 [붙여넣기]·[JSON 파일] 버튼은 키보드 위로 올라와 보인다.

## 4. semplicevita 확인 부탁
- 버튼 위치·색과 키보드가 떴을 때의 화면 배치가 AI 지갑 화면 의도와 다르면 알려 주세요.
