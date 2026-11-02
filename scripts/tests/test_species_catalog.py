"""합성 국가생물종목록으로 원본 전체 열과 보완 적재의 보존 경계를 검증한다."""
from datetime import datetime
import hashlib
import json
import os
from pathlib import Path
import sys
import threading
import time

import openpyxl
import psycopg
import pytest

from conftest import SPECIES_FILE, write_species


def catalog(loader):
    return sys.modules["species_catalog"]


def edit_workbook(raw_dir, change):
    path = raw_dir / SPECIES_FILE
    workbook = openpyxl.load_workbook(path)
    change(workbook.active)
    workbook.save(path)
    workbook.close()
    return path


def test_all_original_columns_nulls_types_spaces_and_cell_metadata_are_preserved(loader, raw_dir):
    def change(ws):
        ws.cell(2, 31, "명명자"); ws.cell(3, 31, "  Original author  ")
        ws.cell(2, 32, "명명년도"); ws.cell(3, 32, 1900)
        ws.cell(2, 33, "종 세부정보 URL"); ws.cell(3, 33, "상세 페이지")
        ws.cell(3, 33).hyperlink = "https://species.example.test/detail/1"
        ws.cell(2, 34, "추가 분류값"); ws.cell(3, 34, False)
        ws.cell(2, 35, "날짜"); ws.cell(3, 35, datetime(2026, 10, 21))
        ws.cell(2, 36, "수식"); ws.cell(3, 36, "=1+2")
        ws.cell(2, 37, "빈 문자열"); ws.cell(3, 37, "")
        ws.cell(2, 38, "끝 빈 열")
        ws.cell(3, 32).number_format = "0000"
    path = edit_workbook(raw_dir, change)
    columns, rows = catalog(loader).read_catalog(path)
    original = rows["100000000001"][4]
    assert len(columns) == len(original["values"]) == len(original["fieldKeys"]) == 38
    assert original["values"][30:] == ["  Original author  ", 1900, "상세 페이지", False, "2026-10-21T00:00:00", "=1+2", "", None]
    assert original["values"][1] is None
    assert original["cellTypes"]["35"] == "f"
    assert original["cellTypes"]["34"] == "d"
    assert original["numberFormats"]["31"] == "0000"
    assert original["hyperlinks"]["32"]["target"] == "https://species.example.test/detail/1"
    assert original["fileName"] == SPECIES_FILE and original["sheetName"] == "62,604종" and original["sourceRow"] == 3
    assert original["fileSha256"] == hashlib.sha256(path.read_bytes()).hexdigest()
    assert original["keyVersion"] == 2
    assert original["displayAllowedKeys"] == [column["key"] for column in columns if column["allowed"]]
    assert columns[30]["allowed"] and columns[31]["allowed"] and columns[32]["allowed"]
    assert not columns[35]["allowed"]
    assert rows["100000000003"][4]["values"][29] is None
    assert rows["100000000003"][1] == "Fungus gamma"
    assert catalog(loader).read_catalog(path) == (columns, rows)


def test_duplicate_and_blank_headers_have_distinct_stable_keys_without_rewriting_headers(loader, raw_dir):
    def change(ws):
        ws.cell(2, 31, "명명자"); ws.cell(2, 32, "명명자")
        ws.cell(3, 34, "unlabelled")
    path = edit_workbook(raw_dir, change)
    columns, rows = catalog(loader).read_catalog(path)
    assert columns[30]["key"] != columns[31]["key"]
    assert len({c["key"] for c in columns}) == len(columns)
    assert rows["100000000001"][4]["headers"][1][30:] == ["명명자", "명명자", None, None]
    assert columns[30]["label"] != columns[31]["label"]
    assert not columns[32]["allowed"] and not columns[33]["allowed"]
    assert catalog(loader).read_catalog(path)[0] == columns


def test_merged_taxonomic_headers_keep_originals_and_only_label_inherits_rank(loader, raw_dir):
    def change(ws):
        ws.cell(1, 4, "Phylum"); ws.cell(2, 4, "Name"); ws.cell(2, 5, "국명")
        ws.merge_cells("D1:E1")
        ws.cell(1, 6, "관측"); ws.cell(2, 6, "Name"); ws.cell(2, 7, "year")
    path = edit_workbook(raw_dir, change)
    columns, rows = catalog(loader).read_catalog(path)
    assert columns[3]["label"] == "문 · 학명" and columns[4]["label"] == "문 · 국명"
    assert columns[3]["allowed"] and columns[4]["allowed"]
    assert rows["100000000001"][4]["headers"][0][3:5] == ["Phylum", None]
    assert not columns[5]["allowed"]
    assert not columns[6]["allowed"]
    # 병합된 민감 상단 제목도 이어받아 안전해 보이는 하위 제목으로 우회하지 못한다.
    assert not catalog(loader).safe_header(["관측", "year"])


