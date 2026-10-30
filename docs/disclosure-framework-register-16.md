# 공시 기준 등록·수정 API (S15P31C107-16)

관리자가 공시 기준(Framework: 기준코드·이름·판·정렬)을 등록·수정하는 유스케이스. `AdminFrameworkService.register`/`update`, 포트는 `FrameworkRepository.lockForRegistration`/`existsByCode`/`findAll`/`insert`/`save`.

## 등록 규칙

- 코드 비교 키는 지표 엑셀 검사(`IndicatorSheetParser`)와 같은 규칙(`Framework.normalizeCode`: 공백·밑줄·가운뎃점 제거, 대문자)을 쓴다.
- 키가 빈 코드(예: `___`)는 엑셀의 어떤 행과도 맞출 수 없어 400(`FRAMEWORK_CODE_INVALID`)으로 거절한다.
- 원문이 같은 코드는 409(`FRAMEWORK_ALREADY_EXISTS`), 원문은 달라도 키가 같은 코드(예: `ESRS_E4` 가 있을 때 `esrs_e4`)는 409(`FRAMEWORK_CODE_CONFLICT`)로 거절한다. 둘 다 있으면 엑셀 검사가 그 키의 행을 모호하다고 모두 건너뛰기 때문이다.

## 등록 동시성

- `register` 는 `@Transactional` 이고, 확인 전에 `lockForRegistration`(PostgreSQL 트랜잭션 단위 권고 잠금)으로 등록끼리 줄을 세운다. 같은 코드나 키만 같은 코드가 동시에 들어와도 뒤 요청은 앞 요청의 결과를 보고 409 가 된다.
- 저장은 `insert`(INSERT 전용)라 기존 값을 갱신하지 않는다. 잠금을 거치지 않는 경로가 같은 코드를 먼저 넣었으면 기본키 위반을 어댑터가 `FrameworkAlreadyExistsException` 으로 바꾸고 409 로 답한다. `save`(merge, 있으면 갱신)는 수정에서만 쓴다.
- 회귀 검사: `AdminFrameworkRegisterConcurrencyIntegrationTest`(같은 코드 동시 등록 → 하나만 성공·나머지 409·먼저 저장된 값 보존, 키만 같은 코드 동시 등록 → 하나만 남음).

## 알려진 제한

- 키 유일성은 DB 제약이 아니라 등록 잠금으로 지킨다. 등록 API 를 거치지 않고 `framework` 표에 직접 넣으면(마이그레이션·수동 SQL) 키가 겹칠 수 있고, 그때 엑셀 검사는 그 키의 행을 모호하다고 건너뛴다(조용히 다른 코드로 붙이지는 않는다).
