import io
import json
from pathlib import Path
from unittest.mock import MagicMock
from urllib.error import HTTPError, URLError
from urllib.parse import parse_qs, urlparse

import pytest

from conftest import ENDANGERED_FILE, polygon, region_feature, write_regions, write_species


def vworld_response(features, page=1, total=1, *, record_total=None, size=1000):
    return {"response": {"status": "OK",
                         "record": {"current": str(len(features)),
                                    "total": str(len(features) if record_total is None else record_total)},
                         "page": {"current": str(page), "total": str(total), "size": str(size)},
                         "result": {"featureCollection": {"features": features}}}}


def park_feature(ext_id="park-1", x=127.0):
    return {"type": "Feature", "id": ext_id,
            "properties": {"dnum": ext_id, "park_name": "시험산", "dyear": "2023"},
            "geometry": polygon(x)}


@pytest.mark.parametrize("suffix", ["국립공원", "도립공원", "군립공원"])
def test_park_name_marks_missing_names_and_does_not_repeat_suffix(loader, suffix):
    assert loader._park_name({}, suffix) == "이름 미제공 " + suffix
    assert loader._park_name({"park_name": "  "}, suffix) == "이름 미제공 " + suffix
    assert loader._park_name({"park_name": "시험산"}, suffix) == "시험산" + suffix
    assert loader._park_name({"park_name": "시험산" + suffix}, suffix) == "시험산" + suffix


def test_protected_area_requires_stable_source_identifier(loader):
    feature = {"type": "Feature", "properties": {"park_name": "시험산", "dnum": "공유 고시번호"},
               "geometry": polygon()}
    with pytest.raises(loader.LoadError):
        loader._stable_ext_id(feature)


def test_protected_area_identifier_prefers_feature_id_and_falls_back_to_mnum(loader):
    feature = park_feature()
    feature["properties"].update({"dnum": "공유 고시번호", "mnum": "관리번호-1"})
    assert loader._stable_ext_id(feature) == "park-1"
    del feature["id"]
    assert loader._stable_ext_id(feature) == "관리번호-1"


def test_vworld_reads_every_page(loader, monkeypatch):
    requested_pages = []

    def urlopen(url, **kwargs):
        query = parse_qs(urlparse(url).query)
        page = int(query["page"][0])
        requested_pages.append(page)
        return io.BytesIO(json.dumps(vworld_response(
            [park_feature(str(page))], page, 2, record_total=2, size=1)).encode())

    monkeypatch.setattr(loader.urllib.request, "urlopen", urlopen)
    features = loader._vworld_features("LT_C_WGISNPGUG", "fixture-key")
    assert requested_pages == [1, 2]
    assert [feature["id"] for feature in features] == ["1", "2"]


def test_vworld_uses_registered_domain_and_api_version(loader, monkeypatch):
    def urlopen(url, **kwargs):
        query = parse_qs(urlparse(url).query)
        assert query["domain"] == ["https://terre.example"]
        assert query["version"] == ["2.0"]
        return io.BytesIO(json.dumps(vworld_response([park_feature()])).encode())

    monkeypatch.setattr(loader.urllib.request, "urlopen", urlopen)
    assert len(loader._vworld_features("LT_C_WGISNPGUG", "fixture-key", domain="https://terre.example")) == 1


@pytest.mark.parametrize("problem", [
    "missing_record", "missing_page_size", "changed_total_records", "changed_total_pages",
    "changed_page_size", "wrong_page", "wrong_batch_count", "missing_final_record", "duplicate_id",
])
def test_vworld_rejects_incomplete_or_inconsistent_pages(loader, monkeypatch, problem):
    responses = [vworld_response([park_feature("1")], 1, 2, record_total=2, size=1),
                 vworld_response([park_feature("2")], 2, 2, record_total=2, size=1)]
    first, second = [payload["response"] for payload in responses]
    if problem == "missing_record":
        del first["record"]
    elif problem == "missing_page_size":
        del first["page"]["size"]
    elif problem == "changed_total_records":
        second["record"]["total"] = "3"
    elif problem == "changed_total_pages":
        second["page"]["total"] = "3"
    elif problem == "changed_page_size":
        second["page"]["size"] = "2"
    elif problem == "wrong_page":
        second["page"]["current"] = "1"
    elif problem == "wrong_batch_count":
        first["record"]["current"] = "2"
    elif problem == "missing_final_record":
        second["result"]["featureCollection"]["features"] = []
        second["record"]["current"] = "0"
    else:
        second["result"]["featureCollection"]["features"][0]["id"] = "1"

    def urlopen(url, **kwargs):
        page = int(parse_qs(urlparse(url).query)["page"][0])
        assert page in (1, 2)
        return io.BytesIO(json.dumps(responses[page - 1]).encode())

    monkeypatch.setattr(loader.urllib.request, "urlopen", urlopen)
    with pytest.raises(loader.LoadError):
        loader._vworld_features("LT_C_WGISNPGUG", "fixture-key")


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