@pytest.mark.parametrize("top,child", [("관측", "year"), ("관측 위치", "국명"), ("location", "name"), ("coordinate", "author")])
def test_merged_sensitive_parent_context_blocks_safe_child_headers(loader, raw_dir, top, child):
    def change(ws):
        ws.cell(1, 31, top); ws.cell(2, 31, "설명"); ws.cell(2, 32, child)
        ws.merge_cells("AE1:AF1")
        ws.cell(3, 31, "private detail"); ws.cell(3, 32, "private value")
        ws.cell(1, 33, "명명자"); ws.cell(3, 33, "Public author")
    path = edit_workbook(raw_dir, change)
    columns, rows = catalog(loader).read_catalog(path)
    assert not columns[30]["allowed"] and not columns[31]["allowed"]
    assert columns[32]["allowed"]
    assert rows["100000000001"][4]["headers"][0][30:33] == [top, None, "명명자"]
    assert rows["100000000001"][4]["values"][30:33] == ["private detail", "private value", "Public author"]


@pytest.mark.parametrize("title", ["위도", "경도", "관측 위치", "관측개수", "주소", "latitude", "distance", "unknown"])
def test_unapproved_headers_are_stored_but_never_selectable(loader, title):
    assert not catalog(loader).safe_header([None, title])


def test_formulas_in_safe_columns_are_preserved_but_not_displayable(loader, raw_dir):
    path = edit_workbook(raw_dir, lambda ws: (ws.cell(2, 31, "명명자"), ws.cell(3, 31, '=HYPERLINK("https://example.test","name")')))
    columns, rows = catalog(loader).read_catalog(path)
    assert rows["100000000001"][4]["values"][30].startswith("=HYPERLINK")
    assert not columns[30]["allowed"]


def test_duplicate_ktsn_with_different_extra_column_is_rejected(loader, raw_dir):
    write_species(raw_dir, rows=[("00001", "조류", "Testus alpha", "첫새"), ("00001", "조류", "Testus alpha", "첫새")])
    edit_workbook(raw_dir, lambda ws: (ws.cell(2, 31, "명명자"), ws.cell(3, 31, "A"), ws.cell(4, 31, "B")))
    with pytest.raises(loader.LoadError):
        loader._species_catalog(raw_dir)


def test_exact_duplicate_ktsn_rows_preserve_first_original_row(loader, raw_dir):
    write_species(raw_dir, rows=[("00001", "조류", "Testus alpha", "첫새"), ("00001", "조류", "Testus alpha", "첫새")])
    _, rows = loader._species_catalog(raw_dir)
    assert len(rows) == 1 and rows["00001"][4]["sourceRow"] == 3


def partial_catalog(directory, identifier, *, parent=None, value=None, author=None):
    directory.mkdir()
    write_species(directory, rows=[(identifier, "조류", "Testus alpha", "가상종")])

    def change(ws):
        if parent is not None:
            ws.cell(1, 4, parent); ws.cell(2, 4, "설명"); ws.cell(2, 5, "Name")
            ws.merge_cells("D1:E1"); ws.cell(3, 5, value)
        if author is not None:
            ws.cell(2, 31, "명명자"); ws.cell(3, 31, author)

    return edit_workbook(directory, change)


def test_field_keys_include_inherited_parent_without_modifying_original_headers(loader, tmp_path):
    first = partial_catalog(tmp_path / "private", "100000000001", parent="관측", value="private-original")
    second = partial_catalog(tmp_path / "public", "100000000002", parent="Genus", value="Publicus")
    old_columns, old_rows = catalog(loader).read_catalog(first)
    new_columns, new_rows = catalog(loader).read_catalog(second)
    old, new = old_columns[4], new_columns[4]
    assert old["headers"] == new["headers"] == [None, "Name"]
    assert old["key"] != new["key"]
    assert not old["allowed"] and new["allowed"]
    previous = old_rows["100000000001"][4]
    current = new_rows["100000000002"][4]
    assert previous["headers"][0][3:5] == ["관측", None]
    assert current["headers"][0][3:5] == ["Genus", None]
    assert previous["values"][4] == "private-original" and current["values"][4] == "Publicus"
    assert old["key"] not in previous["displayAllowedKeys"]
    assert new["key"] in current["displayAllowedKeys"]


