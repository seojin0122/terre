# 백엔드 (Spring Boot 4 · Java 17 · PostgreSQL/PostGIS)

개발 방식은 **도메인 주도 개발(DDD)** 이에요. 구조·의존 방향·인프라별 규칙의 원문은 `../docs/06-backend-ddd.md`. 먼저 읽어요.

## 꼭 지킬 것

- 패키지는 `kr.terre.domain.<도메인>/{model, application, infrastructure, presentation}` 이에요. 의존은 `presentation → application → model ← infrastructure` 한 방향이에요.
- `model` 은 Spring · JPA · JdbcTemplate · HTTP 를 import 하지 않는 순수 Java 예요. 업무 규칙은 여기에 둬요.
- DB · 외부 서버 · 파일 · 내보내기 같은 인프라는 `model` 의 포트(인터페이스)를 `infrastructure` 가 구현해요. 외부 용어·오류는 어댑터 안에서 도메인 용어로 바꿔요.
- Controller(`presentation`)와 `infrastructure` 에 업무 규칙·권한 판단을 두지 않아요. 권한은 `application` 에서 `Actor` 로 판단해요.
- 도메인 객체를 응답으로 그대로 내보내지 않아요. `presentation` 에서 응답 DTO(record)로 바꿔요.
- 다른 도메인의 `model`/`infrastructure` 를 직접 쓰지 않아요. 그 도메인의 `application` 공개 서비스나 `global` 로 써요.
- JPA 엔티티(`infrastructure/entity`)는 Lombok 으로 `@Getter` · `@NoArgsConstructor(access = PROTECTED)` · `@AllArgsConstructor(access = PRIVATE)` · `@Builder` 를 써요. **`@Setter` 는 쓰지 않아요**(값 변경은 의미 있는 메서드로). 복합키 `*Id` 는 `@Getter` · `@EqualsAndHashCode` 를 더해요.
- 코드에 고정된 값(상태·역할·종류)은 `model` 의 enum 으로 만들고, 엔티티에서는 `@Enumerated(EnumType.STRING)` 으로 매핑해요(`ORDINAL` 금지). 업종·압력처럼 운영 중에 바뀌는 값은 enum 이 아니라 기준표와 코드 문자열이에요.
- DB 기본값(`DEFAULT`)이 있는 컬럼은 엔티티에도 같은 기본값을 `@Builder.Default` 로 둬요(안 그러면 빌더가 `null` 을 INSERT 해요). 시각은 `@CreationTimestamp` · `@UpdateTimestamp`(`source = SourceType.DB`), 트리거가 정하는 값은 `@Generated` 로 DB 시계·값을 따라요. 트리거가 바꾼 칸을 같은 트랜잭션에서 다시 읽어야 하면 `em.refresh` 가 필요하고, 트리거가 값을 비우는 엔티티(`SiteEntity`)는 `@DynamicUpdate` 로 바뀐 칸만 UPDATE 해서 객체에 남은 옛 값이 되살아나지 않게 해요.
- 다른 기업 데이터는 404 로 답해요. 무료 플랜 잠금은 서버에서 내용을 빼요.
- SQL 값은 `?` 로만 넘겨요. 바뀔 수 있는 숫자는 코드에 두지 않고 `Settings` 로 읽어요.
- 응답 JSON 이름은 `frontend/src/lib/api.ts` 와 같아야 해요. 없는 값은 `null` (0 ≠ 데이터 없음).
- 이미 있는 마이그레이션은 고치지 않아요. 새 `V{번호}__{설명}.sql` 을 만들어요(훅이 막아요).
- 다른 도메인이 쓰는 공개 클래스(`Settings`, `SiteAccess`, `CurrentUser`, `Actor`, `Notifier`, `EvidenceService`, `AssessmentService`, `SpatialService`)의 공개 메서드 모양은 바꾸지 않아요.
- 도메인을 어디에 둘지 애매하면 추측하지 말고 물어봐요.
- 주석은 한국어로 "무엇을 왜".

## TDD(RED→GREEN)로 만들 때

- `tdd-developer` 에이전트(`.claude/agents/tdd-developer.md`)로 RED→GREEN을 진행해요. RED 뒤에는 멈추고 사용자 승인을 받은 뒤에만 GREEN을 진행하고, GREEN 뒤에도 사용자 승인을 받은 뒤에만 커밋해요.
- RED·GREEN이 끝날 때마다 **구현 파일과 테스트 파일을 분리된 목록으로, 저장소 기준 전체 경로**로 보여줘요(진행 상황 표만으로 대신하지 않아요):
  ```
  **구현 파일**
  - backend/.../Xxx.java (신규/수정)

  **테스트 파일**
  - backend/.../XxxTest.java (신규/수정)
  ```
- 서로 독립적이고 위험이 낮은 동작(순수 로직 등)은 한 RED/한 GREEN에 여러 개를 묶어서 진행해도 돼요. 틀리면 되돌리기 어려운 동작(트랜잭션·권한·동시성 등)만 하나씩 쪼개요.

## 끝내기 전에 확인

1. `cd backend && ./gradlew test` (계산·규칙을 바꿨으면 `model` 단위 테스트도 같이 추가)
2. DB 가 켜져 있으면 `./gradlew integrationTest`
3. 흐름이 바뀌었으면 서버를 켜고 `.venv/Scripts/python scripts/smoke_test.py`
4. 구조만 바꿨으면 `scripts/compare_api.py 기준주소 새주소` 로 조회 응답이 그대로인지 확인
