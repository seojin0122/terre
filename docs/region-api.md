# 지역 검색·요약 API (S15P31C107-44)

기존 행정경계·고도·공개 보호지역과 접근 가능한 프로젝트의 실제 관측을 읽는다. 이 변경에는 관측 업로드(62), 관리자 설정 API(97), 프로젝트 담당자 배정(103), 화면 연결·배포 검증(118)을 포함하지 않는다. 모든 경로는 로그인 쿠키가 필요하고 `Cache-Control: no-store`로 응답한다.

## 요청

| GET 경로 | 입력 | 응답 |
| --- | --- | --- |
| `/api/v1/regions?q=` | 시군구·읍면동 이름 또는 전체 이름 일부, 공백으로 나눈 모든 단어 포함, 최대 100자 | 이름·코드 순 최대 30개 검색 결과. 빈 검색어·검색 결과 없음은 `[]` |
| `/api/v1/regions/list?parent=` | 생략하면 시도, 시도 코드면 시군구, 시군구 코드면 읍면동 | 바로 아래 단계 목록. 읍면동 아래는 `[]` |
| `/api/v1/regions/{code}` | 지역 코드 1개 | 상세 요약 |
| `/api/v1/regions/summary?codes=` | 쉼표로 구분한 코드 | 한 지역 또는 복수 읍면동 합집합 요약 |
| `/api/v1/regions/species?codes=` | 위 요약과 같은 코드 계약 | 멸종위기 I급 → II급 → 국명 → KTSN 순, 최대 5종 카드 |

지역 코드는 2~20자리 숫자 문자열이다. `codes` 전체 길이는 최대 500자, 공백·중복을 제거한 뒤 1~20개다. 여러 지역은 읍면동끼리만 허용하며 다른 시군구의 읍면동도 합칠 수 있다. 순서와 중복이 달라도 같은 결과를 반환한다. `parent`는 단일 코드만 받는다. 검색어 `여수 돌산`과 `돌산 여수`는 모두 `전라남도 여수시 돌산읍`에 매칭하며, 연속 공백·탭을 구분자로 처리한다. 각 단어의 `%`, `_`, `!`는 검색 와일드카드가 아닌 문자로 처리한다.

입력 오류는 `400 INVALID_REQUEST`, 존재하지 않는 코드는 `404 REGION_NOT_FOUND`, 로그인 없음은 `401`, 기업 역할의 소속 없음은 `403 FORBIDDEN`, DB 접근 장애는 `503 SERVICE_UNAVAILABLE`이다. DB 장애를 빈 목록이나 자료 없음으로 바꾸지 않는다.

## 응답과 계산

검색·계층 목록은 `frontend/src/lib/api.ts`의 `RegionHit` 필드인 `code`, `name`, `fullName`, `level`, `bbox`를 사용한다. 상세·합산은 `RegionDetail`의 필드를 유지하고 자료 상태를 추가한다.

- `codes`는 코드 오름차순이다. 복수 요약의 `code`는 첫 코드, `level`은 `EMD`, `parentCode`는 공통 부모가 없으면 `null`이다. `bbox`는 `[서, 남, 동, 북]`, `center`는 합집합 내부 대표점 `[경도, 위도]`다. 대표점은 종 관측 위치가 아니다.
- `areaKm2`는 WGS84 geography의 합집합 면적(km²)이다. 표시용 반올림은 화면에서 한다.
- `elevation`은 `{minM,maxM,meanM,source}` 또는 `null`이다. 모든 선택 지역에 수치와 양수 `cells`가 있어야 합산한다. 최저·최고는 극값, 평균은 셀 수로 가중하여 소수 한 자리로 반올림한다. 0m·음수는 유효한 수치다. 유효한 고도 자료가 하나도 없으면 행 존재 여부와 무관하게 `dataStatus.elevation=NO_DATA`다. 일부 지역만 유효하거나 선택 도형이 서로 겹치면 `PARTIAL`이며, 평균을 추정하지 않고 전체 `elevation`을 `null`로 보낸다. 원본 래스터의 정밀 재계산을 대신하지 않는다.
- `protectedAreas`는 `active_protected_area`에 있는 공개 도형의 양수 면적 교차만 포함한다. `source`와 `asOf`는 도형 출처와 `source_date`다. `shareOfRegion`은 0~1 비율이다. 경계선만 닿으면 제외한다.
- `protectedTotal.designations`는 교차하는 지정 도형 수, `overlapKm2`는 지정 도형 교차 영역의 합집합 면적이다. 서로 겹친 면적을 두 번 세지 않는다. `NATIONAL_PARK_3KM`는 목록에 포함하되 총 지정 수·면적·비율에서는 제외한다.
- `NATIONAL_PARK_3KM`를 제외한 공개 보호 도형이 하나도 없으면 `protectedLayer=false`, `protectedAreas=[]`, `protectedTotal=null`이다. 3km 참고 버퍼만 남은 경우도 자료 없음으로 처리한다. 실제 공개 보호 자료가 있으나 해당 지역과 겹치지 않으면 합계는 0이다. 이는 현재 적재된 공개 자료의 결과이며 전국 자료의 완전성을 보증하지 않는다.
- `species`는 `{endangeredCount,grade1,grade2,lastObservedYear,source,note,status}`다. 개수는 **관측 횟수가 아닌 고유 KTSN 종 수**다. 같은 종의 관측이 여러 개여도 한 종으로 센다. 관측 등급 I·II가 있으면 사용하고, 없으면 종 목록 등급을 사용한다. 같은 종의 등급이 다르면 I급을 우선한다. 연도는 해당 지역의 접근 가능한 관측 중 마지막 연도, 출처는 집계된 보호종 목록의 출처다.

