"""공개 기준 데이터를 적재한다. 선택한 모든 단계는 한 트랜잭션으로 처리한다.

    python scripts/load_data.py all
    python scripts/load_data.py regions coast
    python scripts/load_data.py vworld:WETLAND,MARINE_PROTECTED

원본 파일과 비밀값은 Git에 넣지 않는다. 파일 배치와 출처는 docs/data-load.md를 참고한다.
"""

import argparse
import csv
from datetime import datetime
import hashlib
import json
import math
import os
from pathlib import Path
import re
import sys
import tempfile
import urllib.error
import urllib.parse
import urllib.request
from zipfile import BadZipFile

from dotenv import dotenv_values
import openpyxl
import psycopg
import shapefile
from species_catalog import read_catalog, upsert_source_columns


ROOT = Path(__file__).resolve().parents[1]
RAW = ROOT / "data" / "raw"
SRC_REGION = "통계청 SGIS 행정동 경계(공공누리 1유형) 가공: vuski/admdongkor ver20260701 (CC BY 4.0)"
SRC_COAST = "행정경계(SGIS) 합집합 테두리로 만든 해안선 근사 (휴전선 내륙 구간 제외)"
SRC_PARK = "국립공원공단 국립공원 공원경계 (2023-12-31 기준 파일, 공공데이터포털), 경계 3km 확장 범위"
SRC_SPECIES = "국립생물자원관 2025 국가생물종목록 v1.0 (공공누리 3유형)"
SRC_ENDANGERED = "국립생물자원관 한국의 멸종위기종 (2024-12-31)"


class LoadError(RuntimeError):
    """원본 내용이나 접속 정보를 포함하지 않는 적재 오류."""


def log(message):
    print(message, flush=True)


def _text(value):
    return "" if value is None else str(value).strip()


def _required(value, label, limit=None):
    value = _text(value)
    if not value or (limit and len(value) > limit):
        raise LoadError(f"{label}: 필수 값이 없거나 허용 길이를 넘었습니다")
    return value


def _geometry(geometry, srid=4326):
    if not isinstance(geometry, dict) or geometry.get("type") not in {"Polygon", "MultiPolygon"}:
        raise LoadError("경계는 Polygon 또는 MultiPolygon이어야 합니다")
    polygons = geometry.get("coordinates")
    if geometry["type"] == "Polygon":
        polygons = [polygons]
    if not isinstance(polygons, (list, tuple)) or not polygons:
        raise LoadError("경계 좌표가 비어 있습니다")
    for polygon in polygons:
        if not isinstance(polygon, (list, tuple)) or not polygon:
            raise LoadError("경계 좌표 형식이 잘못되었습니다")
        for ring in polygon:
            if not isinstance(ring, (list, tuple)) or len(ring) < 4 or ring[0] != ring[-1]:
                raise LoadError("경계 고리는 4개 이상의 좌표로 닫혀 있어야 합니다")
            for point in ring:
                if not isinstance(point, (list, tuple)) or len(point) < 2:
                    raise LoadError("경계 좌표 형식이 잘못되었습니다")
                if any(isinstance(v, bool) or not isinstance(v, (int, float)) or not math.isfinite(v)
                       for v in point):
                    raise LoadError("경계 좌표에는 유한한 숫자만 사용할 수 있습니다")
                if srid == 4326 and not (-180 <= point[0] <= 180 and -90 <= point[1] <= 90):
                    raise LoadError("경위도 경계는 EPSG:4326 좌표여야 합니다")
    return json.dumps(geometry, ensure_ascii=False, allow_nan=False)


def _source(cur, code, name, provider, license_name, as_of, used_for, url):
    cur.execute("""
        INSERT INTO data_source (code, name, provider, license, as_of, used_for, url, sort)
        VALUES (%s, %s, %s, %s, %s, %s, %s, 0)
        ON CONFLICT (code) DO UPDATE SET name = EXCLUDED.name, provider = EXCLUDED.provider,
            license = EXCLUDED.license, as_of = EXCLUDED.as_of, used_for = EXCLUDED.used_for,
            url = EXCLUDED.url
    """, (code, name, provider, license_name, as_of, used_for, url))


def _temp(cur, name, columns):
    # 이름과 열 정의는 코드 내부의 상수만 전달한다.
    cur.execute(f"DROP TABLE IF EXISTS pg_temp.{name}")
    cur.execute(f"CREATE TEMP TABLE {name} ({columns}) ON COMMIT DROP")


