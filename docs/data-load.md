# 공개 기준 데이터 적재

S15P31C107-34의 적재기는 행정경계·해안선 근사·국립공원 주변 3km·브이월드 보호지역·생물종 목록을 현재 DB 구조에 맞춰 넣어요. 팀원 초안의 입력 파일과 처리 순서를 참고했어요. 타일 API·고도·사진·관측 기록 적재는 별도 작업이에요.

## 준비

- Python 3.12와 PostgreSQL 17 + PostGIS 3.5를 사용해요.
- backend를 실행해 Flyway 마이그레이션을 적용한 DB가 필요해요. 적재기가 업무 테이블을 새로 만들거나 마이그레이션을 바꾸지는 않아요.
- 공개 원본 파일은 기본적으로 저장소의 `data/raw`에 둬요. 원본 파일·회사 자료·키·비밀번호는 Git에 넣지 않아요.

저장소 루트에서 설치해요.

```powershell
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r scripts\requirements.txt
```

DB 접속은 `.env`의 `DB_HOST`(기본 `localhost`), `DB_PORT`(기본 `5440`), `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD`를 사용해요. 같은 이름의 프로세스 환경변수가 있으면 파일보다 우선해요. 브이월드에는 `VWORLD_API_KEY`도 필요해요. 키와 비밀번호를 명령행 인자로 넘기지 않아요.

## 입력 파일

| 파일 | 형식과 사용 열 | 저장 대상 |
| --- | --- | --- |
| `HangJeongDong_ver20260701.geojson` | EPSG:4326의 Polygon/MultiPolygon FeatureCollection. `adm_cd2`, `adm_nm`, `sgg`, `sggnm`, `sido`, `sidonm` | 행정동을 넣고 시군구·시도 경계를 합쳐 `admin_region`에 저장 |
| `national_parks_20231231/공원경계버퍼/BSI_NPK_BBNDR.*` | SHP·SHX·DBF, CP949, EPSG:5179. `NPK_NM`, `NPK_CD`, `CRT_YMD` | 공원 경계 자체가 아닌 **공원 주변 3km 버퍼**로 저장 |
| `national_species_list_2025_v1.0.xlsx` | `62,604종` 시트, 3행부터. A=KTSN, C=분류군, AA=학명, AD=국명 | `species` |
| `endangered_species_20241231.csv` | CP949. `학명`, `국명`, `등급`, `국가적색목록`, `세계자연보전연맹`, `고유종`, `분류군` | 생물종 목록과 연결해 멸종위기·적색목록·고유종 속성 갱신 |

생물종의 학명은 대소문자와 연속 공백을 정리해서 비교해요. 학명 또는 국명이 유일하게 일치할 때만 연결해요. 모호하거나 목록에서 찾지 못한 멸종위기종은 임의 KTSN으로 만들지 않고 오류로 알려요. 국명이 없는 생물종은 학명을 표시 이름으로 사용해요.

고유종 값은 `Y`면 참, `N`이면 거짓, 빈 칸이면 미제공(`NULL`)으로 구분해요.

파일 이름과 버전은 초안의 입력 계약을 유지한 것이에요. 다른 배포본을 사용할 때는 열·시트·좌표계·라이선스·기준일을 확인하고 적재기 매핑과 출처를 함께 맞춰요.

## 실행

```powershell
# 전체 입력과 브이월드 키가 준비된 뒤 실행
.\.venv\Scripts\python.exe scripts\load_data.py all

# 파일 입력만 먼저 확인하거나 일부만 갱신
.\.venv\Scripts\python.exe scripts\load_data.py regions coast
.\.venv\Scripts\python.exe scripts\load_data.py parks3km species

# 보호지역 종류 일부만 갱신
.\.venv\Scripts\python.exe scripts\load_data.py vworld:WETLAND,MARINE_PROTECTED

# 별도 입력 폴더·환경설정 파일 사용
.\.venv\Scripts\python.exe scripts\load_data.py regions --raw-dir C:\data\terre-public --env-file C:\config\terre.env
```

