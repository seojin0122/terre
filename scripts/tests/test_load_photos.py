import importlib
import io
import json
from urllib.error import HTTPError
from urllib.parse import parse_qs, urlparse

import pytest

from conftest import ROOT


@pytest.fixture
def photos(monkeypatch):
    monkeypatch.syspath_prepend(str(ROOT / "scripts"))
    return importlib.import_module("load_photos")


@pytest.mark.parametrize("license_name", ["CC0 1.0", "CC BY 4.0", "CC BY-SA 2.5", "CC BY-SA 4.0",
                                           "Public domain", "PDM", "KOGL Type 1"])
def test_allowed_licenses(photos, license_name):
    assert photos.allowed_license(license_name)


@pytest.mark.parametrize("license_name", ["", "CC BY-NC 4.0", "CC BY-ND 4.0", "CC BY-SA-NC 4.0",
                                           "CC BY 4.0 NC", "CC0 Restricted", "Public domain except commercial use",
                                           "No restrictions", "Copyrighted free use", "KOGL Type 2"])
def test_disallowed_or_ambiguous_licenses(photos, license_name):
    assert not photos.allowed_license(license_name)


def test_license_url_cannot_hide_nc_or_non_wikimedia_attribution(photos):
    assert photos.allowed_license("CC BY-SA 4.0", "https://creativecommons.org/licenses/by-sa/4.0/")
    assert not photos.allowed_license("CC BY 4.0", "https://creativecommons.org/licenses/by-nc/4.0/")
    assert not photos.allowed_license("CC BY 4.0", "https://example.invalid/licenses/by/4.0/")


def test_cache_identity_includes_request_and_refresh_is_atomic(photos, tmp_path, monkeypatch):
    requests = []

    def urlopen(request, **kwargs):
        requests.append(request.full_url)
        return io.BytesIO(json.dumps({"sequence": len(requests)}).encode())

    monkeypatch.setattr(photos.urllib.request, "urlopen", urlopen)
    monkeypatch.setattr(photos.time, "sleep", lambda seconds: None)
    assert photos.cached_json("https://example.invalid/?names=first", tmp_path) == {"sequence": 1}
    assert photos.cached_json("https://example.invalid/?names=second", tmp_path) == {"sequence": 2}
    assert photos.cached_json("https://example.invalid/?names=first", tmp_path) == {"sequence": 1}
    assert photos.cached_json("https://example.invalid/?names=first", tmp_path, True) == {"sequence": 3}
    assert len(requests) == 3
    assert len(list(tmp_path.iterdir())) == 2


def test_failed_refresh_keeps_previous_cache(photos, tmp_path, monkeypatch):
    monkeypatch.setattr(photos.urllib.request, "urlopen", lambda *args, **kwargs: io.BytesIO(b'{"valid": true}'))
    monkeypatch.setattr(photos.time, "sleep", lambda seconds: None)
    url = "https://example.invalid/"
    photos.cached_json(url, tmp_path)

    def fail(request, **kwargs):
        raise HTTPError(request.full_url, 403, "private-response-details", {}, None)

    monkeypatch.setattr(photos.urllib.request, "urlopen", fail)
    with pytest.raises(photos.LoadError) as failure:
        photos.cached_json(url, tmp_path, True)
    assert "private-response-details" not in str(failure.value)
    assert photos.cached_json(url, tmp_path) == {"valid": True}


def commons_response(license_name="CC BY-SA 4.0", artist="<a href='/author'>시험 작가</a>"):
    return {"query": {"normalized": [{"from": "File:Example_bird.jpg", "to": "File:Example bird.jpg"}],
                      "redirects": [{"from": "File:Example bird.jpg", "to": "File:Bird final.jpg"}],
                      "pages": {"123": {"title": "File:Bird final.jpg", "imageinfo": [{
                          "thumburl": "https://upload.wikimedia.org/example-thumb.jpg",
                          "descriptionurl": "https://commons.wikimedia.org/wiki/File:Bird_final.jpg",
                          "extmetadata": {"LicenseShortName": {"value": license_name},
                                          "LicenseUrl": {"value": "https://creativecommons.org/licenses/by-sa/4.0/"},
                                          "Artist": {"value": artist}},
                      }]}}}}


def mock_api(photos, monkeypatch, *, license_name="CC BY-SA 4.0", names=("Testus alpha",), artist="시험 작가"):
    def cached(url, *args):
        if urlparse(url).hostname == "query.wikidata.org":
            return {"results": {"bindings": [{"name": {"value": name}, "image": {
                "value": "http://commons.wikimedia.org/wiki/Special:FilePath/Example_bird.jpg"}} for name in names]}}
        return commons_response(license_name, artist)

    monkeypatch.setattr(photos, "cached_json", cached)


def test_api_maps_normalized_and_redirected_filenames(photos, monkeypatch, tmp_path):
    mock_api(photos, monkeypatch, artist="<b>시험 작가</b> &amp; 공동 작가")
    result = photos.file_info(["Example_bird.jpg"], tmp_path)["Example_bird.jpg"]
    assert result["artist"] == "시험 작가 & 공동 작가"
    assert result["allowed"]
    assert result["page"].endswith("Bird_final.jpg")


