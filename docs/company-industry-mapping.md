# 공식 KSIC–ISIC 연결 갱신 (S15P31C107-107)

2026-10-29 작업 요청으로 확정한 범위다. 고객사 회신과 [104번 인계](ksic-isic-audit-104.md)를
기준으로 기존 Java 대조표 코드를 재사용한다. 현재 국제 업종과 KSIC 연결을 ISIC5로 갱신하고,
KSIC별 압력·발전원 자료와 기존 ISIC4 당시의 ENCORE 근거는 보존한다.
독립 ISIC5 관리 표·관리자 업로드/버전 활성화 API·수동 후보 확정 화면은 추가하지 않는다.
기존 Jira 설명에 남은 전용 관리 시스템 범위와 이번 구현 범위를 구분한다.

## 실행과 재사용

- 기존 `COMPANY_DIR` 대조표로 업종을 준비한 뒤 `COMPANY_MAPPING_FILE`에 승인된 공식 XLSX를 지정한다.
  이미 DB에 업종이 있으면 공식 파일만 지정할 수 있다. 경로는 서버 프로세스 기준이며 절대경로를 권장한다.
- 컨테이너는 [기존 원본 공급 절차](company-workbook.md)에 맞춰 읽기 전용 파일과
  `COMPANY_MAPPING_FILE` 환경 변수를 함께 전달해야 한다. 현재 Compose에는 자동 연결하지 않는다.
- 비어 있으면 공식 매핑을 실행하지 않는다. 회사 원본은 Git·이미지에 넣지 않으며 원본 파일을 수정하지 않는다.
- 서버 시작 순서는 기존 대조표 적용 후 공식 매핑 적용이다. 지정한 파일의 동일 바이트로 검증과 SHA-256을 계산한다.
- 같은 폴더에 두어도 명시한 공식 매핑 파일은 기존 대조표 자동 선택에서 제외한다.
  공식 파일명에 `대조표`가 들어가거나 기존 파일보다 최신이어도 전체 대조표로 잘못 읽지 않는다.
- 기존 `WorkbookTable`과 `CompanyWorkbookValidator.validateMappings`의 셀·코드·명칭·참조 검증을 함께 사용한다.
  기존 `ApplyCompanyWorkbookService`에 매핑 적용 메서드를 추가하고 국제 업종/연결 저장 메서드를 공유한다.
- 공식 매핑 적용은 압력·발전원·이슈·공시 저장과 활성 버전 전환을 호출하지 않는다.
- 동시 실행은 기존 DB 트랜잭션 잠금으로 직렬화한다. 중간 실패는 명칭·연결·적용 이력까지 전체 롤백한다.

```powershell
$env:COMPANY_MAPPING_FILE = '<승인된 공식 연계 XLSX 절대경로>'
# DB 접속과 기존 대조표 공급 설정은 기존 실행 절차를 따른다.
cd backend
.\gradlew.bat bootRun
```

공식 파일을 적용하려면 DB의 `scheme=KSIC11` 업종과 파일의 업종 집합이 일치해야 한다.
미등록 코드나 파일에서 빠진 기존 업종이 있으면 전체 적용을 거절한다. 업종을 임의 생성하거나,
누락된 업종의 후보를 지우거나, 기존 ISIC4 후보를 ISIC5 후보처럼 대신 사용하지 않는다.
이 제약은 전국 전체 목록을 제공하는 이번 자료의 계약이며 일부 업종만 있는 부분 파일은 지원하지 않는다.

## 읽기와 후보 판정

`KSIC11_ISIC5_MASTER`의 `ksic11_code`, `ksic11_name_ko`, `isic4_code`, `isic5_code`,
`isic5_title_un`을 읽고 `mapping_status` 또는 `requires_activity_detail`을 검사한다.
`KSIC11_SUMMARY`와 `REVIEW_REQUIRED`의 업종 대상·후보 수·후보 코드 목록·제공 상태를
MASTER의 실제 고유 후보 집합과 대조한다. 후보 목록 구분자는 원본 계약의 `|`다.

| KSIC별 서로 다른 ISIC5 코드 수 | 응답 상태 | mappedCode | requiresActivityDetail |
|---|---|---|---|
| 1 | AUTO_MAPPED | 유일한 후보 | false |
| 2 이상 | REQUIRES_ACTIVITY_DETAIL | null | true |
| 0 | 파일 적용 거절 / 조회 자료 없음은 UNMAPPED | null | false |