def stub_cli_steps(loader, monkeypatch, prepared=(True,)):
    """외부 자료 없이 단계 순서와 연결 컨텍스트의 커밋/롤백 경계를 기록한다."""
    events = []
    connection = MagicMock()
    connection.__enter__.return_value = connection

    def finish(exc_type, *_):
        events.append("rollback" if exc_type else "commit")
        return False

    connection.__exit__.side_effect = finish
    cursor = connection.cursor.return_value.__enter__.return_value
    cursor.execute.side_effect = lambda statement: events.append("refresh")
    cursor.fetchone.return_value = prepared
    monkeypatch.setattr(loader, "_settings", lambda path: {"VWORLD_API_KEY": "fixture-key"})
    monkeypatch.setattr(loader, "connect", lambda settings: connection)
    for step, function in [("regions", "load_regions"), ("coast", "load_coastline"),
                           ("parks3km", "load_park_buffers"), ("vworld", "load_vworld"),
                           ("species", "load_species")]:
        monkeypatch.setattr(loader, function, lambda *args, _step=step, **kwargs: events.append(_step))
    return connection, cursor, events


@pytest.mark.parametrize("targets", [[], ["all"], ["regions"], ["parks3km"], ["vworld"], ["vworld:NATIONAL_PARK"],
                                    ["regions", "coast", "species"],
                                    ["parks3km", "vworld:NATIONAL_PARK", "vworld:PROVINCIAL_PARK", "species"]])
def test_main_prepares_protected_display_once_after_all_selected_steps(loader, monkeypatch, tmp_path, targets):
    connection, cursor, events = stub_cli_steps(loader, monkeypatch)
    assert loader.main([*targets, "--env-file", str(tmp_path / "missing.env")]) == 0
    expected = list(loader.STEPS) if not targets or targets == ["all"] else [t.partition(":")[0] for t in targets]
    assert events == [*expected, "refresh", "commit"]
    cursor.execute.assert_called_once_with("SELECT refresh_protected_area_display()")
    cursor.fetchone.assert_called_once_with()
    connection.commit.assert_not_called()


@pytest.mark.parametrize("targets", [["coast"], ["species"], ["coast", "species"]])
def test_main_does_not_prepare_display_for_unrelated_targets(loader, monkeypatch, tmp_path, targets):
    connection, _, events = stub_cli_steps(loader, monkeypatch)
    assert loader.main([*targets, "--env-file", str(tmp_path / "missing.env")]) == 0
    assert events == [*targets, "commit"]
    connection.cursor.assert_not_called()


@pytest.mark.parametrize("prepared", [(False,), None])
def test_main_does_not_commit_unprepared_display(loader, monkeypatch, tmp_path, capsys, prepared):
    _, _, events = stub_cli_steps(loader, monkeypatch, prepared)
    assert loader.main(["vworld:NATIONAL_PARK", "--env-file", str(tmp_path / "missing.env")]) == 1
    assert events == ["vworld", "refresh", "rollback"]
    output = capsys.readouterr()
    assert "보호지역 표시 자료 준비를 완료하지 못했습니다" in output.err
    assert "커밋했습니다" not in output.out


def test_main_rolls_back_and_hides_display_preparation_exception(loader, monkeypatch, tmp_path, capsys):
    _, cursor, events = stub_cli_steps(loader, monkeypatch)
    cursor.execute.side_effect = RuntimeError("fixture-internal-connection-detail")
    assert loader.main(["parks3km", "--env-file", str(tmp_path / "missing.env")]) == 1
    assert events == ["parks3km", "rollback"]
    output = capsys.readouterr()
    assert "fixture-internal-connection-detail" not in output.err
    assert "이번 실행은 롤백했습니다" in output.err
    assert "커밋했습니다" not in output.out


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


