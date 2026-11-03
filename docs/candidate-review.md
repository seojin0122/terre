# 종·지역 후보 근거 검토 (S15P31C107-61)

## 구현 범위와 기준

- 비교 기준은 `terre-complete`의 `a0e7c519e158cef38592c6207c89b78f5b524659`, `kr.terre.review`와 `AssessmentService`다.
- 기존 `species_candidate`, `candidate_review_log`, `CandidateStatus`, 인증·역할 검사를 재사용한다. 새 표·마이그레이션·외부 의존성은 추가하지 않는다.
- 컨설턴트(`CONSULTANT`)와 관리자(`ADMIN`)가 후보를 조회·검토한다. 기업 담당자(`CORP`)는 후보 원문·파일·이력과 상태 변경에 접근할 수 없다. 이는 레퍼런스의 `isStaff()`와 같다.
- `KEEP`는 후보유지(승인)다. 상태 검토, 승인 종 조회와 진단 당시 신뢰도 준비·저장·조회 모듈을 구현했다.
- PDF·DOCX의 업로드·종명 추출·후보 생성은 [48번 문서 후보 API](screening.md)에서 처리한다. 48번이 머지된 뒤 업로드 API가 만든 후보를 61번 검토와 진단 신뢰도 저장·조회에 연결하는 회귀 테스트를 추가했다.
- 2026-11-02 사용자가 승인한 계획에 따라 진행했다. 초안·첫 MR 목표는 11월 3일, 리뷰 수정·필수 CI·머지 목표는 11월 4일이다.

## HTTP 계약

성공 본문은 현재 팀 API처럼 직접 반환한다. 응답 래퍼 설계안은 적용하지 않는다. 성공 응답은 원문·검토 상태를 재사용하지 않도록 모두 `Cache-Control: no-store`다.

| 메서드·주소 | 요청·응답 |
|---|---|
| `GET /api/v1/candidates` | `status`, `projectId`, `sourceKind` 선택 필터. 생략한 필터는 전체. 최근 생성일·번호 역순 최대 1,000건의 배열 |
| `GET /api/v1/candidates/counts` | 전체 후보의 상태별 건수. 프로젝트 필터와 독립이며 없는 상태는 0 |
| `GET /api/v1/candidates/{id}/history` | 검토 시각·이력 번호 순의 이력 배열 |
| `PUT /api/v1/candidates/{id}/review` | `{ "status": "KEEP", "comment": "검토 완료" }`, 변경 후 후보 한 건. 대상은 URL의 번호 |
| `POST /api/v1/candidates/review` | `{ "ids": [2, 1], "status": "KEEP", "comment": null }`, 요청 순서로 중복을 제거한 후보 배열 |
| `GET /api/v1/candidates/{id}/file` | 연결된 PDF·DOCX의 원문 바이트. 서버가 정한 이름·MIME과 `nosniff` 사용 |

후보 응답은 아래 모양이다. 파일의 실제 경로, 관측 좌표, 내부 사용자 번호는 반환하지 않는다.

```json
{
  "id": 2,
  "regionCode": "1101000100",
  "regionName": "합성도 합성시 합성동",
  "projectId": 10,
  "project": "합성 기업 · 합성도 합성시 합성동",
  "ktsn": "T100",
  "speciesName": "합성보호종",
  "grade": "I",
  "sourceKind": "DOCUMENT",
  "sourceLabel": "합성 문서",
  "sourceRef": "p.3",
  "quote": "합성 인용문",
  "mentionCount": 1,
  "observedYear": null,
  "license": null,
  "extractor": "synthetic",
  "hasFile": true,
  "status": "KEEP",
  "statusComment": "검토 완료",
  "reviewedBy": "합성 컨설턴트",
  "reviewedAt": "2026-11-02T03:00:00Z",
  "createdAt": "2026-11-02T02:00:00Z"
}
```

공개 관측 후보는 `projectId`, `project`, `quote`, `reviewedBy`, `reviewedAt` 등이 `null`일 수 있다. `sourceKind`는 기존 `DOCUMENT`, `PUBLIC_RECORD`, `MANUAL`을 유지한다.

```json
{"UNREVIEWED": 3, "KEEP": 1, "NEED_MORE": 0, "EXCLUDED": 0}
```