- 후보 수는 원본 행 수나 ISIC4 경로 수가 아니다. 여러 ISIC4 경로가 같은 ISIC5에 도달하면 후보는 하나다.
- 각 고유 KSIC–ISIC5 쌍은 기존 `industry_isic` 한 행에 저장한다. 원본 중간 코드·행 번호는 모두 이력에 보존한다.
- 같은 KSIC–ISIC4–ISIC5 경로의 정확한 반복은 오류다. 같은 코드의 명칭 충돌도 거절한다.
- 후보는 코드순으로 표시하되 정렬 순서를 선택 우선순위로 해석하지 않는다. 복수 후보를 첫 코드로 확정하지 않는다.
- 새 파일에서 단일→복수가 되면 현재 응답의 mappedCode는 null이 된다. 복수→단일이면 새 유일 후보를 반환한다.
- 최종 확정은 기업의 실제 사업활동 확인 이후의 별도 절차다. 이번에는 최종 선택 필드나 자동 선택 저장을 추가하지 않는다.
- 4711은 회사가 승인한 두 원문 표기만 `Non-specialized retail sale with food, beverages or tobacco predominating`으로
  정규화한다. 다른 이름을 임의로 보정하지 않는다.
- 입력은 10MiB, ZIP 압축 해제 합계는 100MiB 이하다. 기존 셀 검증의 5,000행 제한과 256열 제한을 적용하고
  수식·오류 셀을 거절한다. 코드의 앞자리 0을 보존하고 소수·Boolean·자리 초과를 코드로 바꾸지 않는다.
- 서비스 직접 호출도 `IndustryMappingWorkbook.validated()`로 같은 후보·참조·경로 무결성을 다시 검사한다.

## 기존 표와 근거 보존

기존 Flyway는 수정하지 않고 V15에서 기존 표의 두 칸만 보완한다.

| 기존 표 | 보완 |
|---|---|
| isic | `revision` 추가. 기존 값은 4, 공식 갱신 값은 5 |
| table_version | `metadata` JSONB 추가. 출처·연계 경로·기존 ISIC4/ENCORE 근거 기록 |

기존 `isic`·`industry_isic` 갱신 SQL을 재사용한다. 차수가 바뀌면 이름을 승인 자료 기준으로 교체해
같은 숫자 코드의 옛 한글명이 새 영문명을 가리지 않도록 한다. 업종·사업장 식별자는 바꾸지 않는다.
연결이 없는 기존 국제 업종 행을 통째로 삭제하지 않으므로 `isic` 전체 건수와 현재 ISIC5 후보 수는 다를 수 있다.
서비스는 KSIC에 연결된 후보를 조회하고 차수를 응답한다.
차수가 바뀔 코드를 적용 대상 밖 업종이 공유하고 있으면 전체 적용을 거절한다.
대상 밖 업종의 기존 ENCORE 연결에 새 차수의 명칭이 붙는 변경을 허용하지 않는다.

공식 갱신 전에 당시 ISIC4 코드·명칭과 연결별 `encore_match`, `encore_row_id`, `version`, `ref_date`를
원형으로 보관한다. 새 ISIC5 연결의 ENCORE 필드로 복사하지 않는다.
출처와 당시 근거는 기존 `table_version`의 `kind=INDUSTRY_MAPPING`, `active=false` 적용 기록에 남긴다.
이 기록은 관리자 활성화 대상이 아니며 기존 압력·활동·공시의 유효 버전과 섞지 않는다.

`metadata`의 내용:

- `policy`: 적용 규칙 식별자
- `source_versions`: 고객이 지정한 출처별 버전
- `source_paths`: KSIC·중간 ISIC4·ISIC5·원본 행 번호의 전체 연계 경로
- `isic4_basis`: 최초 전환 전 국제 업종 목록과 ENCORE 연결의 `isics`·`links` 원형

같은 파일과 적용 규칙을 다시 실행하면 변경하지 않는다. 다른 파일로 갱신해도 최초 ISIC4 근거는 유지한다.
공식 적용 이후 기존 대조표를 재실행하거나 새 압력 대조표를 적용해도 `04_`의 ISIC4 연결로 현재 후보를
덮어쓰지 않는다. 압력 대조표 자체의 갱신 기능은 기존 계약을 유지한다.
원본 파일명·파일 경로·셀 값은 시작 로그나 안전한 오류 안내에 출력하지 않는다.

## 출처별 이력

- KSIC Rev.11 / 시행일 2024-07-01
- ISIC Rev.5 / 별도 시행일 미제공
- UN ISIC Rev.4 → Rev.5 Correspondence Table / 2025-01-17 업데이트본
- 매핑 경로: KSIC Rev.11 → ISIC Rev.4 공식 연계표 → UN ISIC Rev.4 → Rev.5 Correspondence Table
- 공식 자료를 연결한 Terre 2.0용 파생 매핑 데이터

