# 회사 자료 종합 검토·보완 작업 제안 — S15P31C107-135

## 범위와 기준

2026-11-03 추가 요청: PDF의 사진도 검토하고, 회사가 서비스에 등록한 자료 전체를 종합해 추가로 확인·보완할 작업을 제안한다. API·DB·화면 연동 계약까지 구현하며 전용 화면은 만들지 않는다. 로컬 회사 원본 폴더를 자동 수집하지 않는다.

회사가 선택한 공시 기준의 활성 항목과 현재 사업장을 기준으로 요청한 기간을 검토한다. 사업장 등록값, 등록 근거, 미해당·미측정·추정 설명과 개선 계획, 모든 근거 업로드, 프로젝트에 저장된 문서, 진단 스냅샷, KPI·측정값, 과거 보고서, 종 관측/후보의 집계·검토 상태를 함께 읽는다. 원문에 대한 사람의 확인과 기존 대응률/충족 판정은 별도로 유지한다.

- 파일은 업로드 회사·프로젝트 소속을 다시 확인하고 공유 업로드 폴더 안에서만 연다. 회사별 원문 경로는 응답·모델 입력에 노출하지 않는다.
- PDF는 기존 문서 분석·중복 방지 코드를 재사용한다. 프로젝트 문서도 같은 PDF 분석기에 보낸다. PDF 외 파일, 사라진 파일, 실패·처리 중인 문서는 `issues`와 `documentResults`에 남긴다. 아직 읽지 못한 자료가 있는데 전체 자료를 검토했다고 표시하지 않는다.
- 근거 분류 `CORP_INPUT` 자체는 자료 없음이 아니다. 실제 값·파일 연결을 확인한다. 과거 보고서·이전 입력 버전 진단은 현재 근거로 승격하지 않는다.
- 사진은 `VISUAL_UNVERIFIED`, PDF 후보는 `PREDICTED`다. 촬영 시점·사업장·조치 완료를 임의 확정하지 않는다. 다른 파일에 근거가 있으면 먼저 재사용을 확인한다.
- `NOT_FOUND`는 등록 자료에서 찾지 못했다는 뜻이며 회사가 실제로 하지 않았다는 판정이 아니다. 미측정은 0이 아니다. 기존 설명과 계획을 무시한 같은 작업 요청을 피한다.
- 실행 전 입력과 파일 지문을 보존하며 처리 중 바뀐 자료를 같은 결과에 섞지 않는다. 현재 입력과 달라지면 `sourceChanged=true`다. 과거 진단·보고서에 현재 제안을 소급 저장하지 않는다.

## API

모든 응답은 `Cache-Control: no-store`다. 시작은 CONSULTANT·ADMIN만 가능하고, CORP는 자기 기업 결과만 조회할 수 있다. 타기업·없는 결과는 404다.

| 요청 | 용도 |
|---|---|
| `POST /api/v1/organizations/{orgId}/evidence-reviews` | 검토 시작·같은 입력 재사용·재시도 |
| `GET /api/v1/organizations/{orgId}/evidence-reviews` | 해당 기업 최근 20개 검토 요약 |
| `GET /api/v1/evidence-reviews/{id}` | 진행 상태·보완 작업·출처 조회 |
| `GET /api/v1/evidence-reviews/{id}/documents/{kind}/{documentId}/pages/{page}` | 등록 PDF 원문 페이지 JPEG, 동일 소속·스냅샷 지문 확인 |

시작 요청(예시는 합성 값):

```json
{"periodStart":"2026-01-01","periodEnd":"2026-12-31","retry":false}
```

두 날짜는 필수이고 시작일이 종료일 뒤면 400이다. `retry` 생략/null은 false다. 회사의 선택 기준·활성 항목이 없으면 400으로 선택을 요청한다. 처리 중이면 202, 이미 끝난 같은 입력이면 200이다. 같은 기업의 다른 입력 검토가 진행 중이면 409다. 동시 실행 여유가 없으면 실패 상태를 보존하고 503이다. HTTP 200만으로 분석 완료/성공을 판정하지 않는다.

목록은 `id / orgId / status / phase / periodStart / periodEnd / analyzerVersion / attempts / errorCode / createdAt / updatedAt`만 반환한다. 출처·후보·보완 작업과 현재 자료 비교 결과는 상세 조회에서 읽는다. 목록·진행 상태 조회에는 현재 파일 전체를 읽지 않는다. 미리보기에는 해당 원문의 권한과 지문 검사만 적용한다.

