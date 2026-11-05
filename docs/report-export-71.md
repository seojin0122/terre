# 보고서 스냅샷 · Excel 내보내기 (S15P31C107-71)

## 구현 범위와 기준

기준 develop `ce1087eb`의 59번 근거항목 조회·판정과 84번 대응률 서비스를 운영 수집기 `ReportSnapshotCaptureService`에 연결했다. 요청 시점의 기업 전체 자료를 DB에 고정하고, 커밋 후 비동기로 Excel을 생성한다. 작업·파일·기존 저장본은 후속 요청으로 덮어쓰지 않는다.

이전 develop `6cdb19b6`에서는 59·84가 없어 수집 준비 중(503)으로 중단했다. 이는 과거 상태이며, 현재 XLSX의 정상 경로에는 운영 수집기가 등록되어 있다. 자료 누락·잘못된 수집 결과를 빈 정상 보고서로 대체하지 않는 방어는 유지한다.

- 완성본 기준: 원격 main `c893701e3a97df524201c342f4a52a82acd377a5`.
- 기존 `report_snapshot`·형식·상태 enum·POI를 재사용하며 마이그레이션은 추가하지 않았다.
- 완성본의 Excel 출력 구조와 표기를 재사용하되, 옛 사용자 스키마·별도 충족 계산·현재 자료로 과거 진단을 채우는 조회는 복사하지 않았다.
- PDF 작성기는 85번 범위다. 같은 `ReportExporter`와 저장 스냅샷을 사용하도록 경계를 분리했다.

## HTTP 계약

| 요청 | 결과 |
|---|---|
| `POST /api/v1/report/exports?org=` / `{format:"XLSX", framework:"TNFD", siteId:null}` | 유효한 요청이면 202·QUEUED, 커밋 후 파일 생성 |
| `GET /api/v1/report/exports?org=` | 기업의 최근 20건, 생성 번호 역순 |
| `GET /api/v1/report/exports/{id}` | id·format·framework·siteId·status·message·createdAt·finishedAt·downloadUrl·fileName |
| `GET /api/v1/report/exports/{id}/file` | DONE 파일. 완료 전 409, 없거나 다른 기업 파일 404 |

`downloadUrl`·`fileName`은 DONE일 때만 주며 서버 경로·저장 스냅샷 원문은 공개하지 않는다. 기업 담당자는 자기 기업만 조회한다. 직원은 존재하는 기업을 선택해야 한다. 선택한 `siteId`도 그 기업의 사업장이어야 한다. 이 값은 첨부 지도 맥락이며, 보고서 집계를 해당 사업장으로 좁히지 않는다.

`IssueAccessService`의 제한 상태를 따른다. 전체 무료 정책이면 FREE 기업도 생성·다운로드할 수 있고, 유료 제한이 적용된 경우 402다. 다른 기업 파일은 요금제 판단 전에 404로 감춘다. PDF 작성기가 없으면 503·형식 준비 중으로 응답하며 XLSX를 PDF로 위장하지 않는다.

## 운영 수집기와 저장 계약

`ReportSnapshotSource.capture(orgId, framework, siteId, Viewer)`는 요청에서 확인한 회원 번호·역할·소속을 전달받는다. 수집을 위해 CORP나 관리자 권한을 만들어 내지 않으며, 사업장·진단·종 조회에도 실제 Actor를 전달한다. 수집부터 INSERT까지 같은 REPEATABLE_READ 트랜잭션이다.