def load_regions(conn, raw_dir=RAW):
    path = Path(raw_dir) / "HangJeongDong_ver20260701.geojson"
    try:
        collection = json.loads(path.read_text(encoding="utf-8-sig"))
    except (OSError, ValueError) as exc:
        raise LoadError("행정경계 GeoJSON 파일을 읽을 수 없습니다") from exc
    if not isinstance(collection, dict) or collection.get("type") != "FeatureCollection":
        raise LoadError("행정경계는 GeoJSON FeatureCollection이어야 합니다")
    features = collection.get("features")
    if not isinstance(features, list) or not features:
        raise LoadError("행정경계 데이터가 비어 있습니다")
    crs = collection.get("crs")
    if crs and "4326" not in json.dumps(crs) and "CRS84" not in json.dumps(crs):
        raise LoadError("행정경계는 EPSG:4326 좌표여야 합니다")
    rows = []
    seen = set()
    for feature in features:
        if not isinstance(feature, dict) or not isinstance(feature.get("properties"), dict):
            raise LoadError("행정경계 속성 형식이 잘못되었습니다")
        p = feature["properties"]
        code = _required(p.get("adm_cd2"), "행정동 코드", 20)
        if code in seen:
            raise LoadError("행정경계에 중복된 행정동 코드가 있습니다")
        seen.add(code)
        full_name = _required(p.get("adm_nm"), "행정동 이름", 200)
        rows.append((code, full_name.split()[-1], full_name,
                     _required(p.get("sgg"), "시군구 코드", 20),
                     _required(p.get("sggnm"), "시군구 이름", 100),
                     _required(p.get("sido"), "시도 코드", 20),
                     _required(p.get("sidonm"), "시도 이름", 100),
                     _geometry(feature.get("geometry"))))
    with conn.cursor() as cur:
        _temp(cur, "load_dong", "code text, name text, full_name text, sgg text, sggnm text, "
              "sido text, sidonm text, gj text")
        with cur.copy("COPY load_dong FROM STDIN") as cp:
            for row in rows:
                cp.write_row(row)
        cur.execute("""
            SELECT 1 FROM load_dong GROUP BY sgg
            HAVING count(DISTINCT (sggnm, sido, sidonm)) > 1
            UNION ALL SELECT 1 FROM load_dong GROUP BY sido HAVING count(DISTINCT sidonm) > 1
        """)
        if cur.fetchone():
            raise LoadError("행정구역 코드와 상위 구역 이름이 일치하지 않습니다")
        _temp(cur, "load_region", "code text PRIMARY KEY, name text, full_name text, level text, "
              "parent_code text, geom geometry(MultiPolygon,4326)")
        cur.execute("""
            INSERT INTO load_region
            SELECT code, name, full_name, 'EMD', sgg,
                ST_Multi(ST_CollectionExtract(ST_MakeValid(ST_SetSRID(ST_GeomFromGeoJSON(gj),4326)),3))
            FROM load_dong
        """)
        cur.execute("SELECT 1 FROM load_region WHERE ST_IsEmpty(geom) LIMIT 1")
        if cur.fetchone():
            raise LoadError("행정경계에 면적이 없는 경계가 있습니다")
        cur.execute("""
            INSERT INTO load_region
            SELECT t.sgg, min(t.sggnm), min(t.sidonm) || ' ' || min(t.sggnm), 'SGG', min(t.sido),
                ST_Multi(ST_CollectionExtract(ST_MakeValid(ST_Union(r.geom)),3))
            FROM load_dong t JOIN load_region r ON r.code=t.code GROUP BY t.sgg
        """)
        cur.execute("""
            INSERT INTO load_region
            SELECT t.sido, min(t.sidonm), min(t.sidonm), 'SIDO', NULL,
                ST_Multi(ST_CollectionExtract(ST_MakeValid(ST_Union(r.geom)),3))
            FROM load_dong t JOIN load_region r ON r.code=t.code GROUP BY t.sido
        """)
        cur.execute("""
            INSERT INTO admin_region (code,name,full_name,level,parent_code,geom,source)
            SELECT code,name,full_name,level,parent_code,geom,%s FROM load_region
            ON CONFLICT (code) DO UPDATE SET name=EXCLUDED.name, full_name=EXCLUDED.full_name,
                level=EXCLUDED.level, parent_code=EXCLUDED.parent_code, geom=EXCLUDED.geom,
                source=EXCLUDED.source
        """, (SRC_REGION,))
        _source(cur, "ADMIN_BOUNDARY", "행정동·시군구·시도 경계", "통계청 SGIS · vuski/admdongkor",
                "공공누리 1유형 · CC BY 4.0", "2026-07-01", "행정구역 검색·지도",
                "https://github.com/vuski/admdongkor")
    log(f"행정경계 {len(rows)}개 행정동과 상위 구역 적재 준비 완료")


