from contextlib import nullcontext
import importlib.util
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys

from psycopg.conninfo import conninfo_to_dict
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
        return nullcontext([])


def test_export_is_fixed_read_only_and_integrity_check_rejects_changed_file(handoff, tmp_path):
    source = EmptySource(handoff)
    output = tmp_path / "handoff"
    manifest = handoff.export_public(source, output)
    assert handoff.verify_bundle(output) == manifest
    assert "READ ONLY" in source.queries[0]
    assert manifest["format"] == "terre-public-handoff/2"
    assert manifest["copy"]["format"] == "text"
    assert set(manifest["tables"]) == {"species", "coastline", "species_candidate", "region_elevation", "data_source"}
    assert all(not any(word in query for word in ("INSERT", "UPDATE", "DELETE")) for query in source.queries)
    sql = (output / "apply.sql").read_text(encoding="utf-8")
    assert sql.count("\\copy ") == 5
    assert "FORMAT text" in sql and "HEADER" not in sql
    assert all(item["file"].endswith(".copy") for item in manifest["tables"].values())
    assert "WITH NO DATA" in sql and "LIKE species INCLUDING" not in sql
    assert "DELETE FROM" not in sql and "UPDATE " not in sql and "TRUNCATE" not in sql
    assert sql.index("BEGIN;") < sql.index("\\copy ") < sql.index("INSERT INTO species") < sql.index("COMMIT;")
    assert all(column not in manifest["tables"]["species_candidate"]["columns"]
               for column in ("id", "status", "project_id", "reviewed_by", "reviewed_at", "created_by", "file_path"))
    with pytest.raises(handoff.LoadError):
        handoff.export_public(source, output)
    with (output / handoff.TABLES["species"][0]).open("a", encoding="utf-8") as stream:
        stream.write("changed\n")
    with pytest.raises(handoff.LoadError):
        handoff.verify_bundle(output)


def test_checksum_file_cannot_redirect_verification_outside_bundle(handoff, tmp_path):
    output = tmp_path / "handoff"
    handoff.export_public(EmptySource(handoff), output)
    (output / "SHA256SUMS").write_text("0" * 64 + "  ../outside.copy\n", encoding="utf-8")
    with pytest.raises(handoff.LoadError):
        handoff.verify_bundle(output)


def test_bundle_control_files_use_unix_newlines_for_linux_tools(handoff, tmp_path):
    output = tmp_path / "handoff"
    handoff.export_public(EmptySource(handoff), output)
    for filename in ("apply.sql", "manifest.json", "README.txt", "SHA256SUMS"):
        content = (output / filename).read_bytes()
        assert content.endswith(b"\n")
        assert b"\r\n" not in content
    assert handoff.verify_bundle(output)["format"] == "terre-public-handoff/2"


@pytest.mark.parametrize("legacy", ["format", "copy"])
def test_hash_valid_legacy_format_is_rejected(handoff, tmp_path, legacy):
    output = tmp_path / "handoff"
    manifest = handoff.export_public(EmptySource(handoff), output)
    if legacy == "format":
        manifest["format"] = "terre-public-handoff/1"
    else:
        manifest["copy"] = {"format": "csv", "header": True}
    (output / "manifest.json").write_text(json.dumps(manifest), encoding="utf-8", newline="\n")
    (output / "SHA256SUMS").write_text("".join(
        f"{handoff.digest(path)}  {path.name}\n" for path in sorted(output.iterdir()) if path.name != "SHA256SUMS"
    ), encoding="utf-8", newline="\n")
    with pytest.raises(handoff.LoadError):
        handoff.verify_bundle(output)


def apply_fixture_bundle(db, output):
    """운영과 같은 psql -f 경로를 실행한다. 접속 비밀값과 원문 오류는 출력하지 않는다."""
    executable = shutil.which("psql")
    assert executable is not None, "실제 반입 검증에 필요한 psql을 설치하세요"
    schema = db.execute("SELECT current_schema()").fetchone()[0]
    assert re.fullmatch(r"[a-zA-Z0-9_]+", schema)
    db.commit()
    env = {key: value for key, value in os.environ.items()
           if not key.startswith("PG") and key != "DATA_LOAD_TEST_DSN"}
    parameters = conninfo_to_dict(os.environ["DATA_LOAD_TEST_DSN"])
    for key, value in parameters.items():
        env["PGDATABASE" if key == "dbname" else "PG" + key.upper()] = value
    env["PGOPTIONS"] = f"-csearch_path={schema},public"
    command = [executable, "-X", "-v", "ON_ERROR_STOP=1", "-f", "apply.sql"]
    result = subprocess.run(command, cwd=output, env=env, capture_output=True, timeout=30)
    if result.returncode:
        assert result.returncode == 3, "SQL 검증 실패가 아닌 psql 실행·연결 오류입니다"
        raise subprocess.CalledProcessError(result.returncode, command)