## 관측 범위와 자료 없음

좌표가 있고 선택 지역 합집합 내부·경계에 있는 `species_observation`만 지역 관측으로 사용한다. 종 목록만 존재하는 행, `species_candidate`, 좌표 없는 관측은 지역 보호종으로 추정하지 않는다. 미매칭 종을 특정 보호종으로 바꾸지 않는다.

기업은 자기 기업 프로젝트, 컨설턴트는 자신이 만든 프로젝트, 관리자는 전체 프로젝트의 관측만 읽는다. 현재 스키마에 담당자 연결표가 없으므로 컨설턴트 범위는 103번의 배정 기능이 연결될 때 확장해야 한다. 이 API는 모든 역할에 정확한 관측 좌표·거리·관측 횟수를 반환하지 않는다.

| `species.status` / `dataStatus.observations` | 의미 | 개수 |
| --- | --- | --- |
| `NO_DATA` | 접근 가능한 관측 자료 자체가 없음 | `null` |
| `NO_RECORDS` | 접근 가능한 자료는 있지만 해당 지역에 위치를 확인할 관측이 없음 | `null` |
| `AVAILABLE` | 해당 지역의 실제 관측 자료를 확인함 | 고유 보호종 수. 일반종 관측만 있으면 0 |
| `LOCKED` | 무료 열람 설정에 의해 잠김 | 개수·연도·출처 모두 `null`, 카드 `[]` |

어떤 상태도 조사 완료, 서식 부재, 안전함을 의미하지 않는다. 화면은 `species.note`와 자료 상태를 함께 표시해야 한다.

`dataStatus`에는 `elevation`(`AVAILABLE/NO_DATA/PARTIAL`), `protectedAreas`(`AVAILABLE/NO_DATA`), `observations`(위 표), `photos`(`AVAILABLE/NO_DATA/HIDDEN`), `settings`(`DEFAULT/CONFIGURED/INVALID`)를 별도로 제공한다. 사진이나 설정이 준비되지 않았다고 관측·고도까지 준비된 것으로 판단하지 않는다.

종 카드 목록은 기존 배열 응답을 유지한다. 목록만으로 `[]`의 이유를 잃지 않도록 `X-Terre-Observation-Status`, `X-Terre-Photo-Status`, `X-Terre-Settings-Status` 헤더를 함께 보낸다. `AVAILABLE` 사진 상태는 반환 카드 중 적어도 하나에 사용 가능한 사진이 있다는 뜻이다.

## 사진·표시 설정 인계

사진은 HTTPS 이미지·원본 페이지 주소, 저작자 표시 문자열 안의 허용 라이선스가 모두 있어야 반환한다. 허용 라이선스는 기존 `scripts/load_photos.py`와 같은 CC0, CC BY, CC BY-SA, Public domain/PDM/PD, KOGL Type 1 범위다. NC·ND나 불명확한 표기는 숨긴다. URL 사용자 정보도 허용하지 않는다. 하나라도 빠지면 `photoUrl`, `photoCredit`, `photoPage`를 모두 `null`로 반환한다. 요청 시 외부 사진을 다운로드하거나 라이선스를 추정하지 않는다. 사진의 원본·권리 적재 검증은 50번에서 계속 담당한다.

44번은 기존 `app_setting`의 **카드 전용 읽기 계약**만 추가한다. 관리자 쓰기 API나 종 원본 전체 컬럼 열람 기능은 추가하지 않는다.

| 키 | 값 | 누락 시 |
| --- | --- | --- |
| `species.card_fields.CORP` / `CONSULTANT` / `ADMIN` | `ktsn,koreanName,scientificName,taxonGroup,grade,photoUrl,photoCredit,photoPage` 중 쉼표 구분 목록. 빈 문자열은 카드 전체 숨김 | 위 카드 8개 항목 허용 |
| `species.free_access` | 정확히 `true` 또는 `false` | `true` |

