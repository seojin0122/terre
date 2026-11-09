# 06. 백엔드 개발 방식: 도메인 주도 개발(DDD)

백엔드(`backend/`)는 **도메인 주도 개발**로 만들어요. 업무 규칙은 도메인에 두고, DB·외부 서버·파일 같은 인프라는 도메인 바깥에서 도메인 규칙에 맞춰 붙여요. (인프라·배포 문서는 01~05, 협업 규칙은 [04](04-branch-convention.md))

## 1. 패키지 구조

도메인(업무 영역)별로 먼저 나누고, 그 안을 계층으로 나눠요. 기준 패키지는 `kr.terre` 예요. 업무 도메인은 `domain/` 아래, 여러 도메인이 같이 쓰는 것은 `global/` 에 둬요.

```
kr.terre
├─ domain/                        업무 도메인들
│   └─ <도메인>/                  예: site(사업장), assessment(진단), evidence(근거), member(회원)
│       ├─ model/                 도메인 객체 · 값 객체 · 도메인 서비스 · 포트(인터페이스) · 도메인 예외
│       ├─ application/           유스케이스(서비스) · 명령/조회 모델 · 트랜잭션 경계
│       ├─ infrastructure/        포트 구현(어댑터): 저장소 · 외부 API · 파일
│       │   ├─ entity/            JPA 엔티티 · 복합키(`*Id`)
│       │   └─ repository/        Spring Data 저장소(`*JpaRepository`)
│       └─ presentation/          Controller · 요청/응답 DTO(record)
├─ global/                        여러 도메인이 같이 쓰는 최소한의 것(Actor, 공통 오류, 보안·설정 등)
└─ TerreBackendApplication
```

- 안쪽 계층 이름은 `domain` 이 아니라 `model` 이에요. `domain.site.domain` 처럼 같은 이름이 겹치지 않게 했어요.
- 새 도메인을 만들 때 한 번에 4계층을 다 만들지 않아요. 필요한 것만 만들어요.
- `global/` 은 작게 유지해요. 도메인 지식이 들어가면 그 도메인으로 옮겨요.

## 2. 의존 방향

```
presentation → application → model ← infrastructure
```

- **`model` 은 아무것도 몰라요.** Spring · JPA · JdbcTemplate · Jackson · HTTP 를 import 하지 않는 순수 Java 예요.
- `application` 은 `model` 만 알아요. 인프라는 `model` 에 있는 포트(인터페이스)로만 불러요.
- `infrastructure` 와 `presentation` 은 안쪽(`application`, `model`)을 향해 의존해요. 서로는 몰라요.
- 다른 도메인의 `model`/`infrastructure` 를 직접 쓰지 않아요. 다른 도메인은 그 도메인의 `application` 공개 서비스(또는 `global`)로만 불러요.
  - 예외: 그 공개 서비스가 받거나 돌려주는 타입(계약 타입)은 이름으로 써도 돼요. 같은 파일이 그 도메인의 `application` 서비스도 함께 쓰는 경우예요. 막는 것은 서비스를 건너뛰고 다른 도메인의 포트 · 저장소 · 엔티티를 직접 부르는 거예요.

## 3. 계층별 규칙

| 계층 | 두는 것 | 두지 않는 것 |
| --- | --- | --- |
| model | 업무 규칙 · 불변식 · 값 객체 · 포트 | 프레임워크 · SQL · 응답 JSON 모양 |
| application | 유스케이스 순서 · 트랜잭션 · 권한 판단(`Actor`) | 업무 계산식(도메인으로) · SQL |
| infrastructure | 포트 구현 · 외부 용어 → 도메인 용어 변환 | 업무 판단 |
| presentation | 요청 검증 · 응답 변환 · HTTP 상태 | 업무 규칙 · 권한 판단 · 저장소 직접 호출 |

- 업무 규칙(계산 · 상태 전이 · 판정 기준)은 엔티티나 도메인 서비스에 둬요. 서비스 클래스에 `if` 로 흩어 두지 않아요.
- JPA 엔티티는 Lombok 으로 반복 코드를 줄여요(`@Getter` · `@NoArgsConstructor(access = PROTECTED)` · `@AllArgsConstructor(access = PRIVATE)` · `@Builder`). `@Setter` 는 쓰지 않아요. 상태 변경은 이름 있는 메서드로 해서 규칙을 지켜요.
- 코드에 고정된 값(계정 상태 · 역할 · 보고서 형식 같은 종류)은 `model` 의 enum 으로 만들고, 엔티티에서는 `@Enumerated(EnumType.STRING)` 으로 이름 그대로 저장해요. 순서 번호(`ORDINAL`)는 쓰지 않아요. 업종 · 압력처럼 운영 중에 추가·수정되는 값은 enum 이 아니라 DB 기준표와 코드 문자열로 관리해요.
- DB 기본값(`DEFAULT`)이 있는 컬럼은 엔티티에도 같은 기본값을 `@Builder.Default` 로 둬요. 빌더로 만든 엔티티는 값을 안 넣으면 `null` 을 INSERT 해서 DB 기본값이 적용되지 않고, `boolean` 은 `false` 가 들어가 기본값(`true`)과 반대로 저장될 수 있어요. 시각 컬럼은 `@CreationTimestamp` · `@UpdateTimestamp`(`source = SourceType.DB`)으로 DB 시계를 따르고, DB 트리거가 정하는 값(`site.input_revision`)은 `@Generated` + `insertable = false, updatable = false` 로 둬요. 트리거가 바꾼 칸을 같은 트랜잭션에서 다시 읽어야 하면 `em.refresh` 가 필요하고, 트리거가 값을 비우는 엔티티(`SiteEntity`)는 `@DynamicUpdate` 로 바뀐 칸만 UPDATE 해서 객체에 남은 옛 값이 되살아나지 않게 해요.
- 값 객체는 만들 때 스스로 검증해요(잘못된 값은 만들어지지 않게).
- 도메인 객체를 응답으로 그대로 내보내지 않아요. `presentation` 에서 응답 DTO(record)로 바꿔요.
- 도메인 예외는 `model` 에 두고, HTTP 상태로의 변환은 `presentation` 의 예외 처리기에서만 해요.

