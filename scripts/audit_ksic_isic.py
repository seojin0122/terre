"""KSIC–ISIC 공식 연결을 대조한다. DB·네트워크 접속이나 자료 적용은 하지 않는다.

회사 원본 실행은 승인된 환경의 담당자가 한다. 열 이름은 확인된 계약 파일로 받는다.
사용법: docs/ksic-isic-audit-104.md
"""

import argparse
from datetime import date, datetime, timezone
import hashlib
from io import BytesIO
import json
import math
from pathlib import Path
import re
import sys
import tempfile
from zipfile import ZipFile

import openpyxl


ROOT = Path(__file__).resolve().parents[1]
MAX_BYTES = 10 * 1024 * 1024
MAX_EXPANDED_BYTES = 100 * 1024 * 1024
MAX_ROWS = 50_000
MAX_COLUMNS = 256
STATES = {"AUTO_MAPPED", "REVIEW_REQUIRED", "UNMAPPED"}
FIELDS = {
    "master": {"ksic_code", "ksic_name", "isic5_code", "isic5_title", "isic4_code",
               "mapping_status", "requires_activity_detail"},
    "summary": {"ksic_code", "candidate_count"},
    "review": {"ksic_code", "isic5_code"},
}
REQUIRED = {
    "master": {"ksic_code", "ksic_name", "isic5_code", "isic5_title"},
    "summary": {"ksic_code", "candidate_count"},
    "review": {"ksic_code"},
}
BASELINE = {
    "sheet_prefix": "04_", "header_row": 1,
    "columns": {"ksic_code": "ksic11_code", "isic4_code": "isic4_code"},
    "optional_columns": {key: key for key in (
        "isic4_name_ko", "isic4_name_en", "encore_match", "encore_row_id", "version", "ref_date")},
}


class AuditError(ValueError):
    """원본 값·경로를 포함하지 않는 실행 오류."""


def digest(value):
    return hashlib.sha256(json.dumps(value, ensure_ascii=False, sort_keys=True,
                                     separators=(",", ":")).encode()).hexdigest()


def read_bytes(path):
    with Path(path).open("rb") as stream:
        content = stream.read(MAX_BYTES + 1)
    if not content or len(content) > MAX_BYTES:
        raise AuditError("입력은 비어 있지 않은 10MiB 이하 파일이어야 합니다")
    return content


def validate_contract(contract):
    if not isinstance(contract, dict) or set(contract) - {*FIELDS, "mapping_status_values", "approved_titles"}:
        raise AuditError("열 계약의 최상위 항목을 확인하세요")
    for role, fields in FIELDS.items():
        spec = contract.get(role)
        if not isinstance(spec, dict) or set(spec) - {"sheet", "header_row", "columns"}:
            raise AuditError("열 계약에는 세 탭의 시트·헤더 행·열 설정이 필요합니다")
        columns = spec.get("columns")
        if (not isinstance(columns, dict) or not REQUIRED[role] <= columns.keys()
                or columns.keys() - fields or not columns
                or any(not isinstance(v, str) or not v.strip() for v in columns.values())
                or len({v.strip() for v in columns.values()}) != len(columns)):
            raise AuditError("필수 열·중복 열 또는 지원하지 않는 열 계약을 확인하세요")
        if not isinstance(spec.get("sheet"), str) or not spec["sheet"].strip():
            raise AuditError("세 탭의 정확한 이름이 필요합니다")
        header = spec.get("header_row", 1)
        if type(header) is not int or not 1 <= header <= 100:
            raise AuditError("헤더 행은 1~100 사이의 정수여야 합니다")
    if len({contract[role]["sheet"] for role in FIELDS}) != len(FIELDS):
        raise AuditError("세 탭은 서로 다른 시트여야 합니다")
    if not {"mapping_status", "requires_activity_detail"} & contract["master"]["columns"].keys():
        raise AuditError("원본의 매핑 상태 또는 사업활동 확인 표시 열이 필요합니다")
    statuses = contract.get("mapping_status_values", {})
    if (not isinstance(statuses, dict) or any(not isinstance(k, str) or not k.strip()
            or not isinstance(v, str) or v not in STATES for k, v in statuses.items())
            or len({k.strip() for k in statuses}) != len(statuses)
            or ("mapping_status" in contract["master"]["columns"] and not statuses)):
        raise AuditError("원본 상태값과 내부 상태의 명시적인 대응이 필요합니다")
    approval = contract.get("approved_titles")
    if approval is not None:
        if (not isinstance(approval, dict)
                or set(approval) != {"official_sha256", "confirmation_reference", "titles"}
                or not isinstance(approval["official_sha256"], str)
                or not re.fullmatch(r"[a-f0-9]{64}", approval["official_sha256"])
                or not isinstance(approval["confirmation_reference"], str)
                or not 1 <= len(approval["confirmation_reference"].strip()) <= 500
                or not isinstance(approval["titles"], dict) or not approval["titles"]):
            raise AuditError("제목 보정에는 원본 지문·회사 확인 근거·코드별 승인 표기가 필요합니다")
        for key, value in approval["titles"].items():
            if (not isinstance(key, str) or not re.fullmatch(r"[0-9]{4}", key)
                    or not isinstance(value, dict) or set(value) != {"source_titles", "approved_title"}
                    or not isinstance(value["source_titles"], list) or not 1 <= len(value["source_titles"]) <= 10
                    or any(not isinstance(v, str) or not 1 <= len(v.strip()) <= 500
                           for v in [*value["source_titles"], value["approved_title"]])
                    or len(set(value["source_titles"])) != len(value["source_titles"])):
                raise AuditError("제목 보정의 코드·원문 허용 목록·승인 제목을 확인하세요")