```json
[
  {
    "fromStatus": "UNREVIEWED",
    "toStatus": "KEEP",
    "comment": "검토 완료",
    "reviewedBy": "합성 컨설턴트",
    "reviewedAt": "2026-11-02T03:00:00Z"
  }
]
```

## 상태·저장 규칙

1. 상태는 `UNREVIEWED`(미검토), `KEEP`(후보유지·승인), `NEED_MORE`(추가근거필요), `EXCLUDED`(제외)다. 네 상태 사이의 변경과 미검토 복귀를 허용한다.
2. 메모 앞뒤 공백을 없애고 빈 값은 `null`로 저장한다. 메모는 NUL 문자 없이 500자까지이며 `NEED_MORE`, `EXCLUDED`에는 이유가 필요하다.
3. 일괄 요청은 유효한 양수 번호 1~1,000개를 받는다. 중복 번호는 한 번만 처리한다. 잘못된 번호·상태·출처 필터는 400이다. 존재하지 않는 후보가 섞이면 404이며 나머지도 변경하지 않는다.
4. 상태와 메모가 모두 같으면 검토자·시각을 갱신하거나 이력을 추가하지 않는다. 상태가 같아도 메모를 바꾸면 이력을 남긴다.
5. `READ_COMMITTED` 트랜잭션에서 후보를 번호 오름차순으로 잠근다. 잠금 후 읽은 상태를 이력의 `fromStatus`로 사용한다. 현재 상태와 이력은 같은 DB 시각·검토자로 저장한다.
6. 검토자는 현재 인증의 회원 번호를 사용한다. 요청이 검토자·시각·KTSN·출처를 지정할 수 없다. 검토는 후보의 상태·메모·검토자·검토 시각만 바꾼다.
7. 상태·이력 저장 중 하나라도 실패하면 일괄 요청 전체를 롤백한다. DB 오류 원문에는 인용문·메모가 포함될 수 있어 상세 로그와 응답으로 넘기지 않고 503으로 바꾼다.
8. 국가생물종·사진·보호등급·원본 항목, 관측, 진단·보고서 스냅샷은 검토 API에서 수정하지 않는다.

없는 후보는 `404 CANDIDATE_NOT_FOUND`, 첨부가 없거나 저장소 밖 경로·잘못된 파일이면 `404 CANDIDATE_FILE_NOT_FOUND`다. 업무 입력 오류는 `400 INVALID_REQUEST`, 저장소 장애는 `503 SERVICE_UNAVAILABLE`이다. 비로그인은 기존 인증 경계대로 401, 기업 사용자는 403이다.

첨부는 기존 `terre.upload-dir`에서만 읽으며 절대·상위 경로와 저장소 밖으로 연결된 링크를 거절한다. 빈 파일·30MiB 초과 파일과 PDF·DOCX 이외 확장자는 반환하지 않는다. 파일을 새로 만들거나 원문을 재인코딩하지 않는다.

## 진단 신뢰도 저장·조회 계약

다른 도메인은 저장소에 직접 접근하지 않고 `kr.terre.domain.species.application.CandidateApprovalService.approvedSpecies(String regionCode)`를 사용한다. 반환값은 그 읍면동의 현재 `KEEP` 후보에 있는 고유 KTSN 집합이다.

- 미검토·추가근거필요·제외·KTSN 없는 후보와 다른 읍면동의 승인은 해당 집합에 포함하지 않는다.
- 같은 읍면동·KTSN의 후보가 여러 개이면 하나라도 `KEEP`가 남아 있는 동안 승인으로 읽는다.
- 승인 집합은 캐시하지 않고 진단 트랜잭션에 참여해 읽는다.
- 실제 진단이 관측으로 찾은 종과 승인 집합의 교집합에만 `spatial_finding.verification=VERIFIED`와 승인 출처 문구를 저장한다. 나머지 종의 근거는 `PREDICTED`다. 핵심 반경 안 승인 보호종 수는 레퍼런스의 `endangeredVerified` 계약을 따른다.
- 후보 승인만으로 관측·보호종 발견·조사 완료를 만들지 않는다. 압력값, 위치 민감도, 우선순위 그룹은 기존 관측·계산 규칙을 유지한다.
- 이후 승인 해제는 다음 진단에 반영한다. 이미 저장된 진단·보고서의 당시 신뢰도는 소급 변경하지 않는다.

`kr.terre.domain.assessment.application.AssessmentSpeciesEvidenceService`는 다음 내부 Java 진입점을 제공한다. HTTP 진단 실행 API는 추가하지 않는다.

