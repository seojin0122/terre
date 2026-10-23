# 지도 벡터 타일 (S15P31C107-35)

지도 화면은 PostGIS에 적재된 기준 자료를 MVT로 읽는다. 별도 타일 파일이나 외부 지도 키는 필요하지 않다.

## 조회 계약

| 요청 | 내용 | MVT source-layer / 속성 |
| --- | --- | --- |
| `GET /api/v1/tiles/sgg/{z}/{x}/{y}.mvt` | 시군구 경계 | `sgg`: `code`, `name`, `full_name` |
| `GET /api/v1/tiles/emd/{z}/{x}/{y}.mvt` | 읍면동 경계 | `emd`: `code`, `name`, `full_name` |
| `GET /api/v1/tiles/protected/{z}/{x}/{y}.mvt` | 공개 보호지역 | `protected`: `id`, `name`, `kind`, `kind_name` |
| `GET /api/v1/layers` | 공개 보호지역 범례·표시 설정 | `frontend/src/lib/api.ts`의 `MapLayers` |

- XYZ 좌표는 `0 ≤ z ≤ 18`, `0 ≤ x,y < 2^z`를 받는다. 없는 레이어·잘못된 좌표는 `404 MAP_TILE_NOT_FOUND`다.
- 정상 빈 타일은 `200`과 빈 바이트다. 읍면동은 9단계부터 제공한다. 프런트는 시군구·보호지역을 5단계, 읍면동을 9단계부터 요청하고 14단계 이후에는 같은 타일을 확대한다.
- 타일 응답 형식은 `application/vnd.mapbox-vector-tile`이다. PostGIS에서 공간 인덱스로 후보를 좁히고, 확대 단계에 맞게 단순화한 후 extent 4096·buffer 64로 자른다.
- 보호지역은 `active_protected_area` 공개 뷰만 읽는다. `is_public=false`인 종류는 타일·레이어 목록에서 모두 빠진다. 회사·사업장·생물종 관측 좌표는 이 API에 포함하지 않는다.

`MapLayers`는 `revision`과 `layers`를 반환한다. 각 레이어는 `code`, `name`, `color`, `defaultOn`, `sensitiveArea`, `sensitiveType`, `source`, `refDate`, `dashed`를 가진다. 국립공원 주변 3km는 보호지역 자체가 아닌 참고 범위로, `dashed=true`다.

출처와 기준일은 레이어 등록 메타데이터를 우선하고, 비어 있으면 해당 공개 도형과 `data_source`의 자료를 쓴다. 브이월드 자료는 원 제공기관도 함께 표시한다. 등록 파일명·등록자 정보는 응답하지 않는다.

## 공개·인증·캐시 정책

위 **GET 경로만 로그인 없이 조회**할 수 있다. MapLibre가 직접 타일을 요청하므로 이 경로에서는 접속 쿠키를 읽지 않는다. 만료·폐기·해석할 수 없는 쿠키가 남아 있어도 공개 지도는 정상 조회된다. `/api/v1/me` 등 다른 API의 인증과 관리자 권한은 기존 규칙을 따른다.

- 행정경계: `Cache-Control: max-age=3600, public`
- 보호지역·레이어 목록: `Cache-Control: no-store`

보호지역은 비공개 전환 뒤 새 요청에 이전 타일이 재사용되지 않도록 HTTP 캐시를 금지한다. 목록의 `revision`은 공개 표시 속성과 공개 도형의 행 변경 번호(`xmin`)를 해시한 값이다. 같은 건수로 도형을 수정하거나 다시 적재해도 바뀐다. 두 조회는 같은 읽기 전용 스냅샷에서 수행한다. 프런트 `MapCtl.setRegistry`는 새 목록을 받으면 이 값을 타일 URL의 `v` 쿼리에 넣어 타일을 갱신한다. 현재 화면은 진입할 때 목록을 조회하므로, 관리자가 변경한 뒤 이미 열린 화면은 다시 진입해야 반영된다. 다른 실행에서 같은 값이 유지된다는 의미의 영구 데이터 버전은 아니다.

## 확인 방법

1. 별도 PostGIS DB를 준비하고 `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`를 지정한다. 개발 DB에 테스트를 실행하지 않는다.
2. `backend/gradlew test integrationTest bootJar`를 실행한다. 실제 FastAPI 확인은 `SCREENING_INTEGRATION_URL`을 지정한다.
3. `MapTileIntegrationTest`는 무작위 스키마에 가상 경계를 적재하고 MVT를 직접 해석해 속성·공개 전환·도형 변경·버퍼·인증·빈 타일을 확인한다. 테스트용 스키마는 종료 시 제거한다.
4. 서버와 프런트를 같은 출처로 연결한 뒤 지도에서 행정경계와 보호지역을 켜고 끈다. 접속 쿠키가 만료된 상태에서도 직접 타일 GET은 `200`, 회원 조회는 `401`인지 확인한다.

운영 반영 뒤에는 배포 주소에서 같은 확인을 다시 수행한다. DEM PNG 타일과 관리자 레이어 변경 API는 이 벡터 타일 API의 범위 밖이다.

## 로컬 검증 기록 (2026-10-23)

- 단위 테스트 314개, 통합 테스트 15개 통과(실패·건너뜀 0). 지도 통합 테스트 10개에는 세계 끝을 포함하는 저배율 타일과 주 타일 밖의 버퍼 도형 회귀도 포함한다.
- 백엔드 `bootJar`, 기존 프런트 `npm run build` 통과. JAR를 직접 실행해 실제 FastAPI와 연결한 `/actuator/health`도 `200`을 확인했다.
- 개발 DB의 공개 지도 테이블만 별도 DB로 복사했다(행정경계 3,830행, 보호지역 19,986행). 원본 DB는 변경하지 않았다.
- 임시 점검 화면에서 기존 프런트 `MapCtl`과 실제 API를 연결했다. 전국·광주 확대에서 시군구·읍면동·공개 보호지역 표시, 행정경계·보호지역 토글을 확인했다. HttpOnly 쿠키에 실제 서명된 만료 토큰을 넣어 MapLibre 직접 타일·목록 `200`, 회원 조회 `401`도 확인했다.
- 대표 타일 6종을 각각 두 번 요청했을 때 로컬 응답은 약 8~480ms, 본문은 259~166,888바이트였다. 배율·도형 밀도에 따라 달라지며 부하 시험이나 운영 성능 보장은 아니다.
- 저장소에 `scripts/smoke_test.py`가 없어 JAR HTTP 조회와 위 브라우저 확인으로 기동 흐름을 점검했다. 배포 서버에서의 확인은 운영 반영 후 남아 있다.
