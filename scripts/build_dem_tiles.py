"""Copernicus GLO-30 공개 COG를 받아 Terrarium 고도 타일을 만든다.

    python scripts/build_dem_tiles.py --bounds 126 34 127 35 --zoom 10 10
    python scripts/build_dem_tiles.py --bounds 126 34 127 35 --download-only

원본은 data/raw/copernicus_dem30, 결과는 data/tiles/dem에 둔다.
전국 기본 범위는 원본 수십 개와 다수의 타일을 만들므로 소량 확인에는 --bounds를 쓴다.
"""

import argparse
from contextlib import ExitStack
from datetime import datetime, timezone
import hashlib
import json
import math
from pathlib import Path
import shutil
import sys
import tempfile
import urllib.error
import urllib.request

import numpy as np
from PIL import Image
import rasterio
from rasterio.transform import from_bounds
from rasterio.warp import reproject, Resampling

from load_data import LoadError, RAW, ROOT, _Parser, log


BOUNDS = (124.5, 33.0, 132.0, 38.7)
URL = "https://copernicus-dem-30m.s3.amazonaws.com/{n}/{n}.tif"
SOURCE_URL = "https://registry.opendata.aws/copernicus-dem/"
SOURCE_VERSION = "Copernicus DEM GLO-30 (2021 release)"
ATTRIBUTION = ("© DLR e.V. 2010-2014 and © Airbus Defence and Space GmbH 2014-2018 "
               "provided under COPERNICUS by the European Union and ESA; all rights reserved.")
WEB_MERCATOR_HALF = 20037508.342789244


def tile_name(lat, lon):
    return (f"Copernicus_DSM_COG_10_{'N' if lat >= 0 else 'S'}{abs(lat):02d}_00_"
            f"{'E' if lon >= 0 else 'W'}{abs(lon):03d}_00_DEM")


def checked_bounds(bounds):
    west, south, east, north = bounds
    if (not all(math.isfinite(v) for v in bounds) or not -180 <= west < east <= 180
            or not -85.05112878 <= south < north <= 85.05112878):
        raise LoadError("범위는 서·남·동·북 순서의 유효한 위경도여야 합니다")
    return west, south, east, north


def source_cells(bounds):
    west, south, east, north = checked_bounds(bounds)
    return [(lat, lon) for lat in range(math.floor(south), math.ceil(north))
            for lon in range(math.floor(west), math.ceil(east))]


def _atomic_text(path, value):
    with tempfile.NamedTemporaryFile(dir=path.parent, suffix=".tmp", delete=False) as stream:
        temporary = Path(stream.name)
    try:
        temporary.write_text(value, encoding="utf-8")
        temporary.replace(path)
    finally:
        temporary.unlink(missing_ok=True)


def fetch(lat, lon, cache, refresh=False):
    """완성·검증된 원본만 캐시에 교체한다. 404만 해양 조각 부재로 기록한다."""
    cache = Path(cache)
    cache.mkdir(parents=True, exist_ok=True)
    name = tile_name(lat, lon)
    path, missing = cache / f"{name}.tif", cache / f"{name}.none"
    if not refresh:
        if path.is_file():
            return path
        if missing.is_file():
            return None
    with tempfile.NamedTemporaryFile(dir=cache, suffix=".part", delete=False) as stream:
        temporary = Path(stream.name)
    try:
        request = urllib.request.Request(URL.format(n=name), headers={"User-Agent": "Terre-data-loader/1.0"})
        try:
            with urllib.request.urlopen(request, timeout=120) as response, temporary.open("wb") as stream:
                shutil.copyfileobj(response, stream)
        except urllib.error.HTTPError as exc:
            if exc.code != 404 or path.exists():
                raise LoadError("DEM 원본 요청에 실패했습니다. 기존 원본은 보존했습니다") from exc
            _atomic_text(missing, "공개 저장소에서 해당 조각이 없음(HTTP 404)\n")
            return None
        with rasterio.open(temporary) as src:
            if src.crs != rasterio.crs.CRS.from_epsg(4326) or src.count != 1 or not src.width or not src.height:
                raise LoadError("DEM 원본의 좌표계 또는 래스터 구성이 예상과 다릅니다")
            if not (src.bounds.left <= lon + 0.01 and src.bounds.right >= lon + 0.99
                    and src.bounds.bottom <= lat + 0.01 and src.bounds.top >= lat + 0.99):
                raise LoadError("DEM 원본의 범위가 요청한 조각과 다릅니다")
            src.read(1)  # 헤더만 정상이고 픽셀 블록이 잘린 다운로드도 교체 전에 거른다.
        temporary.replace(path)
        missing.unlink(missing_ok=True)
        _atomic_text(path.with_suffix(".json"), json.dumps({
            "dataset": SOURCE_VERSION, "url": URL.format(n=name),
            "downloaded_at": datetime.now(timezone.utc).isoformat(), "attribution": ATTRIBUTION,
        }, ensure_ascii=False, indent=2))
        return path
    finally:
        temporary.unlink(missing_ok=True)


