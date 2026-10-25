# 08. API 공통 응답 형식(래퍼) 설계

성공 응답과 실패 응답을 **하나의 형식**으로 감싸서 내려주는 방법을 정해요. 상태: **설계안** (팀 합의 전, 별도 Jira 이슈로 구현해요).

## 1. 왜 필요한가

지금은 성공과 실패의 모양이 달라요.

| 구분 | 지금 모양 |
| --- | --- |
| 성공 | 본문을 그대로 내려줘요. 예: `{ "id": 1, "email": "…" }`, 일부는 본문 없이 204 |
| 실패(컨트롤러에서 난 오류) | `{ "message": "…", "code": "INVALID_REQUEST" }` |
| 실패(보안 필터가 낸 401·403) | 본문이 없어요. 프론트가 `defaultMessage(status)` 로 대신 채워요 |

- 성공과 실패를 모양으로 구분할 수 없고, 입력 검증에서 **어느 칸이 틀렸는지** 알려 줄 자리도 없어요.
- 앞으로 API 가 늘수록 모양이 제각각이 되기 쉬워서, 지금 한 번 정해 둬요.

## 2. 응답 모양

HTTP 상태 코드(200, 201, 400, 409, 503 등)는 **지금처럼 그대로** 쓰고, 본문만 한 모양으로 통일해요.

### 성공

```json
{
  "success": true,
  "message": null,
  "data": { "id": 1, "email": "user@example.com", "role": "CORP", "onboarded": false }
}
```

### 실패

```json
{
  "success": false,
  "message": "이메일 형식이 맞지 않습니다.",
  "code": "INVALID_REQUEST",
  "data": null,
  "errors": [
    { "field": "email", "message": "이메일 형식이 맞지 않습니다." }
  ]
}
```

### 필드 규칙

| 필드 | 성공 | 실패 | 설명 |
| --- | --- | --- | --- |
| `success` | `true` | `false` | 성공 여부 |
| `message` | 보통 `null` | 사용자에게 그대로 보여 줄 문구 | 화면에 그대로 보이므로 "~합니다", "~해 주세요" 체로 써요 |
| `code` | 없음 | 오류 종류(`ErrorCode` 이름) | 프론트가 분기할 때 써요. 지금 계약(`message`, `code`)과 같아요 |
| `data` | 응답 본문 | `null` | 없는 값은 `null` 이에요 (`0` 과 "데이터 없음"을 구분해요) |
| `errors` | 없음 | 입력 검증 실패(400)일 때만 칸별 오류 목록, 그 밖에는 빈 목록 | `field` 는 요청 JSON 의 필드 이름이에요 |

- 본문이 없는 응답(로그아웃 · 재발급의 **204**)은 지금처럼 본문 없이 둬요.
- 필드마다 `ErrorCode` 를 따로 만들지 않아요. 입력 오류는 `INVALID_REQUEST` 하나로 두고, 어느 칸인지는 `errors[].field` 로 알려요.

## 3. 백엔드 구현 방향

- 위치: 여러 도메인이 같이 쓰므로 `kr.terre.global.response` 에 `ApiResponse<T>` 와 `FieldErrorResponse` 를 두어요(둘 다 record). 기존 `global.exception.ErrorResponse` 는 `ApiResponse` 로 대체해요.
- 팩토리: `ApiResponse.ok(data)`, `ApiResponse.ok(message, data)`, `ApiResponse.fail(errorCode, message)`, `ApiResponse.invalid(errorCode, fieldErrors)`.
- **성공은 컨트롤러가 직접 감싸요**: `return ResponseEntity.ok(ApiResponse.ok(body))`. 자동으로 감싸는 방식(`ResponseBodyAdvice`)은 문자열 응답 · 헬스체크(`/actuator`) · 파일 내보내기 · 204 에서 예외 처리가 필요해서 쓰지 않아요.
- **실패는 `GlobalExceptionHandler` 가 한 곳에서 만들어요**:
  - `CustomException` → `ApiResponse.fail(...)`
  - `MethodArgumentNotValidException` → 모든 필드 오류를 `errors` 로 담아요(지금은 첫 오류 문구만 써요)
  - `HttpMessageNotReadableException`, `DataAccessException`(503) → `ApiResponse.fail(...)`
