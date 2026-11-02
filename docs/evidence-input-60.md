# 근거 입력 · 설명 완료 · 근거 파일 첨부 API (S15P31C107-60)

기업이 보고서 근거항목에 근거를 넣거나(글 · 숫자 · 파일), 못 채운 이유를 적는(해당 없음 · 측정 불가 · 추정값) 유스케이스(기능명세 16 · 22행). `EvidenceInputService.saveEvidence`/`saveExplanation`, `UploadService.upload`. 입력 규칙은 model 의 `CorpEvidence`(입력 방식별 충족 기준) · `Explanation`(종류별 필수 칸) · `UploadFileType`(첨부 형식)에 있다.

## 계약

| 주소 | 요청 | 성공 | 오류 |
|---|---|---|---|
| `PUT /api/v1/report/items/{id}/evidence?org=&site=` | `{ valueText, valueNum, unit, uploadId }` | 200 `ItemInputResponse` | 400 입력 방식 · 형식 · 다른 기업 파일 · 사업장 · 직원의 기업 미선택 · 기업 입력이 아닌 근거항목, 403 컨설턴트 · 소속 기업 없는 담당자, 404 `INDICATOR_NOT_FOUND` · `SITE_NOT_FOUND` |
| `PUT /api/v1/report/items/{id}/explanation?org=&site=` | `{ kind, reason, plan, estimateValue, method, assumption }` | 200 `ItemInputResponse` | 400 종류 · 필수 칸 · 사업장 · 직원의 기업 미선택, 403 소속 기업 없는 담당자, 404 |
| `POST /api/v1/uploads` (multipart `file`) | 파일 하나 | 201 `{ id, fileName, sizeBytes, uploadedAt }` | 400 파일 없음 · 빈 파일 · 읽을 수 없는 multipart(boundary 없음 · 본문 깨짐), 403 기업 담당자가 아님, 413 `UPLOAD_TOO_LARGE`(30 MB 초과), 415 `UPLOAD_TYPE_INVALID`(형식 · 내용 불일치) |
| `GET /api/v1/uploads/{id}/file` | 없음 | 200 파일 내용. 원래 파일 이름(`Content-Disposition`, UTF-8)과 형식(`Content-Type`) | 401 로그인 안 함, 404 `UPLOAD_NOT_FOUND`(없는 번호 · 다른 기업 파일 · 디스크에서 사라진 파일) |

- `{id}` 는 근거항목 = 지표(`indicator.id`) 번호다. 오류 본문은 `{ message, code }`, 저장소 장애는 503 `SERVICE_UNAVAILABLE` 이다.
- `ItemInputResponse` 는 `{ id, siteId, evidence, explanation }` 로, 프론트 `ReportItem` 의 `id · evidence · explanation` 과 같은 이름의 일부다. `evidence` 는 그 근거항목의 기업 입력 근거(`ItemEvidence` 필드 + `filled`), `explanation` 은 못 채운 이유(`ItemExplanation` 필드 + `updatedAt`, 추정값이면 `reason` 은 null)다. 상태(`status`)와 근거항목 정의는 넣지 않는다(아래 59 접점).

## 권한 · 대상 기업

- 근거 입력: 기업 담당자(자기 기업, 받은 `org` 는 쓰지 않음) · 관리자(`org` 필수). 컨설턴트는 403.
- 못 채운 이유: 기업 담당자(자기 기업) · 컨설턴트 · 관리자(`org` 필수). 고친 사람(`updated_by`)이 남는다.
- 첨부: 기업 담당자(소속 기업 있음)만. 파일은 `terre.upload-dir/{기업 번호}/` 에 새 이름으로 두고, 원래 이름 · 형식 · 크기 · SHA-256 은 `upload` 표에 둔다.
- 내려받기: 기업 담당자는 자기 기업 파일만, 컨설턴트 · 관리자는 모든 기업 파일. 저장 위치는 응답에 싣지 않는다.
- 다른 기업 차단: 다른 기업이 올린 파일 번호는 400, 다른 기업 사업장은 404, 기업 담당자가 다른 기업 번호를 줘도 자기 기업에만 저장한다. 직원이 없는 기업 번호를 주면 400 이다.

## 입력 규칙(항목별 충족 기준)