def test_new_protected_kinds_use_reference_palette(loader, db):
    expected = {
        "NATIONAL_PARK": "#1f9d61", "WETLAND": "#0f9fb5", "BAEKDUDAEGAN": "#3f7d32",
        "PROVINCIAL_PARK": "#4fae76", "COUNTY_PARK": "#7cbf92", "WATER_SOURCE": "#3d8bfd",
        "MARINE_PROTECTED": "#1d6fb8", "WILDLIFE_PROTECTION": "#9a7b2f",
        "FOREST_PROTECTION": "#5c8a3a", "NATIONAL_PARK_3KM": "#1f9d61",
    }
    with db.cursor() as cur:
        for kind in loader.PROTECTED_KINDS:
            loader._kind(cur, kind)
    rows = db.execute("SELECT code,color,default_on,is_public,sensitive_area FROM protected_kind").fetchall()
    assert {code: color for code, color, *_ in rows} == expected
    assert all(default_on and is_public and sensitive == (code != "NATIONAL_PARK_3KM")
               for code, _, default_on, is_public, sensitive in rows)


def test_protected_kind_rerun_keeps_explicit_green_and_other_settings(loader, db):
    with db.cursor() as cur:
        loader._kind(cur, "WETLAND")
    db.execute("UPDATE protected_kind SET color='#1f9d61',sort=517,default_on=false,is_public=false "
               "WHERE code='WETLAND'")
    before = db.execute("SELECT to_jsonb(k) FROM protected_kind k WHERE code='WETLAND'").fetchone()[0]
    with db.cursor() as cur:
        loader._kind(cur, "WETLAND")
    after = db.execute("SELECT to_jsonb(k) FROM protected_kind k WHERE code='WETLAND'").fetchone()[0]
    assert after == before


def test_park_buffers_rerun_preserves_id_and_administrator_settings(loader, db, raw_dir):
    loader.load_park_buffers(db, raw_dir)
    assert db.execute("""SELECT k.data_source_code,d.name,d.provider,d.as_of FROM protected_kind k
                         JOIN data_source d ON d.code=k.data_source_code
                         WHERE k.code='NATIONAL_PARK_3KM'""").fetchone() == (
        "NP_BUFFER", "국립공원 주변 3km 범위", "국립공원공단", "2023-12-31")
    first = db.execute("SELECT id, ext_id FROM protected_area WHERE kind='NATIONAL_PARK_3KM'").fetchone()
    assert db.execute("SELECT sensitive_area FROM protected_kind WHERE code='NATIONAL_PARK_3KM'").fetchone() == (False,)
    db.execute("UPDATE protected_kind SET color='#123456', is_public=false WHERE code='NATIONAL_PARK_3KM'")
    db.commit()
    loader.load_park_buffers(db, raw_dir)
    assert db.execute("SELECT id, ext_id FROM protected_area WHERE kind='NATIONAL_PARK_3KM'").fetchall() == [first]
    assert db.execute("SELECT color, is_public FROM protected_kind WHERE code='NATIONAL_PARK_3KM'").fetchone() == ("#123456", False)
    assert db.execute("SELECT count(*) FROM active_protected_area").fetchone()[0] == 0
    assert db.execute("SELECT ST_SRID(geom), ST_IsValid(geom), ST_IsEmpty(geom) FROM protected_area").fetchone() == (4326, True, False)


@pytest.mark.parametrize("problem", ["missing", "different"])
def test_park_buffers_require_matching_projection(loader, db, raw_dir, problem):
    from rasterio.crs import CRS

    projection = raw_dir / "national_parks_20231231/공원경계버퍼/BSI_NPK_BBNDR.prj"
    if problem == "missing":
        projection.unlink()
    else:
        projection.write_text(CRS.from_epsg(4326).to_wkt(), encoding="utf-8")
    with pytest.raises(loader.LoadError):
        loader.load_park_buffers(db, raw_dir)
    assert db.execute("SELECT count(*) FROM protected_area").fetchone()[0] == 0


