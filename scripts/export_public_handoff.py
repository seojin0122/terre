"""가공된 공개 자료 5개 표만 읽어, 기존 서버 행을 보존하는 반입 묶음을 만든다.

    python scripts/export_public_handoff.py --env-file .env --out-dir data/processed/public-handoff

새 폴더에 PostgreSQL text COPY 파일·apply.sql·manifest.json·SHA256SUMS를 만든다.
회사 기준표와 업무 자료는 읽지 않는다.
"""

from datetime import datetime, timezone
import hashlib
import json
from pathlib import Path
import sys

from load_data import ROOT, SRC_COAST, SRC_ENDANGERED, SRC_SPECIES, LoadError, _Parser, _settings, connect


SPECIES = ("ktsn", "korean_name", "scientific_name", "taxon_group", "endangered_grade",
           "red_list", "iucn", "endemic", "photo_url", "photo_credit", "source", "photo_page")
CANDIDATE = ("region_code", "ktsn", "species_name", "grade", "source_kind", "source_label",
             "source_ref", "quote", "mention_count", "observed_year", "license", "extractor")
ELEVATION = ("region_code", "min_m", "max_m", "mean_m", "cells", "source")
SOURCES = ("code", "name", "provider", "license", "as_of", "used_for", "url", "sort")
SOURCE_CODES = ("SPECIES_LIST", "ENDANGERED", "COASTLINE", "GBIF", "SPECIES_PHOTO", "ELEVATION")
BUNDLE_FORMAT = "terre-public-handoff/2"
COPY_SETTINGS = {"format": "text", "encoding": "UTF-8", "delimiter": "tab", "header": False,
                 "null": r"\N", "escape": "PostgreSQL text COPY", "geometry": "EWKB hex"}
TABLES = {
    "species": ("species-public.copy", SPECIES,
                "source IN (%s, %s)", (SRC_SPECIES, SRC_SPECIES + " · " + SRC_ENDANGERED), "ktsn"),
    "coastline": ("coastline-public.copy", ("geom", "source"), "source = %s", (SRC_COAST,), "id"),
    "species_candidate": ("gbif-candidates.copy", CANDIDATE,
                          "source_kind='PUBLIC_RECORD' AND source_label='GBIF 공개 관측 자료' "
                          "AND extractor='public-record:gbif/2' AND project_id IS NULL", (), "id"),
    "region_elevation": ("region-elevation.copy", ELEVATION, "true", (), "region_code"),
    "data_source": ("data-source-public.copy", SOURCES, "code = ANY(%s)", (list(SOURCE_CODES),), "code"),
}


