import importlib
from datetime import datetime
import hashlib
import io
import json
from pathlib import Path
import sys
import urllib.error

import numpy as np
from PIL import Image
import pytest
import rasterio
from rasterio.transform import from_bounds


SCRIPTS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(SCRIPTS))
dem = importlib.import_module("build_dem_tiles")
elevation = importlib.import_module("build_region_elevation")


def polygon(west=126, south=34, east=127, north=35):
    return {"type": "Polygon", "coordinates": [[[west, south], [east, south],
            [east, north], [west, north], [west, south]]]}


def write_dem(folder, values, lat=34, lon=126, nodata=None):
    folder.mkdir(parents=True, exist_ok=True)
    path = folder / f"{dem.tile_name(lat, lon)}.tif"
    values = np.asarray(values, dtype=np.float32)
    with rasterio.open(path, "w", driver="GTiff", count=1, height=values.shape[0],
                       width=values.shape[1], dtype="float32", crs="EPSG:4326",
                       transform=from_bounds(lon, lat, lon + 1, lat + 1, values.shape[1], values.shape[0]),
                       nodata=nodata) as stream:
        stream.write(values, 1)
    return path


def test_source_cell_edges_and_tile_names():
    assert dem.source_cells((126, 34, 127, 35)) == [(34, 126)]
    assert dem.tile_name(-1, -2) == "Copernicus_DSM_COG_10_S01_00_W002_00_DEM"
    assert dem.tile_range((-180, 0, 0, 85), 1) == (0, 0, 0, 0)


@pytest.mark.parametrize("bounds", [(127, 34, 126, 35), (126, 34, 127, 90), (126, float("nan"), 127, 35)])
def test_invalid_bounds_fail(bounds):
    with pytest.raises(dem.LoadError):
        dem.source_cells(bounds)


def test_terrarium_round_trip_handles_sea_and_fraction():
    heights = np.array([[0, -10.25, 127.5, 1950.125, np.nan]], dtype=np.float32)
    rgb = dem.terrarium(heights).astype(np.float64)
    restored = rgb[..., 0] * 256 + rgb[..., 1] + rgb[..., 2] / 256 - 32768
    np.testing.assert_allclose(restored, np.nan_to_num(heights), atol=1 / 256)
    assert tuple(rgb[0, 0]) == (128, 0, 0)


def test_successful_download_is_validated_and_cached(tmp_path, monkeypatch):
    original = write_dem(tmp_path / "source", [[10, 20], [30, 40]])
    calls = []
    def response(*args, **kwargs):
        calls.append(1)
        return io.BytesIO(original.read_bytes())
    monkeypatch.setattr(dem.urllib.request, "urlopen", response)
    cache = tmp_path / "cache"
    result = dem.fetch(34, 126, cache)
    assert result.read_bytes() == original.read_bytes()
    assert json.loads(result.with_suffix(".json").read_text(encoding="utf-8"))["attribution"] == dem.ATTRIBUTION
    assert dem.fetch(34, 126, cache) == result
    assert len(calls) == 1
    assert not list(cache.glob("*.part"))


def test_failed_refresh_preserves_existing_original(tmp_path, monkeypatch):
    original = write_dem(tmp_path, [[1, 2], [3, 4]])
    before = original.read_bytes()
    def unavailable(*args, **kwargs):
        raise urllib.error.HTTPError("https://example.invalid", 403, "Forbidden", None, None)
    monkeypatch.setattr(dem.urllib.request, "urlopen", unavailable)
    with pytest.raises(dem.LoadError):
        dem.fetch(34, 126, tmp_path, refresh=True)
    assert original.read_bytes() == before
    assert not list(tmp_path.glob("*.none"))
    assert not list(tmp_path.glob("*.part"))


def test_only_not_found_marks_ocean(tmp_path, monkeypatch):
    def unavailable(*args, **kwargs):
        raise urllib.error.HTTPError("https://example.invalid", 404, "Not Found", None, None)
    monkeypatch.setattr(dem.urllib.request, "urlopen", unavailable)
    assert dem.fetch(34, 126, tmp_path) is None
    assert (tmp_path / f"{dem.tile_name(34, 126)}.none").exists()


def test_invalid_download_does_not_replace_original(tmp_path, monkeypatch):
    original = write_dem(tmp_path, [[1, 2], [3, 4]])
    before = original.read_bytes()
    monkeypatch.setattr(dem.urllib.request, "urlopen", lambda *a, **k: io.BytesIO(b"not a raster"))
    with pytest.raises(rasterio.errors.RasterioIOError):
        dem.fetch(34, 126, tmp_path, refresh=True)
    assert original.read_bytes() == before


