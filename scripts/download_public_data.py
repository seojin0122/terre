"""고정 버전의 공개 기준 원본 네 종류를 다운로드한다. 인증키는 사용하지 않는다."""

import hashlib
import http.cookiejar
import json
from pathlib import Path
import shutil
import sys
import tempfile
import urllib.parse
import urllib.request
from zipfile import ZipFile

from load_data import LoadError, RAW, _Parser, log


KBR_PAGE = "https://www.kbr.go.kr/content/view.do?menuKey=799&contentKey=174"
SOURCES = {
    "regions": ("HangJeongDong_ver20260701.geojson",
                "https://raw.githubusercontent.com/vuski/admdongkor/master/ver20260701/HangJeongDong_ver20260701.geojson"),
    "parks": ("national_parks_20231231.zip",
              "https://www.data.go.kr/cmm/cmm/fileDownload.do?atchFileId=FILE_000000003536231&fileDetailSn=1&insertDataPrcus=N"),
    "endangered": ("endangered_species_20241231.csv",
                   "https://www.data.go.kr/cmm/cmm/fileDownload.do?atchFileId=FILE_000000001459282&fileDetailSn=1&insertDataPrcus=N"),
    "species": ("national_species_list_2025_v1.0.xlsx", "https://www.kbr.go.kr/jfile/readDownloadFile.do"),
}
USER_KINDS = {"general": "US", "researcher": "RS", "official": "OF", "company": "CO"}
PURPOSES = {"research": "RE", "education": "ED", "exhibition": "EX", "publication": "PU", "other": "ET"}


def download(opener, url, target, referer=None):
    headers = {"User-Agent": "TerrePublicData/1.0"}
    if referer:
        headers["Referer"] = referer
    with tempfile.NamedTemporaryFile(dir=target.parent, suffix=".part", delete=False) as stream:
        temporary = Path(stream.name)
    try:
        with opener.open(urllib.request.Request(url, headers=headers), timeout=120) as response, temporary.open("wb") as stream:
            if "text/html" in response.headers.get("Content-Type", ""):
                raise LoadError("다운로드 주소에서 데이터 대신 HTML이 반환됐습니다")
            size = 0
            while chunk := response.read(1024 * 1024):
                size += len(chunk)
                if size > 100_000_000:
                    raise LoadError("공개 원본이 예상 최대 크기 100MB를 넘었습니다")
                stream.write(chunk)
        if size < 100:
            raise LoadError("다운로드한 공개 원본이 비어 있거나 너무 작습니다")
        if target.suffix in {".zip", ".xlsx"}:
            with ZipFile(temporary) as archive:
                if archive.testzip() is not None:
                    raise LoadError("다운로드한 압축파일이 손상됐습니다")
        temporary.replace(target)
    finally:
        temporary.unlink(missing_ok=True)


def extract_parks(archive_path, directory):
    """경로가 검증된 GIS 구성 파일만 추출한다."""
    directory = directory.resolve()
    with ZipFile(archive_path) as archive:
        if sum(item.file_size for item in archive.infolist()) > 100_000_000:
            raise LoadError("공원 압축 해제 크기가 예상 범위를 넘었습니다")
        entries = []
        for item in archive.infolist():
            name = item.filename
            if not item.flag_bits & 0x800:
                try:
                    encoded = name.encode("cp437")
                except UnicodeEncodeError:
                    pass  # 런타임이 Unicode 경로 확장 필드를 이미 해석한 경우다.
                else:
                    try:
                        name = encoded.decode("cp949")
                    except UnicodeDecodeError:
                        raise LoadError("공원 압축파일의 파일 이름을 읽을 수 없습니다") from None
            # 다른 운영체제에서도 ZIP의 역슬래시를 디렉터리 구분자로 해석한다.
            name = name.replace("\\", "/")
            relative = Path(name)
            target = (directory / relative).resolve()
            if not target.is_relative_to(directory) or ":" in name:
                raise LoadError("공원 압축파일에 허용하지 않는 경로가 있습니다")
            if item.is_dir() or target.suffix.lower() not in {".shp", ".shx", ".dbf", ".prj", ".cpg", ".sbn", ".sbx"}:
                continue
            entries.append((item, target))
        required = {".shp", ".shx", ".dbf", ".prj"}
        buffer = directory / "공원경계버퍼/BSI_NPK_BBNDR"
        if not required <= {target.suffix.lower() for _, target in entries if target.with_suffix("") == buffer}:
            raise LoadError("국립공원 3km 버퍼의 필수 SHP 구성 파일이 없습니다")
        for item, target in entries:
            target.parent.mkdir(parents=True, exist_ok=True)
            with tempfile.NamedTemporaryFile(dir=target.parent, suffix=".part", delete=False) as stream:
                temporary = Path(stream.name)
            try:
                with archive.open(item) as source, temporary.open("wb") as output:
                    shutil.copyfileobj(source, output)
                temporary.replace(target)
            finally:
                temporary.unlink(missing_ok=True)


def main(argv=None):
    parser = _Parser(description=__doc__)
    parser.add_argument("targets", nargs="*", choices=[*SOURCES, "all"])
    parser.add_argument("--raw-dir", type=Path, default=RAW)
    parser.add_argument("--user-kind", choices=USER_KINDS)
    parser.add_argument("--purpose", choices=PURPOSES)
    parser.add_argument("--refresh", action="store_true")
    try:
        args = parser.parse_args(argv)
        targets = args.targets or ["all"]
        if targets == ["all"]:
            targets = list(SOURCES)
        if "all" in targets or ("species" in targets and not (args.user_kind and args.purpose)):
            raise LoadError("종 목록 다운로드에는 --user-kind와 --purpose를 지정하세요")
        args.raw_dir.mkdir(parents=True, exist_ok=True)
        opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
        manifest = {}
        manifest_path = args.raw_dir / "download-manifest.json"
        if manifest_path.exists():
            previous = json.loads(manifest_path.read_text(encoding="utf-8"))
            if isinstance(previous, dict):
                manifest = previous
        for target_name in targets:
            filename, url = SOURCES[target_name]
            path = args.raw_dir / filename
            if target_name == "species":
                query = urllib.parse.urlencode({"fileId": "ARTICLE_2241", "fileSeq": 1,
                    "userinfo": USER_KINDS[args.user_kind], "purpose": PURPOSES[args.purpose], "menuKey": 799})
                url += "?" + query
            if args.refresh or not path.is_file():
                if target_name == "species":
                    with opener.open(KBR_PAGE, timeout=120) as response:
                        response.read()
                download(opener, url, path, KBR_PAGE if target_name == "species" else None)
            if target_name == "parks":
                extract_parks(path, args.raw_dir / "national_parks_20231231")
            with path.open("rb") as stream:
                digest = hashlib.file_digest(stream, "sha256").hexdigest()
            manifest[target_name] = {"file": filename, "url": url, "bytes": path.stat().st_size, "sha256": digest}
            log(f"공개 원본 {target_name} 준비 완료")
        manifest_path.write_text(json.dumps(manifest, ensure_ascii=False, indent=2), encoding="utf-8")
        return 0
    except LoadError as exc:
        print(f"다운로드 실패: {exc}", file=sys.stderr)
    except Exception:
        print("다운로드 실패: 제공처 응답과 파일 형식을 확인하세요. 기존 완성 원본은 보존했습니다", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