| 키 | 저장 내용 |
|---|---|
| `generatedAt` | 생성 기준 시각 |
| `org`, `framework` | 기업 id·name / 출력 공시 기준 code·name·version |
| `coverage` | 84번 summary의 total·fulfilled·explained·counts·pct |
| `indicators` | 59번 items의 정의·분류·상태·실제 근거·설명 사유·사업장별 상태 |
| `leap` | TNFD items의 동일 판정을 L/E/A/P로 묶은 요약과 기업 전체 사업장 면적 |
| `tableVersions`, `sources` | 생성 시점 기준표·참고 자료 출처와 저장된 진단 당시 근거 |
| `referenceSourcesAtExport` | 생성 시점 `data_source`의 기관·이용 조건·기준·용도·주소 원문. 과거 진단 판본과 구분 |
| `sites` | 기업 전체 등록 사업장 입력과 유효한 최신 진단의 저장 상세 |
| `site`(선택) | 첨부 지도 맥락. `sites`의 모집단을 줄이지 않음 |

판정은 공통 서비스에서 가져오며 수집기가 다시 계산하지 않는다. 설명 완료는 대응률 분자에 더하지 않는다. GRI 등 다른 공시 기준으로 출력해도 LEAP은 TNFD 항목으로 만든다. JSON을 독립 복사할 때 소수는 BigDecimal로 유지한다.

### 진단·매핑·출처의 시점 구분

- 현재 입력 버전과 일치하는 최신 진단만 상세에 포함한다. stale 진단은 기본 사업장 정보와 재진단 안내만 남기고 상세·종 자료를 읽지 않는다.
- 압력·이슈·추천 활동·반경·공간 요약은 진단 저장본에서 가져온다. 현재 업종표나 공간 자료로 당시 결과를 다시 만들지 않는다.
- `industryMappingAtExport`는 생성 시점의 분류 연결이다. `industryMappingAtAssessment`는 진단 당시 저장된 연결이며, 후보 전체·판본·출처를 분리해 보존한다. 현재 분류 연결을 과거 압력 산정 근거로 바꾸지 않는다.
- 팀 진단에는 보호지역 상세 명단이 저장되지 않아 `protectedAreas`는 null이다. 당시 `protectedLayerAvailable`과 `nearestSensitiveAreaM`은 보존하고, 상세 목록 미보존을 출력한다. 현재 nearby 조회로 명단을 보충하지 않는다.
- 종은 저장된 진단의 기준 반경·등급 자료만 사용한다. 보존되지 않은 목록은 null로 두며 현재 종 기준표·관측 자료로 채우지 않는다. 원본 관측 CSV·종 관측 좌표·관측별 정밀 거리는 내보내지 않는다. 사업장 위치와 진단의 최근접 민감 지역 거리와는 구분한다.
- 공개 출처 목록(`data_source`)은 생성 시점 참고 자료로 구분하고, 진단·근거에 저장된 출처는 당시 근거로 구분한다. 현재 공개 출처를 과거 진단에 사용한 자료라고 소급하지 않는다. 두 자료 모두 수집 시점에 고정하여 파일 생성 중 재조회하지 않는다.

## Excel과 파일 보존

시트는 요약, 근거항목별 근거, 사업장 진단, 출처다. 사업장이 없으면 진단 시트가 없을 수 있다. 전체 항목이 양수일 때 대응률 수식 `IFERROR(B5/B4,0)`과 미리보기용 계산 결과를 저장한다. 전체 항목이 0이거나 수치가 없으면 ‘데이터 없음’이며, 항목은 있으나 충족이 0이면 실제 0%다.

사업장별 근거·설명·미충족 상태를 각각 표시한다. 근거가 있는 사업장의 빈 안내 행을 중복 생성하지 않는다. 이슈 그룹은 우선 확인·확인·참고·산정 불가로 표시한다. 생성 시점·진단 당시 ISIC5 후보가 각각 19개여도 모두 출력한다.

숫자 근거는 Excel의 15자리 제한으로 자릿수가 사라지지 않도록 문자열과 단위로 출력한다. 0·누락을 구분하고 추정값의 방법·가정·기존 사유도 보존한다. 시각 표기는 소수초만 생략하고 시간대는 유지한다. `PREDICTED`·`POTENTIAL`은 모두 Potential로 표시한다. `=HYPERLINK(...)` 같은 사용자 입력은 수식으로 실행하지 않는다.