def tile_range(bounds, zoom):
    west, south, east, north = checked_bounds(bounds)
    count = 2 ** zoom
    def y(latitude):
        return (1 - math.asinh(math.tan(math.radians(latitude))) / math.pi) / 2 * count
    return (max(0, math.floor((west + 180) / 360 * count)),
            min(count - 1, math.ceil((east + 180) / 360 * count) - 1),
            max(0, math.floor(y(north))), min(count - 1, math.ceil(y(south)) - 1))


def _source_manifest(paths):
    sources = []
    for path in paths:
        metadata_path = path.with_suffix(".json")
        metadata = json.loads(metadata_path.read_text(encoding="utf-8")) if metadata_path.is_file() else {}
        downloaded_at = metadata.get("downloaded_at")
        if downloaded_at is not None:
            timestamp = datetime.fromisoformat(downloaded_at)
            downloaded_at = timestamp.astimezone(timezone.utc).isoformat() if timestamp.tzinfo else None
        with path.open("rb") as stream:
            digest = hashlib.file_digest(stream, "sha256").hexdigest()
        sources.append({"filename": path.name, "sha256": digest,
                        "url": URL.format(n=path.stem), "downloaded_at": downloaded_at})
    return sources


def terrarium(heights):
    values = np.clip(np.nan_to_num(heights, nan=0.0), -32768, 32767.99609375) + 32768.0
    whole = np.floor(values)
    return np.stack((np.floor(whole / 256), whole % 256, np.floor((values - whole) * 256)), axis=-1).astype(np.uint8)


def _write_png(path, heights):
    path.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.NamedTemporaryFile(dir=path.parent, suffix=".png", delete=False) as stream:
        temporary = Path(stream.name)
    try:
        Image.fromarray(terrarium(heights)).save(temporary, format="PNG", optimize=True)
        temporary.replace(path)
    finally:
        temporary.unlink(missing_ok=True)


def _read_png(path):
    if not path.exists():
        return np.zeros((256, 256), dtype=np.float32)
    with Image.open(path) as image:
        if image.mode != "RGB" or image.size != (256, 256):
            raise LoadError("기존 DEM 타일의 형식이 예상과 다릅니다. 기존 파일은 보존합니다")
        values = np.asarray(image, dtype=np.float32)
    return values[..., 0] * 256 + values[..., 1] + values[..., 2] / 256 - 32768


