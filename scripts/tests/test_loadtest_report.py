"""scripts/loadtest/report.py 판정 회귀 (S15P31C107-126, !138 리뷰).

실패 상황을 합성 결과 폴더로 재현해, 보고서가 "여유" 로 잘못 판정하지 않는지 본다. 서버·k6 없이 돈다.
"""
import importlib.util
import json
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[2]


@pytest.fixture(scope="module")
def report():
    spec = importlib.util.spec_from_file_location("loadtest_report", ROOT / "scripts/loadtest/report.py")
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


def trend(p95, mx=None):
    mx = p95 if mx is None else mx
    return {"avg": p95 / 2, "min": 1, "med": p95 / 2, "max": mx, "p(90)": p95, "p(95)": p95}


def summary(groups, failed=0.0, reqs=1000, checks=(100, 0)):
    """k6 --summary-export 모양의 metrics. groups = {이름: p95ms}"""
    m = {
        "http_req_failed": {"value": failed, "passes": int(reqs * failed), "fails": int(reqs * (1 - failed))},
        "http_reqs": {"count": reqs, "rate": reqs / 120},
        "checks": {"passes": checks[0], "fails": checks[1], "value": checks[0] / max(1, sum(checks))},
        "data_received": {"count": reqs * 1000},
        "http_req_duration": trend(max(groups.values()) if groups else 0),
    }
    for g, p95 in groups.items():
        m[f"http_req_duration{{name:{g}}}"] = trend(p95)
    return {"metrics": m}


B_OK = {"login": 150, "sites": 120, "site": 150, "nearby": 900, "hex_params": 100, "hex_eval": 800,
        "region_search": 150, "region": 300, "species": 150, "tile_protected": 200}
A_OK = {"index": 20, "layers": 150, "tile_protected": 200, "tile_sgg": 200, "tile_emd": 200, "tile_dem": 60}


def make_run(tmp_path, steps):
    """steps = [(scen, step, summary_or_None, exit, valid, reason)]"""
    out = tmp_path / "run"
    out.mkdir(parents=True)
    (out / "meta.csv").write_text("base,http://x\nbaseline_ms,100\nhold,2m\nsteps,50,100\norder,b,a\nstarted_utc,2026-11-05T03:00:00Z\n", encoding="utf-8")
    lines = ["scenario,step,start_utc,end_utc,exit,failed_rate,requests,valid,reason"]
    rec = ["scenario,step,seconds,recovered,last_code,last_ms"]
    for i, (scen, step, summ, exit_code, valid, reason) in enumerate(steps):
        if summ is not None:
            (out / f"{scen}-{step}-summary.json").write_text(json.dumps(summ), encoding="utf-8")
            failed, reqs = summ["metrics"]["http_req_failed"]["value"], summ["metrics"]["http_reqs"]["count"]
        else:
            failed, reqs = 0, 0
        t0, t1 = f"03:{10 + i * 4:02d}:00", f"03:{13 + i * 4:02d}:00"
        lines.append(f"{scen},{step},{t0},{t1},{exit_code},{failed},{reqs},{valid},{reason}")
        rec.append(f"{scen},{step},10,True,200,100")
    (out / "steps.csv").write_text("\n".join(lines) + "\n", encoding="utf-8")
    (out / "recovery.csv").write_text("\n".join(rec) + "\n", encoding="utf-8")
    return out


def run(report, out):
    report.main(str(out))
    return (out / "report.md").read_text(encoding="utf-8")


def test_normal_flow_is_green(report, tmp_path):
    out = make_run(tmp_path, [("b", "50", summary(B_OK), 0, True, "")])
    md = run(report, out)
    assert "B 사업장 분석: 50명까지 여유" in md
    assert "| B 사업장 분석 | 🟢 0.0% |" in md


