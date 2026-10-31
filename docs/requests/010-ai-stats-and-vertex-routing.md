# AI 기기 전적 집계 및 Vertex AI 모델 라우팅 사양 (4-8b 및 4단계 모델 연결)

- 담당: semplicevita
- 상태: 기기 전적 및 라우팅 기반 구현·자동 테스트 완료, 신규 모델 연동 검증 대기
- 선행: 요청 008 계정 AI 지갑, 요청 009 AI 도감 화면

## 1. 개요 및 변경 범위

1. **기기 전용 AI 전적 집계 (4-8b)**:
   - 도감 하단에 "이 기기 AI 전적" 섹션을 추가하여 이 기기에서 확인한 AI 모델별 경기 지표(블러핑 성공률, 거짓말 간파율, 최다 지표 및 획득 칭호)를 제공한다.
   - 서버 계정 동기화 없이 로컬 SQLite(`vp_ai_stats.db`)를 사용하여 단일 기기 기록으로 유지한다.
   - 판 종료(`room.state == "WAITING"`) 시 브로드캐스트되는 공개 결과(`last_result`)를 정규화하여 `result_id` UNIQUE 키로 영구 중복 방지 저장한다.

2. **Vertex AI 신규 모델 연결 및 API 스타일 라우팅**:
   - `ModelSpec`에 명시적 `api_style` 필드를 도입하여, icon_key(표시용)와 무관하게 서버 내부에서 엔드포인트와 API 호출 방식을 분리한다.
   - Vertex AI의 OpenAI 호환 서버리스 엔드포인트(`/endpoints/openapi/chat/completions`) 호출 시 파트너 모델(Grok, DeepSeek 등)의 페이로드 및 `reasoning_content` 분리 파싱을 지원한다.

3. **공통 파일 및 설정 변경 범위**:
   - `client/app/src/main/res/xml/backup_rules.xml`, `data_extraction_rules.xml`:
     - 기기 전용 전적 데이터베이스(`vp_ai_stats.db` 및 관련 journal/wal/shm)를 Android 자동 백업 및 기기 간 복사 대상에서 제외.

## 2. 메인화면 담당자(KRaleph0) 진입점 계약

메인화면 UI 개편 시 AI 관련 화면으로 진입하는 공식 Activity 계약은 다음과 같다:

1. **내 AI (지갑 설정 화면)**:
   - 대상: `com.viruspoker.ai.settings.AiSettingsActivity`
   - 호출 방식: 명시적 Intent (`new Intent(context, AiSettingsActivity.class)`)
   - 인자: 별도 Intent extras 없음 (기존 세션 관리자가 상태 처리)
   - 권한: 로그인 사용자 전용 (게스트 시 안내 팝업 및 로그인 유도)

2. **도감 (모델 정보 및 기기 AI 전적)**:
   - 대상: `com.viruspoker.ai.codex.AiCodexActivity`
   - 호출 방식: 명시적 Intent (`new Intent(context, AiCodexActivity.class)`)
   - 인자: 별도 Intent extras 없음
   - 권한: 게스트 및 로그인 사용자 모두 열람 가능 (읽기 전용 도감 및 기기 전적)

*참고: 메인화면의 신규 버튼이 연결되기 전까지는 기존 로비 설정 팝업의 진입점(`showSettings()`)을 유지합니다.*

## 3. 완료 조건

1. AI 경기 종료 결과가 기기 전용 SQLite에 안전하게 기록되고 앱 재실행 후에도 보존된다.
2. 동일 경기 결과 재방송이나 재접속 시 중복 집계되지 않는다.
3. 도감 하단에 총 경기 수, 최다 지표 요약 및 모델별 상세 전적이 정상 표시된다.
4. 백업 제외 규칙에 기기 전적 DB가 등록되어 기기 간 이전 시 지갑과 동일하게 보호된다.
5. Vertex 모델에 GPT 아이콘이 지정되더라도 OpenAI 직접 Provider가 아닌 Vertex 통합 어댑터로 안전하게 라우팅된다.
6. 기존 단위 테스트(서버 252개, 안드로이드 143개) 및 debug/release 빌드가 전원 통과한다.

## 4. 검증 범위

- 기기 전적의 결과 판별·좌석별 칭호 집계·직렬화 및 라우팅 단위 테스트를 통과했다.
- 신규 Vertex 후보의 정확한 모델 ID·리전·요청 옵션과 실제 호출 성공 여부는 후속 연동 검증 대상이다. 라우팅 기반 구현을 개별 모델의 사용 가능성 검증으로 간주하지 않는다.
- 기기 전적의 실제 화면·앱 재실행·저장 장애 흐름은 통합 검증에서 확인한다.