@pytest.mark.parametrize("unsafe_value,cell_type", [("=1+2", "f"), ("#DIV/0!", "e")])
def test_final_file_permission_mask_blocks_earlier_rows_when_later_row_has_formula_or_error(loader, raw_dir, unsafe_value, cell_type):
    def change(ws):
        ws.cell(2, 31, "명명자"); ws.cell(3, 31, "Scalar author"); ws.cell(4, 31, unsafe_value)
    path = edit_workbook(raw_dir, change)
    columns, rows = catalog(loader).read_catalog(path)
    key = columns[30]["key"]
    assert not columns[30]["allowed"]
    assert rows["100000000001"][4]["values"][30] == "Scalar author"
    assert rows["100000000002"][4]["values"][30] == unsafe_value
    assert rows["100000000002"][4]["cellTypes"]["30"] == cell_type
    for row in rows.values():
        assert row[4]["keyVersion"] == 2
        assert key not in row[4]["displayAllowedKeys"]
        assert row[4]["displayAllowedKeys"] == [c["key"] for c in columns if c["allowed"]]


def snapshots(db):
    return {table: db.execute(f"SELECT to_jsonb(t) FROM {table} t ORDER BY 1").fetchall()
            for table in ("species", "species_source_column", "species_observation", "species_candidate", "data_source")}


def test_initial_import_stores_all_columns_and_reimport_updates_originals(loader, db, raw_dir):
    edit_workbook(raw_dir, lambda ws: (ws.cell(2, 31, "명명자"), ws.cell(3, 31, "Author A")))
    loader.load_species(db, raw_dir)
    assert db.execute("SELECT source_fields->'values'->>30 FROM species WHERE ktsn='100000000001'").fetchone()[0] == "Author A"
    assert db.execute("SELECT count(*) FROM species_source_column WHERE active").fetchone()[0] == 31
    edit_workbook(raw_dir, lambda ws: ws.cell(3, 31, "Author B"))
    loader.load_species(db, raw_dir)
    assert db.execute("SELECT source_fields->'values'->>30 FROM species WHERE ktsn='100000000001'").fetchone()[0] == "Author B"
    assert db.execute("SELECT count(*) FROM species").fetchone()[0] == 3


def test_source_only_import_preserves_every_existing_column_and_observation_fk(loader, db, raw_dir):
    loader.load_regions(db, raw_dir)
    loader.load_species(db, raw_dir)
    db.execute("""UPDATE species SET endangered_grade='II',red_list='CR',iucn='NT',endemic=false,
                  photo_url='https://images.example.test/1.jpg',photo_credit='Artist · CC BY 4.0',
                  photo_page='https://example.test/1',source='기존 출처' WHERE ktsn='100000000001'""")
    db.execute("INSERT INTO organization(id,name) VALUES (101,'가상 기업')")
    db.execute("INSERT INTO member(id,email,password_hash,name,role,status) VALUES (101,'fixture@example.test','unused','가상 담당자','ADMIN','ACTIVE')")
    db.execute("INSERT INTO customer_project(id,org_id,region_code,start_month,created_by) VALUES (101,101,'2900010100','2026-01',101)")
    db.execute("""INSERT INTO species_observation(project_id,upload_no,row_no,species_name,ktsn,grade,observed_on,observed_precision)
                  VALUES (101,1,1,'첫새','100000000001','I','2026-01-01','YEAR')""")
    db.execute("INSERT INTO species_candidate(region_code,ktsn,species_name,source_kind,source_label,status) VALUES ('2900010100','100000000001','첫새','MANUAL','가상 근거','KEEP')")
    before = db.execute("SELECT to_jsonb(s)-'source_fields' FROM species s ORDER BY ktsn").fetchall()
    related = snapshots(db)
    db.commit()
    edit_workbook(raw_dir, lambda ws: (ws.cell(3, 30, "변경된 원본 이름"), ws.cell(2, 31, "명명자"), ws.cell(3, 31, "Author B")))
    (raw_dir / "endangered_species_20241231.csv").unlink()
    loader.load_species_source(db, raw_dir)
    assert db.execute("SELECT to_jsonb(s)-'source_fields' FROM species s ORDER BY ktsn").fetchall() == before
    for table in ("species_observation", "species_candidate", "data_source"):
        assert snapshots(db)[table] == related[table]
    assert db.execute("SELECT source_fields->'values'->>29 FROM species WHERE ktsn='100000000001'").fetchone()[0] == "변경된 원본 이름"
    applied = snapshots(db)
    db.commit()
    loader.load_species_source(db, raw_dir)
    assert snapshots(db) == applied