def test_build_uses_nodata_as_zero_and_preserves_other_tiles(tmp_path):
    original = write_dem(tmp_path / "raw", [[-9999, 100], [100, 100]], nodata=-9999)
    out = tmp_path / "tiles"
    unrelated = out / "12/123/456.png"
    unrelated.parent.mkdir(parents=True)
    unrelated.write_bytes(b"preserve")
    assert dem.build([original], (126, 34, 127, 35), (8, 8), out) > 0
    for path in out.glob("8/*/*.png"):
        with Image.open(path) as image:
            rgb = np.asarray(image).astype(float)
            values = rgb[..., 0] * 256 + rgb[..., 1] + rgb[..., 2] / 256 - 32768
            assert values.min() >= 0
            assert values.max() <= 100
    assert unrelated.read_bytes() == b"preserve"
    original = write_dem(tmp_path / "raw", [[0, 0], [0, 0]], nodata=-9999)
    dem.build([original], (126, 34, 127, 35), (8, 8), out)
    for path in out.glob("8/*/*.png"):
        with Image.open(path) as image:
            assert np.all(np.asarray(image) == np.array([128, 0, 0]))


def test_partial_rebuild_preserves_other_sources_in_same_xyz_tile(tmp_path):
    folder, out = tmp_path / "raw", tmp_path / "tiles"
    west = write_dem(folder, [[100, 100], [100, 100]], lon=126)
    east = write_dem(folder, [[300, 300], [300, 300]], lon=127)
    assert dem.build([west, east], (126, 34, 128, 35), (5, 5), out) > 0
    before = {path: dem._read_png(path) for path in out.glob("5/*/*.png")}
    assert sum(np.count_nonzero(values == 300) for values in before.values()) > 0

    west = write_dem(folder, [[200, 200], [200, 200]], lon=126)
    dem.build([west], (126, 34, 127, 35), (5, 5), out)
    for path, original in before.items():
        updated = dem._read_png(path)
        np.testing.assert_array_equal(updated[original == 300], original[original == 300])
        np.testing.assert_array_equal(updated[original == 100], np.full(np.count_nonzero(original == 100), 200))

    west = write_dem(folder, [[-9999, -9999], [-9999, -9999]], lon=126, nodata=-9999)
    dem.build([west], (126, 34, 127, 35), (5, 5), out)
    for path, original in before.items():
        updated = dem._read_png(path)
        assert np.all(updated[original == 100] == 0)
        np.testing.assert_array_equal(updated[original == 300], original[original == 300])
    dem.build([], (126, 34, 128, 35), (5, 5), out)
    for path, original in before.items():
        np.testing.assert_array_equal(dem._read_png(path)[original == 300], original[original == 300])


def test_clean_builds_reproduce_identical_png_hashes(tmp_path):
    original = write_dem(tmp_path / "raw", [[-10.25, -9999], [100.5, 300]], nodata=-9999)
    results = []
    for folder in (tmp_path / "first", tmp_path / "second"):
        written = dem.build([original], (126, 34, 127, 35), (8, 8), folder)
        assert type(written) is int
        hashes = {path.relative_to(folder).as_posix(): hashlib.sha256(path.read_bytes()).hexdigest()
                  for path in folder.glob("8/*/*.png")}
        assert written == len(hashes) > 0
        results.append(hashes)
    assert results[0] == results[1]


