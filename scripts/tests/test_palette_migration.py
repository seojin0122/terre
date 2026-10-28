"""V14 합성 스키마를 V15로 올릴 때 색 보정 범위와 기존 자료 보존을 검사한다."""
import os
from pathlib import Path
import uuid

import psycopg
from psycopg import sql
import pytest


MIGRATIONS = Path(__file__).resolve().parents[2] / "backend/src/main/resources/db/migration"
PALETTE_SQL = MIGRATIONS / "V15__restore_protected_kind_palette.sql"
EXPECTED = {
    "NATIONAL_PARK": "#1f9d61", "WETLAND": "#0f9fb5", "BAEKDUDAEGAN": "#3f7d32",
    "PROVINCIAL_PARK": "#4fae76", "COUNTY_PARK": "#7cbf92", "WATER_SOURCE": "#3d8bfd",
    "MARINE_PROTECTED": "#1d6fb8", "WILDLIFE_PROTECTION": "#9a7b2f",
    "FOREST_PROTECTION": "#5c8a3a", "NATIONAL_PARK_3KM": "#1f9d61",
}


@pytest.fixture
def pre_palette_db():
    dsn = os.environ.get("DATA_LOAD_TEST_DSN")
    if not dsn:
        pytest.skip("DATA_LOAD_TEST_DSN에 일회용 PostGIS DB를 지정하면 실행합니다")
    try:
        conn = psycopg.connect(dsn)
    except psycopg.Error:
        pytest.fail("팔레트 테스트 DB 연결 실패", pytrace=False)
    schema = "palette_test_" + uuid.uuid4().hex
    try:
        conn.execute("CREATE EXTENSION IF NOT EXISTS postgis WITH SCHEMA public")
        conn.execute(sql.SQL("CREATE SCHEMA {}").format(sql.Identifier(schema)))
        conn.execute(sql.SQL("SET search_path TO {}, public").format(sql.Identifier(schema)))
        previous = sorted((path for path in MIGRATIONS.glob("V*__*.sql")
                           if int(path.name.split("__")[0][1:]) < 15),
                          key=lambda path: int(path.name.split("__")[0][1:]))
        assert len(previous) == 14
        for path in previous:
            conn.execute(path.read_text(encoding="utf-8"))
        conn.commit()
        yield conn
    finally:
        conn.rollback()
        conn.execute("SET search_path TO public")
        conn.execute(sql.SQL("DROP SCHEMA IF EXISTS {} CASCADE").format(sql.Identifier(schema)))
        conn.commit()
        conn.close()


def insert_kind(db, code, color="#1f9d61"):
    db.execute("INSERT INTO protected_kind (code,name,color,sort,default_on,is_public,sensitive_area) "
               "VALUES (%s,%s,%s,517,false,false,false)", (code, "합성 " + code, color))


def test_palette_upgrade_restores_every_known_default_color(pre_palette_db):
    db = pre_palette_db
    for code in EXPECTED:
        insert_kind(db, code)
    db.execute(PALETTE_SQL.read_text(encoding="utf-8"))
    assert dict(db.execute("SELECT code,color FROM protected_kind").fetchall()) == EXPECTED


def test_palette_upgrade_changes_only_unregistered_legacy_default_colors(pre_palette_db):
    db = pre_palette_db
    for code in EXPECTED:
        insert_kind(db, code)
    # 기록으로 구분할 수 있는 사용자 지정색·등록·업로드 이력은 모두 보존한다.
    db.execute("UPDATE protected_kind SET color='#a13bcd' WHERE code='WETLAND'")
    admin = db.execute("INSERT INTO member (email,password_hash,name,role,status) "
                       "VALUES ('qa125-migration@example.invalid','not-a-login-hash','합성 관리자','ADMIN','ACTIVE') "
                       "RETURNING id").fetchone()[0]
    db.execute("UPDATE protected_kind SET registered_by=%s WHERE code='BAEKDUDAEGAN'", (admin,))
    db.execute("UPDATE protected_kind SET registered_at='2026-10-28T00:00:00Z' WHERE code='PROVINCIAL_PARK'")
    db.execute("UPDATE protected_kind SET file_name='synthetic.geojson' WHERE code='COUNTY_PARK'")
    db.execute("UPDATE protected_kind SET color='#1F9D61' WHERE code='MARINE_PROTECTED'")
    insert_kind(db, "LAYER_987")
    db.execute("INSERT INTO protected_area (name,kind,geom,source,ext_id) "
               "VALUES ('합성 보호지역','WATER_SOURCE',ST_Multi(ST_GeomFromText("
               "'POLYGON((127 35,127.01 35,127.01 35.01,127 35.01,127 35))',4326)),"
               "'합성 출처','qa125-preserved')")
    before_attributes = db.execute("SELECT code,to_jsonb(k)-'color' FROM protected_kind k ORDER BY code").fetchall()
    before_features = db.execute("SELECT to_jsonb(p) FROM protected_area p ORDER BY id").fetchall()
    db.execute(PALETTE_SQL.read_text(encoding="utf-8"))
    colors = dict(db.execute("SELECT code,color FROM protected_kind").fetchall())
    expected = EXPECTED | {"WETLAND": "#a13bcd", "BAEKDUDAEGAN": "#1f9d61",
                           "PROVINCIAL_PARK": "#1f9d61", "COUNTY_PARK": "#1f9d61",
                           "LAYER_987": "#1f9d61"}
    assert colors == expected
    assert db.execute("SELECT code,to_jsonb(k)-'color' FROM protected_kind k ORDER BY code").fetchall() == before_attributes
    assert db.execute("SELECT to_jsonb(p) FROM protected_area p ORDER BY id").fetchall() == before_features
    # 같은 SQL을 다시 실행해도 종류·설정·보호지역은 더 바뀌지 않는다.
    snapshot = db.execute("SELECT to_jsonb(k) FROM protected_kind k ORDER BY code").fetchall()
    db.execute(PALETTE_SQL.read_text(encoding="utf-8"))
    assert db.execute("SELECT to_jsonb(k) FROM protected_kind k ORDER BY code").fetchall() == snapshot


def test_palette_upgrade_on_empty_v14_does_not_seed_or_delete_rows(pre_palette_db):
    db = pre_palette_db
    db.execute(PALETTE_SQL.read_text(encoding="utf-8"))
    assert db.execute("SELECT count(*) FROM protected_kind").fetchone() == (0,)
    assert db.execute("SELECT count(*) FROM protected_area").fetchone() == (0,)
