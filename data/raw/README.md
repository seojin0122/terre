# data/raw

받은 원본 데이터를 그대로 두는 곳이에요. 이 폴더의 파일은 Git에 올라가지 않아요(이 README만 올라가요).
새 PC에서는 아래 파일을 같은 이름으로 넣고 `scripts/load_data.py all` → `scripts/load_gbif.py` 를 돌려요.

| 파일 (이 이름으로) | 어디서 | 이용 조건 |
|---|---|---|
| `national_parks_20231231/공원경계버퍼/BSI_NPK_BBNDR.*` | 공공데이터포털 "국립공원공단_국립공원 공원경계" (SHP 압축 풀기) | 이용 제한 없음. **경계에서 3km 넓힌 범위**라 "국립공원 주변 3km" 판정에만 써요 |
| `endangered_species_20241231.csv` | 공공데이터포털 "국립생물자원관_한국의 멸종위기종" | 이용 제한 없음 (cp949) |
| `national_species_list_2025_v1.0.xlsx` | 공공데이터포털 "국립생물자원관_국가생물종목록" | 공공누리 3유형(출처표시·변경금지) → 원본 수정 없이 읽기만 |
| `HangJeongDong_ver20260701.geojson` | github.com/vuski/admdongkor `ver20260701/` | CC BY 4.0 + SGIS 출처표시(공공누리 1유형) |
| `admdongkor_LICENSE-DATA.txt` | 같은 저장소 `LICENSE-DATA` | 출처 표기 문구 |
| `gbif/*.json` | GBIF API 응답(종마다 `ktsn.json`, 2026-10-10 받음). `scripts/load_gbif.py` 는 **받지 않고** 이 파일만 읽어요 | 데이터셋마다 CC0·CC BY·CC BY-NC. 서비스에는 CC0 · CC BY 만 쓰고(출처 표시), 정확한 좌표가 있어 밖으로 내보내지 않아요 |
| `wikimedia/*.json` | `scripts/load_photos.py` 가 위키데이터·위키미디어 공용 API 응답을 저장 | 사진마다 라이선스 다름(CC0·CC BY·CC BY-SA·공공누리 1유형만 사용) |
| `copernicus_dem30/*.tif` | `scripts/build_dem_tiles.py` 가 AWS 공개 버킷(copernicus-dem-30m)에서 받음. `build_region_elevation.py` 도 이걸 읽어요 | Copernicus DEM 라이선스(출처 표시하면 가공·배포 가능) |
| `wiki_대한민국의_습지보호지역.txt` | 위키백과 문서 원문(습지 이름 대조용, V4 `wetland_name` 만들 때 씀) | CC BY-SA 4.0 |

브이월드 보호지역은 파일이 아니라 API로 받아요(`.env` 의 `VWORLD_API_KEY`).
보호지역 이용 조건은 데이터 주인인 국토교통부가 공공데이터포털에 공개한 조건을 따라요. 습지보호지역 · 야생동식물보호 · 상수원보호 · 해양보호구역은 이용 제한 없음, 국립 · 도립 · 군립자연공원 · 습지보호구역(WGISARWET) · 산림보호 · 백두대간보호지역은 공공누리 1유형(출처 표시)이에요. 화면과 보고서에는 "국토교통부(브이월드 제공)"으로 출처를 표시해요.
만든 고도 타일은 `data/tiles/dem/`(깃 제외)에 생기고, Docker 실행 때 백엔드에 읽기 전용으로 붙어요.
