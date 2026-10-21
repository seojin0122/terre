"""받아 둔 GBIF SIMPLE_CSV ZIP/TSV 또는 ktsn.json 폴더를 종·행정동 후보로 적재한다.

GBIF 계정으로 국내 관측 자료를 내려받은 뒤 다운로드 DOI와 수집일을 함께 지정한다.
발견(PRESENT/DETECTED), CC0·CC BY, 유효 연도·좌표, 알려진 위치 오차 5 km 이하만 사용한다.
정확한 좌표는 임시 테이블에서만 쓰고 후보에는 집계와 출처만 남긴다.
"""

import argparse
from collections import Counter, defaultdict
from contextlib import contextmanager
import csv
from datetime import date
import hashlib
import io
import json
import math
from pathlib import Path
import re
import sys
from zipfile import ZipFile

from load_data import LoadError, RAW, ROOT, _settings, _source, _temp, connect, log


SOURCE_LABEL = "GBIF 공개 관측 자료"
EXTRACTOR = "public-record:gbif/2"
MAX_UNCERTAINTY_M = 5000


def license_of(value):
    """허용한 Creative Commons 정식 URL·GBIF 표준 코드만 인식한다."""
    value = str(value or "").strip().lower().rstrip("/")
    if value in {"cc0_1_0", "cc0"} or re.fullmatch(
            r"https?://creativecommons\.org/publicdomain/zero/1\.0(?:/legalcode)?", value):
        return "CC0"
    if value in {"cc_by_4_0", "cc by"} or re.fullmatch(
            r"https?://creativecommons\.org/licenses/by/(?:[1-4]\.0)(?:/legalcode)?", value):
        return "CC BY"
    return None


def _normalized(value):
    return " ".join(str(value or "").split()).casefold()


def _number(value):
    if isinstance(value, bool) or value in (None, ""):
        raise ValueError
    result = float(value)
    if not math.isfinite(result):
        raise ValueError
    return result


def _provenance(source_ref, collected_on):
    if len(source_ref) > 100 or not re.fullmatch(r"https://(?:doi\.org/10\.15468/dl\.[a-z0-9]+|"
                        r"www\.gbif\.org/occurrence/download/[A-Za-z0-9_-]+)", source_ref):
        raise LoadError("GBIF 다운로드 DOI 또는 공개 다운로드 페이지 주소가 필요합니다")
    try:
        if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", collected_on):
            raise ValueError
        collected = date.fromisoformat(collected_on)
        if collected > date.today():
            raise ValueError
    except (ValueError, TypeError) as exc:
        raise LoadError("수집일은 오늘 이전의 YYYY-MM-DD 형식이어야 합니다") from exc
    return collected.isoformat()


def input_files(raw):
    raw = Path(raw)
    files = sorted(raw.glob("*.json")) if raw.is_dir() else [raw]
    if not files or any(not path.is_file() for path in files):
        raise LoadError("받아 둔 GBIF 입력 파일이 없습니다")
    if any(path.suffix.lower() not in {".json", ".csv", ".tsv", ".zip"} for path in files):
        raise LoadError("GBIF 입력은 JSON 폴더, SIMPLE_CSV ZIP 또는 탭 구분 CSV/TSV입니다")
    return files


def input_digest(files):
    digest = hashlib.sha256()
    for path in files:
        # JSON 파일명은 KTSN 연결의 일부이므로 내용과 함께 지문에 포함한다.
        digest.update(path.name.encode("utf-8") + b"\0")
        with path.open("rb") as stream:
            for chunk in iter(lambda: stream.read(1024 * 1024), b""):
                digest.update(chunk)
    return digest.hexdigest()


@contextmanager
def _csv_stream(path):
    if path.suffix.lower() == ".zip":
        with ZipFile(path) as archive:
            names = [name for name in archive.namelist() if name.lower().endswith((".csv", ".tsv"))]
            if len(names) != 1:
                raise LoadError("GBIF ZIP에는 SIMPLE_CSV 파일이 하나 있어야 합니다")
            with archive.open(names[0]) as binary, io.TextIOWrapper(binary, encoding="utf-8-sig", newline="") as stream:
                yield stream
    else:
        with path.open(encoding="utf-8-sig", newline="") as stream:
            yield stream


