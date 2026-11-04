# 보호종 사진·출처·라이선스 인계 (S15P31C107-50)

34번의 `scripts/load_photos.py`로 Wikidata의 학명 일치 대표 사진을 찾고 Wikimedia Commons의 사진별 메타데이터를 확인한다. 사진 파일 대신 이미지 URL·촬영자/라이선스·원본 페이지를 기존 `species.photo_url`, `photo_credit`, `photo_page`에 저장한다. [44번 지역 조회 계약](region-api.md)을 유지하며, 배포 화면·접힌 출처 목록·불러오기 실패 표시는 118번에서 확인한다.

## 수집·허용 기준

- 학명은 Wikidata `P225`에 일치하는 항목에서 `P18` 대표 사진을 찾는다. 여러 대표 사진은 기존처럼 이름·사진 순으로 첫 항목을 선택한다. 후보 관측·실제 관측 좌표는 수집이나 사진 연결에 쓰지 않는다.
- Commons `imageinfo`의 URL·HTML 메타데이터·파일 업로드 시각·파일 SHA-1을 조회한다. [공식 API](https://www.mediawiki.org/wiki/API:Imageinfo)의 `url|extmetadata|timestamp|sha1`을 사용하며, 촬영자의 HTML은 일반 문자열로 정리한다.
- 기존 허용 목록인 CC0·CC BY·CC BY-SA·Public domain/PDM/PD·KOGL Type 1을 사용한다. NC·ND·불명확한 이름은 제외한다. 라이선스 URL이 제공되면 공식 도메인인지, 이름의 종류·버전과 일치하는지 함께 검사한다. `CC BY 4.0`과 `by-sa/4.0` 또는 `by/3.0`의 조합은 거절한다. URL의 사용자 정보·비표준 포트·HTTP(S) 외 프로토콜도 거절한다.
- 라이선스 URL이 없는 경우 기존의 명확한 이름 허용 규칙을 유지한다. 이번 실제 수집에서 URL이 없던 13건은 모두 `Public domain`이며, 원본 페이지와 촬영자 표시를 함께 보존했다. 이 조건을 명시적 라이선스 URL 검증과 혼동하지 않는다.
- HTTPS의 공식 이미지 호스트(`upload.wikimedia.org`, `thumb.wikimedia.org`)와 Commons 원본 페이지가 있어야 한다. 촬영자나 필수 주소가 없거나 라이선스가 제외되면 해당 사진을 새로 저장하지 않는다.
- 사진별 원본 페이지를 함께 제공한다. 출처 표기와 라이선스에 따른 추가 조건은 [Commons 재사용 안내](https://commons.wikimedia.org/wiki/Commons:Reusing_content_outside_Wikimedia)를 따른다. 이 수집기의 메타데이터 검사는 권리자 확인이나 사진 종 동정의 수동 검토를 대신하지 않는다.

API 장애·사진 없음·제외 자료는 기존 사진을 지우지 않는다. 생물종·학명·보호등급이 준비되지 않아 조회 대상이 0종이면 성공으로 건너뛰지 않고 오류로 안내한다. 기존 종 식별자나 관측과의 연결은 변경하지 않는다.

## 실행과 보고서

생물종 목록이 적재된 개발 DB와 Python 의존성(`scripts/requirements.txt`)이 필요하다. `.env`의 DB 설정을 쓰고 키나 비밀번호를 명령 인자로 넘기지 않는다.

```powershell
# 최신 메타데이터를 조회하되 DB 변경 없이 검토
.\.venv\Scripts\python.exe scripts\load_photos.py --refresh --dry-run `
  --report data/processed/photo-preview.json

# 같은 API 응답 캐시로 실제 적용·재적용 확인
.\.venv\Scripts\python.exe scripts\load_photos.py --report data/processed/photo-applied.json
.\.venv\Scripts\python.exe scripts\load_photos.py --report data/processed/photo-repeated.json
```

다른 설정 파일은 `--env-file`, 캐시 위치는 `--cache-dir`, 일부 확인은 `--limit`을 지정한다. 기본 보고서는 `data/processed/species-photo-load.json`, 캐시는 `data/raw/wikimedia`다. 캐시·사진별 보고서는 Git에 넣지 않는다.

| 보고서 항목 | 의미 |
| --- | --- |
| `checked_at` | 실행 확인 시각(UTC ISO 8601) |
| `dry_run`, `committed` | 검토 실행인지, DB 트랜잭션이 실제 커밋됐는지. `updated`는 적용 가능 건수이므로 dry-run의 실제 변경 건수로 해석하지 않음 |
| `counts` | 조회·적용 가능·이용조건/촬영자 제외·사진 정보 없음 건수 |
| `accepted` | 적용 가능 종의 KTSN·이미지/원본 URL·촬영자·라이선스 이름/URL·정규 파일 이름·파일 SHA-1·업로드 시각 |
| `batch_sha256` | 위 메타데이터 묶음의 SHA-256. API 파일 버전·권리 메타데이터 변경도 구분 |
| `database.data_version`, `photo_sha256` | 정렬된 KTSN과 DB의 사진 3개 필드 전체 스냅샷 식별자·전체 SHA-256. 이미지 바이너리의 해시가 아님 |
| `species_count`, `species_identity_sha256` | 전체 종 수와 정렬된 KTSN 집합의 지문. 재적재 전후 동일성 확인용 |

검토 실행의 `database`는 변경 전의 실제 DB 스냅샷이다. 적용 후보는 `accepted`와 `batch_sha256`에서 확인한다. 같은 URL·출처가 이미 저장돼 있으면 다시 적용해도 DB 사진 버전은 같다. 캐시된 오래된 응답에는 파일 SHA-1·업로드 시각이 없을 수 있으므로 이를 새로 확인하려면 `--refresh`를 사용한다.

전체 조회·갱신은 기존처럼 한 DB 트랜잭션이며 실패하면 롤백한다. 보고서는 성공한 커밋 뒤에 임시 파일을 원자적으로 교체해 기록한다. DB 처리 뒤 보고서만 실패하면 종료 코드는 1이고, DB가 롤백됐다고 안내하지 않는다. 이 경우 DB 상태를 조회하고 같은 자료로 보고서를 다시 생성한다.

## 44·118번 조회/fixture 인계

현재 조회는 `GET /api/v1/regions/species?codes=...`이고 로그인 쿠키가 필요하다. 등록된 프로젝트에 위치와 종 매칭을 확인한 **실제 관측**이 있어야 카드가 나온다. 140번부터 지역별 집계·카드는 기업 구분 없이 공통으로 제공하며, 정밀 관측·프로젝트·원본 파일의 권한은 유지한다. 사진이 있는 종 목록만 적재했다고 지역에서 그 종이 관측됐다고 추정하지 않는다. 사진 적재가 관측 자료·프로젝트 권한을 바꾸지 않는다.

- 정상: `photoUrl`, `photoCredit`(`촬영자 · 라이선스 · 위키미디어 공용`), `photoPage`를 함께 제공한다.
- 사진 없음/잘못된 주소/불완전한 출처: 세 값이 모두 `null`이며, 반환 카드에 다른 정상 사진도 없으면 `X-Terre-Photo-Status: NO_DATA`다.
- 형식은 올바르나 실제 불러오기 실패: `https://photo-unavailable.invalid/example.jpg` 같은 합성 주소는 카드에 전달된다. API가 외부 이미지를 요청하거나 HTTP 성공을 보장하지 않는다. `AVAILABLE`은 반환 가능한 메타데이터가 있다는 뜻이며 이미지 네트워크 성공 판정은 아니다. 118번은 `img` 오류 상태를 별도로 표시한다.
- 사진 출처/원본 페이지 표시를 숨기면 이미지도 숨긴다. 설정에 따라 필드 키가 없을 수 있으며 사진 상태는 `HIDDEN`이다.
- 기업 카드 응답에는 정확 관측 좌표·거리·관측 횟수를 넣지 않는다.

재사용할 합성 fixture는 `backend/src/test/java/kr/terre/domain/region/RegionApiIntegrationTest.java`에 있다. 임시 스키마의 가상 지역 `112001`·기업 100·종 `101`을 사용한다. 정상 사진, 사진 없음, HTTP/잘못된 URI/사용자 정보가 있는 주소, HTTPS지만 로딩되지 않는 주소와 금지 라이선스·촬영자 누락·필드 숨김을 함께 검사한다. 합성 좌표는 서식지나 개발 DB의 실제 관측이 아니다. 이 fixture를 운영 DB에 넣지 않는다.

## 실제 개발 DB 적용 기록 (2026-10-26)

최신 API 메타데이터를 조회하고 dry-run을 확인한 뒤 같은 캐시로 적용·재적용했다. 실제 자료 결과와 아래 합성 회귀 테스트 결과는 구분한다.

| 항목 | 결과 |
| --- | --- |
| 적용 시각 | 2026-10-26 15:14:49 KST |
| 전체 종 | 62,604종 유지 |
| 조회 대상 | 학명이 있는 멸종위기종 265종 |
| 적용 가능·실제 적용 | 165종 |
| 이용조건/촬영자 기준 제외 | 15종 |
| 사진 정보 없음 | 85종 |
| 기존 사진 보존 | 기존 사진 165종 모두 최신 허용 목록에 포함. 사진 행 수 165 유지 |
| 파일 버전 근거 | 165종 모두 API 파일 SHA-1·업로드 시각 확보. 명시적 라이선스 URL 152건, Public domain URL 미제공 13건 |
| DB 사진 자료 버전 | `species-photo-b46be7a0c2740a21` |
| DB 사진 SHA-256 | `b46be7a0c2740a210ccd63822db20a92fd2625e4380a04dc7264f089592673e5` |
| 이번 메타데이터 묶음 SHA-256 | `5b0afcf72f93fde380866ea042f968e4fa6aeed944727a8df57790e1f094bfde` |
| 재실행 | 종 식별자 집합·사진 자료 버전·메타데이터 묶음 지문 동일 |
| 사진 외 값 | `species`의 사진 3개 필드 외 전체 값 지문 전후 동일 |
| 출처 정보 | `SPECIES_PHOTO` 1행 유지 |

허용 라이선스별 건수: CC BY-SA 3.0 52, CC BY-SA 4.0 38, CC BY-SA 2.0 16, CC BY 2.0 15, Public domain 13, KOGL Type 1 9, CC BY 4.0 8, CC BY-SA 2.5 7, CC BY 3.0 6, CC BY 2.5 1. 합계 165다.

개발 DB 반영 기록이다. 배포 DB의 생물종·사진 적재 및 실제 배포 사진 카드 표시까지 확인했다는 뜻은 아니다. 118번에서 배포 커밋·자료 버전·확인 시각과 화면 증거를 추가한다. 62번 관측 업로드 뒤 갱신은 109번에서 회귀 확인한다.

## 검증 결과

2026-10-26, develop `7d3be0f` 기반에서 확인했다.

- Python 전체: `python -m pytest scripts/tests -q`, **218개 통과**, 실패·건너뜀 0. 별도 일회용 PostGIS의 합성 자료로 실제 적재·재실행·기존 사진 보존·dry-run·보고서 원자 교체·커밋 후 보고서 오류를 검사했다. 라이선스 이름/URL의 불일치 8개 회귀 사례가 수정 전 실패하고 수정 후 통과하는 것도 확인했다.
- 백엔드: `backend/gradlew --no-daemon test integrationTest bootJar` 성공. 단위 **538개 중 536개 통과·Windows 링크 조건 2개 건너뜀**, 통합 **124개 통과**(건너뜀 0), JAR 빌드 성공. 실제 FastAPI health 연결을 포함한다.
- 지역 API 통합은 위 124개 중 **19개**다. 사진 없음·주소 오류·HTTPS 로딩 실패용 fixture와 출처/설정 숨김, 관측 접근 범위·위치 미노출을 확인했다.
- 실행 JAR HTTP **20개 검사 통과**. 별도 PostGIS 스키마·Redis에서 실제 가입 쿠키로 44번 API를 호출했다. 수집한 공개 사진 메타데이터 1건과 합성 사진/관측을 넣어 원본 페이지·촬영자·라이선스 반환, 사진 없음/주소 오류/로딩 실패용 주소, 필드 숨김·상태 헤더·정확 좌표 미노출을 확인했다. 개발 DB의 실제 관측이나 회사 원본을 사용하지 않았다.
- 사진 165종의 실제 메타데이터 조회·개발 DB 적용·재실행은 위 적용 기록에 따로 적었다. 이미지 파일 다운로드, 실제 사진의 브라우저 표시, 배포 DB·배포 화면의 최종 확인은 이 검증에 포함하지 않는다.