@pytest.mark.parametrize("downloaded_at", [None, "2026-10-21T12:34:56+09:00"])
def test_main_manifest_records_only_completed_run_and_public_inputs(tmp_path, monkeypatch, downloaded_at):
    raw, out = tmp_path / "raw", tmp_path / "tiles"
    original = write_dem(raw / "copernicus_dem30", [[10, 20], [30, 40]])
    if downloaded_at is not None:
        original.with_suffix(".json").write_text(json.dumps({
            "downloaded_at": downloaded_at, "url": "private-value", "path": str(tmp_path),
        }), encoding="utf-8")
    missing = raw / "copernicus_dem30" / (dem.tile_name(34, 127) + ".none")
    missing.write_text("fixture", encoding="utf-8")
    unrelated = out / "12/1/1.png"
    unrelated.parent.mkdir(parents=True)
    unrelated.write_bytes(b"preserve")
    def unexpected_download(*args, **kwargs):
        raise AssertionError("캐시가 있는데 다운로드를 요청했습니다")
    monkeypatch.setattr(dem.urllib.request, "urlopen", unexpected_download)

    assert dem.main(["--raw-dir", str(raw), "--out-dir", str(out),
                     "--bounds", "126", "34", "128", "35", "--zoom", "8", "8"]) == 0
    manifest_text = (out / "latest-build.json").read_text(encoding="utf-8")
    manifest = json.loads(manifest_text)
    assert manifest["scope"] == "this_completed_run_only"
    assert manifest["source_version"] == dem.SOURCE_VERSION
    assert manifest["attribution"] == dem.ATTRIBUTION
    assert manifest["encoding"] == "terrarium" and manifest["tile_size"] == 256
    assert manifest["bounds"] == [126, 34, 128, 35]
    assert manifest["zoom"] == {"min": 8, "max": 8}
    assert datetime.fromisoformat(manifest["generated_at"]).utcoffset().total_seconds() == 0
    assert manifest["sources"] == [{
        "filename": original.name, "sha256": hashlib.sha256(original.read_bytes()).hexdigest(),
        "url": dem.URL.format(n=original.stem),
        "downloaded_at": "2026-10-21T03:34:56+00:00" if downloaded_at else None,
    }]
    assert manifest["missing_cells"] == [{"lat": 34, "lon": 127, "filename": missing.name}]
    x0, x1, y0, y1 = dem.tile_range((126, 34, 128, 35), 8)
    written = len(list(out.glob("8/*/*.png")))
    assert manifest["tile_counts"] == {"png": written, "ocean_skipped": (x1-x0+1)*(y1-y0+1)-written}
    assert str(tmp_path) not in manifest_text and "private-value" not in manifest_text
    assert unrelated.read_bytes() == b"preserve"
    assert not list(out.glob("*.tmp"))


@pytest.mark.parametrize("failure", ["inputs", "build", "publish"])
def test_failed_main_preserves_previous_completion_manifest(tmp_path, monkeypatch, failure):
    raw, out = tmp_path / "raw", tmp_path / "tiles"
    original = write_dem(raw / "copernicus_dem30", [[10, 20], [30, 40]])
    out.mkdir()
    completion = out / "latest-build.json"
    completion.write_bytes(b"previous completion")
    build_calls = []
    if failure == "inputs":
        original.with_suffix(".json").write_text("invalid json", encoding="utf-8")
        def unexpected_build(*args, **kwargs):
            build_calls.append(1)
            raise AssertionError("입력 명세 확인 전에 생성을 시작했습니다")
        monkeypatch.setattr(dem, "build", unexpected_build)
    elif failure == "build":
        def failed_build(*args, **kwargs):
            raise dem.LoadError("fixture failure")
        monkeypatch.setattr(dem, "build", failed_build)
    else:
        original_replace = Path.replace
        def failed_publish(path, target):
            if Path(target) == completion:
                raise OSError("fixture failure")
            return original_replace(path, target)
        monkeypatch.setattr(Path, "replace", failed_publish)

    assert dem.main(["--raw-dir", str(raw), "--out-dir", str(out),
                     "--bounds", "126", "34", "127", "35", "--zoom", "8", "8"]) == 1
    assert completion.read_bytes() == b"previous completion"
    assert not list(out.glob("*.tmp"))
    assert not build_calls


def test_download_only_does_not_publish_tile_completion(tmp_path, monkeypatch):
    raw, out = tmp_path / "raw", tmp_path / "tiles"
    write_dem(raw / "copernicus_dem30", [[10, 20], [30, 40]])
    out.mkdir()
    completion = out / "latest-build.json"
    completion.write_bytes(b"previous completion")
    def unexpected_build(*args, **kwargs):
        raise AssertionError("원본 준비만 요청했는데 타일 생성을 시작했습니다")
    monkeypatch.setattr(dem, "_source_manifest", unexpected_build)
    monkeypatch.setattr(dem, "build", unexpected_build)
    assert dem.main(["--raw-dir", str(raw), "--out-dir", str(out),
                     "--bounds", "126", "34", "127", "35", "--download-only"]) == 0
    assert completion.read_bytes() == b"previous completion"