def load_coastline(conn):
    with conn.cursor() as cur:
        cur.execute("SELECT count(*) FROM admin_region WHERE level='SIDO'")
        if not cur.fetchone()[0]:
            raise LoadError("해안선 근사를 만들려면 행정경계를 먼저 적재해야 합니다")
        _temp(cur, "load_coast", "geom geometry(MultiLineString,5179)")
        cur.execute("""
            WITH land AS (
                SELECT ST_Union(ST_Transform(geom,5179)) AS g FROM admin_region WHERE level='SIDO'
            ), edge AS (
                SELECT ST_CollectionExtract(ST_Difference(ST_Boundary(g),
                    ST_Transform(ST_MakeEnvelope(126.95,37.85,128.30,38.70,4326),5179)),2) AS g
                FROM land
            ), parts AS (SELECT (ST_Dump(g)).geom AS g FROM edge)
            INSERT INTO load_coast SELECT ST_Multi(ST_Subdivide(g,256)) FROM parts
        """)
        count = cur.rowcount
        if not count:
            raise LoadError("행정경계로 해안선 근사를 만들 수 없습니다")
        # 별도로 적재한 실제 해안선은 보존하고 이 스크립트의 근사 결과만 교체한다.
        cur.execute("DELETE FROM coastline WHERE source=%s", (SRC_COAST,))
        cur.execute("INSERT INTO coastline (geom,source) SELECT geom,%s FROM load_coast", (SRC_COAST,))
        _source(cur, "COASTLINE", "행정경계에서 유도한 해안선 근사", "통계청 SGIS · vuski/admdongkor",
                "공공누리 1유형 · CC BY 4.0", "2026-07-01", "해안 접근 거리 근사(공식 해안선 아님)",
                "https://github.com/vuski/admdongkor")
    log(f"해안선 근사 {count}개 조각 적재 준비 완료")


def _park_name(properties, suffix):
    name = _text(properties.get("park_name"))
    if not name:
        return "이름 미제공 " + suffix
    name = _required(name, "공원 이름", 170)
    return name if name.endswith(suffix) else name + suffix


def _zone_name(properties, suffix):
    prefix = " ".join(filter(None, (_text(properties.get("sido_name")), _text(properties.get("sigg_name")))))
    return f"{prefix} {suffix}".strip()


VWORLD_LAYERS = [
    ("LT_C_WGISNPGUG", "NATIONAL_PARK", "국립공원", lambda p: _park_name(p, "국립공원")),
    ("LT_C_WGISNPDO", "PROVINCIAL_PARK", "도립공원", lambda p: _park_name(p, "도립공원")),
    ("LT_C_WGISNPGUN", "COUNTY_PARK", "군립공원", lambda p: _park_name(p, "군립공원")),
    ("LT_C_WGISARWET", "WETLAND", "습지보호지역", lambda p: _text(p.get("name")) or "이름 없는 습지보호지역"),
    ("LT_C_UM901", "WETLAND", "습지보호지역", lambda p: _zone_name(p, "습지보호지역")),
    ("LT_C_TFISMPA", "MARINE_PROTECTED", "해양보호구역", lambda p: _text(p.get("mpa_nam")) or "이름 없는 해양보호구역"),
    ("LT_C_UM221", "WILDLIFE_PROTECTION", "야생생물보호구역", lambda p: _zone_name(p, "야생동·식물보호구역")),
    ("LT_C_UF151", "FOREST_PROTECTION", "산림보호구역", lambda p: _zone_name(p, "산림보호구역")),
    ("LT_C_UF901", "BAEKDUDAEGAN", "백두대간보호지역",
     lambda p: "백두대간보호지역" + ("" if _text(p.get("uname")) in {"", "백두대간보호지역"}
                             else " " + _text(p.get("uname")))),
    ("LT_C_UM710", "WATER_SOURCE", "상수원보호구역", lambda p: _zone_name(p, "상수원보호구역")),
]
PROTECTED_KINDS = {kind: name for _, kind, name, _ in VWORLD_LAYERS}
PROTECTED_KINDS["NATIONAL_PARK_3KM"] = "국립공원 주변 3km"
# 완성본의 종류별 기본 팔레트. 이미 등록된 종류의 색은 재적재로 덮어쓰지 않는다.
PROTECTED_COLORS = {
    "NATIONAL_PARK": "#1f9d61",
    "WETLAND": "#0f9fb5",
    "BAEKDUDAEGAN": "#3f7d32",
    "PROVINCIAL_PARK": "#4fae76",
    "COUNTY_PARK": "#7cbf92",
    "WATER_SOURCE": "#3d8bfd",
    "MARINE_PROTECTED": "#1d6fb8",
    "WILDLIFE_PROTECTION": "#9a7b2f",
    "FOREST_PROTECTION": "#5c8a3a",
    "NATIONAL_PARK_3KM": "#1f9d61",
}


def _kind(cur, kind, data_source_code=None):
    cur.execute("""
        INSERT INTO protected_kind (code,name,sort,note,sensitive_area,color,default_on,is_public,data_source_code)
        VALUES (%s,%s,%s,%s,%s,%s,true,true,%s)
        ON CONFLICT (code) DO UPDATE SET data_source_code=EXCLUDED.data_source_code
        WHERE protected_kind.data_source_code IS NULL AND EXCLUDED.data_source_code IS NOT NULL
    """, (kind, PROTECTED_KINDS[kind], list(PROTECTED_KINDS).index(kind),
          "국립공원 경계를 3km 확장한 범위" if kind == "NATIONAL_PARK_3KM" else None,
          kind != "NATIONAL_PARK_3KM", PROTECTED_COLORS[kind], data_source_code))


