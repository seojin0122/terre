# 육각 지도 공간 API (S15P31C107-63)

기준: 팀 develop `ece2b24`, 사용자 기준 서비스 `c893701`의 `HexMapController → HexMapService`와 `HexCard → lib/map/hex` 호출 경로.

## 호출과 표현

인증된 `CORP`, `CONSULTANT`, `ADMIN`이 `GET /api/v1/sites/{id}/hex`로 설정을 읽고, 화면의 h3-js가 만든 `{cells:[{id,ring:[[경도,위도],...]}]}`를 같은 경로에 POST한다. 기업 담당자의 다른 기업 사업장은 404이며 직원은 고객 사업장을 읽을 수 있다. 무료·유료에 별도의 공간 격자 차등을 추가하지 않는다.

GET은 `siteId,lat,lng,assessmentId,resolution,speciesGridKm,nearKm,radiusKm,bandsKm,pressures,notes`, POST는 `pressures,cells,groups,speciesAreas,protectedLayer,speciesLayer,sources`를 반환한다. 칸 결과는 `id,location,reason,distance,band,nearM,species`이다. 서버가 H3 셀 번호를 다시 생성하지 않으며 제공된 다각형의 도심으로 공간 계산을 한다.

초기 설정은 H3 해상도 9, 표시 반경 5km, 근접 거리 1km, 거리 구간 1·3·5km, 종 공개 격자 6km다. `V19`는 원본 기본값을 추가하되 기존 설정을 덮어쓰지 않는다. 이 숫자는 새로운 생태 점수식이 아니다.

## 거리와 자료 유무

- 공개(`active_protected_area`)이며 `protected_kind.sensitive_area=true`인 원본 경계까지 EPSG:5179 미터 좌표로 도심의 최단거리를 구한다. 표시용 합집합 캐시나 지도 타일 단순화 도형은 계산에 쓰지 않는다.
- 자료가 전혀 없으면 `NO_DATA`, `band/nearM=null`이다. 자료가 있으나 최대 구간 안에서 찾지 못하면 `BEYOND`, 마지막 구간+1, `nearM=null`이다. 관측 자료 없음과 관측이 0건인 것은 같은 의미가 아니다.
- 경계·내부의 실제 거리가 0이면 `INSIDE`, band 0, nearM 0이다. 바깥의 양수 거리는 반올림 전 거리로 구간을 정하고 **10m 단위 올림**으로 표시한다. 1m는 10m이며 내부가 되지 않는다.
- 칸 위치는 보호지역 내부 또는 멸종위기종 고정 격자 내부이면 HIGH, 1km 이내이면 MID, 나머지는 ND다. 확인된 조사 범위 없이 LOW를 새로 만들지 않는다.

## 종 위치 보호

EPSG:5179 원점에서 `floor(x/6000),floor(y/6000)`로 정한 고정 사각형에 멸종위기종 관측이 있는지만 읽는다. 요청의 셀 크기나 경계는 종 공개 구역을 정하지 않는다. 관측은 원본처럼 모든 프로젝트를 대상으로 하되 응답에는 종 이름·번호·관측점·개수·날짜 없이 격자 외곽선만 소수 6자리로 전달한다. `speciesLayer`는 위치가 있는 관측 자료 존재 여부이며 해당 격자에 멸종위기종이 없더라도 자료 자체는 존재할 수 있다.

## 진단과 보존

최신 assessment의 `site_input_revision`이 현재 사업장 `input_revision`과 일치할 때만 assessmentId와 압력을 연결한다. 누락·오래된 진단이면 pressures와 groups를 비워도 현재 거리와 종 격자는 계산한다. 입력을 원래 값으로 되돌려도 revision은 되돌리지 않는다.

진단 스냅샷이 있으면 당시 압력 이름·수준·점수를 읽고, 없는 기존 진단만 pressure_result와 기준표를 조회한다. 압력×위치 그룹은 기존 priority_matrix가 우선이며 행이 없을 때만 원본의 기존 설정 기준을 사용한다. 새 감쇠식·진단 생성·입력 변경·압력값 재산정은 없다. 81의 진단 생성 구현과 실제 배포 자료 연결은 별도 통합 검증 범위다.

## 입력과 회귀 확인

1~3000칸, 고유한 비어 있지 않은 식별자, 3~20점의 국내 단순 다각형을 받는다. null, 비유한 숫자, 중복점, 퇴화, 자가 교차, 다른 칸과 중복된 ID와 사업장 반경+2km 밖 도심은 400이다. 열린 링·닫힌 링은 같은 경계로 해석한다. 원본보다 명확한 입력 오류를 제공하며 기존 공개 API·원본 도형·사업장·진단은 변경하지 않는다.

`./gradlew test bootJar`는 외부 서버 없이 실행한다. `JdbcHexMapRepositoryIntegrationTest`는 `localhost`·`127.0.0.1` 또는 CI 서비스 별칭 `postgres`의 `terre_tiles_test` 연결 환경변수를 요구하며 UUID 전용 스키마와 빈 회사 자료 디렉터리만 사용하고 실행 후 삭제한다. 그 밖의 호스트와 공유 개발 DB명은 거부하며 URL 가드 자체도 DB 없이 회귀 검사한다. 권한, HTTP JSON, 자료 없음, 1m 거리, 공개 정책, 원본 기하 보존, 고정 격자 경계, 종 비노출, 최신/과거 진단·스냅샷 및 설정 보존을 확인한다. 실제 배포·운영 자료·브라우저 연결 결과를 이 합성 테스트의 성공으로 대신하지 않는다.
