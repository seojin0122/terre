# 보고서 스냅샷 · Excel 내보내기 (S15P31C107-71)

## 현재 구현 범위와 남은 선행

보고서 작업 저장, 커밋 이후 비동기 파일 생성, 상태·목록 조회, 기업 권한을 확인한 다운로드와 Excel 작성기를 구현했다. DB와 파일은 기존 보고서를 덮어쓰지 않는다. PDF 작성기는 85번에서 같은 `ReportExporter`와 저장 스냅샷을 사용한다.

**아직 71번 전체가 완료된 상태는 아니다.** 기준 develop `6cdb19b6a79cb3677a136e2a03d76cd52f765623`에는 59번의 공통 근거 조회·판정과 84번의 대응률·LEAP 집계 서비스가 없다. 이번 변경은 이 판정을 별도로 복제하지 않았다. 운영용 `ReportSnapshotSource` 구현은 아직 등록하지 않았으며, 생성 요청은 `503 REPORT_EXPORT_SOURCE_NOT_READY`로 답한다. 빈 자료나 대응률 0인 정상 보고서로 대신하지 않는다. 기존 프런트 화면은 이 오류를 생성 실패 안내로 표시한다.

59·84 코드가 develop에 반영되면 해당 공개 서비스를 호출하는 수집 어댑터를 연결하고 아래 수집 기준을 실제 자료 경로로 검사해야 한다. 이는 단순 배포 QA가 아니라 **남아 있는 구현 선행**이다. 이 상태를 완료·Ready MR로 취급하지 않는다.

## 기준과 재사용

- 팀 기준: 위 develop 커밋. 기존 `report_snapshot`·파일 형식·상태 enum·POI 의존성을 사용하며 마이그레이션은 추가하지 않았다.
- 완성본 원격 main: `c893701e3a97df524201c342f4a52a82acd377a5`.
- 확인한 로컬 완성본: `8762fc48d8c8303c6a22ae515eff955991dbe600`. 보고서 패키지는 원격 main과 같다.
- 완성본의 Excel 작성기와 출력용 이름·단위 처리만 재사용했다. 옛 인증·사용자 스키마, 별도 충족 계산, 현재 기준표로 과거 진단을 보충하는 조회는 복사하지 않았다.

## HTTP 계약

| 요청 | 결과 |
|---|---|
| `POST /api/v1/report/exports?org=` / `{format:"XLSX", framework:"TNFD", siteId:null}` | 생성 가능한 수집기가 연결된 뒤에는 202·QUEUED, 현재는 503·수집 준비 중 |
| `GET /api/v1/report/exports?org=` | 기업의 최근 20건, 생성 번호 역순 |
| `GET /api/v1/report/exports/{id}` | id·format·framework·siteId·status·message·createdAt·finishedAt·downloadUrl·fileName |
| `GET /api/v1/report/exports/{id}/file` | DONE 파일. 완료 전 409, 없거나 다른 기업 파일 404 |

`downloadUrl`·`fileName`은 DONE일 때만 준다. 서버 경로·저장 스냅샷 원문은 공개하지 않는다. 기업 담당자의 `org` 매개변수는 집계 대상을 바꾸지 않는다. 직원은 존재하는 기업을 골라야 한다. 첨부 지도의 `siteId`도 같은 기업의 삭제되지 않은 사업장이어야 한다. 집계는 항상 기업 전체다.

기존 `IssueAccessService`의 제한 상태를 사용한다. 전체 무료 정책이면 FREE 기업도 생성·다운로드할 수 있고, 유료 제한이 활성화된 기업은 402다. 권한 없는 다른 기업 파일은 요금제 판단 전에 404로 감춘다. PDF 요청은 작성기가 등록될 때까지 503·형식 준비 중이며 XLSX 파일을 PDF라고 반환하지 않는다.

## 수집기 연결 계약

`ReportSnapshotSource.capture(orgId, framework, siteId)`는 원본과 같은 JSON 구조의 Map을 반환한다. 수집부터 INSERT까지 하나의 REPEATABLE_READ 트랜잭션이다. 필수 최상위 키는 다음과 같다.

| 키 | 내용 |
|---|---|
| `generatedAt` | 생성 기준 시각 문자열 |
| `org`, `framework` | 기업 id·name / 공시 기준 code·name·version |
| `coverage` | total·fulfilled·explained·counts(SECURED/OBTAINABLE/CORP_INPUT) |
| `indicators` | 공시 항목·근거항목 정의, state·status·hint, evidence·explanation·사업장별 상태 |
| `leap` | basis·stages(name/disclosures/fulfilled/total/value) |
| `tableVersions`, `sources` | 생성 시점 기준표 판본과 출처 |
| `sites` | 기업의 모든 등록 사업장 입력과 유효 진단 상세 |
| `site`(선택) | 첨부 지도 맥락. sites 집계 범위를 줄이지 않음 |

저장할 때 JSON 구조를 독립 복사하고 소수는 BigDecimal로 유지한다. 파일 생성기는 그 DB 저장본만 읽는다. 요청이 롤백되면 작업을 큐에 넣지 않는다. QUEUED→RUNNING은 조건부 갱신으로 한 실행자만 획득한다. 완료·실패 상태와 본문은 나중 요청으로 덮어쓰지 않는다.

수집 어댑터가 지켜야 할 범위:

