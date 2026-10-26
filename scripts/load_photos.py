"""Wikidata·Wikimedia Commons에서 멸종위기종 사진 URL과 출처를 적재한다.

    python scripts/load_photos.py --limit 1 --dry-run
    python scripts/load_photos.py --refresh

사진 파일은 받지 않는다. 응답은 data/raw/wikimedia에 보관하며 사진별 이용조건을 확인한다.
"""

import argparse
from datetime import date, datetime, timezone
import hashlib
import html
import json
import os
from pathlib import Path
import re
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request

from load_data import RAW, ROOT, LoadError, _Parser, _settings, _source, connect, log


USER_AGENT = "TerreDataLoader/1.0 (https://lab.ssafy.com/s15-final/S15P31C107; species photo attribution)"
THUMB_HOSTS = {"upload.wikimedia.org", "thumb.wikimedia.org"}
LICENSE = re.compile(
    r"(?:CC0(?: 1\.0)?|CC BY(?:-SA)?(?: (?:[1-4]\.0|2\.5))?|Public domain(?: mark)?|PDM(?: 1\.0)?|PD|KOGL Type 1)",
    re.IGNORECASE,
)


def clean(value, limit=None):
    value = re.sub(r"\s+", " ", html.unescape(re.sub(r"<[^>]*>", "", value or ""))).strip()
    return value if limit is None else value[:limit]


def allowed_license(label, url=""):
    label = clean(label)
    if not LICENSE.fullmatch(label):
        return False
    if not url:
        return True
    try:
        parsed = urllib.parse.urlparse(url)
        if (parsed.scheme not in {'http', 'https'} or parsed.username is not None
                or parsed.password is not None
                or parsed.port not in {None, 443 if parsed.scheme == 'https' else 80}):
            return False
    except ValueError:
        return False
    path = parsed.path.rstrip("/")
    if parsed.hostname in {"creativecommons.org", "www.creativecommons.org"}:
        cc = re.fullmatch(r"CC (BY(?:-SA)?)(?: ([1-4]\.0|2\.5))?", label, re.IGNORECASE)
        link = re.fullmatch(r"/licenses/(by(?:-sa)?)/([1-4]\.0|2\.5)(?:/[a-z]{2})?", path)
        if cc:
            return bool(link and cc[1].lower() == link[1] and (cc[2] is None or cc[2] == link[2]))
        if label.upper().startswith('CC0'):
            return path == '/publicdomain/zero/1.0'
        return bool(re.fullmatch(r"Public domain(?: mark)?|PDM(?: 1\.0)?|PD", label, re.IGNORECASE)
                    and path == '/publicdomain/mark/1.0')
    return (label.lower() == 'kogl type 1' and parsed.hostname in {"www.kogl.or.kr", "kogl.or.kr"}
            and path == "/info/licenseType1.do")


def cached_json(url, cache_dir, refresh=False):
    path = Path(cache_dir) / (hashlib.sha256(url.encode()).hexdigest() + ".json")
    if path.is_file() and not refresh:
        try:
            data = json.loads(path.read_text(encoding="utf-8"))
            if not isinstance(data, dict) or "error" in data:
                raise ValueError
            return data
        except (OSError, UnicodeError, ValueError):
            raise LoadError("사진 응답 캐시를 읽을 수 없습니다. --refresh로 다시 받으세요") from None
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept": "application/json"})
    for attempt in range(3):
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                data = json.loads(response.read(10_000_001).decode("utf-8"))
            if not isinstance(data, dict) or "error" in data:
                raise ValueError
            break
        except urllib.error.HTTPError as exc:
            if exc.code not in {429, 500, 502, 503, 504} or attempt == 2:
                raise LoadError("사진 제공 API 요청이 거절되거나 일시 중단되었습니다") from None
        except (urllib.error.URLError, OSError):
            if attempt == 2:
                raise LoadError("사진 제공 API에 연결할 수 없습니다") from None
        except (UnicodeError, ValueError):
            raise LoadError("사진 제공 API 응답 형식이 잘못되었습니다") from None
        time.sleep(2 * (attempt + 1))
    path.parent.mkdir(parents=True, exist_ok=True)
    temporary = None
    try:
        with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", dir=path.parent, delete=False) as stream:
            temporary = Path(stream.name)
            json.dump(data, stream, ensure_ascii=False)
        os.replace(temporary, path)
    finally:
        if temporary is not None:
            temporary.unlink(missing_ok=True)
    time.sleep(1)
    return data