def test_source_only_import_rejects_unknown_ktsn_and_changes_no_existing_rows(loader, db, raw_dir):
    loader.load_species(db, raw_dir)
    baseline = snapshots(db)
    db.commit()
    edit_workbook(raw_dir, lambda ws: ws.cell(4, 1, "unknown-ktsn"))
    with pytest.raises(loader.LoadError, match="DB에 없는 KTSN"):
        loader.load_species_source(db, raw_dir)
    db.rollback()
    assert snapshots(db) == baseline


def test_partial_backfills_do_not_relabel_old_private_source_as_new_public_context(loader, db, raw_dir, tmp_path):
    loader.load_species(db, raw_dir)
    baseline = db.execute("SELECT to_jsonb(s)-'source_fields' FROM species s ORDER BY ktsn").fetchall()
    first, second = tmp_path / "private", tmp_path / "public"
    partial_catalog(first, "100000000001", parent="관측", value="private-original")
    partial_catalog(second, "100000000002", parent="Genus", value="Publicus")
    loader.load_species_source(db, first)
    previous = db.execute("SELECT source_fields FROM species WHERE ktsn='100000000001'").fetchone()[0]
    old_key = previous["fieldKeys"][4]
    assert old_key not in previous["displayAllowedKeys"]
    loader.load_species_source(db, second)
    unchanged = db.execute("SELECT source_fields FROM species WHERE ktsn='100000000001'").fetchone()[0]
    current = db.execute("SELECT source_fields FROM species WHERE ktsn='100000000002'").fetchone()[0]
    new_key = current["fieldKeys"][4]
    assert unchanged == previous
    assert old_key != new_key
    assert unchanged["headers"][0][3:5] == ["관측", None]
    assert unchanged["values"][4] == "private-original"
    assert new_key in current["displayAllowedKeys"]
    assert db.execute("SELECT active,display_allowed FROM species_source_column WHERE field_key=%s", (new_key,)).fetchone() == (True, True)
    assert db.execute("SELECT active FROM species_source_column WHERE field_key=%s", (old_key,)).fetchone() == (False,)
    assert db.execute("SELECT to_jsonb(s)-'source_fields' FROM species s ORDER BY ktsn").fetchall() == baseline


@pytest.mark.parametrize("unsafe_value,cell_type", [("=1+2", "f"), ("#DIV/0!", "e")])
def test_partial_backfill_cannot_retroactively_allow_old_formula_or_error_source(loader, db, raw_dir, tmp_path, unsafe_value, cell_type):
    loader.load_species(db, raw_dir)
    first, second = tmp_path / "unsafe", tmp_path / "scalar"
    partial_catalog(first, "100000000001", author=unsafe_value)
    partial_catalog(second, "100000000002", author="Safe author")
    loader.load_species_source(db, first)
    previous = db.execute("SELECT source_fields FROM species WHERE ktsn='100000000001'").fetchone()[0]
    key = previous["fieldKeys"][30]
    assert key not in previous["displayAllowedKeys"]
    loader.load_species_source(db, second)
    unchanged = db.execute("SELECT source_fields FROM species WHERE ktsn='100000000001'").fetchone()[0]
    current = db.execute("SELECT source_fields FROM species WHERE ktsn='100000000002'").fetchone()[0]
    assert unchanged == previous
    assert unchanged["values"][30] == unsafe_value and unchanged["cellTypes"]["30"] == cell_type
    assert key == current["fieldKeys"][30] and key in current["displayAllowedKeys"]
    assert db.execute("SELECT active,display_allowed FROM species_source_column WHERE field_key=%s", (key,)).fetchone() == (True, True)