def _link_source_kinds(cur, source_code, kinds):
    # V29가 자료원 행보다 먼저 실행된 DB도 보정한다. 관리자가 연결한 값은 유지한다.
    cur.execute("""
        UPDATE protected_kind SET data_source_code=%s
        WHERE code=ANY(%s) AND data_source_code IS NULL
    """, (source_code, list(kinds)))


def _stable_ext_id(feature):
    properties = feature["properties"]
    # 고시번호(dnum)는 여러 객체가 공유하므로 원본 객체 식별자로 쓰지 않는다.
    value = _text(feature.get("id")) or _text(properties.get("mnum"))
    if not value:
        raise LoadError("보호지역에 재적재에 필요한 원본 식별자가 없습니다")
    if len(value) <= 60:
        return value
    # 긴 식별자도 경계나 이름 변경과 무관한 같은 키로 저장한다.
    return "sha256:" + hashlib.sha256(value.encode("utf-8")).hexdigest()[:48]


def _areas(conn, rows, kind, source, srid, data_source_code):
    if not rows:
        raise LoadError("보호지역 데이터가 비어 있습니다")
    with conn.cursor() as cur:
        _kind(cur, kind, data_source_code)
        _temp(cur, "load_area_raw", "name text, ext_id text, source_date date, gj text")
        with cur.copy("COPY load_area_raw FROM STDIN") as cp:
            for row in rows:
                cp.write_row(row)
        cur.execute("""
            SELECT 1 FROM load_area_raw GROUP BY ext_id HAVING count(DISTINCT name)>1
        """)
        if cur.fetchone():
            raise LoadError("보호지역 원본 식별자에 서로 다른 이름이 연결되어 있습니다")
        _temp(cur, "load_area", "name text, ext_id text PRIMARY KEY, source_date date, "
              "geom geometry(MultiPolygon,4326)")
        cur.execute("""
            INSERT INTO load_area
            SELECT min(name),ext_id,max(source_date),
                ST_Multi(ST_CollectionExtract(ST_MakeValid(ST_Union(
                    ST_Transform(ST_MakeValid(ST_SetSRID(ST_GeomFromGeoJSON(gj),%s)),4326))),3))
            FROM load_area_raw GROUP BY ext_id
        """, (srid,))
        cur.execute("SELECT 1 FROM load_area WHERE ST_IsEmpty(geom) LIMIT 1")
        if cur.fetchone():
            raise LoadError("보호지역에 면적이 없는 경계가 있습니다")
        # 현재 스키마에는 출처별 유일 키가 없어 동시 실행의 중복 삽입을 잠금으로 막는다.
        cur.execute("LOCK TABLE protected_area IN SHARE ROW EXCLUSIVE MODE")
        cur.execute("""
            SELECT 1 FROM protected_area p JOIN load_area t ON t.ext_id=p.ext_id
            WHERE p.source=%s AND p.kind=%s GROUP BY p.ext_id HAVING count(*)>1
        """, (source, kind))
        if cur.fetchone():
            raise LoadError("기존 보호지역에 중복된 출처 식별자가 있어 정리가 필요합니다")
        cur.execute("""
            UPDATE protected_area p SET name=t.name,designation=%s,geom=t.geom,source_date=t.source_date
            FROM load_area t WHERE p.source=%s AND p.kind=%s AND p.ext_id=t.ext_id
        """, (PROTECTED_KINDS[kind], source, kind))
        cur.execute("""
            INSERT INTO protected_area (name,kind,designation,geom,source,source_date,ext_id)
            SELECT t.name,%s,%s,t.geom,%s,t.source_date,t.ext_id FROM load_area t
            WHERE NOT EXISTS (SELECT 1 FROM protected_area p WHERE p.source=%s AND p.kind=%s
                              AND p.ext_id=t.ext_id)
        """, (kind, PROTECTED_KINDS[kind], source, source, kind))