def records(files):
    """입력 형식만 통일한다. 원본 행과 좌표를 로그에 출력하지 않는다."""
    for path in files:
        if path.suffix.lower() == ".json":
            data = json.loads(path.read_text(encoding="utf-8-sig"))
            if not isinstance(data, dict) or not isinstance(data.get("records"), list):
                raise LoadError("GBIF JSON에는 records 배열이 필요합니다")
            if not re.fullmatch(r"[0-9]{1,20}", path.stem):
                raise LoadError("GBIF JSON 파일명은 KTSN 숫자여야 합니다")
            for record in data["records"]:
                if not isinstance(record, dict):
                    raise LoadError("GBIF 기록 형식이 잘못되었습니다")
                yield path.stem, record
        else:
            with _csv_stream(path) as stream:
                reader = csv.DictReader(stream, delimiter="\t")
                required = {"gbifID", "decimalLatitude", "decimalLongitude", "year", "license", "datasetKey",
                            "coordinateUncertaintyInMeters", "occurrenceStatus"}
                if not reader.fieldnames or not required.issubset(reader.fieldnames) or not (
                        {"species", "scientificName"} & set(reader.fieldnames)):
                    raise LoadError("GBIF SIMPLE_CSV 필수 열을 찾을 수 없습니다")
                for record in reader:
                    yield None, record


def accepted_records(files, species_rows, dropped):
    by_ktsn = {row[0] for row in species_rows}
    by_name = defaultdict(set)
    for ktsn, scientific_name in species_rows:
        if scientific_name:
            by_name[_normalized(scientific_name)].add(ktsn)
    seen = set()
    for ktsn, record in records(files):
        license_name = license_of(record.get("license"))
        if not license_name:
            dropped["라이선스 불허·불명"] += 1
            continue
        # GBIF의 PRESENT와 새 이름 DETECTED만 발견 근거다. 빈 값도 발견으로 추정하지 않는다.
        if str(record.get("occurrenceStatus") or "").strip().upper() not in {"PRESENT", "DETECTED"}:
            dropped["부재 관측·발견 상태 불명"] += 1
            continue
        if str(record.get("hasGeospatialIssues", "")).lower() == "true":
            dropped["공간 품질 문제"] += 1
            continue
        country = str(record.get("countryCode") or "").upper()
        if country and country != "KR":
            dropped["국내 기록 아님"] += 1
            continue
        try:
            year = _number(record.get("year"))
            lat, lng = _number(record.get("decimalLatitude")), _number(record.get("decimalLongitude"))
            uncertainty = _number(record.get("coordinateUncertaintyInMeters"))
            if year != int(year) or not 1 <= year <= date.today().year:
                raise ValueError
            if not (-90 <= lat <= 90 and -180 <= lng <= 180 and 0 <= uncertainty <= MAX_UNCERTAINTY_M):
                raise ValueError
        except (ValueError, TypeError, OverflowError):
            dropped["연도·좌표·위치 오차 불명 또는 범위 초과"] += 1
            continue
        if ktsn is None:
            matched = set()
            for name in (record.get("species"), record.get("scientificName")):
                matched.update(by_name.get(_normalized(name), set()))
            ktsn = next(iter(matched)) if len(matched) == 1 else None
        if ktsn not in by_ktsn:
            dropped["보호종 학명 연결 불가·모호"] += 1
            continue
        dataset = str(record.get("datasetKey") or "").strip()
        if not dataset:
            dropped["데이터셋 출처 없음"] += 1
            continue
        record_id = str(record.get("gbifID") or record.get("key") or "")
        if not record_id:
            record_id = hashlib.sha256(json.dumps(
                [ktsn, lat, lng, int(year), dataset], separators=(",", ":")).encode()).hexdigest()
        if record_id in seen:
            dropped["중복 기록"] += 1
            continue
        seen.add(record_id)
        yield ktsn, lat, lng, int(year), dataset, license_name


