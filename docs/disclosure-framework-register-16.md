# 공시 기준 등록·수정 API (S15P31C107-16)

관리자가 공시 기준(Framework: 기준코드·이름·판·정렬)을 등록·수정하는 유스케이스. `AdminFrameworkService.register`/`update`, 포트는 `FrameworkRepository.existsByCode`/`save`.

## 알려진 제한: 등록 동시성 (나중에 검증)

`register`는 중복 코드 확인(`existsByCode`)과 저장(`save`)이 각각 별도 호출이고(`@Transactional` 없음), `save`는 PK(code) 기준 upsert다. 관리자 두 명이 거의 같은 시각에 같은 코드로 등록하면:

- 앞 요청이 먼저 커밋되면: 뒤 요청의 `existsByCode`가 이미 그 값을 보지 못했을 수 있어 409 없이 조용히 덮어쓸 수 있다.
- 거의 동시면: PK 위반으로 503이 날 수 있다.

ADMIN 전용·저빈도 기능이라 지금은 그대로 두고, 이후 동시성 제어를 다루는 작업에서 다음을 검증한다.

- `register`/`update`에 `@Transactional` 추가.
- 등록을 INSERT 전용으로 분리(포트 분리 또는 `saveAndFlush`), PK 위반을 어댑터에서 도메인 예외(409)로 매핑. `MemberRepositoryAdapter.save`의 `DataIntegrityViolationException → DuplicateEmailException` 패턴 참고.