def digest(path):
    with Path(path).open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def apply_sql(counts):
    """SQL 본문에는 코드 내부 상수와 행 수만 쓰며, 자료 값은 별도 파일로 읽는다."""
    lines = ["\\set ON_ERROR_STOP on", "BEGIN;", "SET LOCAL lock_timeout = '15s';",
             "LOCK TABLE species, coastline, species_candidate, region_elevation, data_source "
             "IN SHARE ROW EXCLUSIVE MODE;"]
    for table, (filename, columns, _, _, _) in TABLES.items():
        names = ",".join(columns)
        lines.extend([f"CREATE TEMP TABLE stage_{table} ON COMMIT DROP AS "
                      f"SELECT {names} FROM {table} WITH NO DATA;",
                      f"\\copy stage_{table} ({names}) FROM '{filename}' WITH (FORMAT text, ENCODING 'UTF8')"])
    lines.append("DO $handoff$ BEGIN")
    for table in TABLES:
        lines.append(f"IF (SELECT count(*) FROM stage_{table}) <> {int(counts[table])} "
                     f"THEN RAISE EXCEPTION '공개 자료 행 수 불일치: {table}'; END IF;")
    lines.append("""
IF EXISTS (SELECT 1 FROM stage_species WHERE ktsn IS NULL OR btrim(ktsn)='' OR korean_name IS NULL
    OR btrim(korean_name)='' OR source IS NULL OR source NOT IN (
    '국립생물자원관 2025 국가생물종목록 v1.0 (공공누리 3유형)',
    '국립생물자원관 2025 국가생물종목록 v1.0 (공공누리 3유형) · 국립생물자원관 한국의 멸종위기종 (2024-12-31)')
    OR endangered_grade IS NOT NULL AND endangered_grade NOT IN ('I','II')
    OR NOT ((photo_url IS NULL AND photo_credit IS NULL AND photo_page IS NULL)
         OR (photo_url LIKE 'https://%' AND btrim(photo_credit)<>'' AND photo_page LIKE 'https://%'
             AND photo_url IS NOT NULL AND photo_credit IS NOT NULL AND photo_page IS NOT NULL)))
    OR EXISTS (SELECT 1 FROM stage_species GROUP BY ktsn HAVING count(*)>1)
THEN RAISE EXCEPTION '생물종 공개 출처·필수 값·중복 검사 실패'; END IF;
IF EXISTS (SELECT 1 FROM stage_coastline WHERE geom IS NULL OR ST_SRID(geom)<>5179
    OR GeometryType(geom)<>'MULTILINESTRING' OR ST_IsEmpty(geom) OR NOT ST_IsValid(geom)
    OR source IS NULL OR source<>'행정경계(SGIS) 합집합 테두리로 만든 해안선 근사 (휴전선 내륙 구간 제외)')
    OR EXISTS (SELECT 1 FROM stage_coastline a JOIN stage_coastline b ON a.ctid<b.ctid
        AND a.source=b.source AND a.geom && b.geom AND ST_Equals(a.geom,b.geom))
THEN RAISE EXCEPTION '해안선 출처·도형·중복 검사 실패'; END IF;
IF EXISTS (SELECT 1 FROM stage_region_elevation e LEFT JOIN admin_region r ON r.code=e.region_code
    WHERE r.code IS NULL OR e.source IS NULL OR btrim(e.source)='' OR e.source NOT LIKE 'GLO-30%'
    OR e.cells IS NULL OR e.cells<0
    OR (e.cells=0 AND (e.min_m IS NOT NULL OR e.mean_m IS NOT NULL OR e.max_m IS NOT NULL))
    OR (e.cells>0 AND (e.min_m IS NULL OR e.mean_m IS NULL OR e.max_m IS NULL
        OR e.min_m::text IN ('NaN','Infinity','-Infinity') OR e.mean_m::text IN ('NaN','Infinity','-Infinity')
        OR e.max_m::text IN ('NaN','Infinity','-Infinity') OR e.min_m>e.mean_m OR e.mean_m>e.max_m)))
    OR EXISTS (SELECT 1 FROM stage_region_elevation GROUP BY region_code HAVING count(*)>1)
THEN RAISE EXCEPTION '지역 고도 참조·수치·중복 검사 실패'; END IF;
IF EXISTS (SELECT 1 FROM stage_species_candidate c LEFT JOIN admin_region r ON r.code=c.region_code
    WHERE r.code IS NULL OR r.level<>'EMD' OR c.ktsn IS NULL OR c.species_name IS NULL
    OR btrim(c.species_name)='' OR c.grade IS NULL OR c.grade NOT IN ('I','II')
    OR c.source_kind IS DISTINCT FROM 'PUBLIC_RECORD' OR c.source_label IS DISTINCT FROM 'GBIF 공개 관측 자료'
    OR c.extractor IS DISTINCT FROM 'public-record:gbif/2' OR c.source_ref IS NULL
    OR c.source_ref !~ '^https://(doi[.]org/10[.]15468/dl[.][a-z0-9]+|www[.]gbif[.]org/occurrence/download/[A-Za-z0-9_-]+)$'
    OR c.license IS NULL OR c.license NOT IN ('CC0','CC BY') OR c.mention_count IS NULL OR c.mention_count<=0
    OR c.observed_year IS NULL OR c.observed_year NOT BETWEEN 1 AND extract(year FROM current_date)::int
    OR c.quote IS NULL OR c.quote !~ '수집 [0-9]{4}-[0-9]{2}-[0-9]{2}'
    OR c.quote !~ '입력 SHA256 [0-9a-f]{64}'
    OR NOT EXISTS (SELECT 1 FROM species s WHERE s.ktsn=c.ktsn)
       AND NOT EXISTS (SELECT 1 FROM stage_species s WHERE s.ktsn=c.ktsn))
    OR EXISTS (SELECT 1 FROM stage_species_candidate GROUP BY region_code,species_name,source_kind,source_label,source_ref
               HAVING count(*)>1)
THEN RAISE EXCEPTION 'GBIF 공개 후보 출처·참조·근거·중복 검사 실패'; END IF;
IF EXISTS (SELECT 1 FROM stage_data_source WHERE code IS NULL OR code NOT IN
    ('SPECIES_LIST','ENDANGERED','COASTLINE','GBIF','SPECIES_PHOTO','ELEVATION')
    OR name IS NULL OR btrim(name)='' OR provider IS NULL OR btrim(provider)=''
    OR license IS NULL OR btrim(license)='' OR used_for IS NULL OR btrim(used_for)='' OR sort IS NULL)
    OR EXISTS (SELECT 1 FROM stage_data_source GROUP BY code HAVING count(*)>1)
THEN RAISE EXCEPTION '공개 출처 허용 목록·필수 값·중복 검사 실패'; END IF;
IF EXISTS (SELECT required.code FROM (
    SELECT 'SPECIES_LIST' code WHERE EXISTS (SELECT 1 FROM stage_species)
    UNION SELECT 'ENDANGERED' WHERE EXISTS (SELECT 1 FROM stage_species WHERE endangered_grade IS NOT NULL)
    UNION SELECT 'SPECIES_PHOTO' WHERE EXISTS (SELECT 1 FROM stage_species WHERE photo_url IS NOT NULL)
    UNION SELECT 'COASTLINE' WHERE EXISTS (SELECT 1 FROM stage_coastline)
    UNION SELECT 'GBIF' WHERE EXISTS (SELECT 1 FROM stage_species_candidate)
    UNION SELECT 'ELEVATION' WHERE EXISTS (SELECT 1 FROM stage_region_elevation)
) required WHERE NOT EXISTS (SELECT 1 FROM stage_data_source d WHERE d.code=required.code)
             AND NOT EXISTS (SELECT 1 FROM data_source d WHERE d.code=required.code))
THEN RAISE EXCEPTION '반입 자료에 필요한 공개 출처가 없습니다'; END IF;
END $handoff$;
""")
    for table in ("species", "region_elevation", "data_source"):
        columns = ",".join(TABLES[table][1])
        key = {"species": "ktsn", "region_elevation": "region_code", "data_source": "code"}[table]
        lines.append(f"INSERT INTO {table} ({columns}) SELECT {columns} FROM stage_{table} "
                     f"ON CONFLICT ({key}) DO NOTHING;")
    lines.append("""
INSERT INTO coastline (geom,source)
SELECT s.geom,s.source FROM stage_coastline s WHERE NOT EXISTS (
    SELECT 1 FROM coastline c WHERE c.source=s.source AND c.geom && s.geom AND ST_Equals(c.geom,s.geom));
""")
    columns = ",".join(CANDIDATE)
    lines.append(f"INSERT INTO species_candidate ({columns},status) SELECT {columns},'UNREVIEWED' "
                 "FROM stage_species_candidate ON CONFLICT ON CONSTRAINT uk_species_candidate_source DO NOTHING;")
    lines.append("COMMIT;")
    return "\n".join(lines) + "\n"


