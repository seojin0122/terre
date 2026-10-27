import importlib.util
import hashlib
from io import BytesIO
import json
from pathlib import Path
import re
from zipfile import ZipFile

import openpyxl
import pytest


ROOT = Path(__file__).resolve().parents[2]


@pytest.fixture
def checker():
    spec = importlib.util.spec_from_file_location("audit_ksic_isic", ROOT / "scripts/audit_ksic_isic.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


@pytest.fixture
def contract():
    return json.loads((ROOT / "docs/ksic-isic-audit-104-contract.example.json").read_text(encoding="utf-8"))


def xlsx(sheets):
    book = openpyxl.Workbook()
    book.remove(book.active)
    for name, rows in sheets.items():
        sheet = book.create_sheet(name)
        for row in rows:
            sheet.append(row)
    stream = BytesIO()
    book.save(stream)
    book.close()
    return stream.getvalue()


def fixtures(contract, *, master=None, summary=None, review=None, baseline=None):
    master = master if master is not None else [
        [123, "시험 업종 가", 111, 112, "Example title A", False],
        [456, "시험 업종 나", 211, 212, "Example title B", True],
        [456, "시험 업종 나", 211, 213, "Example title C", True],
    ]
    summary = summary if summary is not None else [[123, 1], [456, 2]]
    review = review if review is not None else [[456]]
    official = xlsx({contract[role]["sheet"]:
                     [[*contract[role]["columns"].values()]] + rows
                     for role, rows in (("master", master), ("summary", summary), ("review", review))})
    baseline = baseline if baseline is not None else [[123, 111], [456, 211]]
    old = xlsx({"04_가상 연결": [["ksic11_code", "isic4_code"]] + baseline})
    return official, old


def run(checker, contract, **kwargs):
    return checker.audit(*fixtures(contract, **kwargs), contract)


def codes(report):
    return {e["code"] for e in report["errors"]}


def test_unique_mapping_and_multiple_candidates_never_pick_first(checker, contract):
    report = run(checker, contract)
    assert report["summary"] == {
        "valid": True, "comparison_status": "COMPLETE", "master_rows": 3, "ksic_count": 2,
        "candidate_pairs": 3, "single_ksic": 1, "multiple_ksic": 1, "unmapped_ksic": 0,
        "baseline_rows": 2, "baseline_pair_count": 2, "errors": 0,
        "company_confirmation": "PENDING", "ready_for_107": False,
    }
    single, multi = report["groups"]
    assert single["ksic_code"] == "00123" and single["auto_isic5_code"] == "0112"
    assert single["requires_activity_detail"] is False
    assert multi["mapping_status"] == "REVIEW_REQUIRED" and multi["auto_isic5_code"] is None
    assert [c["isic5_code"] for c in multi["candidates"]] == ["0212", "0213"]
    assert report["comparison"]["added_isic4_pairs"] == []
    assert report["comparison"]["removed_isic4_pairs"] == []


def test_distinct_paths_and_duplicate_rows_do_not_inflate_candidates(checker, contract):
    report = run(checker, contract, master=[
        [123, "시험", 111, 112, "Example", False],
        [123, "시험", 113, 112, "Example", False],
        [123, "시험", 113, 112, "Example", False],
    ], summary=[[123, 1]], review=[], baseline=[[123, 111], [123, 113]])
    assert report["summary"]["valid"]
    group = report["groups"][0]
    assert group["auto_isic5_code"] == "0112"
    assert group["candidates"][0]["isic4_codes"] == ["0111", "0113"]
    assert group["candidates"][0]["source_rows"] == [2, 3, 4]


def test_added_removed_pairs_and_multiplicity_compare_same_revision(checker, contract):
    report = run(checker, contract, baseline=[[123, 111], [123, 119], [999, 999]])
    assert report["comparison"]["added_isic4_pairs"] == [{"ksic_code": "00456", "isic4_code": "0211"}]
    assert report["comparison"]["removed_isic4_pairs"] == [
        {"ksic_code": "00123", "isic4_code": "0119"}, {"ksic_code": "00999", "isic4_code": "0999"}]
    change = report["comparison"]["changed_ksic"][0]
    assert change["before_multiple"] and not change["official_multiple"]
    # 5차 후보를 4차 코드 집합에 넣어 변경·삭제로 오인하지 않는다.
    assert all(p["isic4_code"] not in {"0112", "0212", "0213"}
               for p in report["comparison"]["added_isic4_pairs"])


def test_no_lineage_is_explicitly_unavailable_not_mass_deletion(checker, contract):
    contract["master"]["columns"].pop("isic4_code")
    report = run(checker, contract, master=[
        [123, "시험", 112, "Example", False]], summary=[[123, 1]], review=[])
    assert report["summary"]["valid"]
    assert report["comparison"]["status"] == "UNAVAILABLE"
    assert report["comparison"]["removed_isic4_pairs"] is None
    assert report["comparison"]["added_isic4_pairs"] is None


def test_partial_lineage_cannot_claim_complete_comparison(checker, contract):
    report = run(checker, contract, master=[[123, "시험", None, 112, "Example", False]],
                 summary=[[123, 1]], review=[])
    assert report["comparison"]["status"] == "UNAVAILABLE"
    assert report["comparison"]["missing_lineage_rows"] == 1


@pytest.mark.parametrize("field,value", [(0, True), (0, 123.4), (0, "12A45"), (0, "123456"),
                                         (3, True), (3, 112.5), (3, "ABCD"), (3, "12345")])
def test_invalid_numeric_and_text_codes_are_not_coerced(checker, contract, field, value):
    row = [123, "시험", 111, 112, "Example", False]
    row[field] = value
    report = run(checker, contract, master=[row], summary=[[123, 1]], review=[])
    assert "INVALID_CODE" in codes(report)
    assert report["comparison"]["status"] == "INVALID_INPUT"
    assert report["comparison"]["removed_isic4_pairs"] is None


@pytest.mark.parametrize("value", [None, "", "   ", "maybe", True])
def test_missing_unknown_or_conflicting_activity_flag_rejects_single(checker, contract, value):
    report = run(checker, contract, master=[[123, "시험", 111, 112, "Example", value]],
                 summary=[[123, 1]], review=[])
    assert "INVALID_OR_CONFLICTING_FLAG" in codes(report)


@pytest.mark.parametrize("value", [False, "false", "N", 0])
def test_explicit_false_flags_are_supported(checker, contract, value):
    report = run(checker, contract, master=[[123, "시험", 111, 112, "Example", value]],
                 summary=[[123, 1]], review=[])
    assert report["summary"]["valid"]


def test_source_status_mapping_is_explicit_and_conflicts_rejected(checker, contract):
    contract["master"]["columns"].pop("requires_activity_detail")
    contract["master"]["columns"]["mapping_status"] = "Source status"
    contract["mapping_status_values"] = {"단일": "AUTO_MAPPED", "복수": "REVIEW_REQUIRED"}
    good = run(checker, contract, master=[[123, "시험", 111, 112, "Example", "단일"]],
               summary=[[123, 1]], review=[])
    assert good["summary"]["valid"]
    bad = run(checker, contract, master=[[123, "시험", 111, 112, "Example", "복수"]],
              summary=[[123, 1]], review=[])
    assert "UNKNOWN_OR_CONFLICTING_STATUS" in codes(bad)


@pytest.mark.parametrize("review", [[], [[123]], [[456], [999]]])
def test_review_missing_single_or_extra_ksic_rejected(checker, contract, review):
    assert not run(checker, contract, review=review)["summary"]["valid"]


def test_review_candidate_list_if_supplied_must_be_complete(checker, contract):
    contract["review"]["columns"]["isic5_code"] = "ISIC5 code"
    good = run(checker, contract, review=[[456, 212], [456, 213]])
    assert good["summary"]["valid"]
    bad = run(checker, contract, review=[[456, 212]])
    assert "REVIEW_CANDIDATES_MISMATCH" in codes(bad)


@pytest.mark.parametrize("summary", [[[123, 1], [456, 3]], [[123, 1]],
                                       [[123, 1], [456, 2], [123, 1]], [[123, 1], [456, True]]])
def test_summary_count_missing_duplicate_or_boolean_rejected(checker, contract, summary):
    assert not run(checker, contract, summary=summary)["summary"]["valid"]


def test_unmapped_is_not_zero_or_automatically_assigned(checker, contract):
    report = run(checker, contract, master=[[123, "시험", 111, None, None, True]],
                 summary=[[123, 0]], review=[])
    assert "UNMAPPED" in codes(report)
    group = report["groups"][0]
    assert group["candidates"] == [] and group["auto_isic5_code"] is None
    assert group["requires_activity_detail"]


@pytest.mark.parametrize("rows", [
    [[123, "첫 이름", 111, 112, "Example", False], [123, "다른 이름", 111, 112, "Example", False]],
    [[123, "시험", 111, 112, "First title", False], [123, "시험", 111, 112, "Other title", False]],
])
def test_conflicting_names_rejected(checker, contract, rows):
    assert "CONFLICTING_NAME" in codes(run(checker, contract, master=rows, summary=[[123, 1]], review=[]))


def test_same_isic5_title_punctuation_difference_across_ksic_needs_confirmation(checker, contract):
    report = run(checker, contract, master=[
        [123, "시험 가", 111, 112, "Example, title", False],
        [456, "시험 나", 211, 112, "Example title", False]], summary=[[123, 1], [456, 1]], review=[])
    assert "CONFLICTING_NAME" in codes(report)
    assert report["summary"]["ready_for_107"] is False
    assert report["comparison"]["status"] == "INVALID_INPUT"


def approve_titles(contract, official, titles=None):
    contract["approved_titles"] = {
        "official_sha256": hashlib.sha256(official).hexdigest(),
        "confirmation_reference": "synthetic-company-confirmation",
        "titles": titles if titles is not None else {"0112": {
            "source_titles": ["Example, title", "Example title"], "approved_title": "Example title"}},
    }


def test_explicit_title_approval_preserves_source_candidates_and_lineage(checker, contract):
    official, baseline = fixtures(contract, master=[
        [123, "시험 가", 111, 112, "Example, title", False],
        [456, "시험 나", 211, 112, "Example title", True],
        [456, "시험 나", 211, 213, "Other title", True]], summary=[[123, 1], [456, 2]], review=[[456]])
    raw = checker.audit(official, baseline, contract)
    approve_titles(contract, official)
    resolved = checker.audit(official, baseline, contract)
    assert resolved["summary"]["valid"] and resolved["comparison"]["status"] == "COMPLETE"
    assert resolved["input_sha256"]["official"] == raw["input_sha256"]["official"]
    assert resolved["baseline_evidence"] == raw["baseline_evidence"]
    for before, after in zip(raw["groups"], resolved["groups"]):
        assert before["rows"] == after["rows"]
        assert before["auto_isic5_code"] == after["auto_isic5_code"]
        assert before["mapping_status"] == after["mapping_status"]
        assert [c["isic5_code"] for c in before["candidates"]] == [c["isic5_code"] for c in after["candidates"]]
    assert resolved["groups"][1]["auto_isic5_code"] is None
    assert resolved["title_resolution"]["changed_rows"] == [{
        "row": 2, "isic5_code": "0112", "source_title": "Example, title", "approved_title": "Example title"}]
    # 제목 보정 근거만으로 전체 자료의 회사 승인이나 실제 인계를 자동 완료하지 않는다.
    assert resolved["summary"]["company_confirmation"] == "PENDING"
    assert resolved["summary"]["ready_for_107"] is False


def test_title_approval_rejects_source_outside_explicit_allowlist(checker, contract):
    official, baseline = fixtures(contract, master=[[123, "시험", 111, 112, "Unexpected title", False]],
                                  summary=[[123, 1]], review=[])
    approve_titles(contract, official)
    report = checker.audit(official, baseline, contract)
    assert "UNAPPROVED_TITLE" in codes(report)
    assert report["comparison"]["status"] == "INVALID_INPUT"
    assert report["groups"][0]["candidates"][0]["isic5_title"] == "Unexpected title"
    assert report["title_resolution"]["changed_rows"] == []


def test_title_approval_cannot_be_reused_for_another_workbook(checker, contract):
    official, baseline = fixtures(contract)
    approve_titles(contract, b"other approved file")
    with pytest.raises(checker.AuditError, match="원본 지문"):
        checker.audit(official, baseline, contract)


def test_title_approval_does_not_hide_conflicts_in_other_codes(checker, contract):
    official, baseline = fixtures(contract, master=[
        [123, "시험 가", 111, 112, "Example, title", False],
        [456, "시험 나", 211, 213, "Other title", False],
        [456, "시험 나", 211, 213, "Other, title", False]], summary=[[123, 1], [456, 1]], review=[])
    approve_titles(contract, official)
    assert "CONFLICTING_NAME" in codes(checker.audit(official, baseline, contract))


def test_title_approval_for_missing_code_is_rejected(checker, contract):
    official, baseline = fixtures(contract)
    approve_titles(contract, official, {"9999": {"source_titles": ["Example"], "approved_title": "Example"}})
    assert "UNUSED_TITLE_APPROVAL" in codes(checker.audit(official, baseline, contract))


@pytest.mark.parametrize("mutation", ["missing_hash", "invalid_hash", "missing_reference", "empty_reference",
                                      "empty_titles", "invalid_code", "empty_sources", "invalid_source",
                                      "duplicate_sources", "empty_title", "unknown_field"])
def test_title_approval_requires_bounded_explicit_evidence(checker, contract, mutation):
    approve_titles(contract, b"synthetic")
    approval = contract["approved_titles"]
    title = approval["titles"]["0112"]
    if mutation == "missing_hash":
        approval.pop("official_sha256")
    elif mutation == "invalid_hash":
        approval["official_sha256"] = "PRIVATE_VALUE"
    elif mutation == "missing_reference":
        approval.pop("confirmation_reference")
    elif mutation == "empty_reference":
        approval["confirmation_reference"] = " "
    elif mutation == "empty_titles":
        approval["titles"] = {}
    elif mutation == "invalid_code":
        approval["titles"] = {"112": title}
    elif mutation == "empty_sources":
        title["source_titles"] = []
    elif mutation == "invalid_source":
        title["source_titles"] = [{}]
    elif mutation == "duplicate_sources":
        title["source_titles"] = ["Example", "Example"]
    elif mutation == "empty_title":
        title["approved_title"] = " "
    else:
        title["extra"] = "PRIVATE_VALUE"
    with pytest.raises(checker.AuditError) as exc:
        checker.validate_contract(contract)
    assert "PRIVATE_VALUE" not in str(exc.value)


def test_formula_and_error_cells_reject_without_values_in_diagnostics(checker, contract):
    report = run(checker, contract, master=[[123, "시험", 111, "=1+111", "Example", False]],
                 summary=[[123, 1]], review=[])
    assert "INVALID_CELL" in codes(report)
    assert "=1+111" not in json.dumps(report["errors"])


def test_baseline_duplicates_rejected_and_optional_metadata_preserved(checker, contract):
    official, _ = fixtures(contract)
    old = xlsx({"04_가상": [["ksic11_code", "isic4_code", "encore_row_id", "version"],
                           [123, 111, "EXAMPLE_ROW", "draft-A"], [123, 111, None, None]]})
    report = checker.audit(official, old, contract)
    assert "DUPLICATE_PAIR" in codes(report)
    old = xlsx({"04_가상": [["ksic11_code", "isic4_code", "encore_row_id", "version"],
                           [123, 111, "EXAMPLE_ROW", "draft-A"]]})
    report = checker.audit(official, old, contract)
    assert report["baseline_evidence"][0]["encore_row_id"] == "EXAMPLE_ROW"
    assert "encore_row_id" not in report["groups"][0]["candidates"][0]


def test_mapping_hash_stable_when_source_order_changes(checker, contract):
    first = run(checker, contract)
    second = run(checker, contract, master=[
        [456, "시험 업종 나", 211, 213, "Example title C", True],
        [456, "시험 업종 나", 211, 212, "Example title B", True],
        [123, "시험 업종 가", 111, 112, "Example title A", False],
    ])
    assert first["mapping_sha256"] == second["mapping_sha256"]
    assert first["input_sha256"]["official"] != second["input_sha256"]["official"]


@pytest.mark.parametrize("mutation", ["no_status", "duplicate_columns", "unknown_field", "bad_header_row", "no_status_values"])
def test_contract_errors_fail_without_echoing_headers(checker, contract, mutation):
    if mutation == "no_status":
        contract["master"]["columns"].pop("requires_activity_detail")
    elif mutation == "duplicate_columns":
        contract["master"]["columns"]["ksic_name"] = "KSIC code"
    elif mutation == "unknown_field":
        contract["master"]["columns"]["private_header"] = "PRIVATE_CONTENT"
    elif mutation == "bad_header_row":
        contract["summary"]["header_row"] = True
    else:
        contract["master"]["columns"]["mapping_status"] = "PRIVATE_CONTENT"
    with pytest.raises(checker.AuditError) as exc:
        checker.validate_contract(contract)
    assert "PRIVATE_CONTENT" not in str(exc.value)


def test_missing_tabs_and_empty_baseline_cannot_pass(checker, contract):
    official = xlsx({"KSIC11_ISIC5_MASTER": [["wrong header"]]})
    old = xlsx({"04_가상": [["ksic11_code", "isic4_code"]]})
    report = checker.audit(official, old, contract)
    assert {"MISSING_COLUMN", "MISSING_OR_AMBIGUOUS_SHEET", "EMPTY_TABLE"} <= codes(report)


def test_nonfirst_header_and_reordered_columns_are_supported(checker, contract):
    official, old = fixtures(contract)
    book = openpyxl.load_workbook(BytesIO(official))
    for sheet in book:
        rows = list(sheet.values)
        sheet.delete_rows(1, sheet.max_row)
        sheet.append(["Example explanatory row"])
        for row in rows:
            sheet.append(list(reversed(row)))
    stream = BytesIO()
    book.save(stream)
    book.close()
    for role in ("master", "summary", "review"):
        contract[role]["header_row"] = 2
    assert checker.audit(stream.getvalue(), old, contract)["summary"]["valid"]


def test_role_sheets_must_be_distinct(checker, contract):
    contract["review"]["sheet"] = contract["master"]["sheet"]
    with pytest.raises(checker.AuditError):
        checker.validate_contract(contract)


def cli_files(tmp_path, contract, **kwargs):
    official, old = fixtures(contract, **kwargs)
    (tmp_path / "official.xlsx").write_bytes(official)
    (tmp_path / "baseline.xlsx").write_bytes(old)
    (tmp_path / "contract.json").write_text(json.dumps(contract), encoding="utf-8")
    return ["--official", str(tmp_path / "official.xlsx"), "--baseline", str(tmp_path / "baseline.xlsx"),
            "--contract", str(tmp_path / "contract.json"), "--report", str(tmp_path / "data/processed/report.json")]


def test_cli_outputs_only_counts_and_pending_confirmation(checker, contract, tmp_path, monkeypatch, capsys):
    monkeypatch.setattr(checker, "ROOT", tmp_path)
    argv = cli_files(tmp_path, contract)
    assert checker.main(argv) == 0
    console = capsys.readouterr()
    assert not console.err
    assert "시험" not in console.out and "Example" not in console.out and str(tmp_path) not in console.out
    summary = json.loads(console.out)
    assert summary["company_confirmation"] == "PENDING" and summary["ready_for_107"] is False
    report = json.loads((tmp_path / "data/processed/report.json").read_text(encoding="utf-8"))
    assert report["groups"][1]["auto_isic5_code"] is None
    assert len(report["tool_sha256"]) == 64
    assert "official.xlsx" not in json.dumps(report, ensure_ascii=False)


def test_cli_unavailable_comparison_returns_two(checker, contract, tmp_path, monkeypatch):
    monkeypatch.setattr(checker, "ROOT", tmp_path)
    contract["master"]["columns"].pop("isic4_code")
    argv = cli_files(tmp_path, contract, master=[[123, "시험", 112, "Example", False]], summary=[[123, 1]], review=[])
    assert checker.main(argv) == 2


@pytest.mark.parametrize("case", ["invalid_input", "corrupt", "bad_argument", "outside_report", "overwrite_input"])
def test_cli_failure_is_safe_and_inputs_are_never_overwritten(checker, contract, tmp_path, monkeypatch, capsys, case):
    monkeypatch.setattr(checker, "ROOT", tmp_path)
    argv = cli_files(tmp_path, contract)
    source = tmp_path / "official.xlsx"
    if case == "invalid_input":
        argv = cli_files(tmp_path, contract, review=[])
    elif case == "corrupt":
        source.write_bytes(b"PRIVATE_CONTENT")
    elif case == "bad_argument":
        argv += ["--PRIVATE_CONTENT"]
    elif case == "outside_report":
        argv[-1] = str(tmp_path / "PRIVATE_CONTENT.json")
    else:
        source = tmp_path / "data/processed/official.xlsx"
        source.parent.mkdir(parents=True)
        source.write_bytes((tmp_path / "official.xlsx").read_bytes())
        argv[1] = argv[-1] = str(source)
    before = source.read_bytes()
    assert checker.main(argv) == (2 if case == "invalid_input" else 1)
    assert source.read_bytes() == before
    output = capsys.readouterr()
    assert "PRIVATE_CONTENT" not in output.out + output.err
    assert str(tmp_path) not in output.out + output.err


def test_atomic_report_failure_preserves_previous_report(checker, tmp_path, monkeypatch):
    report = tmp_path / "report.json"
    report.write_text("previous", encoding="utf-8")
    def fail_replace(self, target):
        raise OSError("PRIVATE_CONTENT")
    monkeypatch.setattr(Path, "replace", fail_replace)
    with pytest.raises(OSError):
        checker.write_report(report, {"new": True})
    assert report.read_text(encoding="utf-8") == "previous"
    assert list(tmp_path.glob("*.tmp")) == []


@pytest.mark.parametrize("limit", ["MAX_ROWS", "MAX_COLUMNS"])
def test_table_limits_reject_instead_of_truncating(checker, contract, monkeypatch, limit):
    monkeypatch.setattr(checker, limit, 2)
    report = run(checker, contract)
    assert "TABLE_LIMIT" in codes(report)
    assert report["comparison"]["status"] == "INVALID_INPUT"


def test_input_size_and_expanded_zip_limits(checker, contract, tmp_path, monkeypatch):
    data = tmp_path / "input.xlsx"
    data.write_bytes(b"12345")
    monkeypatch.setattr(checker, "MAX_BYTES", 4)
    with pytest.raises(checker.AuditError):
        checker.read_bytes(data)
    monkeypatch.setattr(checker, "MAX_EXPANDED_BYTES", 10)
    official, old = fixtures(contract)
    with pytest.raises(checker.AuditError):
        checker.audit(official, old, contract)


def test_false_small_dimension_does_not_silently_drop_tail_rows(checker, contract):
    official, old = fixtures(contract)
    stream = BytesIO()
    with ZipFile(BytesIO(official)) as source, ZipFile(stream, "w") as target:
        for entry in source.infolist():
            content = source.read(entry.filename)
            if entry.filename.startswith("xl/worksheets/"):
                content = re.sub(rb'<dimension ref="[^"]+"', b'<dimension ref="A1:A2"', content)
            target.writestr(entry, content)
    report = checker.audit(stream.getvalue(), old, contract)
    assert report["summary"]["valid"]
    assert report["summary"]["master_rows"] == 3
    assert report["summary"]["multiple_ksic"] == 1


def test_cli_report_failure_preserves_previous_and_hides_exception(checker, contract, tmp_path, monkeypatch, capsys):
    monkeypatch.setattr(checker, "ROOT", tmp_path)
    argv = cli_files(tmp_path, contract)
    output = Path(argv[-1])
    output.parent.mkdir(parents=True)
    output.write_text("previous", encoding="utf-8")
    def fail_replace(self, target):
        raise OSError("PRIVATE_CONTENT")
    monkeypatch.setattr(Path, "replace", fail_replace)
    assert checker.main(argv) == 1
    assert output.read_text(encoding="utf-8") == "previous"
    result = capsys.readouterr()
    assert "PRIVATE_CONTENT" not in result.out + result.err
    assert "성공" not in result.out


def snapshot():
    return {"schema_version": 1, "source_kind": "DEVELOPMENT_DB_SNAPSHOT", "isic_revision": 4,
            "captured_at": "2026-10-27T02:00:00+00:00", "transaction_read_only": True,
            "active_versions": [{"id": 1, "kind": "INDUSTRY_PRESSURE"}],
            "rows": [{"ksic_code": "00123", "isic4_code": "0111"},
                     {"ksic_code": "00456", "isic4_code": "0211"}]}


@pytest.mark.parametrize("prefix", [b"", b"\xef\xbb\xbf\n"])
def test_readonly_db_snapshot_matches_workbook_comparison(checker, contract, prefix):
    official, old = fixtures(contract)
    expected = checker.audit(official, old, contract)
    actual = checker.audit(official, prefix + json.dumps(snapshot()).encode(), contract)
    assert actual["summary"] == expected["summary"]
    assert actual["comparison"] == expected["comparison"]
    assert actual["baseline_source"]["source_kind"] == "DEVELOPMENT_DB_SNAPSHOT"
    assert actual["baseline_source"]["active_versions"] == snapshot()["active_versions"]


@pytest.mark.parametrize("field,value", [("source_kind", "UNKNOWN"), ("isic_revision", 5),
                                         ("transaction_read_only", False), ("rows", [{}])])
def test_invalid_snapshot_is_not_accepted_as_verified_fourth_revision(checker, contract, field, value):
    data = snapshot()
    data[field] = value
    official, _ = fixtures(contract)
    with pytest.raises(checker.AuditError):
        checker.audit(official, json.dumps(data).encode(), contract)