def load_park_buffers(conn, raw_dir=RAW):
    from rasterio.crs import CRS
    from rasterio.errors import CRSError

    path = Path(raw_dir) / "national_parks_20231231" / "공원경계버퍼" / "BSI_NPK_BBNDR"
    try:
        srid = CRS.from_wkt(path.with_suffix(".prj").read_text(encoding="utf-8-sig")).to_epsg()
    except (OSError, UnicodeError, CRSError) as exc:
        raise LoadError("국립공원 버퍼의 PRJ 좌표계 파일을 읽을 수 없습니다") from exc
    if srid != 5179:
        raise LoadError("국립공원 3km 버퍼는 EPSG:5179 원본이어야 합니다")
    rows = []
    try:
        with shapefile.Reader(str(path), encoding="cp949") as reader:
            for record in reader.iterShapeRecords():
                p = record.record.as_dict()
                name = _required(p.get("NPK_NM"), "국립공원 이름", 180)
                if not name.endswith("국립공원"):
                    name += "국립공원"
                code = _required(p.get("NPK_CD"), "국립공원 코드", 60)
                date = datetime.strptime(_required(p.get("CRT_YMD"), "국립공원 기준일"), "%Y%m%d").date()
                rows.append((name + " 주변 3km", code, date, _geometry(record.shape.__geo_interface__, 5179)))
    except (OSError, ValueError, shapefile.ShapefileException, UnicodeError) as exc:
        raise LoadError("국립공원 3km 버퍼 SHP 파일 또는 기준일을 읽을 수 없습니다") from exc
    with conn.cursor() as cur:
        _source(cur, "NP_BUFFER", "국립공원 주변 3km 범위", "국립공원공단",
                "이용허락범위 제한 없음(공공데이터포털)", "2023-12-31", "국립공원 주변 3km 판정(공원 경계 아님)",
                "https://www.data.go.kr/data/15017313/fileData.do")
        _link_source_kinds(cur, "NP_BUFFER", ["NATIONAL_PARK_3KM"])
    _areas(conn, rows, "NATIONAL_PARK_3KM", SRC_PARK, 5179, "NP_BUFFER")
    log(f"국립공원 주변 3km {len(rows)}개 조각 적재 준비 완료")


def _vworld_features(layer, key, domain="localhost"):
    if not _text(key):
        raise LoadError("브이월드 적재에는 VWORLD_API_KEY 설정이 필요합니다")
    domain = _required(domain, "브이월드 등록 도메인")
    features, page, expected_meta, seen_ids = [], 1, None, set()
    while True:
        query = urllib.parse.urlencode({
            "service": "data", "version": "2.0", "request": "GetFeature", "data": layer, "key": key,
            "geomFilter": "BOX(124,33,132,39)", "size": 1000, "page": page, "format": "json",
            "crs": "EPSG:4326", "geometry": "true", "attribute": "true", "domain": domain,
        })
        try:
            with urllib.request.urlopen("https://api.vworld.kr/req/data?" + query, timeout=120) as response:
                payload = json.loads(response.read().decode("utf-8-sig"))
            result = payload["response"]
            if not isinstance(result, dict):
                raise LoadError("브이월드 응답 형식이 잘못되었습니다")
            if result.get("status") != "OK":
                raise LoadError("브이월드가 성공 응답을 반환하지 않았습니다. 키 권한과 API 상태를 확인하세요")
            batch = result["result"]["featureCollection"]["features"]
            page_info, record_info = result["page"], result["record"]
            if not isinstance(page_info, dict) or not isinstance(record_info, dict):
                raise LoadError("브이월드 페이지 또는 레코드 정보가 잘못되었습니다")
            metadata = [page_info["total"], page_info["current"], page_info["size"],
                        record_info["total"], record_info["current"]]
            if any(isinstance(value, bool) or not isinstance(value, (str, int)) for value in metadata):
                raise LoadError("브이월드 페이지 또는 레코드 정보가 잘못되었습니다")
            total, current, size, record_total, record_current = map(int, metadata)
            if (not isinstance(batch, list) or not batch or not 1 <= total <= 10000
                    or not 1 <= size <= 1000 or record_total < 1 or page > total
                    or total != (record_total + size - 1) // size
                    or record_current != len(batch)
                    or len(batch) != min(size, record_total - (page - 1) * size)):
                raise LoadError("브이월드 데이터가 비어 있거나 페이지 정보가 잘못되었습니다")
            meta = (total, size, record_total)
            if current != page or (expected_meta is not None and meta != expected_meta):
                raise LoadError("브이월드 페이지 순서 또는 전체 건수가 일치하지 않습니다")
            expected_meta = meta
            for feature in batch:
                if not isinstance(feature, dict) or not isinstance(feature.get("properties"), dict):
                    raise LoadError("브이월드 보호지역 속성 형식이 잘못되었습니다")
                ext_id = _stable_ext_id(feature)
                if ext_id in seen_ids:
                    raise LoadError("브이월드 응답에 중복된 원본 식별자가 있습니다")
                seen_ids.add(ext_id)
        except LoadError:
            raise
        except (urllib.error.URLError, OSError, ValueError, KeyError, TypeError):
            # HTTP 오류 문자열에는 요청 URL의 인증키가 포함될 수 있다.
            raise LoadError("브이월드 통신 또는 응답 형식 오류가 발생했습니다") from None
        features.extend(batch)
        if page == total:
            if len(features) != record_total:
                raise LoadError("브이월드 전체 건수와 수집 건수가 일치하지 않습니다")
            return features
        page += 1


