import io
import json
from urllib.error import HTTPError, URLError
from urllib.parse import parse_qs, urlparse

import pytest

from conftest import ENDANGERED_FILE, polygon, region_feature, write_regions, write_species


def vworld_response(features, page=1, total=1):
    return {"response": {"status": "OK", "page": {"current": str(page), "total": str(total)},
                         "result": {"featureCollection": {"features": features}}}}


def park_feature(ext_id="park-1", x=127.0):
    return {"type": "Feature", "id": ext_id,
            "properties": {"dnum": ext_id, "park_name": "시험산", "dyear": "2023"},
            "geometry": polygon(x)}


def test_protected_area_requires_stable_source_identifier(loader):
    feature = {"type": "Feature", "properties": {"park_name": "시험산"}, "geometry": polygon()}
    with pytest.raises(loader.LoadError):
        loader._stable_ext_id(feature)


def test_vworld_reads_every_page(loader, monkeypatch):
    requested_pages = []

    def urlopen(url, **kwargs):
        query = parse_qs(urlparse(url).query)
        page = int(query["page"][0])
        requested_pages.append(page)
        return io.BytesIO(json.dumps(vworld_response([park_feature(str(page))], page, 2)).encode())

    monkeypatch.setattr(loader.urllib.request, "urlopen", urlopen)
    features = loader._vworld_features("LT_C_WGISNPGUG", "fixture-key")
    assert requested_pages == [1, 2]
    assert [feature["id"] for feature in features] == ["1", "2"]


@pytest.mark.parametrize("failure", ["api", "http", "network", "invalid_json", "empty"])
def test_vworld_failures_hide_request_key(loader, monkeypatch, failure):
    key = "fixture-secret-key"

    def urlopen(url, **kwargs):
        if failure == "http":
            raise HTTPError(url, 403, key, {}, None)
        if failure == "network":
            raise URLError(url)
        if failure == "invalid_json":
            return io.BytesIO(b"not-json")
        if failure == "empty":
            return io.BytesIO(json.dumps({"response": {"status": "NOT_FOUND"}}).encode())
        return io.BytesIO(json.dumps({"response": {"status": "ERROR", "error": {
            "code": "INVALID_KEY", "text": f"key={key}"}}}).encode())

    monkeypatch.setattr(loader.urllib.request, "urlopen", urlopen)
    with pytest.raises(loader.LoadError) as failure_info:
        loader._vworld_features("LT_C_WGISNPGUG", key)
    assert key not in str(failure_info.value)


@pytest.mark.parametrize("target", ["unknown", "vworld:UNKNOWN_KIND"])
def test_cli_rejects_unknown_step_before_connection(loader, monkeypatch, target):
    def connect(settings):
        pytest.fail("잘못된 단계는 DB에 연결하기 전에 거절해야 합니다")

    monkeypatch.setattr(loader, "connect", connect)
    try:
        result = loader.main([target])
    except SystemExit as error:
        assert error.code != 0
    else:
        assert result != 0


def test_regions_rerun_preserves_referenced_region(loader, db, raw_dir):
    loader.load_regions(db, raw_dir)
    db.execute("INSERT INTO region_elevation (region_code, cells, source) VALUES ('2900010100', 1, '시험 고도')")
    db.commit()
    loader.load_regions(db, raw_dir)
    assert db.execute("SELECT level, count(*) FROM admin_region GROUP BY level ORDER BY level").fetchall() == [
        ("EMD", 2), ("SGG", 1), ("SIDO", 1)]
    assert db.execute("SELECT region_code FROM region_elevation").fetchone()[0] == "2900010100"
    assert db.execute("SELECT count(*) FROM admin_region WHERE NOT ST_IsValid(geom) OR ST_IsEmpty(geom) OR ST_SRID(geom) <> 4326").fetchone()[0] == 0
    assert db.execute("SELECT count(*) FROM admin_region r LEFT JOIN admin_region p ON p.code=r.parent_code WHERE r.level <> 'SIDO' AND p.code IS NULL").fetchone()[0] == 0


@pytest.mark.parametrize("features", [[], [{"type": "Feature", "properties": {}, "geometry": polygon()}],
                                     [dict(region_feature(), geometry={"type": "Point", "coordinates": [127, 35]})]])
