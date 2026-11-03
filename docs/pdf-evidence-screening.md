# 기업 PDF 공시 근거 후보 분석 (S15P31C107-135)

PDF에서 현재 활성 공시 근거항목과 관련된 원문·수치·페이지 이미지를 찾는다. 기업 업로드(60)의 파일·소유권 검사를 재사용하고, 결과는 확정 근거와 분리한다. 종명 추출(48)·종/지역 검토(61)는 변경하지 않는다. 회사 전체 자료의 보완 작업 제안은 [회사 종합 검토 계약](company-evidence-review.md)을 따른다.

## 설정·지원 범위

- screening의 `LLM_PROVIDER=api`, `LLM_API_BASE=https://gms.ssafy.io/gmsapi/api.openai.com/v1`, `LLM_API_KEY`, `LLM_MODEL=gpt-6-luna`를 설정한다. 키는 Git에서 제외된 환경 파일에만 둔다.
- 기존 Compose는 `LLM_API_*`를 screening에 전달하므로 새 비밀값 전달 경로는 없다. `GMS_KEY`를 보관하더라도 Compose에서는 `LLM_API_KEY`를 채워야 한다.
- 기존 기본값 `rules`·CI용 `fixture`에서 건강 점검은 동작한다. PDF 분석을 요청하면 `FAILED / ANALYZER_NOT_CONFIGURED`다. 실제 분석 결과를 fixture나 규칙 결과로 조용히 대체하지 않는다.
- backend·screening은 같은 `UPLOAD_DIR`를 공유해야 한다. 내부 `/screen`은 외부에 공개하지 않는다.
- PDF 30MiB, 100쪽, 추출 본문 160,000자, 요청 항목 100개 이하다. 초과·일부 페이지 추출 실패를 전체 성공으로 처리하지 않는다.
- 이미지가 들어 있는 페이지는 PDFium으로 렌더링해 GMS에 함께 전달한다. 스캔 문자의 판독도 검토 전 이미지 해석이며 문자 원문으로 취급하지 않는다. DOCX·CSV·XLSX 내용 분석과 독립 OCR 서비스는 지원하지 않는다. 잠긴 PDF는 암호를 해제한 파일을 다시 올린다.
- 삽입 사진, 화면에 보이는 스탬프 등의 주석, 본문 텍스트가 없는 벡터 페이지도 이미지 입력에 포함한다. 텍스트가 있는 벡터 전용 도표는 별도 이미지 대상으로 찾지 않는다. 이미지 페이지는 최대 20쪽·JPEG 합계 12MiB·한 변 1,600px 이하다. 초과 시 `VISUAL_DOCUMENT_LIMIT`로 전체 분석을 거절한다.
- 원문을 삭제하지 않은 가림 주석(`/Redact`)이 있으면 `UNAPPLIED_REDACTION`으로 분석과 해당 쪽의 미리보기를 중단한다. 그래픽으로만 덮은 문서의 원문 삭제 여부까지 판별하지는 않는다.
- GMS 연결은 HTTPS Responses API이며 `store:false`, 도구 없는 구조화 응답을 사용한다. 추출 텍스트·현재 항목 정의와 이미지가 있는 원문 페이지를 전달한다.
- GMS 요청 전체 기한은 120초, backend의 본문 수신·해석을 포함한 내부 요청 전체 기한은 150초, 중단 실행 재확보는 180초다. 느리게 계속 오는 본문도 기한을 넘기면 취소한다. JSON 응답은 2MiB 상한이다. 건강 점검의 짧은 제한은 바꾸지 않는다.