## 4. 인프라별 도메인 규칙

각 인프라는 도메인이 정한 **포트**를 구현하는 어댑터로만 붙여요. 외부 시스템의 용어 · 형식 · 오류는 어댑터 안에서 끝내고, 도메인에는 도메인 용어로만 넘겨요.

| 인프라 | 포트(model) | 어댑터(infrastructure) | 규칙 |
| --- | --- | --- | --- |
| PostgreSQL / PostGIS | `XxxRepository` | JPA 엔티티 · `JdbcTemplate` 구현 | 도메인 객체 ↔ 테이블 변환은 어댑터가 해요. JPA 엔티티를 도메인 모델로 쓰지 않아요. 공간 질의처럼 JPA 가 불편한 것만 `JdbcTemplate` 을 써요. SQL 값은 `?` 로만 넘겨요. |
| 스키마(Flyway) | — | `db/migration/V{번호}__{설명}.sql` | 이미 있는 마이그레이션은 고치지 않고 새 번호로 만들어요(훅이 막아요). `ddl-auto` 는 `validate` 예요. |
| 스크리닝 서버(FastAPI) | `XxxScreener` | HTTP 클라이언트 | 응답 JSON 을 도메인 값으로 바꿔서 줘요. 시간 초과 · 실패는 도메인 예외로 바꿔요. 주소는 `terre.screening-url` 로 읽어요. |
| 파일 · 업로드 | `XxxStorage` | 로컬 파일 구현 | 경로 · 파일명 처리는 어댑터 안에서만 해요. 저장 위치는 `terre.upload-dir` 로 읽어요. |
| 고도 타일(DEM) | `ElevationSource` | 타일 파일 읽기 구현 | 파일이 없는 칸은 어댑터가 평평한 타일로 채워서 줘요. 경로는 `terre.dem-dir`. |
| 인증(JWT) · 보안 | `Actor` 를 만드는 쪽은 `global` | Spring Security 설정 · 토큰 처리 | 토큰 · 쿠키 · 필터는 인프라 안에서만 다뤄요. 업무 코드는 `Actor`(요청한 사람)만 알아요. |
| 보고서 내보내기 | `ReportExporter` | Excel(POI) · PDF(OpenPDF) 구현 | 내보낼 내용(도메인 값)과 파일 모양(형식)을 나눠요. 형식 라이브러리를 `model`/`application` 에 들이지 않아요. |
| 알림 · 설정값 | `Notifier`, `Settings` | 구현체 | 바뀔 수 있는 숫자는 코드에 두지 않고 `Settings` 로 읽어요. |

## 5. 권한과 오류

- 요청한 사람은 `Actor` 로 받아서 `application` 에서 판단해요. `presentation` 과 `infrastructure` 는 판단하지 않아요.
- 다른 기업의 데이터는 있다는 사실도 숨겨요. **404** 로 답해요.
- 무료 플랜 잠금은 서버가 응답에서 내용을 빼요(화면이 숨기는 게 아니에요).
- 없는 값은 `null` 이에요. `0` 은 "데이터 없음" 이 아니에요.
- 응답 JSON 이름은 `frontend/src/lib/api.ts` 와 같아야 해요.

## 6. 테스트

- `model` 은 Spring 없이 도는 **단위 테스트**로 규칙을 검증해요. 계산 · 규칙을 바꾸면 테스트도 같이 추가해요.
- `application` 은 포트를 가짜(fake)로 바꿔서 유스케이스를 검증해요.
- `infrastructure` 는 실제 DB·서버가 필요하면 `@Tag("integration")` 으로 나눠요(`./gradlew integrationTest`).
- 패키지 의존 방향(2장)은 가능하면 테스트(ArchUnit 등)로 지켜요. 도입은 팀이 정해요.

## 7. 도메인 용어

- 코드 이름은 업무 용어(유비쿼터스 언어)를 그대로 써요. 같은 개념에 이름을 둘 만들지 않아요.
- 도메인 용어집은 이 문서가 아니라 도메인별 `model` 패키지의 클래스 이름과 주석이 원본이에요.
- 도메인을 나누는 기준(어느 도메인에 속하는지)이 애매하면 구현 전에 팀에 물어요.
