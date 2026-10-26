# S15P31C107-123 사업장 ISIC 응답 연결

## 변경 이유와 계약

사업장을 저장한 뒤 수정·진단 화면을 다시 열면 국제 업종(ISIC)이 보이지 않았다.
사업장 응답에는 값이 있었지만 `industryOf()`가 `null/null/false`로 덮어쓰고 있었다.
이제 응답의 `isicCodes`, `isicNames`, `multiIsic`을 업종 선택 상태에 그대로 전달한다.

기준 develop: `7d3be0f8cb544d797a66febce89bd211ba530150` (MR !67 반영).

| 필드 | 사업장 목록·상세·등록·수정 응답 | 옛 응답에 없을 때 |
|---|---|---|
| isicCodes | string 또는 null | null |
| isicNames | string 또는 null | null |
| multiIsic | boolean | false |

`SiteDetail`은 `Site`를 상속한다. 필드는 옛 응답 호환을 위해 선택적으로 받는다.
ISIC는 현재 업종 기준표에서 조회하는 참고 정보이며 `SiteBody`에 넣지 않는다.
코드·이름의 연결 문자열과 복수 여부를 프런트에서 재계산하거나 입력값으로 저장하지 않는다.
업종이 없으면 선택 상태도 null이다.

mock도 등록·수정 응답과 목록·상세 재조회에 같은 정보를 포함한다.
옛 세션의 사업장에는 저장된 업종 코드로 현재 mock 기준표의 참고값을 붙인다.
이 조회 보정은 사업장 저장이나 진단 입력 변경으로 취급하지 않는다.
미연결 검사에 사용하는 mock 업종 99999는 합성 예시이며 실제 기준표의 업종·연계 정보가 아니다.

## 자동 검사

frontend에서 실행한다.

```text
npm.cmd run typecheck
npm.cmd run lint
npm.cmd run build
npm.cmd run test:scale
npm.cmd run test:isic
```

- `test:isic`: 24개. 수정 전 16개 실패, 수정 후 전체 통과.
- 실제 IndustryPicker·DiagnosisActivity·SiteModal 내부 SiteForm의 초기 서버 렌더에 코드·이름이 표시되는지 확인한다.
- 복수·단일·미연결·업종 없음·옛 응답과 옛 mock 세션의 재조회/변경, 참고값의 저장 요청 제외를 확인한다.
- 공정·규모 문자열·면적·도형·발전원 보존, 동일 입력/변경/복원과 과거 진단, 저장·진단 실패를 검사한다.
- 기존 규모 회귀 20개도 통과했다. 신규 검사는 frontend-test CI에서도 실행한다.

로컬 Node 24.18.0/npm 11.16.0 결과와 Node 22 CI 결과는 구분한다.
번들 크기 경고는 기준 코드에도 있던 경고다.

## 브라우저 재현

`tests/isic-browser.html`은 실제 SiteModal·DiagnosisActivity를 호출하는 합성 시험용 진입점이다.
DEV, `VITE_ISIC_SYNTHETIC_TEST=true`, 호스트 `127.0.0.1`을 모두 만족해야 API 호출 가능한 화면을 연다.
기본 앱의 production build 진입점에 포함하지 않는다.

1. 본인 시험용 Vite 프로세스에만 `VITE_ISIC_SYNTHETIC_TEST=true`를 지정한다.
2. mock은 `VITE_MOCK_API=true`로, 실제 API는 false로 분리한다. 실제 모드는 `/api` proxy가 본인 격리 backend를 가리키도록 로컬 프로세스 설정에서만 바꾼다. 공유/배포 API를 이 fixture에 연결하지 않는다.
3. 시험 계정으로 로그인하고 업종을 검색·선택한 뒤 합성 사업장을 등록한다.
4. 실제 사업장 수정 열기를 눌러 재검색 없이 ISIC 코드와 이름이 초기 표시되는지 확인한다.
5. 다른 단일 연결 업종으로 변경·저장하고 재조회, 새로고침 후 저장값 재조회를 확인한다.
6. 진단 입력에서 미연결 업종으로 변경해 저장하고 진단한다. ISIC가 null/null/false로 바뀌고 이전 값이 남지 않는지 확인한다.
7. 재조회 값과 저장 요청에서 공정·규모·원료·면적·경계를 확인하고 저장 요청에 ISIC 참고값이 없는지 확인한다.

이번 로컬 검증은 mock 5203과 격리 HTTP proxy 5204를 사용했다. 두 프로세스의 Vite 캐시는 분리했다.
mock에서는 01110 복수 → 20111 단일을 확인했다.
실제 HTTP에서는 합성 업종 89001 복수 → 89002 단일 → 89003 미연결을 확인했다.
복수 코드·이름과 multiIsic=true, 단일의 false, 미연결의 null/null/false를 재조회했다.

## 실제 HTTP 검증 범위

새 전용 PostGIS·Redis·로컬 backend JAR과 합성 업종·기업 회원·사업장만 사용했다.
API 17483, PostGIS 17484, Redis 17485로 다른 프로세스와 분리했고 회사 원본 폴더 대신 빈 시험 폴더를 사용했다.
스크리닝 주소는 미사용 17486으로 분리했다.

67개 HTTP/DB 조건 검사를 통과했다.

- 검색 후 등록/수정 응답과 목록·상세 재조회에서 복수·단일·미연결·업종 없음의 코드·이름·복수 여부 일치.
- 발전원 선택, 공정·원료·규모 문자열, 도형·면적 보존.
- 동일 입력/이름만 변경은 DB input_revision 유지, 업종 변경은 증가. inputRevision을 새 FE 응답/요청 필드로 추가하지 않음.
- 실패한 저장은 기존 값과 입력 변경 번호를 유지.
- 저장 성공 후 미구현 assessment API의 404에도 저장값 유지.
- 재기동 후 로그인·합성 사업장·선택 발전원·ISIC 재조회 유지.

실제 브라우저에서는 같은 격리 HTTP 서버에 연결한 프런트의 수정·진단 입력과 새로고침을 별도로 검사했다.
SSR·mock 검사를 실제 HTTP 실행 결과로 대신하지 않았다.

스크리닝 서버는 기동하지 않아 전체 `/actuator/health`는 503/DOWN이었다.
진단 계산 API 성공, 전체 서비스 정상, 실제 회사 기준표·실배포 데이터와의 정합성을 검증한 것은 아니다.
이 제약과 사업장 저장/조회 및 화면 표시의 확인 범위를 구분한다.
공유 개발·배포 API/DB·컨테이너는 수정하거나 재시작하지 않았다.
비밀번호·쿠키·JWT 값은 보고서에 기록하지 않는다.