허용 항목 밖의 키나 잘못된 boolean 값은 `INVALID`로 표시하고 카드 필드를 전부 숨긴다. 사진의 출처 필드 중 하나라도 표시 대상에서 빠지면 사진도 함께 숨긴다. 설정은 요청마다 다시 읽으며 설정·관측·요약은 한 DB 스냅샷으로 조회한다. 무료 접근이 `false`면 FREE 기업의 카드와 종 요약을 서버에서 제거한다. 기업 카드 설정은 종 요약 개수의 열람 설정과 별개이며 요약 잠금은 `species.free_access`로 적용한다.

97번의 일반 종 정보 기본 4항목 계약과 이 **지역 카드 기본 항목**은 구분한다. 97번에서 위 카드 키를 관리하거나 일반 설정으로 통합할 때는 두 계약의 기본값·역할·무료 잠금을 함께 맞춰야 한다. 임의의 컬럼명을 SQL에 넣거나 숨긴 값을 프런트에서만 감추면 안 된다.

## 118번 연결 시 확인할 것

- 프런트 `RegionDetail.species` 개수·연도와 `protectedTotal`을 nullable로 취급하고 `status`·`dataStatus`를 읽는다. 자료 없는 값을 `0`으로 치환하지 않는다. 카드의 숨긴 필드는 키 자체가 없을 수 있다. 이번 변경은 해당 프런트 파일을 수정하지 않는다.
- 카드 호출은 `/regions/species?codes=`다. 기존 타입 파일 주석의 `/{code}/species` 경로는 실제 호출 경로가 아니다.
- 실자료 인계 시 배포 커밋·조회 시각, 행정경계 출처, 49번 DEM 파일 버전·통계 출처·셀 수, 50번 사진 출처·라이선스·적재일, 62번 관측 업로드 회차, 97번 적용 설정을 별도로 기록한다. 현 스키마에 없는 자료 버전·조사 범위는 생성하거나 추정하지 않는다. 44번의 가상자료 검증을 실자료 화면 완료로 보고하지 않는다.

## 검증 실행

단위 테스트는 `backend/gradlew test`, 통합 테스트는 PostGIS 17/3.5의 전용 `terre_regions_test` 또는 전체 지도 테스트용 `terre_tiles_test`를 지정한 `backend/gradlew integrationTest`로 실행한다. 새 `RegionApiIntegrationTest`는 UUID 임시 스키마·빈 회사자료 폴더를 만들고 정리하며 운영 `.env`나 원본 자료를 읽지 않는다. 다른 통합 테스트도 함께 실행할 때는 기존 지도 테스트가 요구하는 `terre_tiles_test`와 격리 Redis를 사용한다.

검증 범위는 5개 API, 입력·인증 오류, 복수 도형·고도·보호지역 중복 제거, 고유종 집계·5장 정렬, 기업/담당자 분리, 후보·좌표 없는 행 제외, 사진 검증, 설정 즉시 반영·무료 잠금·자료 없음이다. 저장소에 `scripts/smoke_test.py`가 없으므로 실행 JAR에 로그인 쿠키를 발급받아 같은 경로를 실제 HTTP로 확인한다. 개발 DB·실제 회사자료·실서비스 계정은 테스트에 사용하지 않는다.

2026-10-26 초기 검증: `gradlew test integrationTest bootJar` 성공. 단위 테스트 524개 통과·Windows 심볼릭 링크 환경 조건 2개 건너뜀, 통합 테스트 88개 통과·실제 FastAPI 주소 미설정 1개 건너뜀. 실행 JAR은 격리 DB·Redis에서 가입·로그인 쿠키와 함께 HTTP 24개 검사를 통과했다. HTTP 검사에는 자료가 없는 응답, 즉시 설정 변경, 무료 잠금과 DB 조회 실패의 503 응답을 포함했다. 실자료와 배포 브라우저 화면은 확인하지 않았다.

2026-10-26 회귀 보강 검증: 수정 전 독립 검증에서 실패한 복수 단어 검색·3km 참고 버퍼만 존재·빈 고도 행의 상태 판정을 수정했다. 검색 단어 순서·연속 공백·탭·문자 그대로의 와일드카드 처리, 실제 보호자료의 미교차 0건, 전체/일부 고도 자료 누락과 유효한 0m·음수를 함께 검증한다. 도메인 단위 테스트 2개와 실제 PostGIS API 통합 테스트 3개를 추가했다.

최신 `develop`으로 Rebase한 뒤 `gradlew test integrationTest bootJar`가 성공했다. 단위 테스트 **526개 통과·Windows 링크 환경 조건 2개 건너뜀**, 통합 테스트 **92개 통과·실패·오류·건너뜀 0개**다. 통합 테스트의 실제 FastAPI 연결도 활성화했다. 격리 DB·Redis의 실행 JAR에 실제 로그인 쿠키를 사용한 **HTTP 검사 39개가 모두 통과**했다. 이 중 추가 15개는 위 세 수정과 검색 공백·순서·와일드카드, 정상적인 미교차 0건, 전체/일부 고도 자료 없음의 구분을 확인한다. 개발 DB·회사 원본·배포 브라우저 화면은 사용하거나 확인하지 않았다.