def test_invalid_region_input_does_not_erase_existing_regions(loader, db, raw_dir, features):
    loader.load_regions(db, raw_dir)
    db.commit()
    write_regions(raw_dir, features)
    with pytest.raises(loader.LoadError):
        loader.load_regions(db, raw_dir)
    db.rollback()
    assert db.execute("SELECT count(*) FROM admin_region").fetchone()[0] == 4


def test_coastline_requires_regions_and_uses_projected_srid(loader, db, raw_dir):
    with pytest.raises(loader.LoadError):
        loader.load_coastline(db)
    db.rollback()
    loader.load_regions(db, raw_dir)
    loader.load_coastline(db)
    first_count = db.execute("SELECT count(*) FROM coastline").fetchone()[0]
    db.commit()
    loader.load_coastline(db)
    assert first_count > 0
    assert db.execute("SELECT count(*) FROM coastline").fetchone()[0] == first_count
    assert db.execute("SELECT bool_and(ST_SRID(geom)=5179 AND ST_IsValid(geom) AND NOT ST_IsEmpty(geom)) FROM coastline").fetchone()[0]


def test_park_buffers_rerun_preserves_id_and_administrator_settings(loader, db, raw_dir):
    loader.load_park_buffers(db, raw_dir)
    first = db.execute("SELECT id, ext_id FROM protected_area WHERE kind='NATIONAL_PARK_3KM'").fetchone()
    assert db.execute("SELECT sensitive_area FROM protected_kind WHERE code='NATIONAL_PARK_3KM'").fetchone() == (False,)
    db.execute("UPDATE protected_kind SET color='#123456', is_public=false WHERE code='NATIONAL_PARK_3KM'")
    db.commit()
    loader.load_park_buffers(db, raw_dir)
    assert db.execute("SELECT id, ext_id FROM protected_area WHERE kind='NATIONAL_PARK_3KM'").fetchall() == [first]
    assert db.execute("SELECT color, is_public FROM protected_kind WHERE code='NATIONAL_PARK_3KM'").fetchone() == ("#123456", False)
    assert db.execute("SELECT count(*) FROM active_protected_area").fetchone()[0] == 0
    assert db.execute("SELECT ST_SRID(geom), ST_IsValid(geom), ST_IsEmpty(geom) FROM protected_area").fetchone() == (4326, True, False)


def test_vworld_rerun_preserves_identity_and_does_not_delete_custom_rows(loader, db, monkeypatch):
    monkeypatch.setattr(loader, "_vworld_features", lambda layer, key: [park_feature()])
    loader.load_vworld(db, "fixture-key", kinds={"NATIONAL_PARK"})
    first_id = db.execute("SELECT id FROM protected_area").fetchone()[0]
    db.execute("INSERT INTO protected_area (name, kind, geom, source) SELECT '직접 등록 공원', kind, geom, '관리자 직접 등록' FROM protected_area LIMIT 1")
    db.execute("UPDATE protected_kind SET color='#654321', is_public=false WHERE code='NATIONAL_PARK'")
    db.commit()
    monkeypatch.setattr(loader, "_vworld_features", lambda layer, key: [park_feature(x=127.02)])
    loader.load_vworld(db, "fixture-key", kinds={"NATIONAL_PARK"})
    assert db.execute("SELECT id FROM protected_area WHERE ext_id='park-1'").fetchone()[0] == first_id
    assert db.execute("SELECT count(*) FROM protected_area").fetchone()[0] == 2
    assert db.execute("SELECT color, is_public FROM protected_kind WHERE code='NATIONAL_PARK'").fetchone() == ("#654321", False)
    assert db.execute("SELECT count(*) FROM protected_area WHERE ST_SRID(geom) <> 4326 OR NOT ST_IsValid(geom) OR ST_IsEmpty(geom)").fetchone()[0] == 0


def test_species_rerun_preserves_photos_and_existing_foreign_keys(loader, db, raw_dir):
    loader.load_regions(db, raw_dir)
    loader.load_species(db, raw_dir)
    db.execute("UPDATE species SET photo_url='https://example.org/photo.jpg', photo_credit='시험 저작자', photo_page='https://example.org/species' WHERE ktsn='100000000001'")
    db.execute("INSERT INTO species_candidate (region_code, ktsn, species_name, source_kind, source_label) VALUES ('2900010100', '100000000001', '첫새', 'MANUAL', '시험 기록')")
    db.commit()
    loader.load_species(db, raw_dir)
    assert db.execute("SELECT count(*) FROM species").fetchone()[0] == 3
    assert db.execute("SELECT endangered_grade, red_list, iucn, endemic, photo_url, photo_credit, photo_page FROM species WHERE ktsn='100000000001'").fetchone() == (
        "I", "EN", "VU", True, "https://example.org/photo.jpg", "시험 저작자", "https://example.org/species")
    assert db.execute("SELECT korean_name FROM species WHERE ktsn='100000000003'").fetchone()[0] == "Fungus gamma"
    assert db.execute("SELECT ktsn FROM species_candidate").fetchone()[0] == "100000000001"