def load_vworld(conn, key, kinds=None, domain="localhost"):
    if not _text(key):
        raise LoadError("브이월드 적재에는 VWORLD_API_KEY 설정이 필요합니다")
    available = {row[1] for row in VWORLD_LAYERS}
    kinds = available if kinds is None else set(kinds)
    if not kinds or not kinds <= available:
        raise LoadError("브이월드 보호지역 종류가 비어 있거나 지원하지 않는 종류입니다")
    with conn.cursor() as cur:
        cur.execute("SELECT (now() AT TIME ZONE 'Asia/Seoul')::date::text")
        date = cur.fetchone()[0]
        _source(cur, "PROTECTED_VWORLD", "브이월드 보호지역", "국토교통부(브이월드 제공)",
                "이용 제한 없음(습지보호지역 · 야생동식물보호 · 상수원보호 · 해양보호구역) · "
                "공공누리 1유형(국립 · 도립 · 군립자연공원 · 습지보호구역 · 산림보호 · 백두대간보호지역), 출처 표시",
                date, "보호지역 지도·공간 분석",
                "https://www.vworld.kr/")
        _link_source_kinds(cur, "PROTECTED_VWORLD", available)
    for layer, kind, designation, namer in VWORLD_LAYERS:
        if kind not in kinds:
            continue
        features = _vworld_features(layer, key, domain=domain)
        rows = []
        for feature in features:
            if not isinstance(feature, dict) or not isinstance(feature.get("properties"), dict):
                raise LoadError("브이월드 보호지역 속성 형식이 잘못되었습니다")
            rows.append((_required(namer(feature["properties"]), "보호지역 이름", 200),
                         _stable_ext_id(feature), None, _geometry(feature.get("geometry"))))
        source = f"브이월드 {designation}({layer})"
        _areas(conn, rows, kind, source, 4326, "PROTECTED_VWORLD")
        with conn.cursor() as cur:
            cur.execute("""
                UPDATE protected_area SET source_date=(now() AT TIME ZONE 'Asia/Seoul')::date
                WHERE source=%s AND kind=%s AND ext_id IN (SELECT ext_id FROM load_area)
            """, (source, kind))
        log(f"브이월드 {layer}: {len(rows)}개 조각 적재 준비 완료")


def _norm_sci(value):
    return re.sub(r"\s+", " ", _text(value).lower())


def _species_catalog(raw_dir):
    try:
        columns, rows = read_catalog(Path(raw_dir) / "national_species_list_2025_v1.0.xlsx")
        for ktsn, kor, sci, group, original in rows.values():
            _required(ktsn, "KTSN", 20)
            _required(kor, "종 이름", 200)
            if sci and len(sci) > 300:
                raise LoadError("국가생물종목록 학명의 허용 길이를 넘었습니다")
            group = _text(group) or None
            if group and len(group) > 60:
                raise LoadError("국가생물종목록 분류군의 허용 길이를 넘었습니다")
            rows[ktsn] = (ktsn, kor, sci, group, original)
    except (OSError, ValueError, KeyError, StopIteration, BadZipFile, openpyxl.utils.exceptions.InvalidFileException) as exc:
        raise LoadError("국가생물종목록 XLSX 파일 또는 원본 행을 읽을 수 없습니다") from exc
    if not rows:
        raise LoadError("국가생물종목록이 비어 있습니다")
    return columns, rows


def load_species_source(conn, raw_dir=RAW):
    """기존 종에 원본만 보완한다. 보호속성·사진·검색 열·외래키는 갱신하지 않는다."""
    columns, rows = _species_catalog(raw_dir)
    with conn.cursor() as cur:
        cur.execute("LOCK TABLE species,species_source_column IN SHARE ROW EXCLUSIVE MODE")
        _temp(cur, "load_species_source", "ktsn text PRIMARY KEY,source_fields jsonb")
        with cur.copy("COPY load_species_source FROM STDIN") as copy:
            for ktsn, _, _, _, original in rows.values():
                copy.write_row((ktsn, json.dumps(original, ensure_ascii=False, allow_nan=False)))
        cur.execute("""SELECT count(*) FROM load_species_source i
                       LEFT JOIN species s ON s.ktsn=i.ktsn WHERE s.ktsn IS NULL""")
        if cur.fetchone()[0]:
            raise LoadError("원본 보완 대상에 DB에 없는 KTSN이 있습니다. 생물종 최초 적재를 먼저 확인하세요")
        upsert_source_columns(cur, columns)
        cur.execute("UPDATE species s SET source_fields=i.source_fields FROM load_species_source i WHERE s.ktsn=i.ktsn")
    log(f"생물종 원본 {len(rows)}종 보완 준비 완료 · 기존 식별자·보호속성·사진 유지")