## 화면에서 읽는 응답

| 필드 | 계약 |
|---|---|
| `id / orgId / analyzerVersion / attempts` | 실행 식별자·소속·분석 버전·시도 횟수 |
| `periodStart / periodEnd / createdAt / updatedAt` | 검토 기간·입력 확보 시각·진행 갱신 시각 |
| `status` | `PROCESSING / SUCCEEDED / PARTIAL / FAILED` |
| `phase` | `DOCUMENTS / REVIEW / DONE` |
| `sourceChanged` | 검토 입력과 현재 자료가 같으면 false, 달라졌거나 현재 자료가 스냅샷 한도를 넘었으면 true, 처리 중이거나 현재 자료 비교에 실패했으면 null |
| `coverageComplete` | 전체 분석 처리가 성공했고 입력 변경이 없을 때만 true. 공시 충족률과 무관 |
| `requiresHumanReview` | 항상 true |
| `errorCode / issues` | 고정 실패 코드·누락/미지원/미처리 문서 및 종합 분석 한도 문제 |
| `targets[]` | `indicator`(문서 분석의 항목 정의 DTO)와 `evidenceRule` |
| `sites[]` | `id / name / revision` — 검토 당시 사업장 |
| `documents[]` | `ref / id / kind / fileName / fingerprint / previewBaseUrl` |
| `sources[]` | `ref / kind / content / current / verification / siteId / state / indicatorId` |
| `documentResults[]` | `ref / status / analysisId / errorCode / candidates[]` |
| `findings[]` | 항목·사업장별 평가와 추가 작업 제안 |

`kind`는 문서에서 `UPLOAD / PROJECT_DOCUMENT`다. 문서는 100개 항목씩 분석하므로 결과 `ref`는 `UPLOAD:8#0`처럼 배치 번호가 붙는다. `candidates`의 계약은 [PDF 분석](pdf-evidence-screening.md)과 같다. 사진 미리보기 URL도 해당 결과의 실제 소속/원문 페이지로 연결된다. 파일 지문이 달라지면 이전 검토의 미리보기로 새 파일을 보여 주지 않고 404다.

`sources.ref`는 사업장 등록 `site:7`, 등록 근거 `evidence:1`, 설명 `explanation:2`, 진단 `assessment:3`, 모니터링 `monitoring:4`, 과거 보고서 `report:5`, 프로젝트 집계 `project:6`, 문서 후보 `pdf:UPLOAD:8#0:0` 형식이다. `content`는 검토 당시 구조화 자료의 JSON 또는 문서 후보의 출처·인용·사진 관찰 텍스트다. `current=false` 자료는 과거/이전 입력 시점이다. `findings.sourceRefs`는 반환된 `sources.ref`로 모두 해석할 수 있다. 다른 회사 출처나 없는 출처는 거절한다.

`SITE_REGISTRATION`은 `siteId`가 가리키는 활성 사업장의 `USER_RECORDED` 등록 사실이다. `content`에는 당시 사업장 이름, 업종 코드·이름, 지역 코드·이름, 위도·경도, 면적(ha), 경계 유무, 공정·규모·원료·활동 메모·발전원 코드가 들어간다. 미등록 값은 null이다. 사업장별 항목에는 해당 사업장 등록값만 전달하며, 삭제·타기업 사업장은 제외한다. 이 출처만으로 지도·진단·관측 결과 또는 공식 근거 충족 여부를 확인할 수 없다.

`findings` 예시:

```json
{
  "indicatorId":201, "siteId":12, "assessment":"PARTIAL",
  "summary":"1~9월 기록은 있으나 연말까지의 자료 확인이 필요합니다.",
  "missingFacts":["10~12월 실적"], "sourceRefs":["pdf:UPLOAD:8#0:0"],
  "task":{"kind":"COMPLETE_PERIOD","title":"연간 기간 보완 확인",
    "description":"기존 기록을 재사용하고 나머지 기간 자료를 확인해 주세요.",
    "priority":"MEDIUM","suggested":true}
}
```

