# AI 도감 및 페르소나 안내 화면 추가 (4-8a)

- 담당: semplicevita
- 상태: 구현 완료 (검토 대기)
- 선행: 요청 008 계정 AI 지갑 구현

## 범위

AI 모델 도감 및 4종 플레이스타일 페르소나 안내 화면(`AiCodexActivity`)을 추가하고, 메인 화면 설정 메뉴에서 진입할 수 있도록 최소 연결을 구성한다.
또한 AI 지갑 설정 화면(`AiSettingsActivity`) 및 도감 화면에 전체화면 몰입 모드(`WindowInsetsControllerCompat.hide(systemBars())` 및 디스플레이 컷아웃 보호)를 일관되게 적용하여 시스템 상단바 노출을 방지한다.

### 공통 파일 변경 범위
1. `client/app/src/main/AndroidManifest.xml`:
   - `com.viruspoker.ai.codex.AiCodexActivity` 등록 (`exported=false`, `sensorLandscape`).
2. `client/app/src/main/java/com/viruspoker/menu/MainActivity.java`:
   - `showSettings()` 설정 팝업에 "도감" 진입 선택지 추가.
3. `client/app/src/main/java/com/viruspoker/ai/settings/AiSettingsActivity.java`:
   - 몰입형 전체화면 및 `displayCutout` 패딩 적용 (시스템 상단바 숨김).

게임 규칙, 서버 로비/방 관리, 계정 저장소, 인게임 테이블 및 상단 프로필/방 목록 등은 변경하지 않는다.

## 완료 조건

1. Android Manifest에 `AiCodexActivity`가 안전한 비공개 Activity로 등록된다.
2. 메인 화면의 설정 팝업에서 "도감" 터치 시 도감 화면으로 정상 이동한다.
3. 서버의 모델 카탈로그와 현재 등록된 인증 정보를 바탕으로 모델별 사용 가능/로그인 필요/키 등록 필요 상태가 정확히 계산되어 표시된다.
4. 4종 페르소나(정석파, 승부사, 탐정, 교란꾼)의 성향 설명과 대표 대사 예시가 도감에 노출된다.
5. 비밀 값(API 키 등)은 화면에 노출되지 않으며, 기존 테스트 및 빌드가 정상 통과한다.
6. 카탈로그 및 지갑 오류 수신 시 재시도 경로(R1)를 제공하고, 상세창 열림 중 상태 변경 시 최신 상태를 실시간 반영(R2)한다.
7. 헤더 및 상세창 버튼의 터치 높이 48dp 이상을 확보(R3)한다.