def load_species(conn, raw_dir=RAW, *, unmatched_report=None):
    raw_dir = Path(raw_dir)
    if unmatched_report is not None:
        unmatched_report = Path(unmatched_report)
        if unmatched_report.suffix.lower() != ".csv" or unmatched_report.resolve().is_relative_to(raw_dir.resolve()):
            raise LoadError("미연결 종 보고서는 원본 폴더 밖의 CSV 경로로 지정하세요")
    columns, rows = _species_catalog(raw_dir)
    by_sci, by_kor = {}, {}
    for ktsn, kor, sci, _, _ in rows.values():
        if sci:
            by_sci.setdefault(_norm_sci(sci), set()).add(ktsn)
        by_kor.setdefault(kor, set()).add(ktsn)
    endangered, unmatched = {}, []
    try:
        with (raw_dir / "endangered_species_20241231.csv").open(encoding="cp949", newline="") as stream:
            reader = csv.DictReader(stream)
            required = {"학명", "국명", "등급", "국가적색목록", "세계자연보전연맹", "고유종", "분류군"}
            if not reader.fieldnames or not required <= set(reader.fieldnames):
                raise LoadError("멸종위기종 CSV에 필요한 열이 없습니다")
            for record in reader:
                scientific = by_sci.get(_norm_sci(record.get("학명")), set())
                korean = by_kor.get(_text(record.get("국명")), set())
                candidates = scientific or korean
                if len(candidates) != 1 or (scientific and korean and scientific.isdisjoint(korean)):
                    if unmatched_report is not None:
                        unmatched.append({key: record.get(key, "") for key in reader.fieldnames})
                        continue
                    raise LoadError("멸종위기종을 국가생물종목록의 한 종으로 연결할 수 없습니다")
                ktsn = next(iter(candidates))
                grade = _text(record.get("등급")) or None
                red = _text(record.get("국가적색목록")) or None
                iucn = _text(record.get("세계자연보전연맹")) or None
                endemic = _text(record.get("고유종"))
                if ((grade and len(grade) > 5) or (red and len(red) > 10)
                        or (iucn and len(iucn) > 10) or endemic not in {"", "Y", "N"}):
                    raise LoadError("멸종위기종의 등급 또는 고유종 값이 잘못되었습니다")
                value = (grade, red, iucn, None if not endemic else endemic == "Y")
                if ktsn in endangered and endangered[ktsn] != value:
                    raise LoadError("멸종위기종의 같은 종에 서로 다른 등급이 있습니다")
                endangered[ktsn] = value
    except (OSError, UnicodeError, csv.Error) as exc:
        raise LoadError("멸종위기종 CSV 파일을 읽을 수 없습니다") from exc
    if not endangered:
        raise LoadError("멸종위기종 목록이 비어 있습니다")
    with conn.cursor() as cur:
        cur.execute("LOCK TABLE species,species_source_column IN SHARE ROW EXCLUSIVE MODE")
        upsert_source_columns(cur, columns)
        _temp(cur, "load_species", "ktsn text PRIMARY KEY,korean_name text,scientific_name text,"
              "taxon_group text,endangered_grade text,red_list text,iucn text,endemic boolean,source text,source_fields jsonb")
        with cur.copy("COPY load_species FROM STDIN") as cp:
            for ktsn, kor, sci, group, original in rows.values():
                info = endangered.get(ktsn, (None, None, None, None))
                source = SRC_SPECIES + (" · " + SRC_ENDANGERED if ktsn in endangered else "")
                cp.write_row((ktsn, kor, sci, group, *info, source, json.dumps(original, ensure_ascii=False, allow_nan=False)))
        cur.execute("""
            INSERT INTO species (ktsn,korean_name,scientific_name,taxon_group,endangered_grade,
                                 red_list,iucn,endemic,source,source_fields)
            SELECT * FROM load_species
            ON CONFLICT (ktsn) DO UPDATE SET korean_name=EXCLUDED.korean_name,
                scientific_name=EXCLUDED.scientific_name,taxon_group=EXCLUDED.taxon_group,
                endangered_grade=EXCLUDED.endangered_grade,red_list=EXCLUDED.red_list,
                iucn=EXCLUDED.iucn,endemic=EXCLUDED.endemic,source=EXCLUDED.source,source_fields=EXCLUDED.source_fields
        """)
        _source(cur, "SPECIES_LIST", "2025 국가생물종목록", "국립생물자원관", "공공누리 3유형",
                "2025 v1.0", "생물종 검색·분류", "https://species.nibr.go.kr/")
        _source(cur, "ENDANGERED", "한국의 멸종위기종", "국립생물자원관", "이용허락범위 제한 없음(공공데이터포털)",
                "2024-12-31", "멸종위기 등급·국가적색목록·IUCN·고유종",
                "https://www.data.go.kr/data/3071040/fileData.do")
    if unmatched_report is not None:
        unmatched_report.parent.mkdir(parents=True, exist_ok=True)
        temporary = None
        try:
            with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8-sig", newline="",
                                             dir=unmatched_report.parent, suffix=".tmp", delete=False) as stream:
                temporary = Path(stream.name)
                writer = csv.DictWriter(stream, fieldnames=reader.fieldnames)
                writer.writeheader()
                writer.writerows(unmatched)
            temporary.replace(unmatched_report)
        finally:
            if temporary is not None:
                temporary.unlink(missing_ok=True)
    log(f"생물종 {len(rows)}종, 멸종위기 목록 {len(endangered)}종 적재 준비 완료 · 미연결 보류 {len(unmatched)}종")