Responses의 `text.format=json_schema` 형식은 [공식 구조화 응답 문서](https://developers.openai.com/api/docs/guides/structured-outputs?api-mode=responses)를 따른다. 키·문서 본문·외부 오류 본문은 로그에 남기지 않는다.

## API

기존 `POST /api/v1/uploads`의 multipart `file`로 업로드하고 받은 ID를 사용한다. 경로·파일 이름·기업 번호를 분석 요청에서 지정하지 않는다.

`POST /api/v1/uploads/{uploadId}/screenings`

```json
{"indicatorIds":[201,202]}
```

- 로그인 필요. 기업 담당자는 자기 기업 파일, 컨설턴트·관리자는 기존 다운로드 권한으로 접근한다. 다른 기업 파일과 없는 파일은 404다.
- 중복 없는 활성 근거항목 1~100개를 받는다. ID는 해당 서버의 실제 ID다. 코드·명칭·요구 내용·입력 방식·사업장별 여부는 서버에서 읽는다.
- 없는/비활성 항목은 404, 잘못된 목록은 400이다. 요청값에 서버 경로를 넣어도 분석 경로로 사용하지 않는다.
- 실행 완료 리소스는 HTTP 200, 이미 처리 중인 동일 실행은 HTTP 202다. **200만으로 분석 성공을 판단하지 않고 `status`를 확인한다.**
- `GET /api/v1/screenings/{id}`: 보존한 결과 조회. 다른 기업 결과·없는 결과는 404.
- `GET /api/v1/uploads/{uploadId}/screenings`: 해당 파일 실행 목록, 최신 순서. 후보 응답은 모두 `Cache-Control: no-store`다.

응답 예시의 ID·문장·수치는 합성 값이다.

```json
{
  "id": 12,
  "uploadId": 8,
  "status": "SUCCEEDED",
  "extractor": "gms-responses:gpt-6-luna:pdf-evidence-v3",
  "pageCount": 3,
  "errorCode": null,
  "warnings": [],
  "candidates": [{
    "ordinal": 0,
    "indicatorId": 201,
    "page": 3,
    "quote": "폐수 65,600 m³",
    "valueText": "폐수 65,600 m³",
    "statementKind": "DOCUMENTED",
    "period": "2026년 1~9월",
    "scope": "합성 사업장",
    "measurements": [{
      "sourceQuote": "폐수 65,600 m³",
      "metric": "폐수 배출량",
      "value": "65600",
      "unit": "m³",
      "period": "2026년 1~9월",
      "scope": "합성 사업장",
      "kind": "ACTUAL",
      "aggregation": "기간 합계"
    }],
    "verification": "PREDICTED",
    "requiresInputReview": true,
    "evidenceType": "TEXT",
    "visualEvidence": []
  }],
  "indicators": [{
    "id": 201,
    "framework": "TNFD",
    "code": "EXAMPLE",
    "name": "폐수 배출량",
    "requirements": "사업장별 기간·단위 확인",
    "inputType": "number",
    "siteScoped": false
  }],
  "fileSha256": "실제 파일 SHA-256",
  "attempts": 1,
  "createdAt": "2026-11-02T08:00:00Z",
  "updatedAt": "2026-11-02T08:01:00Z"
}
```

`ordinal`은 해당 실행 안의 후보 번호다. 파일 식별자는 `uploadId`, 원문 다운로드는 기존 `GET /api/v1/uploads/{uploadId}/file`이다. `indicators`는 현재 정의로 덮어쓴 값이 아니라 분석 요청 당시 정의다.

| status | 의미 |
|---|---|
| PROCESSING | 처리 중. 같은 요청으로 중복 모델 호출하지 않음 |
| SUCCEEDED | 관련 후보가 있음. 항목 충족·사실 검증 완료를 뜻하지 않음 |
| NO_EVIDENCE | 본문을 정상 분석했으나 관련 후보 없음 |
| NO_TEXT | 읽을 수 있는 텍스트·페이지 이미지가 모두 없음 |
| UNSUPPORTED | PDF 외 형식 |
| INVALID_FILE | 빈/손상/잠긴 파일, 경로 불가, 문서 제한 초과 |
| FAILED | 연결·시간 초과·거절·불완전 응답·원문 대조 실패 등 |

`errorCode`는 `ANALYSIS_TIMEOUT`, `ANALYZER_UNAVAILABLE`, `UPSTREAM_REJECTED`, `INCOMPLETE_ANALYSIS`, `ANALYSIS_REFUSED`, `INVALID_ANALYZER_OUTPUT`, `UNGROUNDED_CANDIDATE`, `UNGROUNDED_MEASUREMENT` 등의 고정 코드다. GMS의 오류 원문은 반환하지 않는다.

## 원문·수치·상태 보존

- 후보 상태: `DOCUMENTED / NEGATIVE / PLANNED / NOT_MEASURED / UNCLEAR`. 모두 검토 전이다.
- 측정값 구분: `ACTUAL / BASELINE / TARGET / PLANNED / NOT_MEASURED / UNKNOWN`.
- 숫자는 십진수 문자열이며 없는 값은 null이다. 미측정은 0이 아니다. 단위·기간·사업장 범위·집계 방식을 따로 보존한다.
- 서로 다른 측정치를 합치지 않는다. 폐수량·농도·온도를 각각 보존하고 연간 목표와 부분 기간 실적을 구분한다.
- 항목 ID·페이지·인용문을 다시 검사한다. 인용문은 원문에 존재하는 위치에서 다시 꺼내며 모델의 요약으로 바꾸지 않는다. 모델이 중간 문장을 줄였어도 양 끝의 40자 원문 위치가 모두 유일할 때만 그 사이의 실제 원문을 보존한다. 위치를 입증하지 못하면 실패다.
- 측정치별 인용문도 후보 원문에 있어야 한다. 유한한 숫자와 해당 단위가 함께 나오는지 대조하므로 날짜의 숫자와 다른 문장의 단위를 조합할 수 없다.
- 공백·탭·줄바꿈뿐인 후보·측정치 인용문은 거절한다. 전체 페이지에서 찾은 수치·단위 구간이 인용 안에 모두 들어 있어야 한다. `−18`을 `18`, `1 000`을 `0`, `mg/L`을 `mg`으로 잘라 받을 수 없다. 분수·범위의 일부를 실측값으로 선택하지 않으며, `.5`는 `0.5`로 대조할 수 있다.
- 부정 서술·계획·미측정을 긍정 실적으로 확정하지 않는다. 실제 의미와 항목의 적합성은 사용자 검토가 필요하다. 원문 대조는 모델의 의미 해석 정확도 전체를 보장하지 않는다.

## 사진·스캔 페이지와 화면 연동

`evidenceType`은 `TEXT / IMAGE / MIXED`다. 기존 저장 결과는 `TEXT`와 빈 `visualEvidence`로 읽는다. 사진 관찰 내용과 판독 문자는 아래처럼 분리한다(합성 예시).

```json
{
  "indicatorId": 201, "page": 2, "quote": "", "valueText": "사진·페이지 이미지 해석(검토 전): 수조가 보입니다.",
  "statementKind": "UNCLEAR", "period": null, "scope": null, "measurements": [],
  "evidenceType": "IMAGE", "verification": "PREDICTED", "requiresInputReview": true,
  "visualEvidence": [{"page": 2, "observation": "수조가 보이지만 가동·촬영 시점·사업장·완료 여부는 확인이 필요합니다.",
    "transcribedText": null, "previewUrl": "/api/v1/screenings/42/pages/2", "verification": "VISUAL_UNVERIFIED"}]
}
```

- `IMAGE`의 `quote`는 빈 문자열, `period/scope`는 null이다. 사진에서만 읽은 숫자나 날짜·사업장 표기는 `transcribedText`에 남기고 확정된 구조화 필드로 반환하지 않는다.
- `MIXED`의 `quote/measurements`는 추출 텍스트와 동일한 검증을 통과해야 한다. 이미지 관찰은 `visualEvidence`로 따로 표시한다.
- 후보의 `GET /api/v1/screenings/{id}/pages/{page}`는 분석·업로드 소유권과 저장 당시 파일 지문을 확인한다. 원본이 교체되거나 사라지면 404다. `GET /api/v1/uploads/{id}/pages/{page}`는 현재 업로드의 미리보기로 유지한다. 두 경로 모두 JPEG, 1~100쪽, `no-store`이며 타기업·없는 파일/페이지는 404, 범위를 벗어난 페이지 번호는 400이다.
- 화면은 문자 인용과 사진 해석을 구분해 원문 페이지와 함께 보여 주고, 사진만으로 조치 완료·촬영일·사업장을 확정하지 않는다. 기존 근거 등록은 사용자가 확인한 뒤 기존 API로 한다.
- 이번 범위는 API·DB·연동 계약이다. 컨설턴트 전용 화면 구현과 실제 배포/브라우저 QA는 포함하지 않는다.

## 중복·중단·저장

`pdf_analysis`는 업로드·실제 파일 지문·항목 정의 전체·분석기/모델 버전의 지문으로 중복 실행을 막는다. 항목 순서만 바뀐 요청은 같은 실행이며, 정의/파일/분석기 버전이 달라지면 새 실행이다.

`pdf_evidence_candidate`는 실행·후보 순번·항목 참조와 구조화 후보를 저장한다. 같은 원문이 서로 다른 항목에 연결될 수 있다. 기존 evidence·관측·진단·보고서 표를 수정하지 않는다.

같은 항목·원문이라도 측정값·기간·범위·상태가 다르면 별도 후보로 유지한다. 완전히 같은 구조의 후보만 중복 제거하며 복합 수치를 담은 다른 후보를 버리지 않는다.

DB의 고유 제약과 원자적 실행 확보로 동시 요청 중 하나만 분석한다. 외부 요청 동안 DB 트랜잭션을 유지하지 않는다. 실패 실행은 같은 요청으로 재시도하고 attempts를 증가시킨다. 처리 프로세스가 중단되면 180초 뒤 재확보한다. 이전 실행의 늦은 결과는 실행 토큰이 달라 저장하지 못한다. 후보 전체와 완료 상태는 한 트랜잭션으로 저장하며 중간 실패는 모두 롤백한다. DB 저장 실패로 PROCESSING이 남으면 임대 만료 후 재시도한다.

완료된 동일 실행은 재조회한다. 미지원·손상·본문 없는 파일을 고쳤다면 새로 업로드한다. 후보 GET은 저장 당시 정의를 반환하며 현재 정의를 과거 결과로 소급 적용하지 않는다.

## 사용자 확인 후 기존 근거 입력

분석 요청 자체는 evidence를 생성·변경하지 않는다. 사용자가 항목·원문·기간·기업/사업장 범위를 확인한 뒤 기존 `PUT /api/v1/report/items/{indicatorId}/evidence`를 호출한다.

- text: 확인한 문장을 `valueText`, 원본 파일을 `uploadId`로 보낸다.
- file: 확인한 원본을 `uploadId`로 보낸다.
- number: 사용자가 선택한 **한 측정치의** `valueNum`·`unit`과 `uploadId`를 보낸다. 복합 후보를 자동 대표값으로 바꾸지 않는다.
- 사업장별 항목이면 기존 `?site=`와 해당 기업 사업장 권한 검사를 따른다. 이름만으로 사업장 ID를 자동 확정하지 않는다.
- 기존 API는 동일 기업·항목·사업장 manual 행의 upsert다. 명시적 저장은 기존 입력을 바꿀 수 있으므로 UI에서 현재 입력과 후보를 비교해 선택해야 한다. 컨설턴트는 기존 정책대로 직접 근거 입력이 403이다.
- 저장해도 후보는 PREDICTED이며, 새 근거를 VERIFIED로 올리지 않는다. 후보 검토 상태 변경/일괄 적용 API는 이번 범위에 없다.

현재 프런트에 분석 요청·후보 검토·측정치 선택 UI는 없다. 이 화면과 연결은 **FE 구현 후속 사항**이다. 115/120 통합 QA는 이미 있는 기능을 확인하는 절차이며 미구현 화면을 대신하지 않는다.

## 레퍼런스 비교·검증 범위

비교 경로는 `C:\SSAFY\terre-complete`의 확인 가능한 커밋 `c893701e3a97df524201c342f4a52a82acd377a5`다. Jira에 적힌 `8762fc48...`는 현재 로컬/원격에서 조회되지 않았다.

| 경로 | 재사용·차이 |
|---|---|
| screening/app/documents/extract.py | pypdf 페이지별 추출·원래 쪽 번호 유지. 한도 초과/페이지 실패를 부분 성공으로 숨기지 않음 |
| screening/app/security.py | 공유 업로드 폴더·크기·확장자·서명·심볼릭 링크 경계 검사 |
| screening/app/documents/llm.py | 기존 chat/completions 대신 요청받은 GMS Responses + 구조화 응답 사용 |
| screening/app/models.py | 기존 문자열 후보에 수치별 인용·단위·기간·범위·실적/목표 구분을 추가 |
| review/ScreeningClient.java | 내부 호출·파일 공유 방식을 따르되 종 후보와 분리하고 HTTP/1.1 사용 |
| 기존 기업 근거 첨부 | 기존 업로드와 직접 입력 API 재사용. 분석 이력·후보 저장/조회는 새로 연결 |

합성 입력/정답/기록된 응답은 `screening/tests/fixtures/disclosure`에 있다. 런타임 코드는 이 폴더·파일명·해시·정답을 읽지 않는다. 기대결과 JSON은 테스트 대조에만 사용하고 모델에는 PDF 텍스트와 항목 정의만 보낸다. 실제 회사 PDF·운영 자료 정확도와 배포/브라우저 연결은 미검증이며 별도 QA다.

회귀 명령:

```powershell
$env:PYTHONPATH="screening"
.\.venv\Scripts\python.exe -m pytest screening/tests -q
cd backend
.\gradlew.bat test integrationTest bootJar
```

통합 테스트는 전용 PostGIS·Redis와 빈 회사 자료 폴더를 지정한다. 로컬 대규모 전체 테스트에서는 테스트 컨텍스트와 Hikari 풀 수를 제한해 전용 DB의 연결 상한을 넘지 않게 한다. 회사 원본·공유/서버 DB를 대상으로 실행하지 않는다.

## 2026-11-02 자체 검증 결과

기준 develop: `2ff96c4`. 회사 원본·공유/서버 DB 없이 별도 PostGIS·Redis와 합성 자료로 실행했다.

| 확인 | 최종 결과 |
|---|---|
| screening pytest | 60개 중 59 통과, Windows 심볼릭 링크 권한 조건 1개 건너뜀 |
| backend test | 897개 중 894 통과, 기존 Windows 링크 조건 2개·기존 @Disabled 테스트 1개 건너뜀 |
| backend integrationTest | 439개 모두 통과, 실패·오류·건너뜀 없음 |
| bootJar | 성공 |
| screening Docker 이미지 | 빌드 성공. 네트워크 없는 컨테이너에서 파서 버전·앱 import·/health·/screen 등록 확인 |
| 실제 JAR + 로그인 쿠키 + FastAPI + GMS | HTTP·저장 검증 56개 통과. 최종 PDF 분석 30.83초, 후보 14개, 시도 1회 |
| 추가 영문 합성 PDF + GMS | 회사명·기간·수치가 다른 1쪽 자료 분석 성공. 17.06초, 후보 7개 |
| 비밀값·경로·문서 검사 | 실제 GMS/브이월드 키·원본 자료가 staged 파일에 없는지 검사. git diff --check 통과 |

실제 HTTP 검사는 업로드/원문 보존, 서버의 실제 항목 ID 연결, 6개 긍정 항목·페이지, 기간·사업장 범위, 폐수량·COD·온도 분리, 부정/부족 근거, 로그인·타기업 경계, 기존 근거 보존, 저장→재조회, 같은 요청 재사용, 명시적 수치 입력, 미지원·손상·본문 없음 구분을 포함한다. 최종본은 완전히 같은 후보만 중복 제거하도록 보완한 뒤 다시 실제 GMS 경로를 확인했다.

레퍼런스 비교 중 발견한 인용문 축약/수치·단위 짝 검증, 범위 제한 문구로 인한 정상 수치 제외, 같은 원문에서 서로 다른 측정값이 있는 후보의 누락 경계는 수정하고 회귀 테스트에 넣었다.

전체 통합 최초 실행의 DB 연결 한도 실패는 전용 테스트의 풀/컨텍스트 설정을 제한한 뒤 전체 재실행해 해결했다. 저장소에 `scripts/smoke_test.py`가 없어 기존 스크립트는 실행하지 못했으며 위 실제 HTTP 56개 검사로 흐름을 확인했다.

원격 필수 CI는 푸시·MR 생성 후 확인해야 한다. 실제 회사 PDF 정확도, 서비스 배포와 브라우저/FE 연결은 이번 자체 검증에 포함하지 않았다.

## 2026-11-03 추가 기능·리뷰 수정 검증

최신 develop `2ff96c4`, 합성 PDF·원문 그림과 별도 PostGIS·Redis로 확인했다. 전용 화면은 구현하지 않았다. 회사 원본·공유/운영 DB를 사용하거나 변경하지 않았다.

- 공백 후보 인용문·공백 측정치 인용문·빈 원문 위치 목록을 거절한다. 정상 줄바꿈·원문 앵커 복원은 유지한다.
- 단위 접두사 `mg/L→mg`, `m³→m`, 잘린 지수/분모를 거절하고 정상 복합 단위·쉼표·소수·표 줄바꿈·한정 문구를 보존한다.
- Java 클라이언트의 헤더 지연·본문 정지·지속 지연 응답을 짧은 주입 기한으로 실행했다. 기한 초과·연결 취소·늦은 본문 무시·정상 응답·2MiB 상한을 확인했다. 운영 제한은 150초다. Python의 GMS 전체 요청도 느린 본문에서 취소하고 닫는다.
- 후보 API의 시간 초과 FAILED 저장·재시도와 기존 근거/이전 결과 보존을 확인했다.
- 이미지 PDF의 실제 PDFium 렌더링, 이미지와 문자 인용 구분, 미리보기 소유권·페이지·파일 지문, 원문 없는 구조화 사진 수치의 거절, 20쪽 한도를 확인했다.
- 회사별 자료 수집·기존 설명/계획·사업장 범위·현재/과거 자료·전체 항목 배치·미처리 자료·실패 재시도·중복/만료 토큰·실행 여유 부족·재조회 후 결과 정체성을 확인했다.

| 확인 | 결과 |
|---|---|
| screening pytest | 107개 중 106 통과, 기존 Windows 링크 권한 조건 1개 건너뜀 |
| backend test | 910개 중 907 통과, 기존 조건 3개 건너뜀 |
| backend 통합 검증 | 전체 458개 실행에서 제품 코드와 무관한 합성 후보 중복 입력 1건을 수정. 최종 관련 통합 33개 모두 통과, 그 외 425개 통과 |
| bootJar | 성공 |
| screening Docker | 빌드·네트워크 없는 런타임 import·실제 PDFium 이미지 렌더링 통과 |
| 실제 JAR·로그인·FastAPI·GMS | 최종 JAR의 신규 사진/회사 종합 흐름 42회 요청·검사 통과(진행 조회 포함). 이미지 분석 5.42초·회사 종합 22.67초 |

실제 GMS 검사는 합성 그림 PDF와 별도 기록 PDF, 미측정 설명을 사용했다. 기간 보완·기존 자료 재사용 검토·기존 설명 검토 제안, 출처 해석, 사진 미리보기, 타기업 차단, 같은 입력 재사용, 근거 미변경을 확인했다. 이미지 해석 정확도 전체나 실제 조치 완료 여부를 입증한 결과는 아니다. 이 변경의 원격 CI와 배포/브라우저 QA는 별도 확인 대상이다.

## 2026-11-03 후속 경계 검증

- 실제 합성 PDF에서 `−18→18`, `1 000→0`, `1/2→2`를 모두 거절하고, `.5→0.5`는 보존했다. 측정치 인용에서 부호나 단위 끝을 잘라 보낸 경우도 거절한다.
- PDFium으로 삽입 사진·스탬프 주석·텍스트 없는 벡터·텍스트와 이미지가 함께 있는 페이지를 확인했다. 숨긴 스탬프와 빈 페이지는 분석 대상으로 넣지 않는다. 미적용 가림 주석은 모델과 해당 페이지 미리보기로 보내지 않는다.
- 실제 GMS에서 합성 스탬프 PDF를 1쪽 `IMAGE` 후보로 반환했다. 관찰 내용은 남기고, 문자 인용·구조화 측정치·기간·사업장 확정값은 넣지 않았다. Linux screening 이미지에서도 스탬프가 그려진 JPEG를 확인했다.
- 실제 JAR·FastAPI·별도 DB로 회사 검토의 기존 반례를 다시 실행했다(모델 응답만 합성). 4,500자 근거 3건·활성 항목 20개 검토는 모두 완료됐다. 현재 입력이 8MiB를 넘겨도 기존 상세·목록은 200이며 저장 행은 동일했다. 1MiB 파일 30개·이력 20개 기준 목록의 프로세스 읽기는 600MiB에서 20KiB로 줄었다.
- Python 127개 중 126 통과·기존 Windows 조건 1개 건너뜀, Java 단위 910개 중 907 통과·기존 조건 3개 건너뜀, 관련 PostGIS 통합 36개 통과. 실행 JAR과 screening Docker 빌드 성공. 회사 원본·공유/운영 DB·배포/브라우저는 확인 대상에 넣지 않았다.
