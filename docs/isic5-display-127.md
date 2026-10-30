# ISIC5 후보와 진단 당시 연결 표시 (S15P31C107-127)

## 범위와 기준

- 기준 develop: `ece2b24f06ddce01aebd02f13fef7e779e7555f2`.
- 기준 완성본: `terre-complete`의 `c893701e3a97df524201c342f4a52a82acd377a5`.
- Jira 107의 검색·사업장 조회 계약을 화면에 연결한다. 회사 원본 파일을 읽거나 압력값을 변경하지 않는다.
- 수동 후보 확정이나 확인 근거 등록은 포함하지 않는다. 실제 HTTP·배포 연결은 QA120/109에서 별도로 확인한다.

완성본의 `IndustryPicker` → `IndustryMappingInfo`는 현재 후보를 표시한다. 백엔드의
`SiteReferenceRepository` → `Isic5MappingService` → `Isic5MappingRepository`가 활성 자료와
후보·출처를 함께 읽는다. 팀 저장소는 같은 정보를 `IndustryDetails.industryMapping` 및
`SiteDetails`/`SiteDetailResponse.industryMapping`으로 이미 반환하므로 재검색하지 않는다.
등록·수정 시에는 기존 KSIC 코드만 저장하며 읽기용 후보·출처를 요청에 넣지 않는다.

완성본의 `AssessmentService.run`은 `DiagnosisSummary.IndustryNote.industryMapping`에
진단 당시 연결을 담고, `AssessmentRepository.insert`가 summary JSON을 저장한다.
조회는 `AssessmentRepository.find` → `AssessmentResultService.view`를 거쳐 저장된 summary를
반환하고 `Diagnosis`가 이를 표시한다. 본 화면도
`Assessment.summary.industry.industryMapping`만 진단 당시 값으로 사용한다.
이 필드가 없는 과거 결과는 현재 사업장의 매핑으로 보충하지 않는다.

## 표시 및 보존

- 단일 후보: 서버의 `AUTO_MAPPED`와 `mappedCode`를 자동 연결로 표시한다.
- 복수 후보: 모든 코드·명칭을 표시한다. `mappedCode=null`과 사업활동 확인 필요 상태를 유지한다.
- 19후보도 자르지 않는다. 후보 명칭의 쉼표로 문자열을 분리하지 않는다.
- `UNMAPPED`, 연결 자료 누락, 잘못된 응답을 구분한다. 잘못된 응답에서 자동 연결을 추정하거나 일부 후보만 골라 쓰지 않는다.
- 출처에는 응답의 적용 자료명·버전·원천별 기준을 표시한다. 없는 기준일을 만들어 붙이지 않는다.
- 현재 입력과 진단 결과의 제목을 각각 ‘현재 국제 업종 연결’, ‘진단 당시 국제 업종 연결’로 구분한다.
- 기존 `isicCodes/isicNames/multiIsic`는 ISIC Rev.4 압력 근거다. ISIC Rev.5 연결을 새로운 압력 산정 근거로 표시하지 않는다.
- 공정·규모·원료·면적·도형·발전원 요청 및 저장 성공 후 진단 실패 처리는 기존 경로를 유지한다.

## 자체 검사와 실제 연결 확인

`frontend`에서 `npm run test:isic`은 합성 응답·개발용 mock·서버 렌더를 사용한다.
단일/복수/19후보, 검색 결과와 선택 부품, 등록·수정 후 목록/상세 재조회,
다른 업종 변경·해제, 누락·오류, 진단 당시 출처와 과거 누락 기록,
기존 입력·압력·최신성·저장 및 진단 실패를 검사한다.
전체 회귀는 `npm test`, 정적 검사는 `npm run typecheck`, `npm run lint`, `npm run build`다.

이는 실제 브라우저의 클릭·레이아웃이나 HTTP·DB 성공의 증거가 아니다. QA120/109에서는
아래를 확인한다.

1. 활성 자료 적용 후 검색 → 단일/복수 후보 선택 → 등록/수정 → 재조회·새로고침을 수행한다.
2. 19후보 전체와 원천별 출처·적용 버전이 같은 응답 기준인지 확인한다.
3. 진단을 만든 뒤 활성 매핑 버전을 바꾼다. 현재 입력은 새 자료, 과거 결과는 진단 당시 자료여야 한다.
4. 새 기록에는 전체 후보·상태·버전·출처가 저장되고, 구 기록의 누락 필드는 현재 값으로 채워지지 않아야 한다.
5. 같은 입력의 압력값·출처와 공정·규모·원료·면적·도형·발전원이 유지되는지 확인한다.
6. 저장 실패는 기존 입력·진단을 보존하고, 저장 성공/진단 실패는 저장한 입력과 과거 결과를 구분해야 한다.
