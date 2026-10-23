import importlib.util
import io
from pathlib import Path
import sys
import urllib.error
from zipfile import BadZipFile, ZipFile

import pytest


@pytest.fixture
def downloader(loader, monkeypatch):
    monkeypatch.setitem(sys.modules, "load_data", loader)
    source = Path(__file__).resolve().parents[1] / "download_public_data.py"
    spec = importlib.util.spec_from_file_location("public_data_downloader", source)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    monkeypatch.setattr(module.urllib.request.OpenerDirector, "open",
                        lambda *args, **kwargs: pytest.fail("실제 네트워크 호출 금지"))
    return module


class Response(io.BytesIO):
    def __init__(self, body, content_type="application/octet-stream"):
        super().__init__(body)
        self.headers = {"Content-Type": content_type}


class Opener:
    def __init__(self, response):
        self.response = response

    def open(self, *args, **kwargs):
        return self.response


@pytest.mark.parametrize("failure", ["network", "interrupted", "html", "short", "invalid_zip"])
def test_failed_download_preserves_completed_file(downloader, tmp_path, failure):
    target = tmp_path / ("original.zip" if failure == "invalid_zip" else "original.csv")
    target.write_bytes(b"existing completed original")

    class InterruptedResponse(Response):
        def read(self, size=-1):
            if self.tell():
                raise OSError("synthetic interrupted stream")
            return super().read(200)

    class UnavailableOpener:
        def open(self, *args, **kwargs):
            raise urllib.error.URLError("synthetic network unavailable")

    response = Response(b"public data\n" * 20)
    opener = Opener(response)
    expected = downloader.LoadError
    if failure == "network":
        opener, expected = UnavailableOpener(), urllib.error.URLError
    elif failure == "interrupted":
        opener, expected = Opener(InterruptedResponse(b"public data\n" * 30)), OSError
    elif failure == "html":
        opener = Opener(Response(b"<html>not data</html>" * 20, "text/html; charset=UTF-8"))
    elif failure == "short":
        opener = Opener(Response(b"too short"))
    elif failure == "invalid_zip":
        expected = BadZipFile
    with pytest.raises(expected):
        downloader.download(opener, "https://example.invalid/public", target)
    assert target.read_bytes() == b"existing completed original"
    assert list(tmp_path.iterdir()) == [target]


def park_archive(path, *, missing=None, extra=None):
    with ZipFile(path, "w") as archive:
        for suffix in ("shp", "shx", "dbf", "prj"):
            if suffix != missing:
                archive.writestr("공원경계버퍼/BSI_NPK_BBNDR." + suffix, "synthetic " + suffix)
        if extra:
            for name, contents in extra.items():
                archive.writestr(name, contents)
    return path


@pytest.mark.parametrize("escape", ["../escape.shp", "..\\escape.shp", "folder/../../escape.shp",
                                       "/escape.shp", "C:/escape.shp"])
def test_archive_path_escape_is_rejected_before_any_extraction(downloader, tmp_path, escape):
    archive = park_archive(tmp_path / "parks.zip", extra={escape: "forbidden"})
    destination = tmp_path / "extracted"
    with pytest.raises(downloader.LoadError):
        downloader.extract_parks(archive, destination)
    assert not destination.exists()
    assert not (tmp_path / "escape.shp").exists()


@pytest.mark.parametrize("missing", ["shp", "shx", "dbf", "prj"])
def test_archive_requires_complete_buffer_shapefile(downloader, tmp_path, missing):
    archive = park_archive(tmp_path / "parks.zip", missing=missing)
    destination = tmp_path / "extracted"
    with pytest.raises(downloader.LoadError):
        downloader.extract_parks(archive, destination)
    assert not destination.exists()


def test_valid_archive_extracts_only_gis_files_and_preserves_unrelated_files(downloader, tmp_path):
    archive = park_archive(tmp_path / "parks.zip", extra={
        "공원경계버퍼/BSI_NPK_BBNDR.cpg": "CP949", "공원경계버퍼/안내.txt": "ignored", "runner.exe": "ignored",
    })
    destination = tmp_path / "extracted"
    destination.mkdir()
    unrelated = destination / "unrelated.txt"
    unrelated.write_text("preserve", encoding="utf-8")
    downloader.extract_parks(archive, destination)
    buffer = destination / "공원경계버퍼"
    assert {path.suffix for path in buffer.iterdir()} == {".shp", ".shx", ".dbf", ".prj", ".cpg"}
    assert (buffer / "BSI_NPK_BBNDR.prj").read_text(encoding="utf-8") == "synthetic prj"
    assert unrelated.read_text(encoding="utf-8") == "preserve"
    assert not list(destination.rglob("*.part"))
    assert not (destination / "runner.exe").exists()


@pytest.mark.parametrize("selection", [[], ["--user-kind", "general"], ["--purpose", "education"]])
def test_kbr_requires_both_user_selections_before_creating_network_client(downloader, tmp_path, monkeypatch, selection):
    monkeypatch.setattr(downloader.urllib.request, "build_opener",
                        lambda *args, **kwargs: pytest.fail("사용자 구분·목적 선택 전 네트워크 준비 금지"))
    destination = tmp_path / "raw"
    assert downloader.main(["species", "--raw-dir", str(destination), *selection]) == 1
    assert not destination.exists()


def test_all_without_kbr_selections_downloads_nothing(downloader, tmp_path, monkeypatch):
    monkeypatch.setattr(downloader.urllib.request, "build_opener",
                        lambda *args, **kwargs: pytest.fail("KBR 선택 누락 시 다른 자료도 다운로드하지 않음"))
    assert downloader.main(["all", "--raw-dir", str(tmp_path / "raw")]) == 1


def test_successful_zip_download_replaces_existing_file_after_validation(downloader, tmp_path):
    archive = park_archive(tmp_path / "fixture.zip")
    contents = archive.read_bytes()
    target = tmp_path / "downloaded.zip"
    target.write_bytes(b"old original")
    downloader.download(Opener(Response(contents)), "https://example.invalid/parks", target)
    assert target.read_bytes() == contents
    assert not list(tmp_path.glob("*.part"))