def test_vworld_rerun_preserves_identity_and_does_not_delete_custom_rows(loader, db, monkeypatch):
    monkeypatch.setattr(loader, "_vworld_features", lambda layer, key, domain="localhost": [park_feature()])
    loader.load_vworld(db, "fixture-key", kinds={"NATIONAL_PARK"})
    assert db.execute("""SELECT k.data_source_code,d.name,d.provider,d.as_of FROM protected_kind k
                         JOIN data_source d ON d.code=k.data_source_code
                         WHERE k.code='NATIONAL_PARK'""").fetchone() == (
        "PROTECTED_VWORLD", "브이월드 보호지역", "국토교통부(브이월드 제공)",
        db.execute("SELECT (now() AT TIME ZONE 'Asia/Seoul')::date::text").fetchone()[0])
    first_id = db.execute("SELECT id FROM protected_area").fetchone()[0]
    db.execute("INSERT INTO protected_area (name, kind, geom, source) SELECT '직접 등록 공원', kind, geom, '관리자 직접 등록' FROM protected_area LIMIT 1")
    db.execute("UPDATE protected_kind SET color='#654321', is_public=false WHERE code='NATIONAL_PARK'")
    db.commit()
    monkeypatch.setattr(loader, "_vworld_features", lambda layer, key, domain="localhost": [park_feature(x=127.02)])
    loader.load_vworld(db, "fixture-key", kinds={"NATIONAL_PARK"})
    assert db.execute("SELECT id FROM protected_area WHERE ext_id='park-1'").fetchone()[0] == first_id
    assert db.execute("SELECT count(*) FROM protected_area").fetchone()[0] == 2
    assert db.execute("SELECT color, is_public FROM protected_kind WHERE code='NATIONAL_PARK'").fetchone() == ("#654321", False)
    assert db.execute("SELECT count(*) FROM protected_area WHERE ST_SRID(geom) <> 4326 OR NOT ST_IsValid(geom) OR ST_IsEmpty(geom)").fetchone()[0] == 0


def test_late_source_loading_repairs_only_empty_known_kind_links(loader, db, raw_dir, monkeypatch):
    with db.cursor() as cur:
        for kind in ("NATIONAL_PARK", "WETLAND", "PROVINCIAL_PARK", "NATIONAL_PARK_3KM"):
            loader._kind(cur, kind)
        loader._source(cur, "CUSTOM_SOURCE", "관리자 자료", "관리자", "시험 조건",
                       "2026-01-01", "시험", "https://example.org/")
    db.execute("UPDATE protected_kind SET data_source_code='CUSTOM_SOURCE' WHERE code='WETLAND'")
    db.commit()
    monkeypatch.setattr(loader, "_vworld_features", lambda layer, key, domain="localhost": [park_feature()])

    loader.load_vworld(db, "fixture-key", kinds={"NATIONAL_PARK"})
    assert dict(db.execute("SELECT code,data_source_code FROM protected_kind").fetchall()) == {
        "NATIONAL_PARK": "PROTECTED_VWORLD", "WETLAND": "CUSTOM_SOURCE",
        "PROVINCIAL_PARK": "PROTECTED_VWORLD", "NATIONAL_PARK_3KM": None,
    }
    loader.load_park_buffers(db, raw_dir)
    db.commit()
    loader.load_vworld(db, "fixture-key", kinds={"NATIONAL_PARK"})
    loader.load_park_buffers(db, raw_dir)
    assert dict(db.execute("SELECT code,data_source_code FROM protected_kind").fetchall()) == {
        "NATIONAL_PARK": "PROTECTED_VWORLD", "WETLAND": "CUSTOM_SOURCE",
        "PROVINCIAL_PARK": "PROTECTED_VWORLD", "NATIONAL_PARK_3KM": "NP_BUFFER",
    }


