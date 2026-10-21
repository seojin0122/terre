"""기존 행정구역과 Copernicus 원본으로 region_elevation을 갱신한다.

    python scripts/build_region_elevation.py --region-code 행정동코드 --env-file .env

원본 다운로드는 build_dem_tiles.py --download-only로 먼저 한다. 일부 원본이 없으면
DB를 갱신하지 않는다. --region-code를 생략하면 전체 행정동과 상위 구역을 계산한다.
"""

import argparse
from datetime import datetime
import functools
import json
import math
from pathlib import Path
import sys
from zoneinfo import ZoneInfo

import numpy as np
import rasterio
from rasterio.features import bounds as geometry_bounds, geometry_mask
from rasterio.windows import Window, transform as window_transform

from build_dem_tiles import ATTRIBUTION, SOURCE_URL, SOURCE_VERSION, source_cells, tile_name
from load_data import LoadError, RAW, ROOT, _Parser, _settings, _source, connect, log


SOURCE = "GLO-30 30m; 0m·결측 제외; 경계 내 칸 중심. " + ATTRIBUTION
SOURCE_TOUCH = "GLO-30 30m; 0m·결측 제외; 작은 경계 접촉 칸. " + ATTRIBUTION
SOURCE_PARENT = "GLO-30; 하위 구역 칸 수 가중 평균. " + ATTRIBUTION


class Tiles:
    def __init__(self, folder):
        self.folder = Path(folder)

    @functools.lru_cache(maxsize=2)
    def get(self, lat, lon):
        name = tile_name(lat, lon)
        path = self.folder / f"{name}.tif"
        if not path.is_file():
            if (self.folder / f"{name}.none").is_file():
                return None
            raise LoadError("행정구역을 덮는 DEM 원본이 없습니다. 원본 다운로드 범위를 확인하세요")
        with rasterio.open(path) as src:
            if src.crs != rasterio.crs.CRS.from_epsg(4326) or src.transform.a <= 0 or src.transform.e >= 0:
                raise LoadError("DEM 좌표계 또는 격자 방향이 예상과 다릅니다")
            values, transform, nodata = src.read(1), src.transform, src.nodata
        land = np.isfinite(values) & (values != 0)
        if nodata is not None:
            land &= values != nodata
        return values, land, transform


def region_stats(tiles, geometry, all_touched=False):
    box = geometry_bounds(geometry)
    xmin, ymin, xmax, ymax = box
    result = [math.inf, -math.inf, 0.0, 0]
    for lat, lon in source_cells(box):
        tile = tiles.get(lat, lon)
        if tile is None:
            continue
        values, land, transform = tile
        c0 = max(0, math.floor((xmin - transform.c) / transform.a))
        c1 = min(values.shape[1], math.ceil((xmax - transform.c) / transform.a))
        r0 = max(0, math.floor((ymax - transform.f) / transform.e))
        r1 = min(values.shape[0], math.ceil((ymin - transform.f) / transform.e))
        if c0 >= c1 or r0 >= r1:
            continue
        window = Window(c0, r0, c1 - c0, r1 - r0)
        inside = geometry_mask([geometry], out_shape=(r1 - r0, c1 - c0),
                               transform=window_transform(window, transform),
                               all_touched=all_touched, invert=True)
        selected = values[r0:r1, c0:c1][inside & land[r0:r1, c0:c1]].astype(np.float64)
        if selected.size:
            result[0] = min(result[0], float(selected.min()))
            result[1] = max(result[1], float(selected.max()))
            result[2] += float(selected.sum())
            result[3] += int(selected.size)
    return result


def row(code, stats, source):
    low, high, total, cells = stats
    if cells == 0:
        return code, None, None, None, 0, source
    return code, round(low, 1), round(high, 1), round(total / cells, 1), cells, source


def aggregate_parents(regions, stats):
    """이번 실행에서 자식 전체를 계산한 상위 구역만 갱신한다."""
    added = []
    for level, child_level in (("SGG", "EMD"), ("SIDO", "SGG")):
        for code, current_level, _ in regions:
            if current_level != level:
                continue
            children = [c for c, child_lv, parent in regions if child_lv == child_level and parent == code]
            if not children or any(child not in stats for child in children):
                continue
            values = [stats[child] for child in children]
            stats[code] = [min(value[0] for value in values), max(value[1] for value in values),
                           math.fsum(value[2] for value in values), sum(value[3] for value in values)]
            added.append(code)
    return added


def load_elevations(conn, raw_dir=RAW, region_codes=None):
    tiles = Tiles(Path(raw_dir) / "copernicus_dem30")
    with conn.cursor() as cur:
        cur.execute("SELECT code, level, parent_code FROM admin_region")
        regions = cur.fetchall()
        selected = set(region_codes or [])
        if selected - {code for code, level, _ in regions if level == "EMD"}:
            raise LoadError("--region-code에는 등록된 행정동(EMD) 코드만 지정할 수 있습니다")
        cur.execute("SELECT code, ST_AsGeoJSON(geom) FROM admin_region WHERE level='EMD'")
        geometries = [(code, json.loads(geometry)) for code, geometry in cur.fetchall()
                      if not selected or code in selected]
        if not geometries:
            raise LoadError("계산할 행정동이 없습니다. 행정경계를 먼저 적재하세요")
        stats, sources = {}, {}
        for index, (code, geometry) in enumerate(geometries, 1):
            value = region_stats(tiles, geometry)
            source = SOURCE
            if value[3] == 0:
                value = region_stats(tiles, geometry, all_touched=True)
                source = SOURCE_TOUCH if value[3] else SOURCE
            stats[code], sources[code] = value, source
            if index % 100 == 0:
                log(f"고도 행정동 {index}/{len(geometries)} 계산")
        parents = aggregate_parents(regions, stats)
        sources.update({code: SOURCE_PARENT for code in parents})
        rows = [row(code, value, sources[code]) for code, value in stats.items()]
        cur.executemany("""
            INSERT INTO region_elevation (region_code, min_m, max_m, mean_m, cells, source)
            VALUES (%s, %s, %s, %s, %s, %s)
            ON CONFLICT (region_code) DO UPDATE SET min_m=EXCLUDED.min_m, max_m=EXCLUDED.max_m,
                mean_m=EXCLUDED.mean_m, cells=EXCLUDED.cells, source=EXCLUDED.source
        """, rows)
        date = datetime.now(ZoneInfo("Asia/Seoul")).date().isoformat()
        _source(cur, "ELEVATION", "Copernicus DEM GLO-30", "European Union·ESA·DLR·Airbus",
                "Copernicus DEM License; " + ATTRIBUTION, SOURCE_VERSION + " / 계산 " + date,
                "지역별 고도 통계·지형 타일", SOURCE_URL)
    log(f"고도 {len(geometries)}개 행정동, {len(parents)}개 상위 구역 적재 준비 완료")
    return len(rows)


def main(argv=None):
    parser = _Parser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--raw-dir", type=Path, default=RAW)
    parser.add_argument("--env-file", type=Path, default=ROOT / ".env")
    parser.add_argument("--region-code", action="append", help="한정해서 계산할 행정동 코드(반복 가능)")
    try:
        args = parser.parse_args(argv)
        with connect(_settings(args.env_file)) as conn:
            load_elevations(conn, args.raw_dir, args.region_code)
        log("고도 통계를 커밋했습니다")
        return 0
    except LoadError as exc:
        print(f"고도 적재 실패: {exc}", file=sys.stderr)
    except Exception:
        print("고도 적재 실패: DB·DEM 원본·좌표계를 확인하세요. 이번 실행은 롤백했습니다", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