def test_main_records_ocean_skips_when_no_png_is_written(tmp_path):
    raw, out = tmp_path / "raw", tmp_path / "tiles"
    cache = raw / "copernicus_dem30"
    cache.mkdir(parents=True)
    (cache / (dem.tile_name(34, 126) + ".none")).write_text("fixture", encoding="utf-8")
    assert dem.main(["--raw-dir", str(raw), "--out-dir", str(out),
                     "--bounds", "126", "34", "127", "35", "--zoom", "8", "8"]) == 0
    manifest = json.loads((out / "latest-build.json").read_text(encoding="utf-8"))
    x0, x1, y0, y1 = dem.tile_range((126, 34, 127, 35), 8)
    assert manifest["sources"] == []
    assert manifest["tile_counts"] == {"png": 0, "ocean_skipped": (x1-x0+1)*(y1-y0+1)}
    assert not list(out.glob("*/*/*.png"))


def test_statistics_ignore_zero_nodata_but_keep_negative_land(tmp_path):
    write_dem(tmp_path, [[0, 10], [-10, 20]])
    assert elevation.region_stats(elevation.Tiles(tmp_path), polygon()) == [-10.0, 20.0, 20.0, 3]
    write_dem(tmp_path, [[np.nan, -9999], [0, 12]], nodata=-9999)
    assert elevation.region_stats(elevation.Tiles(tmp_path), polygon()) == [12.0, 12.0, 12.0, 1]


def test_missing_source_fails_instead_of_creating_partial_statistics(tmp_path):
    with pytest.raises(elevation.LoadError):
        elevation.region_stats(elevation.Tiles(tmp_path), polygon())


def test_parent_mean_is_cell_weighted_and_partial_parent_is_untouched():
    regions = [("SIDO", "SIDO", None), ("SGG", "SGG", "SIDO"),
               ("A", "EMD", "SGG"), ("B", "EMD", "SGG")]
    stats = {"A": [10, 30, 40, 2]}
    assert elevation.aggregate_parents(regions, stats) == []
    stats["B"] = [100, 100, 100, 1]
    assert elevation.aggregate_parents(regions, stats) == ["SGG", "SIDO"]
    assert elevation.row("SGG", stats["SGG"], elevation.SOURCE_PARENT)[1:5] == (10, 100, 46.7, 3)
    assert all(len(value) <= 200 for value in (elevation.SOURCE, elevation.SOURCE_TOUCH, elevation.SOURCE_PARENT))


def seed_regions(db):
    for code, level, parent, shape in [("S", "SIDO", None, polygon()), ("P", "SGG", "S", polygon()),
                                      ("A", "EMD", "P", polygon(east=126.5)),
                                      ("B", "EMD", "P", polygon(west=126.5))]:
        db.execute("""INSERT INTO admin_region(code,name,full_name,level,parent_code,geom,source)
            VALUES (%s,%s,%s,%s,%s,ST_Multi(ST_SetSRID(ST_GeomFromGeoJSON(%s),4326)),%s)""",
                   (code, code, code, level, parent, json.dumps(shape), "fixture"))


def test_elevation_upsert_and_partial_parent_preservation(db, tmp_path):
    seed_regions(db)
    write_dem(tmp_path / "copernicus_dem30", [[10, 100], [30, 100]])
    assert elevation.load_elevations(db, tmp_path) == 4
    assert db.execute("SELECT mean_m,cells FROM region_elevation WHERE region_code='P'").fetchone() == (60, 4)
    write_dem(tmp_path / "copernicus_dem30", [[50, 100], [70, 100]])
    assert elevation.load_elevations(db, tmp_path, ["A"]) == 1
    assert db.execute("SELECT mean_m,cells FROM region_elevation WHERE region_code='A'").fetchone() == (60, 2)
    assert db.execute("SELECT mean_m,cells FROM region_elevation WHERE region_code='P'").fetchone() == (60, 4)
    assert elevation.load_elevations(db, tmp_path) == 4
    assert db.execute("SELECT mean_m,cells FROM region_elevation WHERE region_code='P'").fetchone() == (80, 4)
    assert db.execute("SELECT count(*) FROM region_elevation").fetchone()[0] == 4
    assert db.execute("SELECT provider FROM data_source WHERE code='ELEVATION'").fetchone()[0]


def test_elevation_missing_input_preserves_database(db, tmp_path):
    seed_regions(db)
    db.execute("INSERT INTO region_elevation VALUES ('A',1,1,1,1,'existing')")
    with pytest.raises(elevation.LoadError):
        elevation.load_elevations(db, tmp_path)
    assert db.execute("SELECT mean_m,source FROM region_elevation WHERE region_code='A'").fetchone() == (1, "existing")