def test_followup_migration_repairs_only_known_null_links_after_v29(loader, db):
    with db.cursor() as cur:
        for kind in ("NATIONAL_PARK", "WETLAND", "NATIONAL_PARK_3KM"):
            loader._kind(cur, kind)
        for code in ("NP_BUFFER", "PROTECTED_VWORLD", "CUSTOM_SOURCE"):
            loader._source(cur, code, "시험 자료", "시험 기관", "시험 조건",
                           "2026-01-01", "시험", "https://example.org/")
    db.execute("UPDATE protected_kind SET data_source_code='CUSTOM_SOURCE' WHERE code='WETLAND'")
    migration = (Path(__file__).resolve().parents[2] / "backend/src/main/resources/db/migration"
                 / "V30__backfill_protected_kind_data_source.sql").read_text(encoding="utf-8")
    db.execute(migration)
    assert dict(db.execute("SELECT code,data_source_code FROM protected_kind").fetchall()) == {
        "NATIONAL_PARK": "PROTECTED_VWORLD", "WETLAND": "CUSTOM_SOURCE",
        "NATIONAL_PARK_3KM": "NP_BUFFER",
    }
    db.execute(migration)
    assert db.execute("SELECT data_source_code FROM protected_kind WHERE code='WETLAND'").fetchone() == (
        "CUSTOM_SOURCE",)


def test_vworld_rerun_updates_existing_source_metadata_without_duplicate_sources(loader, db, monkeypatch):
    with db.cursor() as cur:
        for index in range(8):
            loader._source(cur, f"OTHER_SOURCE_{index}", "다른 출처", "시험 기관", "시험 이용 조건",
                           "2026-10-22", "시험 용도", "https://example.org/")
        loader._source(cur, "PROTECTED_VWORLD", "브이월드 보호지역", "브이월드 · 각 공간정보 제공 기관",
                       "레이어별 원 제공기관 이용조건 확인", "2026-10-22", "보호지역 지도·공간 분석",
                       "https://www.vworld.kr/")
    db.commit()
    other_sources = db.execute("SELECT * FROM data_source WHERE code <> 'PROTECTED_VWORLD' ORDER BY code").fetchall()
    monkeypatch.setattr(loader, "_vworld_features", lambda layer, key, domain="localhost": [park_feature()])

    for _ in range(2):
        loader.load_vworld(db, "fixture-key", kinds={"NATIONAL_PARK"})
        db.commit()
        assert db.execute("SELECT provider, license FROM data_source WHERE code='PROTECTED_VWORLD'").fetchall() == [(
            "국토교통부(브이월드 제공)",
            "이용 제한 없음(습지보호지역 · 야생동식물보호 · 상수원보호 · 해양보호구역) · "
            "공공누리 1유형(국립 · 도립 · 군립자연공원 · 습지보호구역 · 산림보호 · 백두대간보호지역), 출처 표시",
        )]
        assert db.execute("SELECT count(*), count(DISTINCT code) FROM data_source").fetchone() == (9, 9)
        assert db.execute("SELECT * FROM data_source WHERE code <> 'PROTECTED_VWORLD' ORDER BY code").fetchall() == other_sources


def test_vworld_shared_notice_number_does_not_merge_distinct_features(loader, db, monkeypatch):
    features = [park_feature("park-1"), park_feature("park-2", x=128.0)]
    for feature in features:
        feature["properties"]["dnum"] = "공유 고시번호"
    monkeypatch.setattr(loader, "_vworld_features", lambda layer, key, domain="localhost": features)
    loader.load_vworld(db, "fixture-key", kinds={"NATIONAL_PARK"})
    identities = db.execute("SELECT ext_id, id FROM protected_area ORDER BY ext_id").fetchall()
    assert [row[0] for row in identities] == ["park-1", "park-2"]
    db.commit()
    features[0]["geometry"] = polygon(127.02)
    loader.load_vworld(db, "fixture-key", kinds={"NATIONAL_PARK"})
    assert db.execute("SELECT ext_id, id FROM protected_area ORDER BY ext_id").fetchall() == identities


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


def test_unmatched_species_can_be_deferred_without_inventing_identifiers(loader, db, raw_dir):
    import csv

    with (raw_dir / ENDANGERED_FILE).open("a", encoding="cp949", newline="") as stream:
        csv.writer(stream).writerow(["Unknown species", "미연결 시험종", "II", "", "", "", "조류"])
    report = raw_dir.parent / (raw_dir.name + "-unmatched.csv")
    loader.load_species(db, raw_dir, unmatched_report=report)
    assert db.execute("SELECT count(*) FROM species").fetchone()[0] == 3
    assert db.execute("SELECT count(*) FROM species WHERE endangered_grade IS NOT NULL").fetchone()[0] == 1
    with report.open(encoding="utf-8-sig", newline="") as stream:
        assert len(list(csv.DictReader(stream))) == 1
    write_species(raw_dir)
    loader.load_species(db, raw_dir, unmatched_report=report)
    with report.open(encoding="utf-8-sig", newline="") as stream:
        assert list(csv.DictReader(stream)) == []