@pytest.mark.parametrize("problem", ["sheet", "header", "empty", "ambiguous", "unmatched"])
def test_invalid_species_input_is_rejected_before_replacing_data(loader, db, raw_dir, problem):
    loader.load_species(db, raw_dir)
    db.commit()
    if problem == "sheet":
        write_species(raw_dir, sheet="다른 시트")
    elif problem == "header":
        (raw_dir / ENDANGERED_FILE).write_text("틀린헤더\n값\n", encoding="cp949")
    elif problem == "empty":
        write_species(raw_dir, rows=[])
    elif problem == "ambiguous":
        write_species(raw_dir, rows=[("100000000001", "조류", "Testus alpha", "첫새"),
                                     ("100000000002", "조류", "Testus alpha", "둘새")])
    else:
        write_species(raw_dir, rows=[("100000000002", "조류", "Testus beta", "둘새")])
    with pytest.raises(loader.LoadError):
        loader.load_species(db, raw_dir)
    db.rollback()
    assert db.execute("SELECT count(*) FROM species").fetchone()[0] == 3


@pytest.mark.parametrize("flag, expected", [("N", False), ("", None)])
def test_endemic_missing_value_is_distinct_from_no(loader, db, raw_dir, flag, expected):
    write_species(raw_dir, endangered=[{
        "학명": "Testus alpha", "국명": "첫새", "등급": "I", "국가적색목록": "EN",
        "세계자연보전연맹": "VU", "고유종": flag, "분류군": "조류",
    }])
    loader.load_species(db, raw_dir)
    assert db.execute("SELECT endemic FROM species WHERE ktsn='100000000001'").fetchone()[0] is expected


def test_main_rolls_back_preceding_steps_after_later_step_failure(loader, cli_db, raw_dir):
    (raw_dir / ENDANGERED_FILE).write_text("틀린헤더\n값\n", encoding="cp949")
    assert loader.main(["regions", "species", "--raw-dir", str(raw_dir), "--env-file", str(raw_dir / "missing.env")]) != 0
    assert cli_db.execute("SELECT count(*) FROM admin_region").fetchone()[0] == 0
    assert cli_db.execute("SELECT count(*) FROM species").fetchone()[0] == 0


def test_main_all_loads_empty_schema_and_can_be_repeated(loader, cli_db, raw_dir, monkeypatch):
    def features(layer, key):
        feature = park_feature(ext_id=layer)
        feature["properties"].update({"name": "시험습지", "mpa_nam": "시험해역",
                                      "sido_name": "시험광역시", "sigg_name": "시험구",
                                      "uname": "시험보호지역"})
        return [feature]

    monkeypatch.setattr(loader, "_vworld_features", features)
    arguments = ["all", "--raw-dir", str(raw_dir), "--env-file", str(raw_dir / "missing.env")]
    assert loader.main(arguments) == 0
    tables = ["admin_region", "coastline", "protected_kind", "protected_area", "species", "data_source"]
    first_counts = {table: cli_db.execute(f"SELECT count(*) FROM {table}").fetchone()[0] for table in tables}
    first_ids = cli_db.execute("SELECT kind, ext_id, id FROM protected_area ORDER BY kind, ext_id").fetchall()
    assert all(count > 0 for count in first_counts.values())
    assert first_counts["admin_region"] == 4
    assert first_counts["species"] == 3
    assert cli_db.execute("SELECT count(*) FROM active_protected_area").fetchone()[0] == first_counts["protected_area"]
    cli_db.commit()
    assert loader.main(arguments) == 0
    assert {table: cli_db.execute(f"SELECT count(*) FROM {table}").fetchone()[0] for table in tables} == first_counts
    assert cli_db.execute("SELECT kind, ext_id, id FROM protected_area ORDER BY kind, ext_id").fetchall() == first_ids