def export_public(conn, output):
    output = Path(output)
    if output.exists():
        raise LoadError("반입 폴더가 이미 있습니다. 새 폴더를 지정하세요")
    output.mkdir(parents=True, mode=0o700)
    tables = {}
    # 같은 스냅샷의 건수·자료만 반출한다. 실수로 쓰기 쿼리가 추가돼도 DB에서 거절한다.
    with conn.transaction():
        conn.execute("SET TRANSACTION ISOLATION LEVEL REPEATABLE READ, READ ONLY")
        for table, (filename, columns, where, params, order) in TABLES.items():
            with conn.cursor() as cur:
                cur.execute(f"SELECT count(*) FROM {table} WHERE {where}", params)
                count = cur.fetchone()[0]
                query = f"COPY (SELECT {','.join(columns)} FROM {table} WHERE {where} ORDER BY {order}) "
                # 물리 줄 안의 CR/LF와 역슬래시를 PG가 이스케이프해 psql의 \. 종료 표식과 구분한다.
                query += "TO STDOUT WITH (FORMAT text, ENCODING 'UTF8')"
                path = output / filename
                with path.open("wb") as stream, cur.copy(query, params) as copy:
                    for block in copy:
                        stream.write(block)
                tables[table] = {"file": filename, "columns": list(columns), "rows": count,
                                 "bytes": path.stat().st_size, "sha256": digest(path)}
    (output / "apply.sql").write_text(apply_sql({table: item["rows"] for table, item in tables.items()}),
                                      encoding="utf-8", newline="\n")
    manifest = {"format": BUNDLE_FORMAT, "generated_at": datetime.now(timezone.utc).isoformat(),
                "scope": "공개 자료만. 기존 행 보존, 신규 GBIF 후보 UNREVIEWED. 회사·업무·검토 이력 제외",
                "copy": COPY_SETTINGS,
                "tables": tables}
    (output / "manifest.json").write_text(json.dumps(manifest, ensure_ascii=False, indent=2) + "\n",
                                          encoding="utf-8", newline="\n")
    (output / "README.txt").write_text(
        "서버 반입 폴더에서 SHA256SUMS의 해시 검사가 모두 성공한 뒤 실행합니다.\n"
        "v2는 PostgreSQL text COPY 형식입니다. CSV v1 묶음은 새 폴더로 다시 반출하세요.\n"
        "*.copy를 편집하거나 CSV로 변환하지 마세요. 같은 폴더를 작업 디렉터리로 사용하세요.\n"
        "sha256sum -c SHA256SUMS\n"
        "psql -X -v ON_ERROR_STOP=1 -f apply.sql\n"
        "실패하면 연결을 종료하여 전체 트랜잭션을 롤백합니다. 기존 행의 갱신·삭제는 하지 않습니다.\n"
        "사진은 신규 species 행의 3개 필드이며 기존 종의 사진 보완은 하지 않습니다.\n",
        encoding="utf-8", newline="\n")
    files = sorted(path for path in output.iterdir() if path.is_file())
    (output / "SHA256SUMS").write_text("".join(f"{digest(path)}  {path.name}\n" for path in files),
                                       encoding="utf-8", newline="\n")
    return manifest