def test_unmatched_report_cannot_overwrite_raw_input(loader, db, raw_dir):
    original = (raw_dir / ENDANGERED_FILE).read_bytes()
    with pytest.raises(loader.LoadError):
        loader.load_species(db, raw_dir, unmatched_report=raw_dir / ENDANGERED_FILE)
    assert (raw_dir / ENDANGERED_FILE).read_bytes() == original
    assert db.execute("SELECT count(*) FROM species").fetchone()[0] == 0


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


def test_main_vworld_rolls_back_previous_layer_and_preserves_existing_data(loader, cli_db, raw_dir, monkeypatch):
    monkeypatch.setattr(loader, "_vworld_features", lambda layer, key, domain="localhost": [park_feature()])
    loader.load_vworld(cli_db, "fixture-key", kinds={"NATIONAL_PARK"})
    cli_db.commit()
    query = "SELECT id, name, kind, ext_id, source, source_date, ST_AsEWKB(geom) FROM protected_area ORDER BY id"
    original = cli_db.execute(query).fetchall()
    original_sources = cli_db.execute("SELECT * FROM data_source ORDER BY code").fetchall()
    cli_db.commit()

    def features(layer, key, domain="localhost"):
        if layer == "LT_C_WGISNPGUG":
            return [park_feature(x=127.02)]
        raise loader.LoadError("두 번째 레이어 응답 실패")

    monkeypatch.setattr(loader, "_vworld_features", features)
    arguments = ["vworld:NATIONAL_PARK,PROVINCIAL_PARK", "--env-file", str(raw_dir / "missing.env")]
    assert loader.main(arguments) != 0
    assert cli_db.execute(query).fetchall() == original
    assert cli_db.execute("SELECT * FROM data_source ORDER BY code").fetchall() == original_sources
    assert cli_db.execute("SELECT code FROM protected_kind ORDER BY code").fetchall() == [("NATIONAL_PARK",)]


@pytest.mark.parametrize("failure", ["busy", "exception"])
def test_main_display_preparation_failure_rolls_back_loaded_data_and_previous_cache(
        loader, cli_db, raw_dir, monkeypatch, capsys, failure):
    monkeypatch.setattr(loader, "_vworld_features", lambda layer, key, domain="localhost": [park_feature()])
    options = ["--raw-dir", str(raw_dir), "--env-file", str(raw_dir / "missing.env")]
    assert loader.main(["vworld:NATIONAL_PARK", *options]) == 0
    snapshots = {table: cli_db.execute(f"SELECT to_jsonb(t) FROM {table} t ORDER BY 1").fetchall()
                 for table in ["protected_area", "protected_kind", "data_source",
                               "protected_area_display_cache", "protected_area_display_state"]}
    cli_db.execute("ALTER FUNCTION refresh_protected_area_display() RENAME TO refresh_display_actual")
    result = "RETURN FALSE;" if failure == "busy" else "RAISE EXCEPTION 'fixture display preparation failure';"
    cli_db.execute("""CREATE FUNCTION refresh_protected_area_display() RETURNS boolean
                      LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
                      BEGIN PERFORM refresh_display_actual(); """ + result + " END; $$")
    cli_db.commit()
    monkeypatch.setattr(loader, "_vworld_features", lambda layer, key, domain="localhost": [park_feature(x=127.02)])
    capsys.readouterr()
    assert loader.main(["regions", "vworld:NATIONAL_PARK,PROVINCIAL_PARK", "species", *options]) == 1
    for table, original in snapshots.items():
        assert cli_db.execute(f"SELECT to_jsonb(t) FROM {table} t ORDER BY 1").fetchall() == original
    assert cli_db.execute("SELECT count(*) FROM admin_region").fetchone()[0] == 0
    assert cli_db.execute("SELECT count(*) FROM species").fetchone()[0] == 0
    output = capsys.readouterr()
    assert "커밋했습니다" not in output.out
    assert "fixture display preparation failure" not in output.err