1. 59의 동일 근거 판정과 84의 동일 대응률·LEAP을 사용한다. 설명 완료는 대응률 분자에서 제외한다. 지표가 0개인 경우와 자료 수집 실패를 구분한다.
2. 삭제되지 않은 기업 전체 사업장을 포함한다. 선택 사업장과 다른 기업의 근거를 섞지 않는다.
3. 진단 입력 버전이 현재 사업장 입력 버전과 일치하는 진단만 포함한다. 과거 진단 자동 근거와 이름만 같은 다른 사업장 근거를 빌려오지 않는다.
4. 생성 시점 `industryMappingAtExport`와 진단 당시 저장된 `industryMappingAtAssessment`를 분리한다. 후보 전체·상태·판본·출처를 보존한다. 과거에 없는 매핑·압력 근거·종 등급을 현재 기준으로 채우지 않는다.
5. 진단의 압력·이슈·활동·반경·공간 근거와 당시 출처를 함께 고정한다. 회원·원본 관측 CSV·비공개 좌표·토큰은 넣지 않는다. 유료 잠금과 기업 소유권을 우회하지 않는다.
6. 숫자 근거는 `valueNum`·`unit`을 보존한다. 추정값은 `estimateValue`·`method`·`assumption`을 보존한다. 기존 reason 형식의 설명도 잃지 않는다.

## Excel과 파일 보존

시트는 요약(대응률·TNFD LEAP), 근거항목별 근거, 사업장 진단, 출처다. 사업장이 없는 과거 저장본에는 진단 시트가 없을 수 있다. 대응률은 `IFERROR(B5/B4,0)`으로 충족/전체를 계산하며 설명 완료를 더하지 않는다. 자료 자체가 누락되면 0으로 바꾸지 않는다.

신규·진단 당시 ISIC5 후보가 각각 19개여도 모두 출력한다. 숫자 근거는 Excel의 15자리 한계로 자릿수가 손실되지 않도록 문자열과 단위로 출력한다. 사용자 입력의 `=HYPERLINK(...)` 같은 문자열은 수식으로 실행하지 않는다. `PREDICTED`·`POTENTIAL` 모두 Potential로 출력한다.

파일은 `terre.upload-dir/report-exports/{orgId}/{id}.xlsx`에 저장한다. 임시 파일을 같은 디스크에 완성한 뒤 옮기며, 같은 번호의 기존 파일은 거절한다. 저장소 내부에서 임시 파일을 정리한다. DONE 파일을 다시 받을 때 현재 자료나 기준표를 재조회하지 않는다.

## 검사와 남은 확인

- 단위 검사: Excel 재개봉, 계산식, 여러 사업장, 각 19후보, 추정 사유, 0/누락, 수식형 문자열, 소유권, 유료 제한, 커밋 후 실행, 파일 실패, 완료 파일 보존.
- 격리 DB 검사: 전용 PostGIS의 임시 스키마와 합성 수집기만 사용한다. 실제 저장소·worker·파일·Excel·HTTP 직렬화를 연결한다. 합성 수집기 통과는 59·84의 실제 수집 정확성 통과를 의미하지 않는다.
- 남은 구현: 운영용 수집 어댑터와 공통 서비스 연결 및 버전·근거 제외 회귀.
- 남은 통합 QA: 실제 배포에서 66 화면 생성·다운로드(116), 원본 변경 후 보존(117), 최종 흐름(109).
- 현재 작업 큐는 프로세스 메모리다. 비정상 종료된 QUEUED/RUNNING 작업의 자동 재개는 구현하지 않았다. 이를 운영 복구 완료로 보고하지 않는다.

검사 명령과 실제 결과는 작업 보고서에 별도로 기록한다. 공유 배포 DB·계정·사업장·기존 파일은 시험용으로 수정하지 않는다.

## 이번 자체 검사 결과 (2026-11-03)

`backend`에서 `gradlew.bat test integrationTest --tests '*ReportExportIntegrationTest' bootJar --console=plain`을 실행해 성공했다.

- 단위: 총 1,000건 중 997건 실행 성공, 실패·오류 0. 기존 다른 기능 검사 3건은 건너뜀(Windows 심볼릭 링크 조건 2건, 기존 SiteNearbyController 비활성 검사 1건). 신규 보고서 단위 35건은 모두 실행했다.
- 격리 DB·MockMvc 통합: 11건 실행 성공, 실패·오류·건너뜀 0. 공통 수집기는 합성 자료로 대체했다. 실제 수집/판정/대응률 정확성과 실제 배포 HTTP·JWT 동작은 이 성공 범위에 포함하지 않는다.
- `bootJar`와 `git diff --check` 성공. GitLab CI는 실행하지 않았다(push·MR 없음).
- Excel 대응률은 수식과 미리보기용 계산 결과를 함께 저장한다. 파일을 다시 열어 추가 재계산 없이 4/10=40%를 읽는 회귀도 포함한다.
- 저장소에서 지시한 `scripts/smoke_test.py`는 이 develop에 존재하지 않는다. 해당 명령을 실행했다고 보고하지 않으며 이번에는 격리 DB·MockMvc HTTP 계층 검사로 자체 경로를 확인했다.

검사 로그와 JUnit 사본: `C:/Users/SSAFY/Documents/Codex/2026-10-15/new-chat-2/work/task71-20261103/`.