def issue(errors, role, row, field, code):
    errors.append({"table": role, "row": row, "field": field, "code": code})


def workbook(content):
    with ZipFile(BytesIO(content)) as archive:
        if sum(item.file_size for item in archive.infolist()) > MAX_EXPANDED_BYTES:
            raise AuditError("엑셀의 압축 해제 크기 한도를 넘었습니다")
    return openpyxl.load_workbook(BytesIO(content), read_only=True, data_only=False, keep_links=False)


def table(book, role, spec, errors):
    names = ([name for name in book.sheetnames if name.startswith(spec["sheet_prefix"])]
             if "sheet_prefix" in spec else [name for name in book.sheetnames if name == spec["sheet"]])
    if len(names) != 1:
        issue(errors, role, 0, "", "MISSING_OR_AMBIGUOUS_SHEET")
        return []
    sheet = book[names[0]]
    header_row = spec.get("header_row", 1)
    if sheet.max_column > MAX_COLUMNS or sheet.max_row > MAX_ROWS + header_row:
        issue(errors, role, 0, "", "TABLE_LIMIT")
        return []
    # 일부 내보내기 도구의 잘못된 dimension 때문에 뒤쪽 행이 조용히 잘리지 않게 한다.
    sheet.reset_dimensions()
    iterator = sheet.iter_rows(min_row=header_row, max_col=MAX_COLUMNS + 1)
    headers = next(iterator, ())
    indexes = {}
    for index, cell in enumerate(headers):
        if index >= MAX_COLUMNS and cell.value is not None:
            issue(errors, role, header_row, "", "TABLE_LIMIT")
            return []
        if cell.data_type in {"f", "e"}:
            issue(errors, role, header_row, "", "INVALID_HEADER_CELL")
            return []
        value = str(cell.value).strip() if cell.value is not None else ""
        if value:
            if value in indexes:
                issue(errors, role, header_row, "", "DUPLICATE_HEADER")
                return []
            indexes[value] = index
    missing = False
    for field, name in spec["columns"].items():
        if name.strip() not in indexes:
            issue(errors, role, header_row, field, "MISSING_COLUMN")
            missing = True
    if missing:
        return []
    columns = {field: indexes[name.strip()] for field, name in
               (spec.get("optional_columns", {}) | spec["columns"]).items() if name.strip() in indexes}
    rows = []
    for number, cells in enumerate(iterator, header_row + 1):
        if number > MAX_ROWS + header_row or any(cell.value is not None for cell in cells[MAX_COLUMNS:]):
            issue(errors, role, number, "", "TABLE_LIMIT")
            return []
        if not any(cell.value is not None and str(cell.value).strip() for cell in cells):
            continue
        values = {}
        for field, index in columns.items():
            cell = cells[index] if index < len(cells) else None
            if cell is not None and cell.data_type in {"f", "e"}:
                issue(errors, role, number, field, "INVALID_CELL")
            values[field] = None if cell is None else cell.value
        rows.append((number, values))
    return rows