def test_main_vworld_prepares_current_generation_and_replaces_changed_cached_geometry(loader, cli_db, raw_dir, monkeypatch):
    monkeypatch.setattr(loader, "_vworld_features", lambda layer, key, domain="localhost": [park_feature()])
    options = ["--env-file", str(raw_dir / "missing.env")]
    assert loader.main(["vworld:NATIONAL_PARK", *options]) == 0
    original = cli_db.execute("SELECT id,ST_AsEWKB(geom) FROM protected_area_display_cache").fetchone()
    generation, built = cli_db.execute("SELECT generation,built_generation FROM protected_area_display_state").fetchone()
    assert generation == built
    cli_db.commit()
    monkeypatch.setattr(loader, "_vworld_features", lambda layer, key, domain="localhost": [park_feature(x=127.02)])
    assert loader.main(["vworld:NATIONAL_PARK", *options]) == 0
    changed = cli_db.execute("SELECT id,ST_AsEWKB(geom) FROM protected_area_display_cache").fetchone()
    assert changed[0] == original[0]
    assert changed[1] != original[1]
    new_generation, new_built = cli_db.execute("SELECT generation,built_generation FROM protected_area_display_state").fetchone()
    assert new_generation > generation
    assert new_generation == new_built


def test_main_all_loads_empty_schema_and_can_be_repeated(loader, cli_db, raw_dir, monkeypatch):
    monkeypatch.setenv("VWORLD_DOMAIN", "https://terre.example")

    def features(layer, key, domain="localhost"):
        assert domain == "https://terre.example"
        feature = park_feature(ext_id=layer)
        feature["properties"].update({"name": "시험습지", "mpa_nam": "시험해역",
                                      "sido_name": "시험광역시", "sigg_name": "시험구",
                                      "uname": "시험보호지역"})
        return [feature]

    monkeypatch.setattr(loader, "_vworld_features", features)
    cli_db.execute("CREATE TABLE preparation_calls (regions integer, species integer, protected integer)")
    cli_db.execute("ALTER FUNCTION refresh_protected_area_display() RENAME TO refresh_display_actual")
    cli_db.execute("""CREATE FUNCTION refresh_protected_area_display() RETURNS boolean
                      LANGUAGE plpgsql SET search_path FROM CURRENT AS $$
                      BEGIN
                        INSERT INTO preparation_calls
                        SELECT (SELECT count(*) FROM admin_region), (SELECT count(*) FROM species),
                               (SELECT count(*) FROM protected_area);
                        RETURN refresh_display_actual();
                      END; $$""")
    cli_db.commit()
    arguments = ["all", "--raw-dir", str(raw_dir), "--env-file", str(raw_dir / "missing.env")]
    assert loader.main(arguments) == 0
    tables = ["admin_region", "coastline", "protected_kind", "protected_area", "species", "data_source"]
    first_counts = {table: cli_db.execute(f"SELECT count(*) FROM {table}").fetchone()[0] for table in tables}
    first_ids = cli_db.execute("SELECT kind, ext_id, id FROM protected_area ORDER BY kind, ext_id").fetchall()
    assert all(count > 0 for count in first_counts.values())
    assert first_counts["admin_region"] == 4
    assert first_counts["species"] == 3
    assert cli_db.execute("SELECT count(*) FROM active_protected_area").fetchone()[0] == first_counts["protected_area"]
    assert cli_db.execute("SELECT regions,species,protected FROM preparation_calls").fetchall() == [
        (first_counts["admin_region"], first_counts["species"], first_counts["protected_area"])]
    assert cli_db.execute("SELECT generation=built_generation FROM protected_area_display_state").fetchone() == (True,)
    assert cli_db.execute("SELECT count(*) FROM protected_area_display_cache").fetchone()[0] > 0
    cli_db.commit()
    assert loader.main(arguments) == 0
    assert {table: cli_db.execute(f"SELECT count(*) FROM {table}").fetchone()[0] for table in tables} == first_counts
    assert cli_db.execute("SELECT kind, ext_id, id FROM protected_area ORDER BY kind, ext_id").fetchall() == first_ids
    assert cli_db.execute("SELECT count(*) FROM preparation_calls").fetchone()[0] == 2
    assert cli_db.execute("SELECT generation=built_generation FROM protected_area_display_state").fetchone() == (True,)
