import csv
from contextlib import nullcontext
import importlib.util
from pathlib import Path
import sys

import psycopg
import pytest


@pytest.fixture
def handoff(loader, monkeypatch):
    monkeypatch.setitem(sys.modules, "load_data", loader)
    path = Path(__file__).resolve().parents[1] / "export_public_handoff.py"
    spec = importlib.util.spec_from_file_location("public_handoff", path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


class EmptySource:
    def __init__(self, handoff):
        self.handoff = handoff
        self.queries = []

    def transaction(self):
        return nullcontext()

    def cursor(self):
        return nullcontext(self)

    def execute(self, query, params=()):
        self.queries.append(query)

    def fetchone(self):
        return (0,)

    def copy(self, query, params=()):
        self.queries.append(query)
        columns = query.split("SELECT ", 1)[1].split(" FROM ", 1)[0]
        return nullcontext([(columns + "\n").encode()])


def test_export_is_fixed_read_only_and_integrity_check_rejects_changed_file(handoff, tmp_path):
    source = EmptySource(handoff)
    output = tmp_path / "handoff"
    manifest = handoff.export_public(source, output)
    assert handoff.verify_bundle(output) == manifest
    assert "READ ONLY" in source.queries[0]
    assert set(manifest["tables"]) == {"species", "coastline", "species_candidate", "region_elevation", "data_source"}
    assert all(not any(word in query for word in ("INSERT", "UPDATE", "DELETE")) for query in source.queries)
    sql = (output / "apply.sql").read_text(encoding="utf-8")
    assert sql.count("\\copy ") == 5
    assert "WITH NO DATA" in sql and "LIKE species INCLUDING" not in sql
    assert "DELETE FROM" not in sql and "UPDATE " not in sql and "TRUNCATE" not in sql
    assert sql.index("BEGIN;") < sql.index("\\copy ") < sql.index("INSERT INTO species") < sql.index("COMMIT;")
    assert all(column not in manifest["tables"]["species_candidate"]["columns"]
               for column in ("id", "status", "project_id", "reviewed_by", "reviewed_at", "created_by", "file_path"))
    with pytest.raises(handoff.LoadError):
        handoff.export_public(source, output)
    with (output / "species-public.csv").open("a", encoding="utf-8") as stream:
        stream.write("changed\n")
    with pytest.raises(handoff.LoadError):
        handoff.verify_bundle(output)


def test_checksum_file_cannot_redirect_verification_outside_bundle(handoff, tmp_path):
    output = tmp_path / "handoff"
    handoff.export_public(EmptySource(handoff), output)
    (output / "SHA256SUMS").write_text("0" * 64 + "  ../outside.csv\n", encoding="utf-8")
    with pytest.raises(handoff.LoadError):
        handoff.verify_bundle(output)


def test_bundle_control_files_use_unix_newlines_for_linux_tools(handoff, tmp_path):
    output = tmp_path / "handoff"
    handoff.export_public(EmptySource(handoff), output)
    for filename in ("apply.sql", "manifest.json", "README.txt", "SHA256SUMS"):
        content = (output / filename).read_bytes()
        assert content.endswith(b"\n")
        assert b"\r\n" not in content
    assert handoff.verify_bundle(output)["format"] == "terre-public-handoff/1"


def apply_fixture_bundle(db, output):
    """psql의 파일별 COPY와 같은 순서로 실제 PostgreSQL 트랜잭션을 실행한다."""
    pending = []
    db.autocommit = True
    try:
        for line in (output / "apply.sql").read_text(encoding="utf-8").splitlines():
            if line.startswith("\\set "):
                continue
            if line.startswith("\\copy "):
                db.execute("\n".join(pending))
                pending.clear()
                query, filename = line[len("\\copy "):].split(" FROM '", 1)
                filename, options = filename.split("' WITH ", 1)
                with db.cursor().copy("COPY " + query + " FROM STDIN WITH " + options) as copy:
                    with (output / filename).open("rb") as stream:
                        while block := stream.read(64 * 1024):
                            copy.write(block)
            else:
                pending.append(line)
        db.execute("\n".join(pending))
    except Exception:
        db.execute("ROLLBACK")
        raise
    finally:
        db.autocommit = False


def seed_public(db, handoff):
    for index, code in enumerate(("2900010100", "2900010200"), 1):
        db.execute("""INSERT INTO admin_region (code,name,full_name,level,geom,source)
            VALUES (%s,%s,%s,'EMD',ST_Multi(ST_MakeEnvelope(127,35,128,36,4326)),'preserved map')""",
                   (code, "시험동" + str(index), "시험구 시험동" + str(index)))
        db.execute("""INSERT INTO species (ktsn,korean_name,scientific_name,endangered_grade,source,
            photo_url,photo_credit,photo_page) VALUES (%s,%s,%s,'I',%s,%s,%s,%s)""",
                   (str(index), "시험종" + str(index), "Testus " + str(index),
                    handoff.SRC_SPECIES + " · " + handoff.SRC_ENDANGERED, "https://images.example.test/photo.jpg",
                    "시험 작가 · CC BY 4.0 · 위키미디어 공용", "https://example.test/photo"))
        db.execute("INSERT INTO coastline (geom,source) VALUES (ST_GeomFromText(%s,5179),%s)",
                   (f"MULTILINESTRING(({index} 1,{index} 2))", handoff.SRC_COAST))
        db.execute("""INSERT INTO region_elevation (region_code,min_m,max_m,mean_m,cells,source)
            VALUES (%s,1,3,2,4,'GLO-30 synthetic')""", (code,))
        quote = "GBIF.org 관측 2건 · 수집 2026-01-01 · 입력 SHA256 " + "a" * 64 + "\n\\.\nSELECT '원문';"
        db.execute("""INSERT INTO species_candidate (region_code,ktsn,species_name,grade,source_kind,
            source_label,source_ref,quote,mention_count,observed_year,license,extractor,status,status_comment)
            VALUES (%s,%s,%s,'I','PUBLIC_RECORD','GBIF 공개 관측 자료','https://doi.org/10.15468/dl.synthetic',
                %s,2,2025,'CC BY','public-record:gbif/2','KEEP','로컬 검토값은 신규 행에 옮기지 않음')""",
                   (code, str(index), "시험종" + str(index), quote))
    for code in handoff.SOURCE_CODES:
        db.execute("""INSERT INTO data_source (code,name,provider,license,as_of,used_for,sort)
            VALUES (%s,'synthetic','public provider','CC BY','fixture-v1','synthetic',0)""", (code,))
    db.execute("INSERT INTO data_source (code,name,provider,license,used_for,sort) "
               "VALUES ('ADMIN_BOUNDARY','preserved','preserved','preserved','preserved',3)")
    org = db.execute("INSERT INTO organization (name) VALUES ('preserved org') RETURNING id").fetchone()[0]
    member = db.execute("""INSERT INTO member (org_id,email,password_hash,name,status)
        VALUES (%s,'public-test@example.test','synthetic','preserved member','ACTIVE') RETURNING id""", (org,)).fetchone()[0]
    db.execute("""INSERT INTO site (org_id,name,geom,region_code) VALUES (%s,'preserved site',
        ST_SetSRID(ST_MakePoint(127.1,35.1),4326),'2900010100')""", (org,))
    project = db.execute("""INSERT INTO customer_project (org_id,region_code,start_month,created_by)
        VALUES (%s,'2900010100','2026-01',%s) RETURNING id""", (org, member)).fetchone()[0]
    db.execute("""INSERT INTO species_observation (project_id,upload_no,row_no,species_name,ktsn,observed_on,observed_precision)
        VALUES (%s,1,1,'preserved observation','1','2025-01-01','DAY')""", (project,))
    db.execute("""INSERT INTO protected_kind (code,name,is_public,color)
        VALUES ('PRIVATE_TEST','preserved private',false,'#123456')""")
    db.execute("""INSERT INTO protected_area (name,kind,geom,source) VALUES ('preserved area','PRIVATE_TEST',
        ST_Multi(ST_MakeEnvelope(127,35,128,36,4326)),'preserved')""")
    candidate = db.execute("SELECT id FROM species_candidate WHERE ktsn='1'").fetchone()[0]
    db.execute("""INSERT INTO candidate_review_log (candidate_id,from_status,to_status,reviewed_by)
        VALUES (%s,'UNREVIEWED','KEEP',%s)""", (candidate, member))
    db.commit()


def snapshot(db, tables):
    return {table: db.execute(f"SELECT to_jsonb(t)::text FROM {table} t ORDER BY to_jsonb(t)::text").fetchall()
            for table in tables}


def prepare_target(db):
    db.execute("DELETE FROM species_candidate WHERE ktsn='2'")
    db.execute("DELETE FROM species WHERE ktsn='2'")
    db.execute("DELETE FROM coastline WHERE id=(SELECT max(id) FROM coastline)")
    db.execute("DELETE FROM region_elevation WHERE region_code='2900010200'")
    db.execute("UPDATE species SET korean_name='서버 수정 보존' WHERE ktsn='1'")
    db.execute("UPDATE species_candidate SET status_comment='서버 검토 보존' WHERE ktsn='1'")
    db.execute("UPDATE region_elevation SET mean_m=3 WHERE region_code='2900010100'")
    db.execute("UPDATE data_source SET as_of='server version' WHERE code='ENDANGERED'")
    db.commit()


def test_roundtrip_preserves_existing_public_business_review_and_reapplication(handoff, db, tmp_path):
    seed_public(db, handoff)
    output = tmp_path / "handoff"
    manifest = handoff.export_public(db, output)
    assert all(manifest["tables"][table]["rows"] == 2 for table in
               ("species", "coastline", "species_candidate", "region_elevation"))
    assert "SELECT '원문'" not in (output / "apply.sql").read_text(encoding="utf-8")
    prepare_target(db)
    kept = ("admin_region", "protected_kind", "protected_area", "organization", "member", "site",
            "customer_project", "species_observation", "candidate_review_log", "data_source")
    before = snapshot(db, kept)
    existing = db.execute("SELECT id,status,status_comment FROM species_candidate WHERE ktsn='1'").fetchone()
    db.commit()
    apply_fixture_bundle(db, output)
    assert snapshot(db, kept) == before
    assert db.execute("SELECT korean_name FROM species WHERE ktsn='1'").fetchone()[0] == "서버 수정 보존"
    assert db.execute("SELECT id,status,status_comment FROM species_candidate WHERE ktsn='1'").fetchone() == existing
    assert db.execute("SELECT status,status_comment,project_id,reviewed_by FROM species_candidate WHERE ktsn='2'").fetchone() == (
        "UNREVIEWED", None, None, None)
    assert "\n\\.\nSELECT '원문';" in db.execute("SELECT quote FROM species_candidate WHERE ktsn='2'").fetchone()[0]
    assert db.execute("SELECT photo_credit FROM species WHERE ktsn='2'").fetchone()[0].startswith("시험 작가")
    assert db.execute("SELECT mean_m FROM region_elevation WHERE region_code='2900010100'").fetchone()[0] == 3
    after = snapshot(db, tuple(handoff.TABLES))
    db.commit()
    apply_fixture_bundle(db, output)
    assert snapshot(db, tuple(handoff.TABLES)) == after


@pytest.mark.parametrize("invalid", ["fk", "geometry", "elevation", "duplicate", "late_failure"])
def test_bad_bundle_rolls_back_and_preserves_existing_rows(handoff, db, tmp_path, invalid):
    seed_public(db, handoff)
    output = tmp_path / "handoff"
    handoff.export_public(db, output)
    prepare_target(db)
    tables = tuple(handoff.TABLES) + ("admin_region", "protected_kind", "protected_area", "member", "site", "candidate_review_log")
    before = snapshot(db, tables)
    db.commit()
    if invalid == "late_failure":
        db.execute("""CREATE FUNCTION reject_handoff_candidate() RETURNS trigger LANGUAGE plpgsql AS $$
            BEGIN RAISE EXCEPTION 'synthetic late failure'; END $$;
            CREATE TRIGGER reject_handoff_candidate BEFORE INSERT ON species_candidate
            FOR EACH ROW WHEN (NEW.ktsn='2') EXECUTE FUNCTION reject_handoff_candidate();""")
        db.commit()
        with pytest.raises(psycopg.Error):
            apply_fixture_bundle(db, output)
        assert snapshot(db, tables) == before
        return
    table = {"fk": "species_candidate", "geometry": "coastline", "elevation": "region_elevation", "duplicate": "species"}[invalid]
    path = output / handoff.TABLES[table][0]
    with path.open(encoding="utf-8", newline="") as stream:
        rows = list(csv.reader(stream))
    if invalid == "fk":
        rows[2][1] = "missing-ktsn"
    elif invalid == "geometry":
        rows[2][0] = "SRID=5179;MULTILINESTRING EMPTY"
    elif invalid == "elevation":
        rows[2][3] = "99"
    else:
        rows[2][0] = rows[1][0]
    with path.open("w", encoding="utf-8", newline="") as stream:
        csv.writer(stream).writerows(rows)
    with pytest.raises(psycopg.Error):
        apply_fixture_bundle(db, output)
    assert snapshot(db, tables) == before