| 메서드 | 계약 |
|---|---|
| `prepare(lat, lng, radiiM, coreRadiusM)` | 대표점이 속한 읍면동, 최대 반경 안의 좌표·KTSN이 있는 실제 관측, 같은 읍면동의 현재 승인 후보를 읽어 `Prepared` 반환 |
| `save(assessmentId, prepared)` | 준비와 같은 쓰기 `REPEATABLE_READ` 트랜잭션에서 새로 생성한 진단에 당시 신뢰도를 한 번만 저장 |
| `read(actor, assessmentId)` | 사업장 소유권을 먼저 검사한 뒤 저장된 당시 값만 조회. 기업에는 종별 거리·반경을 `null`로 반환 |

레퍼런스 `SpatialRepository.speciesWithin`, `SpatialService.species`, `AssessmentService.run/saveFindings`, `AssessmentRepository.insertSpeciesFinding`의 입력·판정·출처 계약을 대조했다. 실제 관측은 KTSN별 한 번만 집계하며 일반종도 관측 집합에 남긴다. 승인된 일반종은 보호종 승인 건수에 포함하지 않는다. 종이 처음 들어오는 반경은 반올림 전 거리로 정하고 표시·저장 거리는 레퍼런스처럼 m 단위로 반올림한다. 사업장에 저장된 지역 코드가 오래됐어도 대표점이 실제 포함되는 읍면동으로 승인을 대조한다.

저장은 기존 `spatial_finding`의 `SPECIES` 행과 `assessment.summary`를 사용하며 새 마이그레이션은 없다. 종별 `verification`·승인 출처, 당시 명칭·학명·분류군·등급, 기준 반경 내 승인 보호종 수와 승인 근거 문장을 함께 기록한다. `summary.speciesEvidence`는 버전 1의 보존 메타데이터이며 관측 좌표·거리·종별 반경·기록 건수를 넣지 않는다. 세부 거리는 권한이 확인된 내부 조회에서만 기존 `spatial_finding`을 읽는다.

`summary.endangeredVerified`와 승인 근거 문장은 갱신하되 기존 압력·위치 민감도·우선순위 그룹·대조표·입력·설정값은 유지한다. 이미 들어 있는 같은 승인 근거 문장을 중복 추가하지 않는다. 기존 관측과 후보를 생성·수정하지 않는다.

준비 당시 DB 트랜잭션 번호를 함께 확인해 다른 요청에서 만든 `Prepared` 재사용을 거절한다. 저장 대상은 같은 트랜잭션에서 DB 기본 생성 시각으로 만든 행이어야 하며, 사업장 대표점·입력 버전·분석 반경이 준비값과 일치해야 한다. 과거 진단·이미 고정된 진단·중복 저장은 `409 SPECIES_EVIDENCE_CONFLICT`로 거절한다. 실제 삽입된 종별 근거 건수도 확인해 중간 오류나 누락이 생기면 진단 실행 트랜잭션 전체가 롤백된다.

새 모듈이 기록한 조회 결과는 `snapshotStatus=RECORDED`다. 이 값은 **당시 값 보존 여부**이며 조사 완료·현재 관측 자료 유무를 뜻하지 않는다. 과거에 보존하지 않은 종 메타데이터는 `snapshotStatus=UNRECORDED`, 요약은 `null`로 반환한다. 이미 저장된 `spatial_finding`의 이름·출처·신뢰도·거리·반경은 유지하고, 없던 학명·등급·승인값을 현재 종 목록이나 후보로 소급 채우지 않는다. 저장 형식이 손상된 경우도 현재 자료로 재계산하지 않고 503으로 답한다.

## 문서 업로드와 근거 검토의 연결 검증

`AssessmentSpeciesEvidenceIntegrationTest`는 합성 PDF를 48번의 multipart API로 업로드한 뒤, 61번 목록에서 미검토 후보와 원본 파일을 조회하고 승인·승인 해제를 실행한다. 문서 분석 서비스 응답은 테스트에서 대체한다. 후보와 이력 저장, 진단 신뢰도 준비·저장·조회는 격리 PostGIS와 실제 Java 모듈을 사용한다.