`all`은 `regions → coast → parks3km → vworld → species` 순서로 실행해요. `coast`만 실행할 때는 행정경계가 먼저 있어야 해요. 필요한 파일이나 키가 없으면 성공으로 건너뛰지 않고 실패해요. 단계별 행 수와 최종 성공 여부만 출력하며 원본 레코드·접속 정보·API 키는 출력하지 않아요.

브이월드는 페이지를 끝까지 받아요. 국립·도립·군립공원, 습지보호지역, 해양보호구역, 야생생물보호구역, 산림보호구역, 백두대간보호지역, 상수원보호구역을 처리해요. 이름이 없는 시군구 단위 자료를 공식 습지 이름으로 바꾸거나 서로 다른 출처의 겹치는 구역을 임의로 삭제하지 않아요.

## 재실행과 실패 처리

- 한 명령에서 선택한 모든 단계가 성공해야 저장해요. 중간에 파일·API·DB 오류가 나면 그 명령의 변경 전체를 롤백해요.
- 행정경계는 `code`, 생물종은 `ktsn` 기준으로 추가·갱신해요. 기존 참조와 종 사진을 유지하고 입력에 없는 기존 행도 지우지 않아요.
- 보호지역은 출처·종류·외부 식별자로 기존 `id`를 유지해요. 같은 이름이어도 외부 식별자가 다르면 별도 지정으로 저장해요. 동일 식별자의 경계 조각만 합쳐요.
- 관리자 등록 보호지역과 기존 보호지역 종류의 공개 여부·색·순서는 덮어쓰지 않아요. 없는 기본 종류만 추가해요.
- 국립공원 주변 3km 버퍼는 공원 경계 자체와 구분하며, 기본 민감지역 판정 대상에는 넣지 않아요.
- 해안선은 행정경계 합집합의 테두리로 만든 **근사치**예요. 초안과 같이 휴전선 내륙 구간을 제외하며, 공식 해안선 원본으로 표현하지 않아요. 적재기가 만든 해당 출처의 해안선만 교체해요.
- 행정·보호지역은 MultiPolygon/EPSG:4326, 해안선은 MultiLineString/EPSG:5179로 저장해요. 비어 있거나 복구 후에도 유효하지 않은 도형은 거절해요.
- 재적재는 기존 데이터 삭제나 최신 스냅샷 전체 교체 기능이 아니에요. 폐지된 구역·종의 삭제는 참조와 운영 정책을 정한 뒤 별도로 처리해야 해요.

브이월드 외부 식별자는 `dnum`, feature의 `id` 순서로 사용해요. 둘 다 없으면 경계 변경 때 같은 구역을 식별할 수 없으므로 적재를 거절해요. 60자가 넘는 식별자는 원본 식별자 자체의 해시로 줄여서 같은 키를 유지해요.

`data_source`에는 출처·기준일을 기록해요. 브이월드 수집일은 한국 날짜로 남기며 자료 자체의 조사일·지정일과 구분해요. `protected_kind` 초기값은 누락된 종류만 추가하고 기존 관리자 설정을 유지해요.

## 테스트

```powershell
.\.venv\Scripts\python.exe -m pip install pytest==9.1.1
.\.venv\Scripts\python.exe -m pytest scripts\tests -q
```

통합 테스트는 `DATA_LOAD_TEST_DSN`에 **일회용 PostGIS 테스트 DB**를 지정하면 함께 실행돼요. 접속 문자열은 비밀값이므로 환경변수로만 설정하고 채팅·명령 이력·로그에 남기지 않아요. 지정하지 않으면 DB 통합 테스트는 건너뛰어요.

각 통합 테스트는 임의 이름의 별도 스키마에 실제 마이그레이션을 적용하고, 종료할 때 자신이 만든 스키마만 제거해요. 서비스 DB 대신 테스트 전용 DB를 사용해요.

테스트 입력은 임시 폴더에 만든 작은 GeoJSON·SHP·XLSX·CSV예요. 빈 DB 전체 적재와 재실행, 기존 ID·참조·사진·관리자 설정 보존, 좌표계와 유효성, 잘못된 입력·API 오류·전체 롤백을 확인해요. 공개 원본의 실제 버전·행 수·실제 브이월드 응답은 운영 입력으로 별도 확인해야 해요.