`assessment`는 `SUPPORT_FOUND / PARTIAL / NOT_FOUND / EXPLICIT_GAP / EXPLAINED / UNCLEAR`다. `SUPPORT_FOUND`는 관련 자료 발견을 뜻하며 `FULFILLED / VERIFIED`가 아니다. `EXPLAINED`도 검토 전 설명 발견이며 공식 설명 완료 판정을 갱신하지 않는다.

`task.kind`는 `VERIFY_EVIDENCE / REQUEST_DOCUMENT / COMPLETE_PERIOD / CONFIRM_SCOPE / CONFIRM_IMPLEMENTATION / MEASUREMENT_PLAN / UPDATE_ANALYSIS / REVIEW_EXPLANATION`, `priority`는 `HIGH / MEDIUM / LOW`다. 관련 근거가 충분히 발견된 항목은 task=null일 수 있다. 나머지는 검토/보완 제안을 포함한다. 작업 담당자·기한을 만들거나 실제 액션/프로젝트 표에 등록하지 않는다. 법적 이행 의무를 확정하지 않는다.

화면은 처리 중 진행 상황과 미처리 자료를 먼저 표시하고, 항목/사업장별 제안→부족한 내용→출처→원문 순으로 연결한다. 사진 해석·과거 자료·사유/계획을 따로 표시한다. 입력이 달라진 검토는 이전 시점 결과임을 알리고 다시 검토하도록 안내한다.

## 중단·재시도·한도

`company_evidence_review`만 추가한다(V23). 기존 evidence·indicator_explanation·assessment·report_snapshot·관측·액션 표는 수정하지 않는다. 입력 스냅샷과 문서/항목별 결과를 JSONB로 보존한다.

입력 전체 지문·기업 고유 제약, 짧은 트랜잭션의 실행 확보/180초 임대, 토큰 검사로 중복을 막는다. 외부 호출 동안 DB 트랜잭션을 잡지 않는다. 각 문서 호출 전과 문서/종합 배치 뒤 진행과 임대를 갱신한다. 만료된 토큰은 진행 저장을 하지 못한다. 별도 스케줄러 없이 최대 2개를 즉시 실행한다. 오래 대기하다 임대가 만료되는 일을 피하도록 실행 여유가 없으면 503으로 재시도를 안내한다.

실패/만료 실행은 같은 POST로 재시도한다. PARTIAL은 `retry=true`로 재시도한다. 성공한 문서 배치는 다시 호출하지 않고 미완료 문서·종합 검토를 다시 수행한다. 이미 성공한 같은 입력은 재사용한다. 서버 재기동 뒤에도 DB 결과를 조회할 수 있으며 중단된 실행은 임대 만료 후 같은 POST로 재개한다.

신규 입력 스냅샷은 8MiB 이하다. 이후 현재 자료가 한도를 넘어도 저장된 상세와 원문 미리보기를 조회할 수 있다. 종합 모델 요청은 최대 20개 항목/사업장, 항목당 출처 500개, 출처 내용 30,000자, 전체 요청 180,000자로 제한한다. 크기 초과 묶음은 항목을 나눠 재시도하며, 단일 항목도 한도를 넘을 때만 그 항목을 `REVIEW_CONTEXT_LIMIT`로 남긴다. PDF 한도와 개별 요청 제한 시간은 PDF 분석 계약과 같다. 이 한도는 처리 가능 범위이며 공시 적합성의 기준이 아니다.

## 레퍼런스 대조

`C:\SSAFY\terre-complete`의 `documents/extract.py`, `documents/llm.py`, `report/EvidenceService`, `CoverageService`, `EvidenceStatus`와 대조한다. 원문 위치 추적·후보와 확인의 구분·기업/사업장별 근거·기존 설명·미측정/모니터링의 구분을 유지한다. 사진 분석과 회사별 작업 제안은 이번 추가 요청으로 확장한 기능이며 레퍼런스에 같은 구현이 있다고 주장하지 않는다. 기존 대응률/공식 충족 판정을 대체하지 않는다.

지도·진단·사업장 값(`map/diag/site`)의 항목도 사업장마다 대조한다. 원문이 없는 사진을 문자 인용으로 바꾸지 않으며, 실제 값이 있는 `CORP_INPUT` 근거를 자료 없음으로 취급하지 않는다. 자료 파일이 여러 후보 행에서 참조되어도 같은 프로젝트 문서 경로는 한 번 수집한다.
