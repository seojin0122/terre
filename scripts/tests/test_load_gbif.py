import csv
from datetime import date
import importlib.util
import io
import json
from pathlib import Path
import sys
from zipfile import ZipFile

import pytest


SOURCE_REF = "https://doi.org/10.15468/dl.test123"
COLLECTED_ON = "2026-01-01"
FIELDS = ["gbifID", "species", "scientificName", "decimalLatitude", "decimalLongitude", "year",
          "coordinateUncertaintyInMeters", "datasetKey", "license", "countryCode", "hasGeospatialIssues",
          "occurrenceStatus"]


@pytest.fixture
def gbif(loader, monkeypatch):
    monkeypatch.setitem(sys.modules, "load_data", loader)
    path = Path(__file__).resolve().parents[1] / "load_gbif.py"
    spec = importlib.util.spec_from_file_location("gbif_loader", path)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def observation(**changes):
    result = {"gbifID": "1", "species": "Testus alpha", "scientificName": "Testus alpha Author, 1900",
              "decimalLatitude": 35.005, "decimalLongitude": 127.005, "year": 2020,
              "coordinateUncertaintyInMeters": 50, "datasetKey": "dataset-one",
              "license": "https://creativecommons.org/licenses/by/4.0/", "countryCode": "KR",
              "hasGeospatialIssues": "false", "occurrenceStatus": "PRESENT"}
    result.update(changes)
    return result


def write_json(directory, rows, ktsn="100000000001"):
    path = directory / f"{ktsn}.json"
    path.write_text(json.dumps({"records": rows}), encoding="utf-8")
    return path


def csv_text(rows):
    stream = io.StringIO(newline="")
    writer = csv.DictWriter(stream, fieldnames=FIELDS, delimiter="\t")
    writer.writeheader()
    writer.writerows(rows)
    return stream.getvalue()


@pytest.mark.parametrize("license_name,allowed", [
    ("https://creativecommons.org/publicdomain/zero/1.0/", "CC0"),
    ("CC0_1_0", "CC0"),
    ("http://creativecommons.org/licenses/by/4.0/", "CC BY"),
    ("CC_BY_4_0", "CC BY"),
    ("https://creativecommons.org/licenses/by-nc/4.0/", None),
    ("https://creativecommons.org/licenses/by-sa/4.0/", None),
    ("https://invalid.example/licenses/by/4.0/", None),
    (None, None),
])
def test_license_allowlist(gbif, license_name, allowed):
    assert gbif.license_of(license_name) == allowed


@pytest.mark.parametrize("changes", [
    {"decimalLatitude": float("nan")}, {"decimalLongitude": float("inf")},
    {"decimalLatitude": 91}, {"decimalLongitude": 181}, {"decimalLatitude": True},
    {"year": None}, {"year": "2020.5"}, {"year": date.today().year + 1},
    {"coordinateUncertaintyInMeters": 5001}, {"coordinateUncertaintyInMeters": -1},
    {"coordinateUncertaintyInMeters": None}, {"coordinateUncertaintyInMeters": "NaN"},
    {"license": "CC_BY_NC_4_0"}, {"license": "unknown"}, {"datasetKey": ""},
    {"countryCode": "JP"}, {"hasGeospatialIssues": True},
])
def test_invalid_or_unlicensed_record_excluded(gbif, tmp_path, changes):
    path = write_json(tmp_path, [observation(**changes)])
    dropped = gbif.Counter()
    assert list(gbif.accepted_records([path], [("100000000001", "Testus alpha")], dropped)) == []
    assert sum(dropped.values()) == 1


def test_simple_csv_zip_maps_unique_canonical_name_and_deduplicates(gbif, tmp_path):
    path = tmp_path / "download.zip"
    with ZipFile(path, "w") as archive:
        archive.writestr("download.csv", csv_text([
            observation(), observation(), observation(gbifID="2", species="Unknown species", scientificName="Unknown species")]))
        archive.writestr("citations.txt", "GBIF download citation")
    dropped = gbif.Counter()
    rows = list(gbif.accepted_records([path], [("100000000001", "Testus alpha")], dropped))
    assert rows == [("100000000001", 35.005, 127.005, 2020, "dataset-one", "CC BY")]
    assert dropped == {"중복 기록": 1, "보호종 학명 연결 불가·모호": 1}


def test_ambiguous_scientific_name_is_not_linked(gbif, tmp_path):
    path = tmp_path / "download.tsv"
    path.write_text(csv_text([observation()]), encoding="utf-8")
    dropped = gbif.Counter()
    assert list(gbif.accepted_records([path], [("1", "Testus alpha"), ("2", "Testus alpha")], dropped)) == []
    assert dropped["보호종 학명 연결 불가·모호"] == 1