def test_mid_update_failure_rolls_back_columns_originals_and_earlier_steps(loader, cli_db, raw_dir, capsys):
    loader.load_species(cli_db, raw_dir)
    baseline = snapshots(cli_db)
    cli_db.execute("""CREATE FUNCTION reject_source_fixture() RETURNS trigger LANGUAGE plpgsql AS $$
                  BEGIN IF NEW.ktsn='100000000002' THEN RAISE EXCEPTION 'private-original-fixture'; END IF; RETURN NEW; END; $$""")
    cli_db.execute("CREATE TRIGGER reject_source_fixture BEFORE UPDATE ON species FOR EACH ROW EXECUTE FUNCTION reject_source_fixture()")
    cli_db.commit()
    edit_workbook(raw_dir, lambda ws: (ws.cell(2, 31, "명명자"), ws.cell(3, 31, "New author")))
    result = loader.main(["regions", "species-source", "--raw-dir", str(raw_dir), "--env-file", str(raw_dir / "missing.env")])
    assert result == 1
    assert snapshots(cli_db) == baseline
    assert cli_db.execute("SELECT count(*) FROM admin_region").fetchone()[0] == 0
    output = capsys.readouterr()
    assert "private-original-fixture" not in output.out + output.err
    assert "New author" not in output.out + output.err


def test_migration_preserves_existing_species_and_leaves_new_originals_unfilled(loader, db, raw_dir):
    loader.load_species(db, raw_dir)
    db.execute("UPDATE species SET photo_url='https://images.example.test/a',photo_credit='Author · CC BY 4.0',photo_page='https://example.test/a'")
    before = db.execute("SELECT to_jsonb(s)-'source_fields' FROM species s ORDER BY ktsn").fetchall()
    db.execute("ALTER TABLE species DROP COLUMN source_fields")
    db.execute("DROP TABLE species_source_column")
    migration = Path(__file__).resolve().parents[2] / "backend/src/main/resources/db/migration/V20__preserve_species_source_fields.sql"
    db.execute(migration.read_text(encoding='utf-8'))
    assert db.execute("SELECT to_jsonb(s)-'source_fields' FROM species s ORDER BY ktsn").fetchall() == before
    assert db.execute("SELECT count(*) FROM species WHERE source_fields IS NULL").fetchone()[0] == 3
    assert db.execute("SELECT count(*) FROM species_source_column").fetchone()[0] == 0


def test_first_import_and_source_backfill_serialize_whole_column_catalog(loader, db, raw_dir, tmp_path, monkeypatch):
    loader.load_species(db, raw_dir)
    db.execute("DELETE FROM species_source_column")
    schema = db.execute("SELECT current_schema()").fetchone()[0]
    db.commit()
    edit_workbook(raw_dir, lambda ws: (ws.cell(2, 31, "명명자"), ws.cell(3, 31, "A")))
    second = tmp_path / "second"
    second.mkdir()
    write_species(second)
    edit_workbook(second, lambda ws: (ws.cell(2, 31, "명명년도"), ws.cell(3, 31, 1900)))
    entered, release = threading.Event(), threading.Event()
    errors = []
    original_upsert = loader.upsert_source_columns

    def delayed_upsert(cur, columns):
        if threading.current_thread().name == "catalog-first":
            entered.set()
            assert release.wait(10)
        return original_upsert(cur, columns)

    monkeypatch.setattr(loader, "upsert_source_columns", delayed_upsert)

    def worker(first):
        try:
            application_name = "catalog-first" if first else "catalog-waiter-" + schema
            with psycopg.connect(os.environ["DATA_LOAD_TEST_DSN"],
                                 options=f"-csearch_path={schema},public -capplication_name={application_name}") as connection:
                (loader.load_species if first else loader.load_species_source)(connection, raw_dir if first else second)
        except Exception as exc:
            errors.append(type(exc).__name__)

    first = threading.Thread(target=worker, args=(True,), name="catalog-first")
    last = threading.Thread(target=worker, args=(False,), name="catalog-second")
    first.start()
    try:
        assert entered.wait(10)
        last.start()
        deadline = time.monotonic() + 5
        waiting = False
        while time.monotonic() < deadline:
            waiting = db.execute("SELECT EXISTS(SELECT 1 FROM pg_stat_activity WHERE application_name=%s AND wait_event_type='Lock')",
                                 ("catalog-waiter-" + schema,)).fetchone()[0]
            db.commit()
            if waiting:
                break
            time.sleep(0.02)
        assert waiting, "두 적재 경로는 동일한 DB 잠금에서 열 목록 전체 적용을 직렬화해야 합니다"
    finally:
        release.set()
        first.join(10)
        if last.ident is not None:
            last.join(10)
    assert not first.is_alive() and not last.is_alive() and not errors
    expected_columns, _ = loader._species_catalog(second)
    active = {r[0] for r in db.execute("SELECT field_key FROM species_source_column WHERE active")}
    assert active == {c["key"] for c in expected_columns}
    assert db.execute("SELECT source_fields->'values'->>30 FROM species WHERE ktsn='100000000001'").fetchone()[0] == "1900"