파일 경로는 `terre.upload-dir/report-exports/{orgId}/{id}.xlsx`다. 임시 파일을 완성한 뒤 같은 디스크에서 옮기며, 기존 파일은 덮어쓰지 않는다. 요청 롤백 시 작업을 큐에 넣지 않는다. QUEUED→RUNNING 조건부 갱신으로 중복 실행을 막고, 파일·완료 상태·실패 상태를 보존한다. DONE 다운로드는 현재 자료나 기준표를 재조회하지 않는다.

## 검사 범위와 남은 QA

아래는 검사 코드와 실행 명령이다. 최종 실행 결과·로그·CI는 작업 보고서에 별도 기록하며, 테스트 존재를 통과 증거로 취급하지 않는다.

- 단위 검사: 실제 Actor 전달, 기업 전체 집계, GRI/TNFD 분리, stale 제외, 현재/당시 매핑, 0·null·정밀값·시각, 사업장별 근거, 후보 19개, 추정 사유, 수식형 입력, 파일 실패·보존.
- `ReportSnapshotCaptureIntegrationTest`의 3개 시나리오는 실제 59·84 서비스와 운영 수집기를 연결한다. 합성 자료를 넣은 격리 DB에서 같은 모집단, TNFD LEAP·19후보, 수집 후 변경에도 저장본·지연 생성 파일·기존 다운로드가 유지되는지를 확인한다. 인증 토큰 저장소와 실행 시점은 대역이다.
- 기존 `ReportExportIntegrationTest`의 11개 시나리오는 수집기를 합성 Map 대역으로 바꾼다. 실제 DB 작업·worker·파일·HTTP 직렬화·권한·실패·롤백을 검사하지만, 운영 수집기의 정확성 검사는 아니다.

`backend`에서 실행한다. 통합 검사는 전용 `terre_tiles_test` DB와 테스트별 임시 스키마·파일만 사용하며 공유 배포 자료를 수정하지 않는다.

```powershell
.\gradlew.bat test bootJar --console=plain
.\gradlew.bat integrationTest --tests '*ReportExportIntegrationTest' --tests '*ReportSnapshotCaptureIntegrationTest' --console=plain
git diff --check
```

전체 통합 검사를 실행할 때는 CI와 같은 `SPRING_APPLICATION_JSON={"spring":{"datasource":{"hikari":{"maximum-pool-size":5,"minimum-idle":0}}}}`를 사용한다. 여러 Spring 컨텍스트의 기본 연결 풀이 동시에 열려 시험 DB 연결 상한에 닿는 것을 방지하는 검사 전용 설정이다.

11/4 격리 환경에서 전체 통합 검사 601건 중 600건을 실행해 실패·오류 없이 마쳤다. 실제 FastAPI URL이 필요한 기존 스크리닝 검사 1건은 건너뛰었다. 별도 loopback HTTP 서버에서 실제 가입·로그인/JWT·Redis 쿠키 인증, 근거 입력, 대응률, 파일 생성·다운로드, 타 기업 404·비로그인 401, 원본 변경 후 파일 보존을 31회 요청으로 확인했다. HTTP 검사에서는 스크리닝 서비스를 실행하지 않았으며 스크리닝 기능의 동작을 통과로 주장하지 않는다.

남은 범위는 PDF 작성기(85), 실제 배포의 화면 생성·다운로드(116), 원본 변경 후 보존(117), 최종 흐름·종료 판정(109)이다. 현재 큐는 프로세스 메모리이며, 비정상 종료된 QUEUED/RUNNING 작업의 자동 재개는 구현하지 않았다. 이를 운영 복구 완료로 보고하지 않는다.

이전 11/3 검사 기록은 `work/task71-20261103/`에 있다. 당시 합성 수집기 검사 결과이며 이번 운영 수집기 연결 변경의 최종 결과로 재사용하지 않는다. 현재 develop에는 `scripts/smoke_test.py`가 없으므로 해당 명령 실행을 주장하지 않는다.