def build(paths, bounds, zooms, out):
    """조각 전체를 합친 거대 배열 대신, 출력 타일 한 장씩 재투영한다."""
    out = Path(out)
    written = 0
    with ExitStack() as stack:
        sources = [stack.enter_context(rasterio.open(path)) for path in paths]
        for zoom in range(zooms[0], zooms[1] + 1):
            count = 2 ** zoom
            step = 2 * WEB_MERCATOR_HALF / count
            x0, x1, y0, y1 = tile_range(bounds, zoom)
            for x in range(x0, x1 + 1):
                west, east = x / count * 360 - 180, (x + 1) / count * 360 - 180
                for y in range(y0, y1 + 1):
                    north = math.degrees(math.atan(math.sinh(math.pi * (1 - 2 * y / count))))
                    south = math.degrees(math.atan(math.sinh(math.pi * (1 - 2 * (y + 1) / count))))
                    left, top = -WEB_MERCATOR_HALF + x * step, WEB_MERCATOR_HALF - y * step
                    transform = from_bounds(left, top - step, left + step, top, 256, 256)
                    path = out / str(zoom) / str(x) / f"{y}.png"
                    heights = _read_png(path)
                    longitudes = west + (np.arange(256) + 0.5) / 256 * (east - west)
                    latitudes = np.degrees(np.arctan(np.sinh(
                        np.pi * (1 - 2 * (y + (np.arange(256) + 0.5) / 256) / count))))
                    for src in sources:
                        if (src.bounds.right <= west or src.bounds.left >= east
                                or src.bounds.top <= south or src.bounds.bottom >= north):
                            continue
                        part = np.full((256, 256), np.nan, dtype=np.float32)
                        reproject(rasterio.band(src, 1), part, src_transform=src.transform,
                                  src_crs=src.crs, src_nodata=src.nodata, dst_transform=transform,
                                  dst_crs="EPSG:3857", dst_nodata=np.nan, resampling=Resampling.average)
                        # 부분 재생성에서도 다른 원본이 담당하던 픽셀은 기존 PNG에서 보존한다.
                        covered = ((latitudes[:, None] >= src.bounds.bottom)
                                   & (latitudes[:, None] < src.bounds.top)
                                   & (longitudes[None, :] >= src.bounds.left)
                                   & (longitudes[None, :] < src.bounds.right))
                        heights[covered] = np.nan_to_num(part[covered], nan=0.0)
                    # 새 해양 타일은 생략하되 기존 타일은 0m로 교체해 오래된 지형을 남기지 않는다.
                    if np.any(np.abs(heights) > 0.5) or path.exists():
                        _write_png(path, heights)
                        written += 1
            log(f"DEM {zoom}단계까지 {written}장 저장")
    return written


def main(argv=None):
    parser = _Parser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--raw-dir", type=Path, default=RAW)
    parser.add_argument("--out-dir", type=Path, default=ROOT / "data/tiles/dem")
    parser.add_argument("--bounds", type=float, nargs=4, default=BOUNDS, metavar=("WEST", "SOUTH", "EAST", "NORTH"))
    parser.add_argument("--zoom", type=int, nargs=2, default=(5, 12), metavar=("MIN", "MAX"))
    parser.add_argument("--refresh", action="store_true", help="선택 범위 원본만 다시 받기")
    parser.add_argument("--download-only", action="store_true", help="원본만 받기")
    try:
        args = parser.parse_args(argv)
        checked_bounds(args.bounds)
        if not 0 <= args.zoom[0] <= args.zoom[1] <= 14:
            raise LoadError("확대 단계는 0~14 범위에서 MIN ≤ MAX여야 합니다")
        cells = source_cells(args.bounds)
        x0, x1, y0, y1 = tile_range(args.bounds, args.zoom[1])
        log(f"DEM 원본 최대 {len(cells)}개, 최고 확대 단계 {(x1 - x0 + 1) * (y1 - y0 + 1)}칸 처리")
        paths, missing_cells = [], []
        for index, (lat, lon) in enumerate(cells, 1):
            path = fetch(lat, lon, args.raw_dir / "copernicus_dem30", args.refresh)
            if path:
                paths.append(path)
            else:
                missing_cells.append({"lat": lat, "lon": lon, "filename": tile_name(lat, lon) + ".none"})
            log(f"DEM 원본 {index}/{len(cells)} 확인")
        if not args.download_only:
            manifest = {
                "scope": "this_completed_run_only", "source_version": SOURCE_VERSION,
                "attribution": ATTRIBUTION, "encoding": "terrarium", "tile_size": 256,
                "bounds": list(args.bounds), "zoom": {"min": args.zoom[0], "max": args.zoom[1]},
                "sources": _source_manifest(paths), "missing_cells": missing_cells,
            }
            candidates = 0
            for zoom in range(args.zoom[0], args.zoom[1] + 1):
                x0, x1, y0, y1 = tile_range(args.bounds, zoom)
                candidates += (x1 - x0 + 1) * (y1 - y0 + 1)
            written = build(paths, args.bounds, args.zoom, args.out_dir)
            manifest["generated_at"] = datetime.now(timezone.utc).isoformat()
            manifest["tile_counts"] = {"png": written, "ocean_skipped": candidates - written}
            args.out_dir.mkdir(parents=True, exist_ok=True)
            _atomic_text(args.out_dir / "latest-build.json", json.dumps(manifest, ensure_ascii=False, indent=2))
        return 0
    except LoadError as exc:
        print(f"DEM 처리 실패: {exc}", file=sys.stderr)
    except Exception:
        print("DEM 처리 실패: 원본 응답·파일·출력 경로를 확인하세요. 완성된 기존 파일은 보존합니다", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