@pytest.mark.parametrize("status", ["ABSENT", "NOT_DETECTED", "notDetected", "UNKNOWN", "", None])
@pytest.mark.parametrize("format_name", ["json", "zip"])
def test_absent_or_unknown_status_never_becomes_discovery(gbif, tmp_path, status, format_name):
    row = observation(occurrenceStatus=status)
    if format_name == "json":
        path = write_json(tmp_path, [row])
    else:
        path = tmp_path / "download.zip"
        with ZipFile(path, "w") as archive:
            archive.writestr("download.csv", csv_text([row]))
    dropped = gbif.Counter()
    assert list(gbif.accepted_records([path], [("100000000001", "Testus alpha")], dropped)) == []
    assert dropped == {"부재 관측·발견 상태 불명": 1}


@pytest.mark.parametrize("status", ["PRESENT", "present", "DETECTED", "detected"])
def test_present_status_and_current_detected_alias_accepted(gbif, tmp_path, status):
    path = write_json(tmp_path, [observation(occurrenceStatus=status)])
    assert len(list(gbif.accepted_records([path], [("100000000001", "Testus alpha")], gbif.Counter()))) == 1


def test_legacy_json_without_status_is_not_assumed_present(gbif, tmp_path):
    row = observation()
    row.pop("occurrenceStatus")
    path = write_json(tmp_path, [row])
    dropped = gbif.Counter()
    assert list(gbif.accepted_records([path], [("100000000001", "Testus alpha")], dropped)) == []
    assert dropped == {"부재 관측·발견 상태 불명": 1}


@pytest.mark.parametrize("source_ref,collected_on", [
    ("https://example.com/download", COLLECTED_ON), (SOURCE_REF, "not-a-date"),
    (SOURCE_REF, "2999-01-01"), ("https://www.gbif.org/occurrence/download/key?secret=value", COLLECTED_ON),
    ("https://www.gbif.org/occurrence/download/" + "x" * 100, COLLECTED_ON), (SOURCE_REF, "20260101"),
])
def test_invalid_provenance_rejected(gbif, source_ref, collected_on):
    with pytest.raises(gbif.LoadError):
        gbif._provenance(source_ref, collected_on)


def test_missing_files_and_wrong_csv_headers_rejected(gbif, tmp_path):
    with pytest.raises(gbif.LoadError):
        gbif.input_files(tmp_path)
    path = tmp_path / "download.csv"
    path.write_text("gbifID,year\n1,2020\n", encoding="utf-8")
    with pytest.raises(gbif.LoadError):
        list(gbif.records([path]))


def test_db_rerun_preserves_review_and_stores_only_region_aggregates(gbif, loader, db, raw_dir, tmp_path):
    loader.load_regions(db, raw_dir)
    loader.load_species(db, raw_dir)
    db.commit()
    path = write_json(tmp_path, [observation(), observation(gbifID="2", year=2022),
                                observation(gbifID="3", decimalLatitude=40)])
    result = gbif.load_gbif(db, path, SOURCE_REF, COLLECTED_ON)
    assert result["accepted"] == 3 and result["candidates"] == 1
    candidate_id, status, mentions, year, quote, source_ref = db.execute(
        "SELECT id,status,mention_count,observed_year,quote,source_ref FROM species_candidate").fetchone()
    assert (status, mentions, year, source_ref) == ("UNREVIEWED", 2, 2022, SOURCE_REF)
    assert "SHA256" in quote and "35.005" not in quote and "127.005" not in quote
    db.execute("UPDATE species_candidate SET status='KEEP',status_comment='검토 완료' WHERE id=%s", (candidate_id,))
    db.commit()
    write_json(tmp_path, [observation(year=2023)])
    gbif.load_gbif(db, path, SOURCE_REF, COLLECTED_ON)
    assert db.execute("SELECT id,status,status_comment,mention_count,observed_year FROM species_candidate").fetchall() == [
        (candidate_id, "KEEP", "검토 완료", 1, 2023)]
    assert db.execute("SELECT url,as_of FROM data_source WHERE code='GBIF'").fetchone() == (SOURCE_REF, COLLECTED_ON)


def test_db_dry_run_does_not_write_candidates_or_source(gbif, loader, db, raw_dir, tmp_path):
    loader.load_regions(db, raw_dir)
    loader.load_species(db, raw_dir)
    db.commit()
    path = write_json(tmp_path, [observation()])
    result = gbif.load_gbif(db, path, SOURCE_REF, COLLECTED_ON, dry_run=True)
    assert result["candidates"] == 1
    assert db.execute("SELECT count(*) FROM species_candidate").fetchone()[0] == 0
    assert db.execute("SELECT count(*) FROM data_source WHERE code='GBIF'").fetchone()[0] == 0


def test_db_boundary_record_belongs_to_one_region(gbif, loader, db, raw_dir, tmp_path):
    from conftest import region_feature, write_regions

    write_regions(raw_dir, [region_feature(), region_feature("2900010200", "시험광역시 시험구 둘동", 127.01)])
    loader.load_regions(db, raw_dir)
    loader.load_species(db, raw_dir)
    path = write_json(tmp_path, [observation(decimalLongitude=127.01)])
    assert gbif.load_gbif(db, path, SOURCE_REF, COLLECTED_ON)["candidates"] == 1
    assert db.execute("SELECT region_code,mention_count FROM species_candidate").fetchall() == [("2900010100", 1)]