def test_checks_all_fail_is_not_margin(report, tmp_path):
    """리뷰 재현: checks 0/100, HTTP 실패 0, sites 만 10ms, exit 99 → 예전엔 🟢 '50명까지 여유'"""
    out = make_run(tmp_path, [("b", "50", summary({"sites": 10}, failed=0.0, checks=(0, 100)), 99, True, "")])
    md = run(report, out)
    assert "50명까지 여유" not in md
    assert "| B 사업장 분석 | 🔴 0.0% · 체크 실패 100% |" in md


def test_incomplete_scenario_is_marked(report, tmp_path):
    """필수 경로(nearby·hex_eval 등) 요청이 없으면 불완전 — 에러도 없는데 '여유' 로 쓰면 안 된다"""
    out = make_run(tmp_path, [("b", "50", summary({"sites": 100, "site": 100}), 0, True, "")])
    md = run(report, out)
    assert "50명까지 여유" not in md
    assert "불완전(미수행" in md and "주변 분석" in md


def test_missing_summary_is_invalid(report, tmp_path):
    out = make_run(tmp_path, [("b", "50", None, 107, False, "summary 파일 없음")])
    md = run(report, out)
    assert "여유" not in md.split("## 1.")[0] or "여유 구간 없음" in md
    assert "⚪ 무효(summary 파일 없음)" in md or "측정 무효" in md


def test_corrupt_summary_is_invalid(report, tmp_path):
    out = make_run(tmp_path, [("a", "50", summary(A_OK), 0, True, "")])
    (out / "a-50-summary.json").write_text("{not json", encoding="utf-8")
    md = run(report, out)
    assert "무효" in md
    assert "50명까지 여유" not in md


def test_zero_requests_is_invalid(report, tmp_path):
    out = make_run(tmp_path, [("a", "50", summary(A_OK, reqs=0), 0, False, "요청 0건")])
    md = run(report, out)
    assert "⚪ 무효(요청 0건)" in md
    assert "50명까지 여유" not in md


def test_threshold_abort_with_errors_stays_red(report, tmp_path):
    """에러율 10% 로 일찍 끝나 경로가 빠진 단계는 '유효한 실패'(🔴) — 불완전으로 숨기지 않는다"""
    out = make_run(tmp_path, [
        ("b", "50", summary(B_OK), 0, True, ""),
        ("b", "100", summary({"sites": 5000, "site": 5000, "nearby": 6000}, failed=0.12, reqs=800), 99, True, ""),
    ])
    md = run(report, out)
    assert "| B 사업장 분석 | 🟢 0.0% | 🔴 12.0% |" in md
    assert "B 사업장 분석: 50명까지 여유, 100명부터 기준 초과" in md


def test_error_rate_2pct_is_a_limit_even_if_yellow(report, tmp_path):
    """p95 는 기준 안인데 에러율 2% → 🟡 이지만 1% 기준 위반이므로 '기준 초과 없음' 이면 안 된다"""
    out = make_run(tmp_path, [
        ("b", "50", summary(B_OK), 0, True, ""),
        ("b", "100", summary(B_OK, failed=0.02), 99, True, ""),
    ])
    md = run(report, out)
    assert "| B 사업장 분석 | 🟢 0.0% | 🟡 2.0% |" in md
    assert "B 사업장 분석: 50명까지 여유, 100명부터 기준 초과" in md


def test_warmup_recovery_is_shown_with_old_and_new_key(report, tmp_path):
    """데우기 회복 기록: 예전 키 'warmup' 과 새 키 '5' 둘 다 데우기 행에 표시돼야 한다"""
    for key in ("warmup", "5"):
        out = make_run(tmp_path / key, [("b", "5", summary(B_OK), 0, True, ""), ("b", "50", summary(B_OK), 0, True, "")])
        (out / "recovery.csv").write_text(f"scenario,step,seconds,recovered,last_code,last_ms\nb,{key},12,True,200,100\nb,50,10,True,200,100\n", encoding="utf-8")
        md = run(report, out)
        row = next(l for l in md.splitlines() if "데우기 5명" in l and l.startswith("|"))
        assert row.rstrip().endswith("| 12초 |"), (key, row)