def text(value):
    return "" if value is None else str(value).strip()


def code(value, width, errors, role, row, field, *, optional=False):
    if optional and not text(value):
        return None
    if isinstance(value, bool) or isinstance(value, float) and (not math.isfinite(value) or not value.is_integer()):
        result = ""
    elif isinstance(value, (int, float)):
        result = str(int(value)).zfill(width)
    else:
        result = text(value).zfill(width)
    if not re.fullmatch(r"[0-9]{" + str(width) + "}", result) or not text(value):
        issue(errors, role, row, field, "INVALID_CODE")
        return None
    return result


def flag(value):
    if type(value) is bool:
        return value
    normal = text(value).lower()
    if normal in {"true", "yes", "y", "1"}:
        return True
    if normal in {"false", "no", "n", "0"}:
        return False
    return None


def count(value):
    if type(value) is int and value >= 0:
        return value
    if isinstance(value, float) and math.isfinite(value) and value.is_integer() and value >= 0:
        return int(value)
    if isinstance(value, str) and re.fullmatch(r"[0-9]+", value.strip()):
        return int(value.strip())
    return None


def resolve_titles(rows, approval, errors):
    if approval is None:
        return rows, []
    resolved, changes, seen = [], [], set()
    for number, row in rows:
        isic = code(row.get("isic5_code"), 4, [], "master", number, "isic5_code", optional=True)
        rule = approval["titles"].get(isic)
        if rule:
            seen.add(isic)
            original = text(row.get("isic5_title"))
            if original not in rule["source_titles"]:
                issue(errors, "master", number, "isic5_title", "UNAPPROVED_TITLE")
            else:
                row = row | {"isic5_title": rule["approved_title"].strip()}
                if original != row["isic5_title"]:
                    changes.append({"row": number, "isic5_code": isic,
                                    "source_title": original, "approved_title": row["isic5_title"]})
        resolved.append((number, row))
    if approval["titles"].keys() - seen:
        issue(errors, "master", 0, "isic5_title", "UNUSED_TITLE_APPROVAL")
    return resolved, changes


def master_groups(rows, contract, errors):
    groups, titles = {}, {}
    for number, row in rows:
        ksic = code(row.get("ksic_code"), 5, errors, "master", number, "ksic_code")
        isic = code(row.get("isic5_code"), 4, errors, "master", number, "isic5_code", optional=True)
        old = code(row.get("isic4_code"), 4, errors, "master", number, "isic4_code", optional=True)
        name, title = text(row.get("ksic_name")), text(row.get("isic5_title"))
        if not name or len(name) > 200:
            issue(errors, "master", number, "ksic_name", "REQUIRED_OR_TOO_LONG")
        if isic and (not title or len(title) > 500) or not isic and title:
            issue(errors, "master", number, "isic5_title", "MISSING_OR_INCONSISTENT_TITLE")
        if ksic is None:
            continue
        group = groups.setdefault(ksic, {"ksic_code": ksic, "ksic_name": name, "candidates": {}, "rows": []})
        if group["ksic_name"] != name:
            issue(errors, "master", number, "ksic_name", "CONFLICTING_NAME")
        if isic:
            if isic in titles and titles[isic] != title:
                issue(errors, "master", number, "isic5_title", "CONFLICTING_NAME")
            titles[isic] = title
            candidate = group["candidates"].setdefault(isic, {
                "isic5_code": isic, "isic5_title": title, "source_rows": [], "isic4_codes": set()})
            candidate["source_rows"].append(number)
            if old:
                candidate["isic4_codes"].add(old)
        group["rows"].append({"row": number, "isic4_code": old,
                              "isic5_code": isic, "mapping_status": text(row.get("mapping_status")) or None,
                              "requires_activity_detail": row.get("requires_activity_detail")})
    statuses = {key.strip(): value for key, value in contract.get("mapping_status_values", {}).items()}
    result = []
    for ksic, group in sorted(groups.items()):
        candidates = [value | {"isic4_codes": sorted(value["isic4_codes"])}
                      for _, value in sorted(group["candidates"].items())]
        size = len(candidates)
        state = "AUTO_MAPPED" if size == 1 else "REVIEW_REQUIRED" if size > 1 else "UNMAPPED"
        for source in group["rows"]:
            if "mapping_status" in contract["master"]["columns"]:
                supplied = statuses.get(source["mapping_status"])
                if supplied is None or supplied != state:
                    issue(errors, "master", source["row"], "mapping_status", "UNKNOWN_OR_CONFLICTING_STATUS")
            if "requires_activity_detail" in contract["master"]["columns"]:
                supplied = flag(source["requires_activity_detail"])
                if supplied is None or supplied != (size != 1):
                    issue(errors, "master", source["row"], "requires_activity_detail", "INVALID_OR_CONFLICTING_FLAG")
            if size and not source["isic5_code"]:
                issue(errors, "master", source["row"], "isic5_code", "EMPTY_CANDIDATE_IN_MAPPED_GROUP")
        if not size:
            issue(errors, "master", group["rows"][0]["row"], "isic5_code", "UNMAPPED")
        result.append(group | {"candidates": candidates, "mapping_status": state,
                               "requires_activity_detail": size != 1,
                               "auto_isic5_code": candidates[0]["isic5_code"] if size == 1 else None})
    return result


