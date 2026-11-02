# 공개 기준 데이터 적재

S15P31C107-34는 행정경계·해안선 근사·국립공원 주변 3km·브이월드 보호지역·생물종 목록과 GBIF 후보·종 사진·Copernicus 고도를 현재 DB 구조에 맞춰 준비해요. 팀원 초안의 수집·가공 순서를 참고했어요. 벡터·고도 타일을 HTTP로 제공하는 API는 별도 작업이에요.

## 신청과 원본 다운로드

| 자료 | 제공처와 준비 |
| --- | --- |
| 행정경계 | [vuski/admdongkor](https://github.com/vuski/admdongkor)의 20260701 GeoJSON. API 키 없이 다운로드 |
| 국립공원 | [공공데이터포털 15017313](https://www.data.go.kr/data/15017313/fileData.do)의 20231231 ZIP. 실제 압축파일의 공원경계버퍼와 PRJ를 사용 |
| 멸종위기종 | [공공데이터포털 3071040](https://www.data.go.kr/data/3071040/fileData.do)의 20241231 CSV. 현재 파일 적재에는 API 활용신청·인증키 불필요 |
| 국가생물종목록 | [국가생물다양성 정보공유체계](https://www.kbr.go.kr/content/view.do?menuKey=799&contentKey=174)의 2025 v1.0 XLSX. 이용자 구분과 목적을 선택 |
| 브이월드 | 국토교통부가 공개한 이용 조건에 따라 보호지역을 DB에 저장. 브이월드 저장 승낙은 별도로 신청하지 않으며, 운영은 회사 명의 키 사용(S15P31C107-105) |
| GBIF | 계정으로 국내 관측 SIMPLE_CSV 다운로드를 요청하고 ZIP·DOI·수집일 확보. 계정 비밀번호를 적재기에 전달하지 않음 |
| 사진 | Wikidata→Wikimedia Commons API. 사진별 저작자·라이선스·원본 페이지를 함께 보관 |
| 고도 | [Copernicus GLO-30 공개 AWS](https://registry.opendata.aws/copernicus-dem/). AWS 계정·키 없이 원본 GeoTIFF 다운로드 |

네 가지 고정 원본은 다음처럼 받아요. `--user-kind`는 `general`, `researcher`, `official`, `company`, `--purpose`는 `research`, `education`, `exhibition`, `publication`, `other` 중 실제 이용 목적에 맞춰 선택해요.

```powershell
.\.venv\Scripts\python.exe scripts\download_public_data.py all --user-kind company --purpose other
```

완성 파일이 있으면 재사용하고 `--refresh`를 지정하면 다시 받아요. 원본 URL·크기·SHA256은 `data/raw/download-manifest.json`에 남겨요. 원본·메타 파일은 Git에 넣지 않아요. 다운로드 오류 때 기존 완성 파일을 덮어쓰지 않아요. 포털 등록 제목의 국가생물종목록은 2024년으로 남아 있지만, 적재기는 연결 기관의 2025 v1.0 파일을 사용해요.

## 준비

- Python 3.12와 PostgreSQL 17 + PostGIS 3.5를 사용해요.
- backend를 실행해 Flyway 마이그레이션을 적용한 DB가 필요해요. 적재기가 업무 테이블을 새로 만들거나 마이그레이션을 바꾸지는 않아요.
- 공개 원본 파일은 기본적으로 저장소의 `data/raw`에 둬요. 원본 파일·회사 자료·키·비밀번호는 Git에 넣지 않아요.

저장소 루트에서 설치해요.

```powershell
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r scripts\requirements.txt
```

DB 접속은 `.env`의 `DB_HOST`(기본 `localhost`), `DB_PORT`(기본 `5440`), `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`를 사용해요. 같은 이름의 프로세스 환경변수가 있으면 파일보다 우선해요. 브이월드에는 `VWORLD_API_KEY`와 발급 시 등록한 서비스 도메인 `VWORLD_DOMAIN`(기본 `localhost`)을 설정해요. 키와 비밀번호를 명령행 인자로 넘기지 않아요.

## 입력 파일

| 파일 | 형식과 사용 열 | 저장 대상 |
| --- | --- | --- |
| `HangJeongDong_ver20260701.geojson` | EPSG:4326의 Polygon/MultiPolygon FeatureCollection. `adm_cd2`, `adm_nm`, `sgg`, `sggnm`, `sido`, `sidonm` | 행정동을 넣고 시군구·시도 경계를 합쳐 `admin_region`에 저장 |
| `national_parks_20231231/공원경계버퍼/BSI_NPK_BBNDR.*` | SHP·SHX·DBF·PRJ, CP949, EPSG:5179. PRJ를 확인하고 `NPK_NM`, `NPK_CD`, `CRT_YMD` 사용 | 공원 경계 자체가 아닌 **공원 주변 3km 버퍼**로 저장 |
| `national_species_list_2025_v1.0.xlsx` | `62,604종` 시트, 3행부터. A=KTSN, C=분류군, AA=학명, AD=국명으로 검색 열을 읽고 원본의 모든 열·빈 값을 별도 보존 | `species`, `species_source_column` |
| `endangered_species_20241231.csv` | CP949. `학명`, `국명`, `등급`, `국가적색목록`, `세계자연보전연맹`, `고유종`, `분류군` | 생물종 목록과 연결해 멸종위기·적색목록·고유종 속성 갱신 |

### 국가생물종목록 전체 항목 보존: S15P31C107-97

V20 마이그레이션 이후 최초 `species` 적재와 원본 보완용 `species-source` 명령은 원본의 모든 열을 `species.source_fields(jsonb)`에 저장해요. 헤더 두 행·열 순서·중복/빈 헤더·셀 값·빈 값과 파일명·시트명·SHA256·엑셀 행 위치를 함께 남겨요. 원본의 국명이 비어 검색용 이름에 학명을 써도 원본의 빈 값은 그대로예요. 수식은 실행하지 않고 원문을 보존하며, 셀 타입·숫자 형식·하이퍼링크도 메타데이터로 보관해요.

이미 62,604종·사진·보호등급을 적재한 DB에는 다음 **원본만 보완하는 명령**을 사용해요.

```powershell
.\.venv\Scripts\python.exe scripts\load_data.py species-source --raw-dir <공개 원본 폴더> --env-file <대상 DB 환경파일>
```

이 명령은 기존 KTSN의 `source_fields`만 갱신해요. 검색용 이름·학명·분류군·보호등급·적색목록·IUCN·고유종·사진·기존 출처·관측 참조를 바꾸거나 기존 종을 삭제하지 않아요. 원본에 DB에 없는 KTSN이 있으면 전체를 거절하므로 최초 적재 여부부터 확인해요. 원본 행과 열 목록은 같은 트랜잭션에서 반영하고 실패하면 모두 롤백해요.

`species_source_column`은 원본 열의 키·위치·헤더·표시 이름과 공개 가능 여부를 담아요. 열 키는 병합된 상위 헤더의 문맥까지 구분해요. 원본 JSON에는 `keyVersion: 2`와 해당 파일의 `displayAllowedKeys`도 보존하며, 현재 열 설정이 바뀌어도 과거 원본에서 금지한 값은 공개하지 않아요. 좌표·위치·관측 열 및 수식/오류 열은 표시 선택에서 제외해요. 이전 형식에 원본별 허용 근거가 없으면 추가 원본 값은 숨기므로 같은 `species-source` 명령으로 보완해요. 기본 종 정보·사진·보호등급은 그대로예요. 관리자 설정·응답 계약과 검증은 [97번 문서](species-settings-97.md)를 참고해요.

기존 129번 `terre-public-handoff/2` 묶음은 종의 기존 12개 열과 5개 표만 옮기며 **새 원본 JSON·열 메타데이터는 포함하지 않아요.** 이 묶음 재적용으로 원본 보완이 됐다고 판단하지 않아요. 대상 DB에 V20을 반영한 뒤 승인된 공개 원본으로 `species-source`를 별도로 실행해요. 서버 배포·실제 보완 실행은 구현 검증과 구분해 기록해요.

생물종의 학명은 대소문자와 연속 공백을 정리해서 비교해요. 학명 또는 국명이 유일하게 일치할 때만 연결해요. 모호하거나 목록에서 찾지 못한 멸종위기종은 임의 KTSN으로 만들지 않고 오류로 알려요. 국명이 없는 생물종은 학명을 표시 이름으로 사용해요.

서로 다른 배포 연도의 이름이 맞지 않아 일부 종만 따로 검토해야 한다면 `--unmatched-species-report data/processed/endangered-unmatched.csv`를 지정할 수 있어요. 이때 연결된 종만 적재하고 미연결 원본 행은 지정한 CSV에 보류해요. 기본 실행은 계속 전체 실패예요. 보고서는 원본 폴더 밖에 두며 Git에 넣지 않아요. 정식 KTSN 확인 없이 유사한 이름이나 임의 번호로 대체하지 않아요.

2026-10-21에 확보한 위 배포본 조합은 국가목록 62,604종과 멸종위기 CSV 267종 중 265종이 연결됐어요. 나머지 2종은 공식 조회로도 정식 연결을 확정하지 못해 보고서로 보류했어요. 같은 파일로 최초 적재할 때는 아래 명령을 사용하고, 보고서의 종은 정식 식별자가 확인된 뒤 별도로 반영해요.

```powershell
.\.venv\Scripts\python.exe scripts\load_data.py regions coast parks3km species --unmatched-species-report data/processed/endangered-unmatched.csv
```

고유종 값은 `Y`면 참, `N`이면 거짓, 빈 칸이면 미제공(`NULL`)으로 구분해요.

파일 이름과 버전은 초안의 입력 계약을 유지한 것이에요. 다른 배포본을 사용할 때는 열·시트·좌표계·라이선스·기준일을 확인하고 적재기 매핑과 출처를 함께 맞춰요.

## 실행

```powershell
# 전체 입력과 브이월드 키가 준비된 뒤 실행
.\.venv\Scripts\python.exe scripts\load_data.py all

# 파일 입력만 먼저 확인하거나 일부만 갱신
.\.venv\Scripts\python.exe scripts\load_data.py regions coast
.\.venv\Scripts\python.exe scripts\load_data.py parks3km species

# 회사 브이월드 키를 기다리는 동안 파일 네 종류만 한 트랜잭션으로 적재
.\.venv\Scripts\python.exe scripts\load_data.py regions coast parks3km species

# 보호지역 종류 일부만 갱신
.\.venv\Scripts\python.exe scripts\load_data.py vworld:WETLAND,MARINE_PROTECTED

# 별도 입력 폴더·환경설정 파일 사용
.\.venv\Scripts\python.exe scripts\load_data.py regions --raw-dir C:\data\terre-public --env-file C:\config\terre.env
```

`all`은 `regions → coast → parks3km → vworld → species` 순서로 실행해요. `coast`만 실행할 때는 행정경계가 먼저 있어야 해요. 필요한 파일이나 키가 없으면 성공으로 건너뛰지 않고 실패해요. 단계별 행 수와 최종 성공 여부만 출력하며 원본 레코드·접속 정보·API 키는 출력하지 않아요.

브이월드 2D데이터 API 2.0에서 페이지를 끝까지 받아요. 페이지 수·페이지당 크기·전체 건수·현재 응답 건수를 대조하고, 수집 도중 전체 건수가 바뀌거나 원본 식별자가 중복되면 저장하지 않아요. 국립·도립·군립공원, 습지보호지역, 해양보호구역, 야생생물보호구역, 산림보호구역, 백두대간보호지역, 상수원보호구역을 처리해요. 이름이 없는 시군구 단위 자료를 공식 습지 이름으로 바꾸거나 서로 다른 출처의 겹치는 구역을 임의로 삭제하지 않아요.

원본의 공원 이름이 비어 있으면 경계를 누락하지 않고 `이름 미제공 국립공원`처럼 표시해요. 원본 응답을 보관할 때는 Git 제외 경로를 사용하고 임의의 실제 공원 이름을 붙이지 않아요. 한 보호지역이 여러 객체로 나뉠 수 있으므로 적재 행 수는 실제 보호지역 수와 달라요.

## 재실행과 실패 처리

- 한 명령에서 선택한 모든 단계가 성공해야 저장해요. 중간에 파일·API·DB 오류가 나면 그 명령의 변경 전체를 롤백해요.
- 행정경계는 `code`, 생물종은 `ktsn` 기준으로 추가·갱신해요. 기존 참조와 종 사진을 유지하고 입력에 없는 기존 행도 지우지 않아요.
- 보호지역은 출처·종류·외부 식별자로 기존 `id`를 유지해요. 같은 이름이어도 외부 식별자가 다르면 별도 지정으로 저장해요. 동일 식별자의 경계 조각만 합쳐요.
- 관리자 등록 보호지역과 기존 보호지역 종류의 공개 여부·색·순서는 덮어쓰지 않아요. 없는 기본 종류만 추가해요.
- 국립공원 주변 3km 버퍼는 공원 경계 자체와 구분하며, 기본 민감지역 판정 대상에는 넣지 않아요.
- 해안선은 행정경계 합집합의 테두리로 만든 **근사치**예요. 초안과 같이 휴전선 내륙 구간을 제외하며, 공식 해안선 원본으로 표현하지 않아요. 적재기가 만든 해당 출처의 해안선만 교체해요.
- 행정·보호지역은 MultiPolygon/EPSG:4326, 해안선은 MultiLineString/EPSG:5179로 저장해요. 비어 있거나 복구 후에도 유효하지 않은 도형은 거절해요.
- 재적재는 기존 데이터 삭제나 최신 스냅샷 전체 교체 기능이 아니에요. 폐지된 구역·종의 삭제는 참조와 운영 정책을 정한 뒤 별도로 처리해야 해요.

브이월드 외부 식별자는 feature의 `id`, 속성의 `mnum` 순서로 사용해요. 여러 객체가 공유하는 고시번호 `dnum`은 식별자로 쓰지 않아요. 객체 식별자가 없으면 경계 변경 때 같은 구역을 식별할 수 없으므로 적재를 거절해요. 60자가 넘는 식별자는 원본 식별자 자체의 해시로 줄여서 같은 키를 유지해요.

`data_source`에는 출처·기준일을 기록해요. 브이월드 수집일은 한국 날짜로 남기며 자료 자체의 조사일·지정일과 구분해요. `protected_kind` 초기값은 누락된 종류만 추가하고 기존 관리자 설정을 유지해요.

### 보호지역 기본색

새로 추가하는 기본 종류는 완성본의 종류별 팔레트로 등록해요. 재적재는 기존 색·공개 여부·순서를 바꾸지 않으며, 이후 관리자가 같은 초록색을 직접 지정해도 그대로 유지해요.

V15는 구버전 적재기가 넣은 동일한 초록색을 한 번 보완해요. 알려진 기본 종류 중 기존 색이 `#1f9d61`이고 등록자·등록 시각·파일 이름이 모두 없는 행의 색만 바꿔요. 별도 지정색, 관리자 등록/파일 업로드 흔적, 사용자 추가 코드는 보존하고 도형이나 공개 설정은 바꾸지 않아요. 다만 기존 DB에는 색 수정 이력이 없어 **관리자가 등록 흔적 없이 같은 초록색을 직접 지정했던 경우와 구버전 기본색은 구별할 수 없어요.** 이 조건의 기존 행은 V15 적용 시 기본 팔레트로 바뀔 수 있어요.

브이월드 보호지역의 제공처는 `국토교통부(브이월드 제공)`으로 기록해요. 이용 조건은 `이용 제한 없음(습지보호지역 · 야생동식물보호 · 상수원보호 · 해양보호구역) · 공공누리 1유형(국립 · 도립 · 군립자연공원 · 습지보호구역 · 산림보호 · 백두대간보호지역), 출처 표시`로 기록해요.

## GBIF 관측 후보

[GBIF 공식 다운로드](https://techdocs.gbif.org/en/data-use/api-downloads)는 계정이 필요해요. 대한민국(`KR`), 좌표 있음, 공간 품질 문제 없음, CC0·CC BY 조건으로 SIMPLE_CSV를 요청하고 완료 ZIP과 다운로드 DOI를 보관해요. 자동 생성된 ZIP을 그대로 입력하며 압축을 풀 필요가 없어요.

```powershell
.\.venv\Scripts\python.exe scripts\load_gbif.py --raw data/raw/gbif/download.zip --source-ref https://doi.org/10.15468/dl.DOWNLOAD_ID --collected-on 2026-10-21 --dry-run
# DOI를 실제 주소로 바꾸고 수집일을 맞춘 뒤, 결과가 맞으면 --dry-run을 빼고 실행
```

`--source-ref`에는 실제 DOI 또는 GBIF 공개 다운로드 페이지 URL을 써요. `--collected-on`은 실제 수집일이에요. 초안의 `ktsn.json` 폴더와 탭 구분 CSV/TSV도 지원해요.

발견 상태(`PRESENT`/`DETECTED`)·관측 연도·유효한 국내 좌표·알려진 위치 오차 5km 이하·CC0/CC BY를 모두 만족하는 기록만 넣어요. 부재·상태 누락·라이선스 불명·위치 오차 미제공은 제외해요. 학명은 보호종 목록에 유일하게 일치해야 해요. 원본 관측 ID가 중복되면 한 번만 쓰고 경계선 기록도 한 행정동에만 배정해요.

`species_candidate`에는 행정동·종별 기록 수·마지막 연도·라이선스·출처만 남기며 정확한 좌표를 영구 저장하지 않아요. 기존 검토 상태·메모는 유지해요. 다운로드 DOI·수집일·입력 SHA256으로 적재 이력을 구분해요. 공개 관측 후보는 발견 확정이나 현장 조사 결과와 구분해 사람이 검토해요.

## 종 사진

50번의 [사진별 출처·라이선스·자료 버전 및 44/118번 인계](species-photos-50.md)에 실제 적재 결과와 보고서 사용법을 정리했어요.

```powershell
.\.venv\Scripts\python.exe scripts\load_photos.py --limit 5 --dry-run
.\.venv\Scripts\python.exe scripts\load_photos.py --limit 5
```

기본 대상은 학명이 있는 멸종위기종이에요. 학명으로 Wikidata 대표 이미지를 찾고 Commons에서 저작자·라이선스·원본 페이지를 조회해요. 사진 파일 대신 썸네일 URL과 저작자·이용조건·원본 페이지를 `species.photo_*`에 저장해요. 360px 크기를 요청하되 제공처가 반환한 실제 썸네일 주소를 사용해요. 응답은 `data/raw/wikimedia`에 캐시하며 `--refresh`로 갱신해요. API 오류나 사진 없음으로 기존 사진을 지우지 않아요.

CC0·CC BY·CC BY-SA·공공영역·공공누리 1유형만 선별해요. 사진별 조건을 화면에 함께 표시해야 하며 CC BY-SA 등은 변경·재배포 시 추가 조건도 확인해야 해요. 수집 성공 여부와 무관하게 모든 종에 사진이 있는 것은 아니에요.

## 고도 원본·타일·지역 통계

```powershell
# 먼저 일부 범위로 실제 다운로드와 타일 생성 확인
.\.venv\Scripts\python.exe scripts\build_dem_tiles.py --bounds 126 35 127 36 --zoom 9 9
# 전국 원본만 준비(기본 범위 최대 48개 1도 조각)
.\.venv\Scripts\python.exe scripts\build_dem_tiles.py --download-only
# 받아 둔 전국 원본으로 전체 행정구역 통계
.\.venv\Scripts\python.exe scripts\build_region_elevation.py
# 일부 행정동만 확인하려면 --region-code 실제코드 사용(반복 가능)
```

공개 GLO-30은 건물·식생을 포함하는 약 30m 지표면 모델(DSM), 2021 배포본이에요. 원본은 `data/raw/copernicus_dem30`, Terrarium PNG는 `data/tiles/dem`에 둬요. 다운로드 시각·원본 URL·필수 출처 문구도 함께 보관해요. 전체 기본 타일 범위는 확대 5~12단계여서 원본만 받는 것보다 처리 시간이 길어요.

기존 원본·타일을 폴더째 지우지 않아요. 부분 재생성은 이번 원본 범위 밖 기존 픽셀을 보존해요. 지역 통계는 `region_elevation`의 기존 키를 갱신하고 원본 누락 시 전체 트랜잭션을 롤백해요. 일부 행정동만 계산할 때는 자식 전체를 계산하지 않은 부모 통계를 덮어쓰지 않아요. 상위 구역 평균은 유효 칸 수로 가중해요.

초안처럼 0m와 결측 칸을 제외하므로 실제 해발 0m인 육지도 제외될 수 있어요. 고도 원본에 없는 해양 조각은 별도 표시로 구분해요. 지도 HTTP 제공과 프런트 연결은 타일 API 작업에서 확인해야 해요.

49번의 [DEM 생성·고도 조회·PNG 제공 계약](dem-tiles.md)에 생성 완료 명세와 HTTP 경로, 44번 자료 인계 기준을 정리했어요. 실제 배포 지도 음영기복과 지역 요약 연결은 118번에서 확인해요.

## 테스트

```powershell
.\.venv\Scripts\python.exe -m pip install pytest==9.1.1
.\.venv\Scripts\python.exe -m pytest scripts\tests -q
```

통합 테스트는 `DATA_LOAD_TEST_DSN`에 **일회용 PostGIS 테스트 DB**를 지정하면 함께 실행돼요. 접속 문자열은 비밀값이므로 환경변수로만 설정하고 채팅·명령 이력·로그에 남기지 않아요. 지정하지 않으면 DB 통합 테스트는 건너뛰어요.

각 통합 테스트는 임의 이름의 별도 스키마에 실제 마이그레이션을 적용하고, 종료할 때 자신이 만든 스키마만 제거해요. 서비스 DB 대신 테스트 전용 DB를 사용해요.

테스트 입력은 임시 폴더에 만든 작은 GeoJSON·SHP·XLSX·CSV예요. 빈 DB 전체 적재와 재실행, 기존 ID·참조·사진·관리자 설정 보존, 좌표계와 유효성, 잘못된 입력·API 오류·전체 롤백을 확인해요. 공개 원본의 실제 버전·행 수·실제 브이월드 응답은 운영 입력으로 별도 확인해야 해요.
