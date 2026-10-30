# 구글 로그인 설정 가이드

계정(구글 로그인)을 켜려면 Google Cloud에서 OAuth 클라이언트 ID를 발급받아 **앱**과 **서버**에 같은 "웹 클라이언트 ID"를 넣어야 합니다.
클라이언트 ID는 비밀 값은 아니지만 사람·환경마다 다르므로 저장소에 넣지 않고 각자 설정 파일(git 제외)에 둡니다.
게스트 플레이는 이 설정 없이도 됩니다.

동작 원리: 앱이 Credential Manager로 구글 ID 토큰을 받는다 → 서버가 구글 공개키로 검증하고 `aud`가 우리 웹 클라이언트 ID인지 확인 → 사용자 고유 번호(`sub`)로 계정을 찾는다. 이메일·이름은 쓰지 않는다. 자세한 메시지는 `server/PROTOCOL.md` 7장.

## 1. Google Cloud 프로젝트 (한 번만, 프로젝트 관리자)

1. [Google Cloud 콘솔](https://console.cloud.google.com/)에서 새 프로젝트를 만든다 (예: `virus-poker`).
2. **Google 인증 플랫폼 → 브랜딩(OAuth 동의 화면)**
   - 앱 이름: `바이러스 포커`, 사용자 지원 이메일: 관리자 본인 주소 (저장소에는 적지 않는다)
   - 대상: **외부**, 게시 상태: **테스트** — 테스트 사용자에 팀원 구글 계정을 추가한다 (테스트 상태에서는 등록된 계정만 로그인 가능)
   - 추가 범위(scope)는 필요 없다 (기본 `openid`만 사용)
3. **클라이언트 → 클라이언트 만들기 → 웹 애플리케이션**
   - 이름: `virus-poker-server`. 리디렉션 URI는 비워 둔다.
   - 만들어진 **클라이언트 ID** (`…apps.googleusercontent.com`)가 앱과 서버에 넣을 값이다.
4. **클라이언트 → 클라이언트 만들기 → Android** (빌드하는 사람·서명키마다 1개)
   - 패키지 이름: **`com.viruspoker`** (운영 서버에 붙는 일반 빌드). `.local`은 빌드할 때 `vpServerUrl`로 로컬 서버를 지정한 빌드에만 붙으므로,
     그 빌드에서도 로그인하려면 같은 SHA-1로 `com.viruspoker.local` 클라이언트를 **따로 1개 더** 만든다. 둘을 섞어 넣으면 로그인이 실패한다.
   - SHA-1 인증서 지문: 아래 명령으로 확인한 **디버그 키** 지문
     ```bash
     keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android
     ```
     Windows에서는 `keytool`이 PATH에 없고 `~`도 바뀌지 않으므로 Android Studio에 들어 있는 keytool을 전체 경로로 쓴다
     (`-J-Duser.language=en`은 출력을 영어로 — "SHA1:" 줄을 찾기 쉽게):
     ```powershell
     # PowerShell (따옴표로 감싼 실행 파일 앞에 & 필요)
     & "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" -J-Duser.language=en -list -v -keystore "$env:USERPROFILE\.android\debug.keystore" -alias androiddebugkey -storepass android -keypass android
     ```
     ```bash
     # Git Bash
     "C:/Program Files/Android/Android Studio/jbr/bin/keytool.exe" -J-Duser.language=en -list -v -keystore "$USERPROFILE/.android/debug.keystore" -alias androiddebugkey -storepass android -keypass android
     ```
   - Android 클라이언트 ID 값은 코드에 넣지 않는다. 등록만 해 두면 구글이 앱 서명으로 확인한다.

## 2. 앱 설정 (각자)

`client/local.properties` (git 제외)에 한 줄 추가 후 다시 빌드:

```properties
google.webClientId=123456789012-abcdefg.apps.googleusercontent.com
```

비어 있으면 타이틀 화면의 [Google 계정으로 로그인]이 "아직 설정되지 않았습니다"라고만 안내한다.

(선택) 버튼의 픽셀 G 로고는 ReffPixels 앱 아이콘 팩(비상업 개인용·재배포 금지라 저장소에 없음)에서 빌드할 때 복사한다.
팩이 있으면 `appicons.dir=C:/…/Pixelart_App_Icons_v5_by_ReffPixels`를 같은 파일에 넣는다. 없으면 벡터 G 로고가 대신 쓰인다 (`client/appicon-assets.txt`).
에뮬레이터는 **Play 스토어 포함 이미지**를 쓰고, 설정 → 계정에서 테스트 사용자로 등록한 구글 계정을 추가해 둔다.

## 3. 서버 설정 (홈서버)

서버 폴더의 `.env` (git 제외, `.env.example` 참고)에 같은 웹 클라이언트 ID를 넣고 재시작:

```bash
echo 'VP_GOOGLE_CLIENT_ID=123456789012-abcdefg.apps.googleusercontent.com' >> /home/aleph/projects/Virus_Pocker/.env
sudo cp /home/aleph/projects/Virus_Pocker/deploy/virus-poker.service /etc/systemd/system/ && sudo systemctl daemon-reload
sudo systemctl restart virus-poker
```

- 서비스 파일이 `.env`를 읽도록 바뀌었으므로(`EnvironmentFile`) **처음 한 번은 서비스 파일을 다시 복사**해야 한다.
- 계정 DB는 `data/accounts.db` (git 제외). 백업하려면 이 파일을 복사한다.
- 의존성: `cryptography`, `httpx` (requirements.txt에 추가됨) — `pip install -r requirements.txt`

## 문제 해결

| 증상 | 원인 |
|---|---|
| 앱: 계정을 골라도 다음으로 안 넘어감 / "로그인이 완료되지 않았습니다" | Android 클라이언트의 패키지 이름·SHA-1이 지금 빌드와 다름 (logcat에 `UNREGISTERED_ON_API_CONSOLE`). 특히 패키지 이름이 `com.viruspoker.local`이 아닌 `com.viruspoker`인지 확인 |
| 앱: "구글 로그인에 실패했습니다" | 테스트 사용자로 등록되지 않은 계정 등 |
| 앱: "이 기기에 로그인된 구글 계정이 없습니다" | 기기(에뮬레이터)에 구글 계정 추가 필요 |
| 서버 오류: "이 앱용 구글 로그인이 아닙니다" | 앱의 `google.webClientId`와 서버의 `VP_GOOGLE_CLIENT_ID`가 다름 |
| 서버 오류: "이 서버는 구글 로그인을 쓰지 않습니다" | 서버에 `VP_GOOGLE_CLIENT_ID`가 없음 (`.env`·서비스 파일 확인) |