def verify_bundle(folder):
    folder = Path(folder)
    expected = {entry[0] for entry in TABLES.values()} | {"apply.sql", "manifest.json", "README.txt"}
    try:
        entries = (folder / "SHA256SUMS").read_text(encoding="utf-8").splitlines()
        checksums = dict((name, sha) for sha, name in (line.split("  ", 1) for line in entries))
        if len(entries) != len(checksums) or set(checksums) != expected:
            raise ValueError
        if any(len(sha) != 64 or digest(folder / name) != sha for name, sha in checksums.items()):
            raise ValueError
        manifest = json.loads((folder / "manifest.json").read_text(encoding="utf-8"))
        if (manifest["format"] != BUNDLE_FORMAT or manifest.get("copy") != COPY_SETTINGS
                or set(manifest["tables"]) != set(TABLES)):
            raise ValueError
        for table, (filename, columns, _, _, _) in TABLES.items():
            item = manifest["tables"][table]
            if item["file"] != filename or item["columns"] != list(columns) or item["sha256"] != checksums[filename]:
                raise ValueError
        return manifest
    except (OSError, ValueError, KeyError, TypeError) as exc:
        raise LoadError("반입 묶음의 파일·해시·매니페스트 검사가 실패했습니다") from exc


def main(argv=None):
    parser = _Parser(description=__doc__)
    parser.add_argument("--env-file", type=Path, default=ROOT / ".env")
    parser.add_argument("--out-dir", type=Path, required=True)
    parser.add_argument("--verify", action="store_true", help="기존 반입 묶음의 해시만 확인(DB 연결 없음)")
    try:
        args = parser.parse_args(argv)
        if args.verify:
            verify_bundle(args.out_dir)
        else:
            with connect(_settings(args.env_file)) as conn:
                export_public(conn, args.out_dir)
            verify_bundle(args.out_dir)
        print("공개 반입 묶음의 파일·해시 검사를 마쳤습니다")
        return 0
    except LoadError as exc:
        print(f"공개 자료 반출 실패: {exc}", file=sys.stderr)
    except Exception:
        print("공개 자료 반출 실패: DB·스키마·출력 폴더를 확인하세요. 미완성 묶음은 적용하지 마세요", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