def _settings(env_file):
    try:
        values = dict(dotenv_values(env_file, interpolate=False)) if Path(env_file).is_file() else {}
    except (OSError, UnicodeError) as exc:
        raise LoadError("환경설정 파일을 읽을 수 없습니다") from exc
    values.update(os.environ)
    return values


def connect(settings):
    if any(not _text(settings.get(key)) for key in ("POSTGRES_DB", "POSTGRES_USER", "POSTGRES_PASSWORD")):
        raise LoadError("POSTGRES_DB, POSTGRES_USER, POSTGRES_PASSWORD 환경설정이 필요합니다")
    try:
        port = int(settings.get("DB_PORT", "5440"))
        if not 1 <= port <= 65535:
            raise ValueError
    except (ValueError, TypeError) as exc:
        raise LoadError("DB_PORT는 1~65535 사이의 숫자여야 합니다") from exc
    return psycopg.connect(host=settings.get("DB_HOST", "localhost"), port=port,
                           dbname=settings["POSTGRES_DB"], user=settings["POSTGRES_USER"],
                           password=settings["POSTGRES_PASSWORD"], connect_timeout=10)


STEPS = ("regions", "coast", "parks3km", "vworld", "species")


class _Parser(argparse.ArgumentParser):
    def error(self, message):
        raise LoadError("명령 또는 옵션이 잘못되었습니다. --help로 사용법을 확인하세요")


def main(argv=None):
    parser = _Parser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("targets", nargs="*", help="all 또는 regions coast parks3km vworld[:종류,...] species species-source(기존 종 원본만 보완)")
    parser.add_argument("--raw-dir", type=Path, default=RAW, help="원본 파일 디렉터리")
    parser.add_argument("--env-file", type=Path, default=ROOT / ".env", help="환경변수 기본값 파일")
    parser.add_argument("--unmatched-species-report", type=Path,
                        help="미연결 멸종위기종을 이 CSV에 보류하고 연결된 종만 적재(기본은 전체 실패)")
    try:
        args = parser.parse_args(argv)
        targets = args.targets or ["all"]
        if targets == ["all"]:
            targets = list(STEPS)
        available = {row[1] for row in VWORLD_LAYERS}
        for target in targets:
            if target.startswith("vworld:"):
                kinds = target.partition(":")[2].split(",")
                if any(kind not in available for kind in kinds):
                    raise LoadError("브이월드 보호지역 종류가 비어 있거나 지원하지 않는 종류입니다")
            elif target not in STEPS and target != "species-source":
                raise LoadError("지원하지 않는 적재 명령입니다. --help로 사용법을 확인하세요")
        settings = _settings(args.env_file)
        if any(target.startswith("vworld") for target in targets) and not _text(settings.get("VWORLD_API_KEY")):
            raise LoadError("브이월드 적재에는 VWORLD_API_KEY 설정이 필요합니다")
        # 연결 컨텍스트를 끝낼 때만 커밋한다. 중간 단계가 실패하면 앞 단계도 모두 롤백된다.
        with connect(settings) as conn:
            for target in targets:
                if target == "regions":
                    load_regions(conn, args.raw_dir)
                elif target == "coast":
                    load_coastline(conn)
                elif target == "parks3km":
                    load_park_buffers(conn, args.raw_dir)
                elif target == "species":
                    load_species(conn, args.raw_dir, unmatched_report=args.unmatched_species_report)
                elif target == "species-source":
                    load_species_source(conn, args.raw_dir)
                else:
                    kinds = target.partition(":")[2].split(",") if ":" in target else None
                    load_vworld(conn, settings["VWORLD_API_KEY"], kinds,
                                domain=settings.get("VWORLD_DOMAIN", "localhost"))
            # 종류마다 큰 합집합을 반복하지 않고 모든 적재를 마친 뒤 같은 트랜잭션에서 한 번 준비한다.
            # 지역 요약의 읍면동별 보호지역 겹침(V37)은 행정경계에도 기대므로 경계를 적재해도 다시 준비한다.
            if any(target in {"regions", "parks3km", "vworld"} or target.startswith("vworld:") for target in targets):
                with conn.cursor() as cur:
                    cur.execute("SELECT refresh_protected_area_display()")
                    prepared = cur.fetchone()
                    if prepared is None or prepared[0] is not True:
                        raise LoadError("보호지역 표시 자료 준비를 완료하지 못했습니다. 이번 적재는 롤백합니다")
        log("선택한 기준 데이터 적재를 커밋했습니다")
        return 0
    except LoadError as exc:
        print(f"적재 실패: {exc}", file=sys.stderr)
    except Exception:
        # DB·파일·HTTP 예외 원문에는 접속 정보나 원본 내용이 들어갈 수 있다.
        print("적재 실패: DB 연결·스키마 또는 입력 형식을 확인하세요. 이번 실행은 롤백했습니다", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