- 기업이 직접 채우는 근거항목(`evidence_rule = corp`)에만 근거를 넣는다. 진단 · 지도 · 모니터링으로 채우는 근거항목은 400 이지만 못 채운 이유는 적을 수 있다.
- 입력 방식(`input_type`): `number` 는 숫자 값(또는 숫자 글)만, 단위는 숫자와 함께만, 숫자 값은 정수 14자리 · 소수 4자리까지. `file` 은 파일이 있어야 하고 글만으로는 받지 않는다. 그 밖(`text`)은 글이나 파일 하나.
- 충족이면 `class = SECURED`, 내용을 비우거나 방식에 못 미치면 `class = CORP_INPUT`(미충족)으로 저장한다. 비운 저장도 받는다(근거를 지우는 방법).
- `uploadId` 가 null 이면 붙여 둔 파일을 뗀다(팀 계약).
- 신뢰도: 새 근거는 `PREDICTED`(API `POTENTIAL`)이고, 첨부만으로 `VERIFIED` 가 되지 않는다. 이미 있는 근거를 고쳐 저장할 때는 신뢰도를 건드리지 않는다. 그래서 `VERIFIED` 근거는 같은 내용이든 다른 내용이든 다시 저장해도 `VERIFIED` 로 남는다.
- 못 채운 이유: 해당 없음은 사유, 측정 불가는 사유 · 개선 계획, 추정값은 추정값 · 산출 방법 · 가정이 각각 필수다. 추정값의 `reason` 칸(NOT NULL)에는 "산출 방법: … \n 가정: …" 을 함께 적는다(V21에서 `method` · `assumption` 칸 추가). develop에 먼저 반영된 종 원본 보존용 V20은 변경하지 않는다.
- 사업장별 근거항목(`site_scoped` 이면서 기업 입력)은 `?site=` 가 필수이고, 기업 공통 근거항목은 `?site=` 를 받지 않는다.
- 근거와 못 채운 이유는 서로 지우지 않는다. 둘 다 있으면 근거가 우선이고, 근거를 비우면 설명이 다시 쓰인다.

## 저장 · 실패

- 근거는 (기업, 지표, 사업장, 출처 키 `manual`), 설명은 (기업, 지표, 사업장)마다 한 줄이다(V9 유일 인덱스). `INSERT … ON CONFLICT` 한 문장이라 동시 저장에도 줄이 겹치지 않고, 저장이 실패하면 전에 저장한 줄이 그대로 남는다.
- 첨부는 파일을 저장한 뒤 표에 넣다가 실패하면 저장한 파일을 지운다. 복사 도중 실패한 경우에도 이번 요청이 만든 부분 파일을 정리한다. 기존 파일은 건드리지 않으며, 정리 실패는 원래 오류를 덮어쓰지 않는다.
- 파일 자체의 상한은 30 MiB(31,457,280바이트) 그대로다. 전체 multipart 요청 상한은 헤더·경계 정보를 위해 32 MiB로 두어, 정확히 30 MiB인 파일도 받을 수 있다. 앞단 nginx의 32m 한도는 유지한다.
- multipart 를 읽지 못하면 컨트롤러에 닿기 전에 막히므로 `GlobalExceptionHandler` 가 400 `INVALID_REQUEST` 로, 크기 초과는 413 `UPLOAD_TOO_LARGE` 로 답한다.
- 크기 초과는 전체 요청의 길이 검사 또는 파일 파싱 중에 거절된다. 남은 본문을 읽고 버릴 한도(`server.tomcat.max-swallow-size`)가 기본값 2 MB 이면 응답을 보내다 연결을 끊어 클라이언트가 413 을 끝까지 못 받으므로, 앞단 nginx 상한(32m)보다 큰 40 MB 로 둔다.

## 59 와의 접점(연결할 것)

60 은 쓰기만 맡고, 근거항목 목록 · 판정 · 요약(`GET /report/items` · `/report/summary`)은 59 가 맡는다. 같은 판정을 두 곳에서 만들지 않도록 아래를 맞춘다.