def load_gbif(conn, raw, source_ref, collected_on, dry_run=False):
    collected_on = _provenance(source_ref, collected_on)
    files = input_files(raw)
    digest = input_digest(files)
    dropped = Counter()
    with conn.cursor() as cur:
        cur.execute("SELECT count(*) FROM admin_region WHERE level='EMD'")
        if not cur.fetchone()[0]:
            raise LoadError("GBIF 적재 전에 행정동 경계를 적재해야 합니다")
        cur.execute("SELECT ktsn, scientific_name FROM species WHERE endangered_grade IS NOT NULL")
        species_rows = cur.fetchall()
        if not species_rows:
            raise LoadError("GBIF 적재 전에 국가생물종·멸종위기종 목록을 적재해야 합니다")
        _temp(cur, "load_gbif_record", "ktsn text, lat float8, lng float8, yr int, dataset text, lic text")
        count = 0
        with cur.copy("COPY load_gbif_record FROM STDIN") as copy:
            for row in accepted_records(files, species_rows, dropped):
                copy.write_row(row)
                count += 1
        _temp(cur, "load_gbif_aggregate", "region_code text, ktsn text, species_name text, grade text, "
              "n int, last_year int, datasets int, lic text")
        cur.execute("""
            INSERT INTO load_gbif_aggregate
            SELECT r.code, s.ktsn, s.korean_name, s.endangered_grade, count(*)::int,
                max(g.yr), count(DISTINCT g.dataset)::int,
                CASE WHEN bool_or(g.lic='CC BY') THEN 'CC BY' ELSE 'CC0' END
            FROM load_gbif_record g JOIN species s ON s.ktsn=g.ktsn
            JOIN LATERAL (
                SELECT code FROM admin_region WHERE level='EMD'
                    AND ST_Covers(geom, ST_SetSRID(ST_MakePoint(g.lng,g.lat),4326))
                ORDER BY code LIMIT 1
            ) r ON true
            GROUP BY r.code,s.ktsn,s.korean_name,s.endangered_grade
        """)
        candidates = cur.rowcount
        summary = {"accepted": count, "candidates": candidates, "dropped": dict(dropped)}
        if dry_run:
            return summary
        cur.execute("""
            INSERT INTO species_candidate (region_code,ktsn,species_name,grade,source_kind,source_label,
                source_ref,quote,mention_count,observed_year,license,extractor,status)
            SELECT region_code,ktsn,species_name,grade,'PUBLIC_RECORD',%s,%s,
                'GBIF.org 관측 ' || n || '건 · 마지막 ' || last_year || '년 · 데이터셋 ' || datasets ||
                '개 · 수집 ' || %s || ' · 입력 SHA256 ' || %s,n,last_year,lic,%s,'UNREVIEWED'
            FROM load_gbif_aggregate
            ON CONFLICT (region_code,species_name,source_kind,source_label,source_ref) DO UPDATE SET
                ktsn=EXCLUDED.ktsn,grade=EXCLUDED.grade,quote=EXCLUDED.quote,
                mention_count=EXCLUDED.mention_count,observed_year=EXCLUDED.observed_year,
                license=EXCLUDED.license,extractor=EXCLUDED.extractor
        """, (SOURCE_LABEL, source_ref, collected_on, digest, EXTRACTOR))
        _source(cur, "GBIF", "GBIF 공개 생물종 관측 기록", "GBIF.org 및 원 데이터셋 제공기관",
                "CC0 · CC BY(허용 기록만)", collected_on,
                "종·행정동별 근거 검토 후보(정확 좌표 미보관)", source_ref)
        # COPY에 사용한 정확 좌표는 성공 시에도 영구 테이블에 남기지 않는다.
        cur.execute("DROP TABLE load_gbif_record")
    return summary


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--raw", type=Path, default=RAW / "gbif")
    parser.add_argument("--source-ref", required=True, help="GBIF 다운로드 DOI 또는 공개 다운로드 페이지 주소")
    parser.add_argument("--collected-on", required=True, help="자료를 받은 날짜 YYYY-MM-DD")
    parser.add_argument("--env-file", type=Path, default=ROOT / ".env")
    parser.add_argument("--dry-run", action="store_true")
    try:
        args = parser.parse_args(argv)
        _provenance(args.source_ref, args.collected_on)
        input_files(args.raw)
        with connect(_settings(args.env_file)) as conn:
            summary = load_gbif(conn, args.raw, args.source_ref, args.collected_on, args.dry_run)
            if args.dry_run:
                conn.rollback()
        log(f"허용 기록 {summary['accepted']}건 · 종·행정동 후보 {summary['candidates']}개")
        for reason, count in summary["dropped"].items():
            log(f"제외: {reason} {count}건")
        log("미리보기 완료: DB 변경 없음" if args.dry_run else "GBIF 후보 적재 완료: 검토 상태 보존")
        return 0
    except LoadError as exc:
        print(f"GBIF 적재 실패: {exc}", file=sys.stderr)
    except Exception:
        print("GBIF 적재 실패: 입력 형식·DB 연결·스키마를 확인하세요. 이번 실행은 롤백했습니다", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
