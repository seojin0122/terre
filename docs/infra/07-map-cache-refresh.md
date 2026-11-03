# 지도 타일·주요 API 캐시와 갱신 처리 (S15P31C107-78)

## 1. 기준과 적용 판단

- 작성: 김주형, 2026-11-03.
- 구현 기준: 팀 저장소 `develop`의 `2ff96c4`, 완성본 `a0e7c519`의 타일·레이어 API와 승인된 갱신 요구사항.
- 완성본과 팀 구현 모두 행정경계·실제 DEM에 `max-age=3600, public`, 보호지역과 누락 DEM에 `no-store`를 사용했다. 공개 레이어 목록은 `no-store`, 보호지역 타일 주소는 레이어 `revision`으로 갱신한다.
- 보호지역의 큰 합집합 병목은 이미 [133번](../map-initial-load-133.md)에서 표시용 파생 자료와 세대 비교로 개선했다. 해당 구현과 원본 변경 시 무효화·원본 경로 복귀를 유지한다.

2026-10-31 배포 `f4307f0a`에서 수행한 기존 공개 조회 관찰은 0.5 RPS에서 90/90 성공, 1 RPS에서 92/93 성공 후 중단이었다. 성공 응답의 대상별 p95는 약 93~177ms였다. 실패 1건은 약 2초의 연결 단계 시간 초과와 부합하며 서버 access log에는 도달 기록이 없었다. DNS/TCP 중 정확한 원인은 확정하지 못했다. 이 관찰은 소수 좌표·낮은 요청률의 과거 결과이며 현재 전체 화면 성능이나 목표 동시접속을 보장하지 않는다. 78번에서 운영 부하를 다시 발생시키거나 이 결과를 캐시 적용 후 성능으로 사용하지 않는다.

추가 Redis·Nginx 응답 캐시를 정당화하는 측정 근거가 없어 도입하지 않는다. 대신 **같은 URL의 경계·DEM 자료를 교체해도 기존 1시간 캐시가 남을 수 있는 문제**를 보완한다. 저장한 공개 타일은 다음 요청에서 항상 재검증하고, 같을 때만 본문 전송을 생략한다.

## 2. 대상별 정책

| 대상 | 정책 | 갱신·실패 처리 |
|---|---|---|
| `GET /api/v1/tiles/sgg/...mvt`, `emd/...mvt` | `Cache-Control: no-cache, public`, 본문 기반 `ETag` | 현재 MVT를 구한 뒤 `If-None-Match`가 같으면 본문 없는 304, 다르면 새 ETag·본문으로 200 |
| `GET /api/v1/tiles/dem/...png` 실제 자료 | `no-cache, public`, 본문 기반 `ETag` | 같은 PNG만 304. 파일 교체는 200, 삭제·누락은 아래 정책 |
| 보호지역 MVT | 기존 `no-store`, ETag 없음 | 현재 공개 범위를 매번 확인. 옛 `v` 값이나 조건부 요청으로 옛 도형을 제공하지 않음 |
| 누락 DEM 대체 PNG | 기존 `no-store`, ETag 없음, `X-Terre-DEM: missing` | 나중에 실제 파일을 공급하면 다음 요청에서 실제 자료 제공 |
| `GET /api/v1/layers` | 기존 `no-store` | 현재 revision·공개 목록 조회. 도형·공개 여부 변경은 기존 revision·표시 세대 규칙 적용 |
| 지역 검색·요약 및 회원·사업장·진단·보고서·관리 API | 이번 캐시 대상에서 제외 | 기존 응답·권한과 Spring Security의 저장 금지 정책 유지. 기업별 결과를 공유 캐시로 전환하지 않음 |
| 인증·권한 오류 및 타일 404·503 | 공개 타일용 ETag 없음. 실제 보안 체인의 `no-store` 포함 정책 유지 | 옛 정상 응답을 오류 대신 제공하지 않음 |
| Nginx `/api/` | `proxy_cache off` 명시 | 업스트림의 Cache-Control·ETag와 조건부 요청 전달. 별도 캐시 저장소·TTL·stale 응답 없음 |
| 해시 파일명의 `/assets/` 및 외부 OSM | 기존 정책 유지 | 애플리케이션 API 캐시와 구분. 외부 서비스 정책을 덮어쓰지 않음 |

`no-cache`는 저장 금지가 아니라 **재사용 전 서버 검증 필수**라는 뜻이다. 별도 TTL 유효 시간을 주지 않으며, 서버에 검증하지 못한 옛 타일을 대신 표시하도록 설정하지 않는다. `no-store` 응답은 저장하지 않는다.

ETag는 현재 응답 바이트의 MD5 식별자다. 비밀번호·서명·보안 검증에 사용하는 해시가 아니다. Spring MVC의 `ResponseEntity.eTag()` 조건부 GET 처리를 사용하며, Nginx gzip이 바꾼 약한 ETag(`W/`)도 재검증한다. DB 조회·MVT 생성·파일 읽기는 304 판정 전에 수행한다. 따라서 이 변경의 직접 효과는 **동일 본문의 재전송 절감과 갱신 정합성**이며, DB 계산량이나 실환경 지연 개선을 달성했다고 주장하지 않는다.

## 3. 자료 변경과 배포 전환

1. 행정경계 DB 변경이나 DEM 파일 교체를 담당자의 기존 적재 절차로 완료한다. 이 업무는 운영 적재·파일 교체를 수행하지 않는다.
2. 다음 타일 요청에서 현재 자료로 응답을 만들고 ETag를 비교한다. 바이트가 바뀌면 이전 ETag로 304를 보내지 않는다. 빈 행정경계 타일도 같은 규칙이며, 새 자료가 생기면 ETag가 달라진다.
3. `v` 등 임의 쿼리 값은 과거 자료를 지정하거나 현재 자료 검증을 건너뛰는 권한으로 사용하지 않는다. 별도 purge API·Redis 삭제·Nginx 캐시 디렉터리 삭제는 필요하지 않다.
4. 보호지역 적재 시 표시 세대 준비·실패 시 원본 조회는 133번 절차를 따른다. 78번에서 해당 DB 캐시를 다시 구현하지 않는다.