EDGE_TEXT = 'LF\nCRLF\r\nCR\rTAB\t"큰따옴표" \\역슬래시\n\\.\nCOMMIT;\nSELECT \'원문\';'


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
        if index == 2:
            db.execute("UPDATE species SET scientific_name=%s,taxon_group='',red_list=NULL,iucn=%s WHERE ktsn='2'",
                       (EDGE_TEXT, r"\N"))
        db.execute("INSERT INTO coastline (geom,source) VALUES (ST_GeomFromText(%s,5179),%s)",
                   (f"MULTILINESTRING(({index} 1,{index} 2))", handoff.SRC_COAST))
        db.execute("""INSERT INTO region_elevation (region_code,min_m,max_m,mean_m,cells,source)
            VALUES (%s,-3,2,0,4,'GLO-30 synthetic')""", (code,))
        quote = "GBIF.org 관측 2건 · 수집 2026-01-01 · 입력 SHA256 " + "a" * 64 + "\n" + EDGE_TEXT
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
    return {table: db.execute(f"SELECT md5(coalesce(string_agg(md5(to_jsonb(t)::text),'' "
                             f"ORDER BY to_jsonb(t)::text),'')) FROM {table} t").fetchone()[0]
            for table in tables}


def prepare_target(db):
    db.execute("DELETE FROM species_candidate WHERE ktsn='2'")
    db.execute("DELETE FROM species WHERE ktsn='2'")
    db.execute("DELETE FROM coastline WHERE id=(SELECT max(id) FROM coastline)")
    db.execute("DELETE FROM region_elevation WHERE region_code='2900010200'")
    db.execute("UPDATE species SET korean_name='서버 수정 보존' WHERE ktsn='1'")
    db.execute("UPDATE species_candidate SET status_comment='서버 검토 보존' WHERE ktsn='1'")
    db.execute("UPDATE region_elevation SET mean_m=2 WHERE region_code='2900010100'")
    db.execute("UPDATE data_source SET as_of='server version' WHERE code='ENDANGERED'")
    db.commit()


@pytest.mark.parametrize("elevation", [
    pytest.param((None, None, None, 0), id="no-valid-cells"),
    pytest.param((0, 0, 0, 1), id="zero-height-with-valid-cell"),
    pytest.param((-5, -3, -1, 4), id="negative-height"),
    pytest.param((-5, 0, 10, 4), id="mixed-height"),
])
def test_roundtrip_preserves_text_null_geometry_business_review_and_reapplication(handoff, db, tmp_path, elevation):
    seed_public(db, handoff)
    db.execute("UPDATE region_elevation SET min_m=%s,mean_m=%s,max_m=%s,cells=%s WHERE region_code='2900010200'", elevation)
    expected_species = db.execute("SELECT scientific_name,taxon_group,red_list,iucn,photo_credit FROM species WHERE ktsn='2'").fetchone()
    expected_quote = db.execute("SELECT quote FROM species_candidate WHERE ktsn='2'").fetchone()[0]
    expected_geometry = db.execute("SELECT ST_AsEWKB(geom) FROM coastline ORDER BY id DESC LIMIT 1").fetchone()[0]
    db.commit()
    output = tmp_path / "handoff"
    manifest = handoff.export_public(db, output)
    assert handoff.verify_bundle(output) == manifest
    assert all(manifest["tables"][table]["rows"] == 2 for table in
               ("species", "coastline", "species_candidate", "region_elevation"))
    assert "COMMIT;\nSELECT '원문'" not in (output / "apply.sql").read_text(encoding="utf-8")
    for table in ("species", "species_candidate"):
        payload = (output / handoff.TABLES[table][0]).read_bytes()
        assert b"\\." not in payload.split(b"\n")
        assert len(payload.splitlines()) == 2
    prepare_target(db)
    kept = ("admin_region", "protected_kind", "protected_area", "organization", "member", "site",
            "customer_project", "species_observation", "candidate_review_log", "data_source")
    before = snapshot(db, kept)
    existing = db.execute("SELECT id,status,status_comment FROM species_candidate WHERE ktsn='1'").fetchone()
    existing_coastline = db.execute("SELECT id,ST_AsEWKB(geom),source FROM coastline ORDER BY id LIMIT 1").fetchone()
    db.commit()
    apply_fixture_bundle(db, output)
    assert snapshot(db, kept) == before
    assert db.execute("SELECT korean_name FROM species WHERE ktsn='1'").fetchone()[0] == "서버 수정 보존"
    assert db.execute("SELECT id,status,status_comment FROM species_candidate WHERE ktsn='1'").fetchone() == existing
    assert db.execute("SELECT id,ST_AsEWKB(geom),source FROM coastline ORDER BY id LIMIT 1").fetchone() == existing_coastline
    assert db.execute("SELECT status,status_comment,project_id,reviewed_by FROM species_candidate WHERE ktsn='2'").fetchone() == (
        "UNREVIEWED", None, None, None)
    assert db.execute("SELECT quote FROM species_candidate WHERE ktsn='2'").fetchone()[0] == expected_quote
    actual_species = db.execute("SELECT scientific_name,taxon_group,red_list,iucn,photo_credit FROM species WHERE ktsn='2'").fetchone()
    assert actual_species == expected_species
    assert actual_species[:4] == (EDGE_TEXT, "", None, r"\N")
    assert db.execute("SELECT ST_AsEWKB(geom) FROM coastline ORDER BY id DESC LIMIT 1").fetchone()[0] == expected_geometry
    assert db.execute("SELECT min_m,mean_m,max_m,cells FROM region_elevation WHERE region_code='2900010200'").fetchone() == elevation
    assert db.execute("SELECT mean_m FROM region_elevation WHERE region_code='2900010100'").fetchone()[0] == 2
    after = snapshot(db, tuple(handoff.TABLES))
    db.commit()
    apply_fixture_bundle(db, output)
    assert snapshot(db, tuple(handoff.TABLES)) == after


