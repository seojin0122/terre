# 관리자 공시 기준 등록·수정 화면 (S15P31C107-17)

## 범위와 기준

- 기준 develop: `f4307f0` (BE -16 `84f0fd4`, !99 포함).
- 화면: `/admin/frameworks` (`pages/AdminFrameworks.tsx`). ADMIN 라우트 가드(`App.tsx` 의 `RequireRole roles={['ADMIN']}`) 안에 있다.
- 대조표 업로드·버전(`/admin/tables`, -47), ISIC5 연계(-128), 종 정보·무료 범위 설정(-98)과 섞지 않는다.
- 실제 서버 연결 확인은 6주차 QA(-120) 범위다. 이번에는 #16 계약 모양의 mock 과 화면 검사로 확인한다.

## 백엔드 계약 (코드 기준)

| 주소 | 요청 | 응답 |
|---|---|---|
| `POST /api/v1/admin/frameworks` | `{code, name, version, sort}` | 201 `{code, name, version, sort}` |
| `PUT /api/v1/admin/frameworks/{code}` | `{name, version, sort}` (code 변경 불가) | 200 `{code, name, version, sort}` |
| `GET /api/v1/frameworks` (공용) | — | 200 `{code, name, version}[]` (sort 순, sort 값 없음) |

- 검증(`AdminFrameworkRequest` · `AdminFrameworkUpdateRequest`): code 필수 · 20자 이하, name 필수 · 100자 이하, version 선택 · 40자 이하, sort 필수 · 0 이상 정수.
- 오류 `{message, code}`: 400 `INVALID_REQUEST`(첫 필드 오류 문구), 400 `FRAMEWORK_CODE_INVALID`, 409 `FRAMEWORK_ALREADY_EXISTS`, 409 `FRAMEWORK_CODE_CONFLICT`, 404 `FRAMEWORK_NOT_FOUND`, 403 `FORBIDDEN`.

## 화면 동작

- 코드 비교 키는 서버 `Framework.normalizeCode` 와 같다(공백 · `_` · `·` 제거, 대문자). Java `\s` 는 ASCII 공백만이므로 화면도 `[ \t\n\v\f\r_·]` 로 적는다(전각 공백 · NBSP 는 지우지 않음).
- 같은 코드 · 키만 같은 코드 · 빈 키는 화면에서 미리 알리고, 최종 판단은 서버가 한다. 서버 문구는 그대로 보인다.
- code · name · version 은 앞뒤 공백을 잘라 보내고, 빈 판은 `null` 로 보낸다(서버는 자르지 않음).
- 실패하면 목록을 바꾸지 않는다. 성공하면 목록을 다시 받는다. 연결 끊김 · 5xx 는 반영 여부를 모르므로 단정하지 않고 목록을 다시 받는다.
- 요청 하나가 도는 동안 등록 · 수정 · 저장 버튼을 모두 막는다. 목록 불러오는 중 · 실패(다시 시도) · 빈 목록을 따로 보인다.

## 백엔드에 요청할 것 · 확인할 것

- **관리자 목록 `GET /api/v1/admin/frameworks` → `{code, name, version, sort}[]` (sort 순)** 추가 요청. 공용 목록에는 sort 가 없어 수정 폼에 현재 정렬 값을 채울 수 없다.
  그 주소가 없는 동안(오류 코드 없는 404)은 화면이 공용 목록을 대신 받고, 정렬 칸을 비워 다시 입력하게 한다.
- code 에 `/` 가 들어가면 등록은 되지만 `PUT /{code}` 경로에서 막힐 수 있다(Tomcat 이 `%2F` 를 거절). 화면은 `encodeURIComponent` 로 보낸다.
- 보고서 탭은 기업이 고른 기준(`/report/frameworks`)을 따른다. 새 기준은 "공시 기준 바꾸기" 창과 '고른 기준 없음(전체)' 탭에는 나오지만, 이미 고른 기업의 탭에 저절로 생기지는 않는다(현재 동작 유지).

## 자체 검사

`frontend` 에서 `npm run test:frameworks` (`npm test` 에 포함).

- `adminFrameworks.mock.test.mjs`: 화면 규칙, mock 계약(201 · 200 · 400 · 409 · 404 · 403, 실패 시 목록 그대로, 관리자 목록 없을 때 공용 목록 대신 받기), 화면 미리 검사와 mock 서버 판단의 일치.
- `adminFrameworks.lifecycle.test.mjs`: 실제 핸들러로 중복 클릭 · 처리 중 · 성공 후 다시 받기 · 실패 시 유지 · 결과 미확인.
- `adminFrameworks.render.test.mjs`: 불러오는 중 · 실패 · 빈 목록, 수정 행, 칸별 문구, 처리 중 버튼 잠금.

mock 에서 실패 화면은 sessionStorage `terre.mock.failOnce` · `terre.mock.loseResponse` 에 `POST /admin/frameworks` 처럼, 관리자 목록 없는 서버는 `terre.mock.noAdminFrameworkList` 에 아무 값을 넣어 본다.