def check_tabs(groups, summary, review, errors, review_has_candidates):
    expected = {g["ksic_code"]: len(g["candidates"]) for g in groups}
    seen = set()
    for number, row in summary:
        ksic = code(row.get("ksic_code"), 5, errors, "summary", number, "ksic_code")
        size = count(row.get("candidate_count"))
        if ksic in seen:
            issue(errors, "summary", number, "ksic_code", "DUPLICATE_KSIC")
        seen.add(ksic)
        if ksic not in expected or size is None or size != expected[ksic]:
            issue(errors, "summary", number, "candidate_count", "CANDIDATE_COUNT_MISMATCH")
    for _ in expected.keys() - seen:
        issue(errors, "summary", 0, "ksic_code", "MISSING_KSIC")
    multiple = {key for key, size in expected.items() if size > 1}
    seen, pairs = set(), set()
    for number, row in review:
        ksic = code(row.get("ksic_code"), 5, errors, "review", number, "ksic_code")
        seen.add(ksic)
        if ksic not in multiple:
            issue(errors, "review", number, "ksic_code", "NOT_A_MULTIPLE_CANDIDATE_KSIC")
        if review_has_candidates:
            isic = code(row.get("isic5_code"), 4, errors, "review", number, "isic5_code")
            pairs.add((ksic, isic))
    for _ in multiple - seen:
        issue(errors, "review", 0, "ksic_code", "MISSING_REVIEW_KSIC")
    expected_pairs = {(g["ksic_code"], c["isic5_code"]) for g in groups if len(g["candidates"]) > 1
                      for c in g["candidates"]}
    if review_has_candidates and pairs != expected_pairs:
        issue(errors, "review", 0, "isic5_code", "REVIEW_CANDIDATES_MISMATCH")


def baseline_pairs(rows, errors):
    pairs = {}
    for number, row in rows:
        ksic = code(row.get("ksic_code"), 5, errors, "baseline", number, "ksic_code")
        isic = code(row.get("isic4_code"), 4, errors, "baseline", number, "isic4_code")
        if ksic is None or isic is None:
            continue
        key = (ksic, isic)
        if key in pairs:
            issue(errors, "baseline", number, "isic4_code", "DUPLICATE_PAIR")
        pairs[key] = row | {"ksic_code": ksic, "isic4_code": isic, "row": number}
    return pairs