1. 근거항목 고유 번호: 60 은 `{id}` = `indicator.id` 로 받는다. 59 가 근거항목 ID 를 지표와 따로 정의하면 이 경로 변수도 같이 바꿔야 한다.
2. 판정: 기업 입력 근거는 `evidence.origin_key = 'manual'` 이고, 입력 방식별 충족 여부를 `class`(SECURED/CORP_INPUT)로 남긴다. 59 는 충족(근거) → 설명 완료(설명 있음) → 미충족 순으로 판정하고, 진단 근거(`origin_key = 'assessment'`)는 59 의 현재 입력 일치 규칙으로 고른다.
3. 대응률: 설명 완료는 분모에만 넣고 분자에서는 뺀다(59 요약). 추정값은 설명 완료로만 세고 Potential 로 둔다.
4. 응답 필드: 59 의 `ItemEvidence.verification` 은 DB `PREDICTED` 를 `POTENTIAL` 로, `ItemExplanation.reason` 은 추정값이면 null 로 주고 `method` · `assumption` 을 준다. 첨부 이름은 `evidence.upload_id → upload.file_name`.
5. 사업장별 근거항목: 60 은 `?site=` 가 있어야 저장한다. 지금 화면(82)은 `?site=` 를 보내지 않으므로, 59 의 목록이 사업장별 상태를 어떻게 주는지에 맞춰 화면 연결(115)에서 사업장 선택을 붙여야 한다.
6. 첨부 내려받기: 서버의 `GET /uploads/{id}/file` 은 여기서 만들었다. 지금 화면(82)에는 첨부 이름을 눌러 내려받는 연결이 없으므로 115 · 117 에서 연결하고 보존을 검증한다.
7. 저장 응답: 지금은 `ItemInputResponse`(ReportItem 의 일부)다. 화면은 저장 뒤 목록을 다시 받으므로 응답 본문을 쓰지 않는다. 59 가 머지되면 같은 필드에 상태 · 정의를 더한 `ReportItem` 으로 넓힐 수 있다(필드를 빼지 않으므로 화면은 바뀌지 않는다).

## 팀 가짜 API 와 다른 점

`frontend/src/lib/mockApi.ts` 의 가정과 다르게 기존 서비스 동작을 따른 곳이다. 화면(82)은 저장 뒤 목록을 다시 받으므로 동작이 깨지지 않는다.

- 권한: 가짜 API 는 기업 담당자만이지만, 근거 입력은 관리자도, 못 채운 이유는 컨설턴트 · 관리자도(`org` 지정) 저장한다.
- 근거와 못 채운 이유를 저장할 때 서로를 지우지 않는다.
- 근거 내용을 모두 비운 저장을 400 으로 막지 않고 미충족으로 저장한다.
- 첨부 형식 오류는 400 이 아니라 415 다.
- 저장 응답은 `ReportItem` 전체가 아니라 그 일부(`ItemInputResponse`)다.

## 검사

- 단위: `CorpEvidenceTest` · `ExplanationTest` · `UploadFileTypeTest`(규칙), `EvidenceInputServiceTest`(권한 · 대상 기업 · 사업장 · 첨부 소유, 거절 시 미저장), `UploadServiceTest`(올리기 권한 · 크기 · 형식, 표 저장 실패 시 파일 삭제, 내려받기 권한 · 404), `LocalFileStoreTest`(정상 파일·크기·지문, 복사 중 IO/런타임 실패의 부분 파일 정리, 기존 파일 보존).
- 통합(`@Tag("integration")`, 실제 DB · 임시 업로드 폴더): `ReportItemInputIntegrationTest`(MockMvc) — 저장 · 재저장(한 줄 갱신), 숫자 · 파일 규칙, 첨부만으로 검증 완료가 되지 않음, 검증 완료 근거의 재저장 보존, 종류별 필수 칸 누락 400 과 미저장, 설명 갱신과 근거 보존, 다른 기업 파일 · 사업장 · 번호 차단, 역할별 권한 · 401, 없는 · 쓰지 않는 근거항목 404, 저장 실패 503 과 내용 · 검증 상태 보존, 첨부 저장 · 지문, 첨부 오류, 첨부 표 저장 실패 시 파일 미잔존.
- 통합(내장 서버 · 실제 HTTP · 실제 가입 · 로그인): `UploadHttpIntegrationTest` — MockMvc 가 거치지 않는 서블릿 multipart 해석을 본다. boundary 누락 · 깨진 본문 400, 정확히 30 MiB 파일의 업로드201·DB크기·다운로드 바이트 일치, 상한1바이트 초과413·행/파일 미생성, 끊어 보내기 · 길이를 밝힌 크기 초과 413(본문까지 온전히), 한글 파일명 올리기 · 근거에 붙여 재저장 · 내려받기(이름 · 형식 · 바이트 일치, 저장 위치 비노출), 다른 기업 404, 직원 200, 비로그인 401, 없는 번호 · 사라진 파일 404.