- **보안 필터가 내는 401·403도 같은 모양으로 맞춰요**: 필터 오류는 컨트롤러 어드바이스를 거치지 않아요(지금은 Spring 기본 처리라 본문이 없어요). `SecurityConfig` 에 `AuthenticationEntryPoint`(401)와 `AccessDeniedHandler`(403)를 등록해 `ApiResponse.fail` 모양의 JSON 을 써요.
- 응답 DTO 규칙은 그대로예요: 도메인 객체를 그대로 내보내지 않고 `presentation` 에서 응답 DTO(record)로 바꾼 뒤 `data` 에 담아요.

## 4. 프론트엔드 영향

- `frontend/src/lib/api.ts` 의 `request()` 한 곳이 응답을 꺼내므로 고칠 곳이 모여 있어요.
  - 성공: `data.data` 를 꺼내 돌려줘요 (지금은 `data as T`).
  - 실패: `message` · `code` 에 더해 `errors` 를 `ApiError` 에 담아요.
- `mockApi.ts` 의 `ok()` / `fail()` 도 같은 모양으로 맞춰요.
- 화면은 `errors[].field` 로 해당 입력칸 아래에 오류 문구를 표시할 수 있어요(가입 화면 등).
- 모든 API 의 응답 모양이 한꺼번에 바뀌므로 **백엔드와 프론트를 같은 때에 바꿔요.** 형식이 섞인 기간을 두지 않아요.

## 5. 기존 API 변경 범위

- 로그인 · 내 정보 · 가입 · 첫 설정 등 지금 있는 모든 컨트롤러의 응답이 `ApiResponse` 로 바뀌어요.
- 테스트의 `jsonPath("$.id")` 같은 검사가 `jsonPath("$.data.id")` 로 바뀌어요.
- 아직 만들지 않은 API 는 처음부터 이 형식으로 만들어요.

## 6. 구현 순서(별도 이슈, 동작 하나씩 RED → GREEN)

1. `ApiResponse` · `FieldErrorResponse` 와 팩토리 (model 단위 테스트).
2. `GlobalExceptionHandler` 가 실패를 `ApiResponse` 로 내려줘요 (`errors` 포함).
3. 보안 필터의 401 · 403 을 같은 모양으로.
4. 기존 컨트롤러의 성공 응답을 감싸요 (로그인 · 내 정보 · 가입).
5. 프론트 `api.ts` · `mockApi.ts` 를 같이 바꿔요 (프론트 담당과 맞춰요).
6. 실제 앱을 띄워 가입 · 로그인 · 오류 흐름을 직접 확인해요.

## 7. 정해진 것 / 열린 질문

**정해진 것**
- HTTP 상태 코드는 그대로 써요.
- 입력 오류는 `INVALID_REQUEST` 하나로 두고 칸 이름은 `errors[].field` 로 알려요.
- 성공은 컨트롤러가 직접 감싸요.

**팀과 정할 것**
- 성공 `message` 를 쓸 곳이 있는지(없으면 항상 `null`).
- `errors` 를 실패가 아닐 때 아예 빼는지, 빈 목록으로 두는지.
- 프론트 담당과 바꾸는 시점(백엔드와 같은 때).
- 헬스체크 · 파일 내보내기처럼 래퍼를 쓰지 않을 예외 경로 목록.

## 8. 이 설계가 닿는 곳

- 배경: S15P31C107-79(가입 · 첫 설정)는 **현재 형식(`{message, code}`와 본문 그대로)** 으로 머지됐어요. 가입 · 로그인 · 첫 설정 · 공시 기준 목록 응답도 이 래퍼 이슈에서 함께 바꿔요.
- 관련 규칙: `backend/AGENTS.md`("응답 JSON 이름은 `frontend/src/lib/api.ts` 와 같아야 해요. 없는 값은 `null`"), [06. 백엔드 개발 방식](06-backend-ddd.md).