def compare(groups, baseline, has_lineage):
    missing = sum(not row["isic4_code"] for g in groups for row in g["rows"])
    complete = has_lineage and not missing
    old = set(baseline)
    official = {(g["ksic_code"], row["isic4_code"]) for g in groups for row in g["rows"] if row["isic4_code"]}
    before_by_ksic, after_by_ksic = {}, {}
    for ksic, isic in old:
        before_by_ksic.setdefault(ksic, set()).add(isic)
    for ksic, isic in official:
        after_by_ksic.setdefault(ksic, set()).add(isic)
    pair_rows = lambda pairs: [{"ksic_code": k, "isic4_code": i} for k, i in sorted(pairs)]
    changes = []
    if complete:
        for ksic in sorted(before_by_ksic.keys() | after_by_ksic.keys()):
            before = sorted(before_by_ksic.get(ksic, ()))
            after = sorted(after_by_ksic.get(ksic, ()))
            if before != after:
                changes.append({"ksic_code": ksic, "before_isic4": before, "official_isic4": after,
                                "before_multiple": len(before) > 1, "official_multiple": len(after) > 1})
    return {"status": "COMPLETE" if complete else "UNAVAILABLE", "missing_lineage_rows": missing,
            "baseline_pair_count": len(old), "official_isic4_pair_count": len(official) if has_lineage else None,
            "added_isic4_pairs": pair_rows(official - old) if complete else None,
            "removed_isic4_pairs": pair_rows(old - official) if complete else None,
            "changed_ksic": changes if complete else None,
            "revision_transitions": [{"ksic_code": g["ksic_code"],
                "baseline_isic4_count": len(before_by_ksic.get(g["ksic_code"], ())),
                "official_isic5_count": len(g["candidates"])} for g in groups]}


def read_baseline(content, errors):
    if content.removeprefix(b"\xef\xbb\xbf").lstrip().startswith(b"{"):
        snapshot = json.loads(content.decode("utf-8-sig"))
        if (snapshot.get("schema_version") != 1 or snapshot.get("source_kind") != "DEVELOPMENT_DB_SNAPSHOT"
                or type(snapshot.get("isic_revision")) is not int or snapshot["isic_revision"] != 4
                or snapshot.get("transaction_read_only") is not True
                or not isinstance(snapshot.get("rows"), list) or len(snapshot["rows"]) > MAX_ROWS
                or any(not isinstance(row, dict) or not {"ksic_code", "isic4_code"} <= row.keys()
                       for row in snapshot["rows"])):
            raise AuditError("4차 연결의 읽기 전용 DB 스냅샷 계약을 확인하세요")
        fields = {"ksic_code", "isic4_code", *BASELINE["optional_columns"]}
        rows = [(index, {key: value for key, value in row.items() if key in fields})
                for index, row in enumerate(snapshot["rows"], 1)]
        source = {key: snapshot.get(key) for key in ("source_kind", "captured_at", "isic_revision",
                                                    "transaction_read_only", "active_versions")}
        return rows, source
    book = workbook(content)
    try:
        return table(book, "baseline", BASELINE, errors), {"source_kind": "WORKBOOK_04", "isic_revision": 4}
    finally:
        book.close()