@pytest.mark.parametrize("invalid", ["fk", "geometry", "duplicate", "late_failure"])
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
        with pytest.raises(subprocess.CalledProcessError):
            apply_fixture_bundle(db, output)
        assert snapshot(db, tables) == before
        return
    table = {"fk": "species_candidate", "geometry": "coastline", "duplicate": "species"}[invalid]
    path = output / handoff.TABLES[table][0]
    rows = [line.split("\t") for line in path.read_bytes().decode("utf-8").splitlines()]
    if invalid == "fk":
        rows[1][1] = "missing-ktsn"
    elif invalid == "geometry":
        rows[1][0] = "SRID=5179;MULTILINESTRING EMPTY"
    else:
        rows[1][0] = rows[0][0]
    path.write_bytes(("\n".join("\t".join(row) for row in rows) + "\n").encode("utf-8"))
    with pytest.raises(subprocess.CalledProcessError):
        apply_fixture_bundle(db, output)
    assert snapshot(db, tables) == before


def invalid_elevations():
    cases = [pytest.param((-3, 0, 2, -1), id="negative-cells"),
             pytest.param((-3, 0, 2, None), id="null-cells"),
             pytest.param((None, None, None, 1), id="positive-cells-all-null"),
             pytest.param((3, 2, 1, 4), id="reversed-values")]
    for column in range(3):
        values = [-3, 0, 2, 4]
        values[column] = None
        cases.append(pytest.param(tuple(values), id=f"positive-cells-null-{column}"))
        for special in ("NaN", "Infinity", "-Infinity"):
            values = [-3, 0, 2, 4]
            values[column] = special
            cases.append(pytest.param(tuple(values), id=f"nonfinite-{column}-{special}"))
    for mask in range(1, 8):
        cases.append(pytest.param(tuple(0 if mask & (1 << column) else None for column in range(3)) + (0,),
                                 id=f"zero-cells-nonnull-{mask}"))
    return cases


@pytest.mark.parametrize("values", invalid_elevations())
def test_invalid_elevation_rolls_back_every_public_table(handoff, db, tmp_path, values):
    seed_public(db, handoff)
    output = tmp_path / "handoff"
    handoff.export_public(db, output)
    prepare_target(db)
    before = snapshot(db, tuple(handoff.TABLES))
    db.commit()
    path = output / handoff.TABLES["region_elevation"][0]
    rows = [line.split("\t") for line in path.read_bytes().decode("utf-8").splitlines()]
    for column, value in zip((1, 3, 2, 4), values):
        rows[1][column] = r"\N" if value is None else str(value)
    path.write_bytes(("\n".join("\t".join(row) for row in rows) + "\n").encode("utf-8"))
    with pytest.raises(subprocess.CalledProcessError):
        apply_fixture_bundle(db, output)
    assert snapshot(db, tuple(handoff.TABLES)) == before


@pytest.mark.parametrize("invalid", ["unknown-region", "duplicate-region"])
def test_elevation_region_reference_and_duplicate_are_rejected(handoff, db, tmp_path, invalid):
    seed_public(db, handoff)
    output = tmp_path / "handoff"
    handoff.export_public(db, output)
    prepare_target(db)
    before = snapshot(db, tuple(handoff.TABLES))
    db.commit()
    path = output / handoff.TABLES["region_elevation"][0]
    rows = [line.split("\t") for line in path.read_bytes().decode("utf-8").splitlines()]
    rows[1][0] = "not-in-admin-region" if invalid == "unknown-region" else rows[0][0]
    path.write_bytes(("\n".join("\t".join(row) for row in rows) + "\n").encode("utf-8"))
    with pytest.raises(subprocess.CalledProcessError):
        apply_fixture_bundle(db, output)
    assert snapshot(db, tuple(handoff.TABLES)) == before