테스트 전용 진단 실행자로 다음 진단의 신뢰도 변경과 이전 스냅샷 보존을 확인한다. 승인한 종에 실제 관측이 없으면 진단 종 목록에 추가되지 않으며, 기업 조회에서는 종의 거리를 반환하지 않는다. 운영 진단 실행 서비스의 호출은 아래 81번 연결 범위다.

## 81번 진단 실행 작업의 연결 지점

[S15P31C107-81: 진단 API 2 — 확인 우선 그룹·이슈·진단 저장](https://ssafy.atlassian.net/browse/S15P31C107-81)이 진단 입력·대조표·공간 결과 저장과 스냅샷을 담당한다. 61번은 신뢰도 저장·조회 모듈과 연결 테스트를 제공하고, 81번은 실제 진단에서 이 모듈을 호출한다.

81번 MR의 `8cd0eb6`은 `AssessmentService.saveAssessment`에서 `result_snapshot`을 새 진단과 함께 저장한다. 신뢰도 모듈은 이미 고정한 진단을 변경하지 않으므로, 연결할 때 최초 INSERT와 결과 고정을 나누고 그 사이에 `save`를 호출한다. 응답과 최신 진단 조회에도 저장된 신뢰도 요약을 사용한다.

81번에서는 61번 코드가 develop에 반영된 뒤 다음 순서로 기존 실행 코드에 연결한다.

1. 기존 요청자·사업장 권한을 확인하고 대표점과 `input_revision`을 잠근다.
2. 쓰기 `REPEATABLE_READ` 트랜잭션 안에서 `prepare`를 호출한다. 분석 반경·기준 반경은 같은 진단에 사용할 기존 설정값을 전달한다.
3. 기존 압력·위치·그룹 계산을 유지하고, 새 `assessment`에 당시 입력·대조표·반경·입력 버전·요약을 INSERT한다. `Prepared.evidence().summary()`로 당시 종 수를 사용할 수 있다.
4. 같은 트랜잭션에서 `save`를 호출한다. 보호지역 저장은 기존 경로를 유지하고, 종별 근거 저장은 이 메서드 하나로 통일한다.
5. 다른 진단 결과 저장을 마친 뒤 기존 `freezeResult`로 결과를 고정한다. `save` 이후 `summary` 전체를 다시 덮어쓰지 않는다.
6. 결과 조회에서 `read`가 반환한 종별 신뢰도와 저장된 `summary.endangeredVerified`를 사용한다. 읽을 때 현재 승인 여부를 다시 적용하지 않는다.

```java
// 기존 진단 실행 메서드의 쓰기 REPEATABLE_READ 트랜잭션 내부
var prepared = speciesEvidence.prepare(siteLat, siteLng, radiiM, coreRadiusM);
// 기존 계산과 새 assessment INSERT로 assessmentId를 확보한다.
speciesEvidence.save(assessmentId, prepared);
// 나머지 결과 저장 후 기존 freezeResult 호출
```

`prepare/save`는 인증된 진단 실행 서비스의 내부 호출이다. `Prepared`를 HTTP 요청으로 받거나 별도 스레드·요청·트랜잭션으로 전달하지 않는다. 완성본은 종 근거 저장 전에 결과를 고정하지만, 이 모듈은 불변성 검사 때문에 **종 근거를 저장한 뒤 고정**한다. 최종 저장·조회 결과는 동일한 판정 기준을 따른다.

`AssessmentSpeciesEvidenceIntegrationTest.SyntheticDiagnosis`는 테스트 전용 진단 실행자다. 준비→진단·압력 INSERT→실제 모듈 저장→결과 고정→권한별 재조회 경로를 격리 PostGIS에서 실행한다. 이 연결 테스트를 통과한 것과 운영 코드의 81번 실행 API가 연결된 것은 구분한다. 실제 호출 연결이 남아 있는 동안 61번을 자동 종료하는 `Closes`는 사용하지 않는다.

실제 코드 재사용 선행과 별도로, 배포·서비스 연결·브라우저·운영 자료·성능/복구 QA는 6주차 업무에서 추적한다. 회사 PDF나 배포 환경 부재를 후보 API의 자체 합성 검증 선행으로 두지 않는다.

## 레퍼런스 대조와 보완

| 항목 | 대조 결과 |
|---|---|
| 목록·상태별 건수·프로젝트/출처 필터·출처와 nullable 필드 | 기존 JSON 이름과 최대 1,000건 조회를 유지 |
| 단건·일괄 상태 변경·미검토 복귀·메모 수정·이력 | 상태와 메모 규칙, 중복 요청 처리를 유지 |
| 컨설턴트·관리자 허용과 기업·비로그인 차단 | 기존 인증과 역할 검사를 재사용해 실행 검증 |
| 원본 파일 열람 | PDF·DOCX 바이트를 유지하며 저장소 밖 경로·외부 연결 링크·과대 파일을 추가 차단 |
| 동시 검토·일괄 오류 | 번호순 행 잠금과 상태/이력의 같은 시각 저장, 전체 롤백·민감한 SQL 오류 비노출을 보완 |
| 승인 종을 진단에 사용하는 경로 | 읍면동·KTSN 승인 조회, 실제 관측과의 대조, 당시 신뢰도 저장·조회 모듈과 연결 테스트 구현. 운영 진단 실행 API의 호출은 81번에 남음 |

대조 후에는 원본을 검사한 실제 경로로 열고 마지막 경로의 심볼릭 링크를 따라가지 않도록 보완했다. 동시성 테스트는 두 번째 요청의 실제 Postgres 잠금 대기까지 확인하도록 강화했다. 신뢰도 저장·조회에는 다른 기업의 손상 자료도 해석 전에 404로 거절하는 권한 순서, 삽입 누락 시 전체 롤백, 과거 거리의 소수 정밀도·NULL 보존을 추가 확인했다. 레퍼런스 소스를 대조하고 우리 모듈을 실행 검증했으며 두 전체 서비스의 동시 응답 비교를 수행한 것은 아니다.

## 자체 검증

전용 PostGIS·Redis와 임시 스키마만 사용한다. 회사 원본·공유/운영 DB는 사용하지 않는다. 통합 테스트 DB는 `127.0.0.1`, `localhost`, CI 별칭 `postgres`의 `terre_tiles_test` 또는 `terre_candidates_test`로 제한한다.

```text
cd backend
gradlew.bat test bootJar
gradlew.bat integrationTest
```

`CandidateApiIntegrationTest`는 역할별 접근, 필터·출처 필드·이력 왕복, 검토 이유·메모·번호 검사, 중복과 일괄 순서, 없는 후보가 섞인 요청의 보존, 상태/이력 중간 실패 전체 롤백·원문 비노출을 확인한다. 실제 Postgres 잠금 대기와 직전 상태 이력, 반대 순서의 동시 일괄 검토, 승인 해제·다른 읍면동·복수 후보·KTSN 없음, 기존 생물종·관측·과거 진단 해시 보존, 첨부 바이트·경로 제한과 1,000건 조회 상한도 확인한다.

2026-11-02 로컬 결과:

| 검사 | 결과 |
|---|---|
| 전체 단위 테스트 | 887개 중 884개 통과, 기존 Windows 링크 조건 2개·비활성 사업장 테스트 1개 건너뜀. 후보·첨부 21개와 신뢰도 모델 14개 포함 |
| 전체 통합 테스트 | 387개 중 386개 통과, 실제 FastAPI 주소가 필요한 기존 1개 건너뜀. 후보 API 18개와 신뢰도 연결 25개 포함 |
| 실행 JAR·실제 로그인 쿠키·Redis | HTTP 38건 통과. 컨설턴트·관리자·기업·비로그인 권한, 상태·이력·일괄 롤백, PDF/DOCX, 절대·상위·외부 디렉터리 연결 경로 거절 확인 |
| 빌드 | `bootJar` 성공 |

신뢰도 연결 25개는 승인·해제·복수 후보·타 지역·미매칭·일반종·관측 없음, 당시 종 정보·진단·보고서 보존, 기업 거리 비공개, 권한 확인 순서, 실행 중 승인 변경의 동일 읽기 시점, 중간 삽입 오류·누락과 후속 단계 실패의 전체 롤백을 확인한다. 과거·이미 고정된 진단·다른 트랜잭션의 준비값·대표점/반경/입력 버전 불일치·손상된 요약도 거절한다.

전체 단위·통합·JAR HTTP 검사를 다시 실행해 위 결과를 확인했다. 위 결과에는 운영 진단 실행 API·문서 종명 추출·배포 브라우저 QA가 포함되지 않는다. 저장소에는 `scripts/smoke_test.py`가 없어 별도의 로컬 실행 JAR HTTP 검사로 확인했다.