@pytest.mark.parametrize("host", ["upload.wikimedia.org", "thumb.wikimedia.org"])
def test_api_accepts_current_and_previous_official_thumbnail_hosts(photos, monkeypatch, tmp_path, host):
    response = commons_response()
    response["query"]["pages"]["123"]["imageinfo"][0]["thumburl"] = f"https://{host}/example-thumb.jpg"
    monkeypatch.setattr(photos, "cached_json", lambda *args: response)
    result = photos.file_info(["Example_bird.jpg"], tmp_path)["Example_bird.jpg"]
    assert result["allowed"]
    assert urlparse(result["thumb"]).hostname == host


@pytest.mark.parametrize("url", ["https://external.invalid/example-thumb.jpg",
                                 "https://thumb.wikimedia.org.external.invalid/example-thumb.jpg",
                                 "https://thumb.wikimedia.org@127.0.0.1/example-thumb.jpg",
                                 "http://thumb.wikimedia.org/example-thumb.jpg",
                                 "https://thumb.wikimedia.org:8080/example-thumb.jpg",
                                 "https://username:password@thumb.wikimedia.org/example-thumb.jpg"])
def test_api_rejects_untrusted_or_nonstandard_thumbnail_urls(photos, monkeypatch, tmp_path, url):
    response = commons_response()
    response["query"]["pages"]["123"]["imageinfo"][0]["thumburl"] = url
    monkeypatch.setattr(photos, "cached_json", lambda *args: response)
    with pytest.raises(photos.LoadError):
        photos.file_info(["Example_bird.jpg"], tmp_path)


def test_sparql_escapes_scientific_names(photos, monkeypatch, tmp_path):
    captured = []

    def cached(url, *args):
        captured.append(parse_qs(urlparse(url).query)["query"][0])
        return {"results": {"bindings": []}}

    monkeypatch.setattr(photos, "cached_json", cached)
    assert photos.images_by_name(['Testus "quoted"'], tmp_path) == {}
    assert '"Testus \\"quoted\\""' in captured[0]


def insert_species(db):
    db.execute("""INSERT INTO species (ktsn,korean_name,scientific_name,endangered_grade,source,
                   photo_url,photo_credit,photo_page)
                   VALUES ('photo-1','시험새','Testus alpha','I','시험 출처','old-url','old-credit','old-page')""")
    db.commit()


def test_updates_photo_and_source_without_changing_species_identity(photos, db, tmp_path, monkeypatch):
    insert_species(db)
    mock_api(photos, monkeypatch)
    counts = photos.load_photos(db, tmp_path, limit=1)
    assert counts == {"selected": 1, "updated": 1, "excluded": 0, "unavailable": 0}
    assert db.execute("SELECT ktsn,korean_name,source,photo_credit FROM species").fetchone() == (
        "photo-1", "시험새", "시험 출처", "시험 작가 · CC BY-SA 4.0 · 위키미디어 공용")
    assert db.execute("SELECT count(*) FROM data_source WHERE code='SPECIES_PHOTO'").fetchone()[0] == 1
    photos.load_photos(db, tmp_path)
    assert db.execute("SELECT count(*) FROM species").fetchone()[0] == 1


@pytest.mark.parametrize("case", ["missing", "license", "artist", "dry_run"])
def test_skipped_or_dry_run_photo_preserves_existing_fields(photos, db, tmp_path, monkeypatch, case):
    insert_species(db)
    mock_api(photos, monkeypatch, names=() if case == "missing" else ("Testus alpha",),
             license_name="CC BY-NC 4.0" if case == "license" else "CC BY-SA 4.0",
             artist="" if case == "artist" else "시험 작가")
    photos.load_photos(db, tmp_path, dry_run=case == "dry_run")
    assert db.execute("SELECT photo_url,photo_credit,photo_page FROM species").fetchone() == (
        "old-url", "old-credit", "old-page")
    assert db.execute("SELECT count(*) FROM data_source WHERE code='SPECIES_PHOTO'").fetchone()[0] == 0


def test_api_failure_does_not_erase_existing_photo(photos, db, tmp_path, monkeypatch):
    insert_species(db)

    def fail(*args, **kwargs):
        raise photos.LoadError("사진 API 일시 중단")

    monkeypatch.setattr(photos, "cached_json", fail)
    with pytest.raises(photos.LoadError):
        photos.load_photos(db, tmp_path)
    assert db.execute("SELECT photo_url,photo_credit,photo_page FROM species").fetchone() == (
        "old-url", "old-credit", "old-page")


def test_invalid_limit_does_not_connect(photos, monkeypatch):
    monkeypatch.setattr(photos, "connect", lambda *args: pytest.fail("DB 접속 불필요"))
    assert photos.main(["--limit", "0"]) == 1
