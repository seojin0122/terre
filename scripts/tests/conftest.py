import csv
import importlib.util
import json
import os
from pathlib import Path
import sys
import uuid

import openpyxl
import psycopg
from psycopg import sql
import pytest
import shapefile
from rasterio.crs import CRS


ROOT = Path(__file__).resolve().parents[2]
REGIONS_FILE = "HangJeongDong_ver20260701.geojson"
SPECIES_FILE = "national_species_list_2025_v1.0.xlsx"
ENDANGERED_FILE = "endangered_species_20241231.csv"
ENDANGERED_FIELDS = ["학명", "국명", "등급", "국가적색목록", "세계자연보전연맹", "고유종", "분류군"]


@pytest.fixture(scope="session")
def loader():
    catalog_spec = importlib.util.spec_from_file_location("species_catalog", ROOT / "scripts/species_catalog.py")
    catalog_module = importlib.util.module_from_spec(catalog_spec)
    sys.modules[catalog_spec.name] = catalog_module
    catalog_spec.loader.exec_module(catalog_module)
    spec = importlib.util.spec_from_file_location("reference_data_loader", ROOT / "scripts/load_data.py")
    module = importlib.util.module_from_spec(spec)
    sys.modules[spec.name] = module
    spec.loader.exec_module(module)
    return module


def polygon(x=127.0, y=35.0):
    return {"type": "Polygon", "coordinates": [[[x, y], [x + 0.01, y],
            [x + 0.01, y + 0.01], [x, y + 0.01], [x, y]]]}


def region_feature(code="2900010100", name="시험광역시 시험구 첫동", x=127.0):
    return {"type": "Feature", "properties": {
        "adm_cd2": code, "adm_nm": name, "sgg": "29000", "sggnm": "시험구",
        "sido": "29", "sidonm": "시험광역시",
    }, "geometry": polygon(x)}


def write_regions(directory, features):
    (directory / REGIONS_FILE).write_text(json.dumps({
        "type": "FeatureCollection", "features": features,
    }, ensure_ascii=False), encoding="utf-8")


def write_species(directory, rows=None, endangered=None, sheet="62,604종"):
    if rows is None:
        rows = [("100000000001", "조류", "Testus alpha", "첫새"),
                ("100000000002", "조류", "Testus beta", "둘새"),
                ("100000000003", "균류", "Fungus gamma", None)]
    workbook = openpyxl.Workbook()
    worksheet = workbook.active
    worksheet.title = sheet
    worksheet.cell(1, 1, "시험 생물종 목록")
    for column, header in [(1, "KTSN"), (3, "분류군"), (27, "학명"), (30, "국명")]:
        worksheet.cell(2, column, header)
    for index, (ktsn, group, scientific, korean) in enumerate(rows, start=3):
        for column, value in [(1, ktsn), (3, group), (27, scientific), (30, korean)]:
            worksheet.cell(index, column, value)
    workbook.save(directory / SPECIES_FILE)
    workbook.close()
    if endangered is None:
        endangered = [{"학명": "  TESTUS   ALPHA  ", "국명": "첫새", "등급": "I",
                       "국가적색목록": "EN", "세계자연보전연맹": "VU", "고유종": "Y", "분류군": "조류"}]
    with (directory / ENDANGERED_FILE).open("w", encoding="cp949", newline="") as stream:
        writer = csv.DictWriter(stream, fieldnames=ENDANGERED_FIELDS)
        writer.writeheader()
        writer.writerows(endangered)


@pytest.fixture
def raw_dir(tmp_path):
    write_regions(tmp_path, [region_feature(), region_feature("2900010200", "시험광역시 시험구 둘동", 127.01)])
    write_species(tmp_path)
    park_path = tmp_path / "national_parks_20231231/공원경계버퍼/BSI_NPK_BBNDR"
    park_path.parent.mkdir(parents=True)
    with shapefile.Writer(str(park_path), shapeType=shapefile.POLYGON, encoding="cp949") as writer:
        writer.field("NPK_NM", "C", 80)
        writer.field("NPK_CD", "C", 20)
        writer.field("CRT_YMD", "C", 8)
        writer.poly([[[950000, 1950000], [950000, 1951000], [951000, 1951000],
                      [951000, 1950000], [950000, 1950000]]])
        writer.record("시험산", "NP001", "20231231")
    park_path.with_suffix(".prj").write_text(CRS.from_epsg(5179).to_wkt(), encoding="utf-8")
    return tmp_path


@pytest.fixture
def db():
    dsn = os.environ.get("DATA_LOAD_TEST_DSN")
    if not dsn:
        pytest.skip("DATA_LOAD_TEST_DSN에 일회용 PostGIS DB를 지정하면 실행합니다")
    try:
        conn = psycopg.connect(dsn)
    except psycopg.Error:
        pytest.fail("적재 테스트 DB 연결 실패", pytrace=False)
    schema = "load_test_" + uuid.uuid4().hex
    try:
        conn.execute("CREATE EXTENSION IF NOT EXISTS postgis WITH SCHEMA public")
        conn.execute(sql.SQL("CREATE SCHEMA {}").format(sql.Identifier(schema)))
        conn.execute(sql.SQL("SET search_path TO {}, public").format(sql.Identifier(schema)))
        migrations = ROOT / "backend/src/main/resources/db/migration"
        for path in sorted(migrations.glob("V*__*.sql"), key=lambda path: int(path.name.split("__")[0][1:])):
            conn.execute(path.read_text(encoding="utf-8"))
        conn.commit()
        yield conn
    finally:
        conn.rollback()
        conn.execute("SET search_path TO public")
        conn.execute(sql.SQL("DROP SCHEMA IF EXISTS {} CASCADE").format(sql.Identifier(schema)))
        conn.commit()
        conn.close()


@pytest.fixture
def cli_db(db, loader, monkeypatch):
    schema = db.execute("SELECT current_schema()").fetchone()[0]
    db.commit()
    for name, value in {"POSTGRES_DB": "fixture_database", "POSTGRES_USER": "fixture_user",
                        "POSTGRES_PASSWORD": "fixture_password", "VWORLD_API_KEY": "fixture-key"}.items():
        monkeypatch.setenv(name, value)
    monkeypatch.setattr(loader, "connect", lambda settings: psycopg.connect(
        os.environ["DATA_LOAD_TEST_DSN"], options=f"-csearch_path={schema},public"))
    return db