def audit(official_content, baseline_content, contract):
    validate_contract(contract)
    approval = contract.get("approved_titles")
    if approval is not None and approval["official_sha256"] != hashlib.sha256(official_content).hexdigest():
        raise AuditError("회사 확인에 연결된 원본 지문이 일치하지 않습니다")
    errors = []
    official_book = workbook(official_content)
    try:
        rows = {role: table(official_book, role, contract[role], errors) for role in FIELDS}
    finally:
        official_book.close()
    old_rows, baseline_source = read_baseline(baseline_content, errors)
    for role in ("master", "summary", "baseline"):
        if not (old_rows if role == "baseline" else rows[role]):
            issue(errors, role, 0, "", "EMPTY_TABLE")
    resolved, title_changes = resolve_titles(rows["master"], approval, errors)
    groups = master_groups(resolved, contract, errors)
    check_tabs(groups, rows["summary"], rows["review"], errors, "isic5_code" in contract["review"]["columns"])
    baseline = baseline_pairs(old_rows, errors)
    comparison = compare(groups, baseline, "isic4_code" in contract["master"]["columns"])
    if errors:
        comparison["status"] = "INVALID_INPUT"
        for field in ("added_isic4_pairs", "removed_isic4_pairs", "changed_ksic"):
            comparison[field] = None
    normalized = [{key: g[key] for key in ("ksic_code", "ksic_name", "mapping_status",
                  "requires_activity_detail", "auto_isic5_code")} | {
                  "candidates": [{"isic5_code": c["isic5_code"], "isic5_title": c["isic5_title"]}
                                 for c in g["candidates"]]} for g in groups]
    summary = {"valid": not errors, "comparison_status": comparison["status"],
               "master_rows": len(rows["master"]), "ksic_count": len(groups),
               "candidate_pairs": sum(len(g["candidates"]) for g in groups),
               "single_ksic": sum(len(g["candidates"]) == 1 for g in groups),
               "multiple_ksic": sum(len(g["candidates"]) > 1 for g in groups),
               "unmapped_ksic": sum(not g["candidates"] for g in groups),
               "baseline_rows": len(old_rows), "baseline_pair_count": len(baseline),
               "errors": len(errors), "company_confirmation": "PENDING", "ready_for_107": False}
    return {"schema_version": 1, "ticket": "S15P31C107-104", "rules_version": "104-2",
            "checked_at": datetime.now(timezone.utc).isoformat(),
            "input_sha256": {"official": hashlib.sha256(official_content).hexdigest(),
                             "baseline": hashlib.sha256(baseline_content).hexdigest(), "contract": digest(contract)},
            "mapping_sha256": digest(normalized), "summary": summary,
            "errors": errors, "groups": groups, "comparison": comparison,
            "baseline_source": baseline_source, "baseline_evidence": list(baseline.values()),
            "title_resolution": {"approval": approval, "changed_rows": title_changes}}


def json_default(value):
    if isinstance(value, (date, datetime)):
        return value.isoformat()
    raise TypeError


def write_report(path, report):
    # 원본을 덮지 않고, 완성된 JSON만 한 번에 교체한다.
    content = json.dumps(report, ensure_ascii=False, indent=2, allow_nan=False, default=json_default) + "\n"
    temporary = None
    try:
        with tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", dir=path.parent,
                                         suffix=".tmp", delete=False) as stream:
            temporary = Path(stream.name)
            stream.write(content)
        temporary.replace(path)
    finally:
        if temporary is not None:
            temporary.unlink(missing_ok=True)


class Parser(argparse.ArgumentParser):
    def error(self, message):
        raise AuditError("명령 옵션을 확인하세요. --help로 사용법을 볼 수 있습니다")


def main(argv=None):
    parser = Parser(description=__doc__)
    parser.add_argument("--official", type=Path, required=True, help="공식 연결 자료 xlsx")
    parser.add_argument("--baseline", type=Path, required=True, help="기존 04 시트 xlsx 또는 읽기 전용 DB 연결 스냅샷 JSON")
    parser.add_argument("--contract", type=Path, required=True, help="담당자가 확인한 열 이름·상태값·승인 제목 JSON")
    parser.add_argument("--report", type=Path, default=ROOT / "data/processed/ksic-isic-audit-104.json")
    try:
        args = parser.parse_args(argv)
        output = args.report.resolve()
        if (not output.is_relative_to(ROOT.resolve() / "data/processed")
                or output in {p.resolve() for p in (args.official, args.baseline, args.contract)}):
            raise AuditError("보고서는 저장소 data/processed 아래의 입력과 다른 파일에 저장하세요")
        contract = json.loads(read_bytes(args.contract).decode("utf-8-sig"))
        report = audit(read_bytes(args.official), read_bytes(args.baseline), contract)
        report["tool_sha256"] = hashlib.sha256(Path(__file__).read_bytes()).hexdigest()
        output.parent.mkdir(parents=True, exist_ok=True)
        write_report(output, report)
        # 콘솔에는 집계만 남긴다. 후보·출처 행·기존 메타데이터는 Git 제외 보고서에만 있다.
        print(json.dumps(report["summary"], ensure_ascii=False))
        return 0 if report["summary"]["valid"] and report["comparison"]["status"] == "COMPLETE" else 2
    except AuditError as exc:
        print(f"대조 실패: {exc}", file=sys.stderr)
    except Exception:
        print("대조 실패: 입력 형식·파일 접근·보고서 저장 상태를 확인하세요", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