자료 기준일과 실제 DB 적용 시각을 구분한다. 기존 압력값을 ISIC5로 재산정된 값으로 표시하지 않는다.

## 조회 계약

기존 `GET /api/v1/reference/industries?q=...`의 기존 응답 필드를 유지하고 다음을 추가한다.
`GET /api/v1/reference/industries/{code}`는 같은 후보 판정으로 KSIC 단건을 조회한다.
둘 다 기존 로그인 정책을 따르며 미등록/비KSIC 업종 단건 요청은 404다.

- `candidates`: `{code, title}` 목록 전체. 명칭에 쉼표가 있어도 문자열을 분리해 재구성하지 않는다.
- `mappingStatus`: AUTO_MAPPED / REQUIRES_ACTIVITY_DETAIL / UNMAPPED
- `mappedCode`: 후보가 정확히 하나일 때만 값
- `requiresActivityDetail`: 복수 후보 여부
- `isicRevision`: 연결의 차수. 자료가 없거나 차수가 혼재하면 null

KSIC 검색 결과의 최대 30개 제한은 KSIC 목록에만 적용한다. 각 업종의 후보 목록을 자르지 않는다.
사업장 재진입에서도 저장된 KSIC로 같은 단건 조회를 사용할 수 있다. 사업장 입력·과거 진단의 저장 값을
현재 매핑으로 덮어쓰지 않는다. 프런트 표시 및 실제 배포 QA는 별도 담당 계약으로 인계한다.

## 검증

합성 XLSX 단위 테스트와 별도 PostGIS의 임시 스키마로 아래를 확인한다.

- 후보 2·3·19개 저장과 미확정 상태, 조회 API의 31개 후보 전체 반환
- 여러 ISIC4 경로의 후보 중복 제거와 경로 원형 보존, 원본 순서 독립성, 단일↔복수 갱신
- 세 탭의 후보·상태 불일치·명칭 충돌·수식·형식·입력 한도 거절
- 동일 자료 재실행·동시 적용·중간 DB 실패 롤백
- 기존 압력·발전원·사업장·진단 스냅샷·기존 활성 버전·ENCORE 근거의 전후 동일성
- 예전 대조표가 공식 후보를 덮어쓰지 않는지, 차수 변경 시 옛 명칭이 남지 않는지
- 명시한 파일만 실행하는 시작 경로와 원본·예외 문구의 로그 미노출
- 같은 폴더의 더 최신 공식 매핑 파일이 기존 대조표로 선택되지 않는지

단위 테스트는 `./gradlew test`, 관련 DB 통합은 `./gradlew integrationTest --tests '*CompanyIndustryMappingIntegrationTest'
--tests '*ApplyCompanyWorkbookIntegrationTest' --tests '*IndustrySearchIntegrationTest'`, 실행 JAR은 `./gradlew bootJar`로 확인한다.
회사 원본은 Git 제외 위치에서만 사용하고 운영/개발 DB 대신 격리 환경으로 최종 대조한다.

### 2026-10-29 확인 결과

- 백엔드 전체 단위 테스트: 626개 중 624개 통과, 기존 Windows 링크 조건 2개 건너뜀. 실패·오류 없음.
- 위 세 종류의 PostGIS 통합 테스트: 58개 모두 통과. 실행 JAR 빌드 성공.
- 읽기가 승인된 회사 원본은 새 Java 파서로 읽기만 수행했다. KSIC 1,205개, ISIC5 462개,
  고유 연결 2,002쌍, 원본 연계 경로 2,028개를 확인했다. 단일 후보 업종 755개,
  복수 후보 업종 450개이며 최대 후보 수는 19개다. 모든 복수 후보 응답의 전체 후보와
  `mappedCode=null`, 4711 명칭 정규화, 원본 파일 미변경을 확인했다. 이 원본을 DB에 적용한 결과는 아니다.
- 합성 파일·별도 PostGIS/Redis와 실행 JAR로 실제 HTTP 요청 12개를 확인했다.
  로그인 전 접근 제한, 가입·로그인 쿠키, 검색·단건 조회의 19개 후보와 미확정 상태,
  단일 후보 자동 매핑, 없는 업종의 404, 사업장 저장 후 재조회를 검증했다.
  공식 파일을 기존 대조표와 같은 폴더의 더 최신 `공식대조표.xlsx`로 두고 실행했다.
  앱 재시작 뒤에도 업종·후보·압력·발전원 압력·적용 이력·사업장 내용이 같았고
  공식 적용 이력은 한 건으로 유지됐다.
- 개발/운영 DB에는 이 변경이나 회사 매핑 파일을 적용하지 않았다.
  프런트 화면과 배포 환경 확인은 이번 검증에 포함하지 않았다.
