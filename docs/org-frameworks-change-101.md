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
- 오류 본문은 `{ message, code }` 다. 저장소 장애는 503 `SERVICE_UNAVAILABLE` 이다.
- 첫 설정(`PUT /me/onboarding`)을 다시 부르는 것으로 바꾸기를 대신하지 않는다. 첫 설정은 한 번만(409) 할 수 있다.

## 저장 규칙

- 바꾸기는 기업 단위(`org_framework`)로 저장하고, 받은 목록과 똑같이 맞춘다. 받은 목록에 없는 기존 기준은 지우고, 없던 기준은 넣는다. 겹치는 코드는 한 번만 저장한다.
- 입력 검사는 첫 설정과 같은 `OrgFrameworkService.validCodes` 를 쓴다. 검사에서 거절되면 저장소를 부르지 않으므로 아무것도 바뀌지 않는다.
- 지우기와 넣기는 `change` 의 한 트랜잭션이다. 넣다가 실패하면 먼저 지운 기준까지 모두 되돌아간다.
- 같은 기업의 바꾸기끼리는 `lockOrg`(PostgreSQL 트랜잭션 단위 권고 잠금, 기업마다 다른 번호)로 줄을 세운다. 동시에 온 두 목록이 섞이지 않고 나중 요청의 목록만 남는다.
- 선택에서 빼도 기준표(`framework`)의 정의와 예전 보고서 스냅샷(`report_snapshot` 의 기준 · 고정 데이터 · 파일 위치)은 건드리지 않는다. 스냅샷은 `org_framework` 가 아니라 `framework` 를 참조한다.

## 검사

- 단위: `OrgFrameworkServiceTest`(잠금 → 바꾸기 → 다시 읽기 순서, 거절 시 저장소 미호출), `OrgFrameworkSelectionServiceTest`(권한 · 대상 기업).
- 통합(`@Tag("integration")`, 실제 DB): `OrgFrameworkIntegrationTest`(바꾸기 → 응답 · DB · 재조회, 입력 오류 400 과 목록 보존, 저장 중 실패 시 전체 롤백, 바꾸기 권한 403 · 401, 예전 스냅샷 보존, 조회의 역할 · 상황별 결과), `OrgFrameworkChangeConcurrencyIntegrationTest`(동시 바꾸기 20회, 목록이 섞이지 않음. 잠금을 빼면 실패한다).
- 조회의 역할 · 상황별 결과: 직원 `org` 생략 400 · 없는 기업 `[]` · 고른 기준 없는 기업 `[]` · 고른 기업 목록(정렬 순서), 기업 담당자 `org` 생략 · 자기 · 다른 · 없는 기업 모두 자기 기업 목록, 소속 기업 없는 기업 담당자 403, 로그인 안 함 401.

## 연결

- 화면(102)의 저장 → 탭 · 목록 · 요약 연결은 115, 실제 파일 보존은 117 에서 검증한다.
- `GET /report/frameworks` 는 이 작업의 완료 조건(바꾼 뒤 새 목록 조회)이라 여기서 만들었다. 59 의 `GET /report/items` · `GET /report/summary` 는 같은 `OrgFrameworkService.frameworksOf` 로 기업의 기준을 읽으면 된다.