새 프런트엔드의 행정경계·DEM 타일 주소에는 `cache=revalidate-v1`을 붙인다. 기존 URL로 받은 1시간 캐시를 그대로 쓰지 않고 새 정책을 받기 위한 **배포 전환용 주소 구분**이며, 실제 자료 버전은 아니다. 보호지역 초기 주소에도 같은 구분이 붙지만 registry 조회 후에는 기존 `v=revision` 주소를 사용하고 `no-store`를 유지한다.

이미 열린 구버전 화면과 브라우저·MapLibre 메모리에 그려진 도형을 서버가 강제로 지우지는 않는다. 새 프런트엔드 로드와 다음 네트워크 요청이 반영 기준이다. 자료 변경을 확인할 때는 화면을 다시 열거나 새로고침한다. 이 작업으로 자동 polling·화면 push 갱신을 추가하지 않는다. 완성본의 출력 본문·좌표 검증·권한은 유지하고, 위 HTTP 캐시 정책만 갱신 요구사항에 맞춰 변경한다.

## 4. 자체 검증과 재현

운영 서버·회사 원본을 사용하지 않는다. 단위 검사는 가짜 저장소, 통합 검사는 로컬 일회용 PostgreSQL 17/PostGIS 3.5의 `terre_tiles_test`와 UUID별 임시 스키마·합성 도형·임시 PNG를 사용한다.

검사 범위:

- MVT/DEM 최초 200·ETag, 동일 자료 304·빈 본문, 약한 ETag 재검증.
- 같은 URL의 합성 MVT/실제 임시 PNG 교체 후 옛 ETag로 새 200 제공.
- 빈 타일에 자료 추가, DEM 삭제·누락 후 공급, 보호지역 조건부 요청의 `no-store`.
- 실제 보안 체인에서 타일 404와 회원 401 저장 금지, 회원 API의 200·401·403에 타일 ETag 미적용.
- 새 타일 주소·기존 보호지역 revision·외부 지도·가짜 API 모드의 회귀 검사.
- Nginx 공식 `1.27-alpine` 이미지로 실제 `nginx -t` 실행.

아래 명령은 `SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:<임시 포트>/terre_tiles_test`와 임시 DB의 `SPRING_DATASOURCE_USERNAME`·`SPRING_DATASOURCE_PASSWORD`, 테스트 전용 `JWT_SECRET`을 환경변수로 지정한 뒤 실행한다. 운영 `.env`를 복사하지 않는다.

```powershell
cd backend
.\gradlew.bat --no-daemon test integrationTest --tests 'kr.terre.domain.map.MapTileIntegrationTest' --tests 'kr.terre.domain.map.DemTileIntegrationTest' bootJar
cd ../frontend
npm ci --no-audit --no-fund
npm run lint
npm test
npm run build
```

2026-11-03 로컬 최종 결과:

| 검사 | 결과 |
|---|---|
| Backend `test` | 전체 894개 중 실행 891개 성공, 실패·오류 0, 기존 skip 3 |
| 지도 `integrationTest` 2개 클래스 | 26개 모두 실행·성공, skip·실패·오류 0 |
| Backend `bootJar` | 성공 |
| Frontend 지도 회귀 | 14개 성공 |
| Frontend `lint`, 전체 `npm test` 10개 그룹, `build` | 모두 성공. 빌드에 기존 대형 번들 경고가 남으며 오류는 아님 |
| Nginx `nginx -t` | 성공 |
| 문서 상대 링크·`git diff --check` | 성공 |

단위 검사 skip은 Windows 심볼릭 링크 생성 권한에 따른 기존 2개와 기존 `@Disabled`인 `SiteNearbyControllerTest` 1개다. 이번에 추가·변경한 캐시 검사에는 skip이 없다. 전체 백엔드 통합 검사를 실행한 것은 아니며, 변경 영향이 있는 지도 2개 클래스를 선택했다. 원격 필수 CI·리뷰·머지는 별도 확인 대상이며 로컬 검사 성공으로 완료했다고 간주하지 않는다.

## 5. 배포·99번 인계

- Backend·Web을 같은 변경으로 배포하고 새 화면에서 행정경계·DEM 주소의 전환 쿼리와 응답 헤더를 확인한다.
- 브라우저에서 같은 타일을 다시 요청해 재검증·본문 재사용을 확인한다. 브라우저 도구가 재검증 후 합성한 200을 표시할 수 있으므로 네트워크 전송·서버 상태도 구분한다.
- 자료 변경 확인은 승인된 합성/검증 자료로 진행하고, 실제 회사 자료를 임의 교체하지 않는다.
- 99번은 배포 커밋·좌표·자료 상태·요청률·캐시 상태·응답 크기를 맞춰 중앙값·p95·실패 수를 비교한다. 처음 받은 200, 재검증한 304, 자료 변경 후 200을 구분하고 실패를 성공 응답 통계에서 숨기지 않는다.
- 이 변경은 304여도 DB 계산이 필요하다. DB 처리량 개선이 필요하다는 후속 근거가 생기면 별도 버전 관리·무효화가 가능한 서버 캐시를 검토한다.

참고: [Spring MVC HTTP 캐시](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-caching.html), [Nginx proxy_cache](https://nginx.org/en/docs/http/ngx_http_proxy_module.html#proxy_cache).
