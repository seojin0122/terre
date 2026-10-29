# 사업장 주변 조회 공간 기준 (S15P31C107-45)

`GET /api/v1/sites/{id}/nearby`의 반경과 보호지역 판정 기준이다. 프론트의 지도 원(`frontend/src/lib/map/MapCtl.ts`)과 반경별 지정 건수(`frontend/src/analysis/site/SiteCard.tsx`)가 같은 범위를 가리키도록 정한다.

## 대표점 중심 원과 부지 교차

- `site.geom`은 사업장 대표점이다. `radiiM`의 각 반경 원은 이 점을 중심으로 그린다. 점 사업장과 폴리곤 사업장의 반경별 보호지역 건수·겹친 면적·보호종 수는 모두 이 원을 기준으로 한다.
- 보호지역의 `distanceM`은 대표점에서 지정 보호지역 도형까지의 거리(m)다. `distanceM <= radiusM`인 지정만 해당 반경의 건수에 들어간다.
- `inside`는 대표점이 지정 도형과 교차하거나, 사업장에 `boundary`가 있을 때 그 부지가 지정 도형과 교차하면 참이다. 폴리곤 교차만으로 `distanceM`을 0으로 바꾸지 않는다.
- 예: 부지가 습지와 교차하고 대표점 거리가 7,000m라면 `inside=true`, `distanceM=7000`이다. 5,000m 원의 지정 건수와 교차 면적에는 포함하지 않는다. 내부 표시와 대표점 반경 집계는 서로 다른 판단이다.
- 폴리곤 교차로만 찾아낸 지정도 `protectedAreas`/`sensitiveAreas` 후보에는 포함해 내부 사실을 보여 준다. 반경별 `overlapM2`는 대표점 원과 지정 도형의 교차 면적이다.

## 집계와 공개 범위

- `NATIONAL_PARK_3KM`은 참고 버퍼다. 실제 지정 보호지역 목록·건수·합집합 면적에는 포함하지 않는다. 공개 상태이고 종류의 `sensitive_area`가 참이면 민감지역 목록과 자료 존재 판정에는 포함한다.
- `protectedUnionM2`는 각 대표점 원과 실제 지정 도형의 교차 영역을 합집합으로 계산한다. 중복 지정된 면적은 한 번만 센다.
- 보호종 관측은 전체 기업 프로젝트 자료 중 좌표와 KTSN이 매칭된 기록으로 집계한다. 응답에는 허용 반경별 고유종 수만 담고 종별 좌표·거리·관측 횟수는 담지 않는다.
- 자료 자체가 없는 상태와 자료는 있지만 해당 반경에 결과가 0건인 상태는 별도로 표시한다.

현재 `frontend/src/lib/api.ts`의 `NearbyArea.distanceM` 주석은 폴리곤이 있으면 경계까지의 거리이고 내부면 0이라고 적혀 있어, 실제 지도 원·반경별 건수 계산 및 위 기준과 다르다. `SiteNearby.protectedAreas` 주석도 목록을 가장 큰 반경 안의 지정으로만 설명해, 최대 반경 밖이지만 부지와 교차하는 내부 후보를 빠뜨린다. 프론트 담당 계약 정리에서 두 주석을 대표점 원과 별도 내부 판정 기준에 맞춰야 한다.

## 설정·자료 상태·공개 범위

- `V17__seed_site_nearby_radius_settings.sql`은 `analysis.radii_km=1,3,5`, `analysis.core_radius_km=5`, `species.min_display_radius_km=5`를 기본으로 넣는다. 운영자가 이미 지정한 설정은 `ON CONFLICT DO NOTHING`으로 유지한다. 응답 반경은 설정을 요청마다 읽어 km에서 m로 바꾼다.
- `protectedLayer`는 공개된 실제 지정 자료가 있는지, `sensitiveLayer`는 공개되고 민감으로 설정된 자료가 있는지 뜻한다. 자료가 다른 곳에만 있어서 현재 원과 겹치지 않아도 참이며, 반경별 합집합 면적은 0이 될 수 있다. 국립공원 3km 참고 버퍼만 있어도 민감 설정이 참이면 `sensitiveLayer`만 참이다.
- `speciesLayer`는 전체 프로젝트에 좌표가 있는 관측 자료가 있는지 뜻한다. 좌표 없는 관측만 있다면 거짓이다. 공개 가능한 반경이 분석 원에 없으면 `species` 목록은 비워 두고 자료 존재 여부만 유지한다.
- 보호종 집계에는 모든 `customer_project`에 속한 관측을 사용한다. 좌표가 있고 KTSN이 종 표에 매칭되며 종 표의 `endangered_grade`가 I·II인 관측을 대표점 원 안에서 고유 KTSN으로 센다. 관측 행의 등급이 종 표와 다르거나 비어 있어도 종 표 등급을 사용하며, 종 표 등급이 없으면 관측 행에 등급이 있어도 제외한다. 서비스는 `species.min_display_radius_km` 미만의 원을 종 집계에 전달하지 않는다.
- `sources`에는 목록에 남은 실제 공개 지정의 출처를 중복 없이 넣고, 위치가 있는 관측 자료가 있으면 `기업 프로젝트 관측`을 추가한다. 종별 좌표·대표점 거리·관측 기록 번호와 건수는 응답에 포함하지 않는다.
- 한 요청 안에서 사업장 대표점, 공개 지정, 보호종 수가 서로 다른 갱신 시점을 보지 않도록 서비스는 읽기 전용 `REPEATABLE_READ` 트랜잭션을 쓴다.

## 참고 프로젝트와 현재 스키마 대조

하서진이 제공한 `terre-complete-main`의 `backend/src/main/java/kr/terre/site/SiteNearbyService.java`, `backend/src/main/java/kr/terre/map/SpatialService.java`, `backend/src/main/java/kr/terre/map/SpatialRepository.java`를 공간 계산 흐름의 참고 코드로 사용했다. 그 프로젝트의 테이블을 그대로 복사하지 않았다.

| 항목 | 참고 프로젝트에서 확인한 방식 | 현재 구현 |
| --- | --- | --- |
| 사업장·기업 | 참고 프로젝트의 사업장·회원 관계 | 현재 `site.org_id`와 삭제 여부를 다시 확인하고, 서비스에서 요청 기업 소유권을 404로 검사 |
| 보호지역 공개 | 보호지역 종류와 공간 도형 | 현재 `active_protected_area` 공개 뷰와 `protected_kind.sensitive_area` 사용, `NATIONAL_PARK_3KM`은 실제 지정 집계에서 제외 |
| 보호종 범위 | 참고 코드의 관측 공간 조회 | 전체 프로젝트의 위치 있는 `species_observation`에서 고유 KTSN만 집계 |
| 면적·거리 | 대표점 주변 원과 지정 도형 | 현재 대표점 geography 거리(m), 원과 지정 교차의 geography 면적(㎡), 지정 도형 합집합 면적(㎡) 사용 |

합성 PostGIS 통합 테스트는 외부 자료를 읽지 않는 임시 스키마에서 공개/비공개 지정, 부지 교차, 중복 면적, 참고 버퍼, 전체 프로젝트 관측 범위와 자료 없음 상태를 확인한다. 실제 보호지역·관측 대용량 자료의 쿼리 실행 계획과 자료 버전 검증은 별도 성능·자료 QA에서 확인한다.