def images_by_name(names, cache_dir, refresh=False):
    images = {}
    names = sorted(set(names))
    for offset in range(0, len(names), 40):
        values = " ".join(json.dumps(name, ensure_ascii=False) for name in names[offset:offset + 40])
        query = ("SELECT ?name ?image WHERE { VALUES ?name { " + values
                 + " } ?item wdt:P225 ?name; wdt:P18 ?image. } ORDER BY ?name ?image")
        url = "https://query.wikidata.org/sparql?" + urllib.parse.urlencode({"query": query, "format": "json"})
        data = cached_json(url, cache_dir, refresh)
        try:
            bindings = data["results"]["bindings"]
            if not isinstance(bindings, list):
                raise ValueError
            for binding in bindings:
                name = binding["name"]["value"]
                image = binding["image"]["value"]
                if name not in names or not isinstance(image, str):
                    raise ValueError
                filename = urllib.parse.unquote(image.rsplit("/", 1)[-1])
                if filename and not any(char in filename for char in "|\n\r"):
                    images.setdefault(name, filename.replace(" ", "_"))
        except (KeyError, TypeError, ValueError):
            raise LoadError("Wikidata 사진 검색 응답 형식이 잘못되었습니다") from None
    return images


def file_info(files, cache_dir, refresh=False):
    result = {}
    files = sorted(set(files))
    for offset in range(0, len(files), 40):
        chunk = files[offset:offset + 40]
        url = "https://commons.wikimedia.org/w/api.php?" + urllib.parse.urlencode({
            "action": "query", "format": "json", "prop": "imageinfo", "iiprop": "url|extmetadata|timestamp|sha1",
            "iiurlwidth": 360, "redirects": 1, "maxlag": 5,
            "titles": "|".join("File:" + filename for filename in chunk),
        })
        data = cached_json(url, cache_dir, refresh)
        try:
            query = data["query"]
            aliases = {}
            for change in query.get("normalized", []) + query.get("redirects", []):
                aliases[change["from"].removeprefix("File:").replace(" ", "_")] = (
                    change["to"].removeprefix("File:").replace(" ", "_"))
            for page in query["pages"].values():
                details = page.get("imageinfo")
                if not details:
                    continue
                info = details[0]
                metadata = info.get("extmetadata", {})
                license_name = clean(metadata.get("LicenseShortName", {}).get("value", ""))
                license_url = metadata.get("LicenseUrl", {}).get("value", "")
                thumb, source = info.get("thumburl"), info.get("descriptionurl")
                if not thumb or not source:
                    continue
                thumb_url, source_url = urllib.parse.urlparse(thumb), urllib.parse.urlparse(source)
                if (thumb_url.scheme != "https" or thumb_url.hostname not in THUMB_HOSTS
                        or source_url.scheme != "https" or source_url.hostname != "commons.wikimedia.org"
                        or any(url.username is not None or url.password is not None or url.port not in {None, 443}
                               for url in (thumb_url, source_url))):
                    raise ValueError
                filename = page["title"].removeprefix("File:").replace(" ", "_")
                result[filename] = {"thumb": thumb, "page": source, "license": license_name,
                                    "allowed": allowed_license(license_name, license_url),
                                    "artist": clean(metadata.get("Artist", {}).get("value", "")),
                                    "license_url": license_url, "file": filename,
                                    "sha1": info.get('sha1'), "timestamp": info.get('timestamp')}
            for original in chunk:
                canonical = original
                seen = set()
                while canonical in aliases and canonical not in seen:
                    seen.add(canonical)
                    canonical = aliases[canonical]
                if canonical in result:
                    result[original] = result[canonical]
        except (KeyError, IndexError, TypeError, AttributeError, ValueError):
            raise LoadError("Wikimedia Commons 사진 정보 응답 형식이 잘못되었습니다") from None
    return result


def _digest(value):
    return hashlib.sha256(json.dumps(value, ensure_ascii=False, sort_keys=True,
                                     separators=(',', ':')).encode('utf-8')).hexdigest()


def photo_snapshot(conn):
    with conn.cursor() as cur:
        cur.execute('SELECT ktsn,photo_url,photo_credit,photo_page FROM species ORDER BY ktsn')
        rows = cur.fetchall()
    photos = [row for row in rows if any(value is not None for value in row[1:])]
    sha = _digest(photos)
    return {'species_count': len(rows), 'species_identity_sha256': _digest([row[0] for row in rows]),
            'photo_rows': len(photos), 'photo_sha256': sha, 'data_version': 'species-photo-' + sha[:16]}


def write_report(path, report):
    path = Path(path)
    path.parent.mkdir(parents=True, exist_ok=True)
    temporary = None
    try:
        with tempfile.NamedTemporaryFile(mode='w', encoding='utf-8', dir=path.parent, delete=False) as stream:
            temporary = Path(stream.name)
            json.dump(report, stream, ensure_ascii=False, indent=2)
            stream.write('\n')
        os.replace(temporary, path)
    finally:
        if temporary is not None:
            temporary.unlink(missing_ok=True)


