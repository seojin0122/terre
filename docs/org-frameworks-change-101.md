# 공시 기준 바꾸기 · 보고서 공시 기준 조회 API (S15P31C107-101)

기업 담당자가 첫 설정 뒤에도 보고서에서 볼 공시 기준을 바꾸는 유스케이스(화면명세서 S-16 ② "공시 기준 바꾸기", 기능명세 F-19). `OrgFrameworkSelectionService.change`/`frameworks`, 검사·저장 규칙은 `OrgFrameworkService.replaceFrameworks`(첫 설정 `saveFrameworks` 와 같은 검사), 포트는 `OrgFrameworkRepository.lockOrg`/`replaceAll`/`findByOrgId`.

## 계약

| 주소 | 요청 | 성공 | 오류 |
|---|---|---|---|
| `PUT /api/v1/me/frameworks` | `{ "frameworkCodes": ["TNFD", "GRI101"] }` | 200 `[{ code, name, version }]` 바뀐 목록, 정렬 순서(sort) | 403 `FORBIDDEN` 기업 담당자(소속 기업 있음)가 아님 · 400 `INVALID_REQUEST` 빈 목록 · 필드 없음 · null 원소 · 없는 코드 · 깨진 JSON |
| `GET /api/v1/report/frameworks?org=` | 기업 담당자는 `org` 를 쓰지 않고 늘 자기 기업, 컨설턴트 · 관리자는 `org` 필수 | 200 `[{ code, name, version }]` 정렬 순서. 고른 기준이 없거나 없는 기업이면 `[]` | 400 `INVALID_REQUEST` 직원이 `org` 를 안 줌 · 403 `FORBIDDEN` 소속 기업이 없는 기업 담당자 · 401 로그인 안 함 |

- 응답 항목은 `GET /api/v1/frameworks` 와 같은 `FrameworkResponse` 다(`frontend/src/lib/api.ts` 의 `Framework`).
- 조회에서 기업 담당자가 다른 기업이나 없는 기업 번호를 줘도 거절하지 않고 자기 기업 목록을 준다. 다른 기업 자료는 나가지 않는다.
- 직원이 준 기업 번호는 있는지 따로 확인하지 않는다. 없는 기업이면 고른 기준이 없으므로 `[]` 다.
- 업무·입력 검증 오류 본문은 `{ message, code }` 다. 저장소 장애는 503 `SERVICE_UNAVAILABLE` 이다. 단, `org=abc`처럼 쿼리 자료형이 틀린 경우 현재 전역 처리기는 빈 본문의 400을 반환한다. 이 기존 전역 오류 처리의 보완은 별도 범위다.
- 첫 설정(`PUT /me/onboarding`)을 다시 부르는 것으로 바꾸기를 대신하지 않는다. 첫 설정은 한 번만(409) 할 수 있다.

## 저장 규칙

- 바꾸기는 기업 단위(`org_framework`)로 저장하고, 받은 목록과 똑같이 맞춘다. 받은 목록에 없는 기존 기준은 지우고, 없던 기준은 넣는다. 겹치는 코드는 한 번만 저장한다.
- 입력 검사는 첫 설정과 같은 `OrgFrameworkService.validCodes` 를 쓴다. 검사에서 거절되면 저장소를 부르지 않으므로 아무것도 바뀌지 않는다.
- 지우기와 넣기는 `change` 의 한 트랜잭션이다. 넣다가 실패하면 먼저 지운 기준까지 모두 되돌아간다.
- 같은 기업의 첫 설정 저장과 바꾸기는 같은 `lockOrg`(PostgreSQL 트랜잭션 단위 권고 잠금, 기업마다 다른 번호)를 사용한다. 잠금을 먼저 얻은 트랜잭션이 끝난 뒤 다음 저장이 실행돼 같은 코드의 중복 삽입 충돌을 막는다. 첫 설정의 회원 잠금은 기존대로 유지한다.
- 바꾸기 두 요청은 직렬 처리되며 최종 목록은 한 요청의 목록과 정확히 일치한다. 두 목록이 섞이지 않으며 요청 도착 순서에 따른 우선순위를 보장하지 않는다.
- 선택에서 빼도 기준표(`framework`)의 정의와 예전 보고서 스냅샷(`report_snapshot` 의 기준 · 고정 데이터 · 파일 위치)은 건드리지 않는다. 스냅샷은 `org_framework` 가 아니라 `framework` 를 참조한다.

## 검사

- 단위: `OrgFrameworkServiceTest`(잠금 → 바꾸기 → 다시 읽기 순서, 거절 시 저장소 미호출), `OrgFrameworkSelectionServiceTest`(권한 · 대상 기업).
- 통합(`@Tag("integration")`, 격리 테스트 DB): `OrgFrameworkIntegrationTest`(바꾸기 → 응답 · DB · 재조회, 입력 오류 400 과 목록 보존, 저장 중 실패 시 전체 롤백, 바꾸기 권한 403 · 401, 예전 스냅샷 보존, 조회의 역할 · 상황별 결과), `OrgFrameworkChangeConcurrencyIntegrationTest`(동시 바꾸기 20회, 목록이 섞이지 않음. 잠금을 빼면 실패한다), `OrgFrameworkOnboardingConcurrencyIntegrationTest`(첫 설정 우선·변경 우선 각 5회, 커밋 전 다른 저장이 기다리고 두 요청 모두 성공하며 저장·재조회 일치).
- 롤백 검사는 시험 기업의 실제 교체·flush 뒤 프록시에서 저장소 예외를 유도한다. 트리거·함수 등 DB DDL은 만들지 않는다. 시험 조건은 종료 시 해제한다.
- 조회의 역할 · 상황별 결과: 직원 `org` 생략 400 · 없는 기업 `[]` · 고른 기준 없는 기업 `[]` · 고른 기업 목록(정렬 순서), 기업 담당자 `org` 생략 · 자기 · 다른 · 없는 기업 모두 자기 기업 목록, 소속 기업 없는 기업 담당자 403, 로그인 안 함 401.

## 연결

- 화면(102)의 저장 → 탭 · 목록 · 요약 연결은 115, 실제 파일 보존은 117 에서 검증한다.
- `GET /report/frameworks` 는 이 작업의 완료 조건(바꾼 뒤 새 목록 조회)이라 여기서 만들었다. 59 의 `GET /report/items` · `GET /report/summary` 등 다른 도메인은 `OrgFrameworkSelectionService.frameworks(Actor, Long org)`를 사용한다. 기존 대상 기업·권한 판단을 재사용하고 `List<OrgFrameworkSelection>`의 `code` · `name` · `version`만 받는다. 내부 모델이나 저장소를 직접 import하지 않는다.
- 변경 공개 계약은 `OrgFrameworkSelectionService.change(Actor, List<String>)`이며 같은 공개 DTO를 반환한다. 내부 `replaceFrameworks` · `frameworksOf`는 패키지 내부로 제한한다. 첫 설정이 쓰는 `saveFrameworks`는 온보딩에서 권한 확인한 기업 번호로 호출하며, 호출 측 트랜잭션에 반드시 참여한다.
