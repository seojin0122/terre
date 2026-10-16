# 백엔드 (Spring Boot 4 · Java 17 · PostgreSQL/PostGIS)

구조·권한·오류·SQL·테스트 규칙의 원문은 `../docs/backend.md`. 먼저 읽어요. 설계 원칙은 `../docs/principles.md`.

## 꼭 지킬 것

- 흐름은 Controller → Service → Repository(JdbcTemplate) → `dto/`(record). Controller 와 Repository 에 업무 규칙·권한 판단을 두지 않아요.
- 요청한 사람은 `CurrentUser.actor()`. 다른 기업 데이터는 404 로 답해요. 무료 플랜 잠금은 서버에서 내용을 빼요.
- SQL 값은 `?` 로만 넘겨요. 바뀔 수 있는 숫자는 코드에 두지 않고 `Settings` 로 읽어요.
- 응답 JSON 이름은 `frontend/src/lib/api.ts` 와 같아야 해요. 없는 값은 `null` (0 ≠ 데이터 없음).
- 이미 있는 마이그레이션은 고치지 않아요. 새 `V{번호}__{설명}.sql` 을 만들어요(훅이 막아요).
- 다른 패키지에서 쓰는 클래스(`Settings`, `SiteAccess`, `CurrentUser`, `Actor`, `Notifier`, `EvidenceService`, `AssessmentService`, `SpatialService`)의 공개 메서드 모양은 바꾸지 않아요.
- 주석은 한국어로 "무엇을 왜".

## 끝내기 전에 확인

1. `cd backend && ./gradlew test` (계산·규칙을 바꿨으면 단위 테스트도 같이 추가)
2. DB 가 켜져 있으면 `./gradlew integrationTest`
3. 흐름이 바뀌었으면 서버를 켜고 `.venv/Scripts/python scripts/smoke_test.py`
4. 구조만 바꿨으면 `scripts/compare_api.py 기준주소 새주소` 로 조회 응답이 그대로인지 확인