def load_photos(conn, cache_dir=RAW / "wikimedia", *, limit=None, refresh=False, dry_run=False, audit=None):
    if limit is not None and (isinstance(limit, bool) or not isinstance(limit, int) or limit < 1):
        raise LoadError("사진 조회 한도는 1 이상의 정수여야 합니다")
    with conn.cursor() as cur:
        sql = ("SELECT ktsn, scientific_name FROM species WHERE endangered_grade IS NOT NULL "
               "AND scientific_name IS NOT NULL AND btrim(scientific_name) <> '' ORDER BY ktsn")
        cur.execute(sql + (" LIMIT %s" if limit else ""), (limit,) if limit else ())
        rows = cur.fetchall()
    if not rows:
        raise LoadError('사진 조회 대상이 없습니다. 생물종 목록·학명·보호등급 적재를 먼저 확인하세요')
    names = [row[1] for row in rows]
    images = images_by_name(names, cache_dir, refresh)
    info = file_info(images.values(), cache_dir, refresh)
    counts = {"selected": len(rows), "updated": 0, "excluded": 0, "unavailable": 0}
    records = []
    with conn.cursor() as cur:
        for ktsn, name in rows:
            photo = info.get(images.get(name))
            if not photo:
                counts["unavailable"] += 1
            elif not photo["allowed"] or not photo["artist"]:
                counts["excluded"] += 1
            else:
                counts["updated"] += 1
                records.append({'ktsn': ktsn, **{key: photo.get(key) for key in (
                    'thumb', 'page', 'artist', 'license', 'license_url', 'file', 'sha1', 'timestamp')}})
                if not dry_run:
                    cur.execute("UPDATE species SET photo_url=%s, photo_credit=%s, photo_page=%s WHERE ktsn=%s",
                                (photo["thumb"], f"{photo['artist']} · {photo['license']} · 위키미디어 공용",
                                 photo["page"], ktsn))
        if counts["updated"] and not dry_run:
            _source(cur, "SPECIES_PHOTO", "멸종위기종 사진", "Wikidata · Wikimedia Commons",
                    "사진별 CC0 · CC BY · CC BY-SA · 공공영역 · 공공누리 1유형, 원본 페이지 참고",
                    date.today().isoformat(), "생물종 사진·저작자·이용조건 표시", "https://commons.wikimedia.org/")
    if audit is not None:
        audit.update({'checked_at': datetime.now(timezone.utc).isoformat(), 'dry_run': dry_run,
                      'committed': False, 'counts': counts, 'accepted': records,
                      'batch_sha256': _digest(records), 'database': photo_snapshot(conn)})
    log(f"사진 조회 {len(rows)}종 · 적용 가능 {counts['updated']}종 · 이용조건 제외 {counts['excluded']}종 "
        f"· 사진 없음 {counts['unavailable']}종")
    return counts


def main(argv=None):
    parser = _Parser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--limit", type=int, help="조회할 멸종위기종 수")
    parser.add_argument("--refresh", action="store_true", help="캐시를 다시 받기")
    parser.add_argument("--dry-run", action="store_true", help="응답을 받되 DB는 변경하지 않기")
    parser.add_argument("--cache-dir", type=Path, default=RAW / "wikimedia")
    parser.add_argument("--env-file", type=Path, default=ROOT / ".env")
    parser.add_argument('--report', type=Path, default=ROOT / 'data/processed/species-photo-load.json',
                        help='사진별 출처·라이선스·자료 버전 결과를 저장할 Git 제외 JSON 경로')
    try:
        args = parser.parse_args(argv)
        if args.limit is not None and args.limit < 1:
            raise LoadError("--limit은 1 이상의 정수여야 합니다")
        audit = {}
        with connect(_settings(args.env_file)) as conn:
            load_photos(conn, args.cache_dir, limit=args.limit, refresh=args.refresh, dry_run=args.dry_run, audit=audit)
        # 성공한 커밋만 적용 완료로 기록한다. 보고서 실패를 DB 롤백으로 잘못 안내하지 않는다.
        audit['committed'] = not args.dry_run
        try:
            write_report(args.report, audit)
        except (OSError, ValueError, TypeError):
            print('사진 조회/DB 처리는 완료했지만 결과 보고서를 저장하지 못했습니다', file=sys.stderr)
            return 1
        log("사진 조회만 마쳤습니다. DB는 변경하지 않았습니다" if args.dry_run else "사진 정보를 커밋했습니다")
        return 0
    except LoadError as exc:
        print(f"사진 적재 실패: {exc}", file=sys.stderr)
    except Exception:
        print("사진 적재 실패: DB 연결·스키마 또는 응답 파일을 확인하세요. 이번 실행은 롤백했습니다", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
