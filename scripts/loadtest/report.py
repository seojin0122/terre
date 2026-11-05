"""부하 테스트 결과 폴더 → report.md (S15P31C107-126).

    python scripts/loadtest/report.py scripts/loadtest/results/<시각>

run.ps1 이 끝날 때 자동으로 부른다. 읽는 파일: meta.csv, steps.csv, recovery.csv, health.csv, <시나리오>-<단계>-summary.json,
stats.csv·db.csv(서버 관찰, 로컬 실행이면 없음), before/after-server.txt, backend-errors.txt.
표준 라이브러리만 쓴다. 숫자는 모두 파일에서 읽고, "판정·도입안" 절만 사람이 채운다.
"""
import csv
import json
import re
import sys
from collections import defaultdict
from pathlib import Path

# p95 기준(ms). 스크립트의 thresholds 와 같은 값. 없으면 1000
P95_LIMIT = {"nearby": 3000, "hex_eval": 3000}
DEFAULT_LIMIT = 1000
NAMES = {"a": "A 지도 열기", "b": "B 사업장 분석"}
GROUP_LABEL = {
    "index": "첫 화면", "layers": "레이어 목록", "tile_protected": "타일·보호지역", "tile_sgg": "타일·시군구",
    "tile_emd": "타일·읍면동", "tile_dem": "타일·지형", "login": "로그인", "sites": "사업장 목록", "site": "사업장 상세",
    "nearby": "주변 분석", "hex_params": "육각형 설정", "hex_eval": "육각형 평가", "region_search": "지역 검색",
    "region": "지역 요약", "species": "종 목록",
}
CONTAINERS = ["db", "backend", "web", "redis", "screening"]


def read_csv(path):
    if not path.exists():
        return []
    with path.open(encoding="utf-8-sig") as f:
        return list(csv.DictReader(f))


def read_kv(path):
    out = {}
    if path.exists():
        for line in path.read_text(encoding="utf-8-sig").splitlines():
            if "," in line:
                k, v = line.split(",", 1)
                out[k] = v
    return out


def light(p95_ratio, failed):
    """신호등. p95_ratio = p95/기준 중 최대값."""
    if failed >= 0.10 or p95_ratio > 1.0:
        return "🔴"
    if failed >= 0.01 or p95_ratio > 0.7:
        return "🟡"
    return "🟢"


def load_summary(path):
    """k6 --summary-export → {groups: {name: {p50,p95,max}}, failed, reqs, rps}"""
    m = json.loads(path.read_text(encoding="utf-8"))["metrics"]
    groups = {}
    for key, val in m.items():
        mm = re.match(r"http_req_duration\{name:([^}]+)\}", key)
        if mm:
            groups[mm.group(1)] = {"p50": val.get("p(50)", 0), "p95": val.get("p(95)", 0), "max": val.get("max", 0)}
    return {
        "groups": groups,
        "failed": m.get("http_req_failed", {}).get("value", 0.0),
        "reqs": int(m.get("http_reqs", {}).get("count", 0)),
        "rps": m.get("http_reqs", {}).get("rate", 0.0),
    }


def in_window(t, start, end):
    return start <= t <= end if start <= end else (t >= start or t <= end)


def pct(s):
    try:
        return float(s.strip().rstrip("%"))
    except ValueError:
        return 0.0


def main(folder):
    out = Path(folder)
    meta = read_kv(out / "meta.csv")
    steps = read_csv(out / "steps.csv")
    recovery = {(r["scenario"], r["step"]): r for r in read_csv(out / "recovery.csv")}
    health = {(r[0], r[1]): r[2] for r in csv.reader((out / "health.csv").open(encoding="utf-8-sig"))} if (out / "health.csv").exists() else {}
    stats = read_csv(out / "stats.csv") if (out / "stats.csv").exists() else []
    stats_rows = list(csv.reader((out / "stats.csv").open(encoding="utf-8-sig"))) if (out / "stats.csv").exists() else []
    db_rows = list(csv.reader((out / "db.csv").open(encoding="utf-8-sig"))) if (out / "db.csv").exists() else []
    errors = (out / "backend-errors.txt").read_text(encoding="utf-8-sig", errors="replace").splitlines() if (out / "backend-errors.txt").exists() else []
    errors = [e for e in errors if e.strip()]
    after = (out / "after-server.txt").read_text(encoding="utf-8-sig", errors="replace") if (out / "after-server.txt").exists() else ""

    # 단계별 결과 모으기
    rows = []  # dict(scen, step, summary, light, worst, window, rec)
    for s in steps:
        scen, step = s["scenario"], s["step"]
        sp = out / f"{scen}-{step}-summary.json"
        if not sp.exists():
            continue
        summ = load_summary(sp)
        ratios = {g: v["p95"] / P95_LIMIT.get(g, DEFAULT_LIMIT) for g, v in summ["groups"].items() if g != "login"}
        worst = max(ratios.items(), key=lambda kv: kv[1]) if ratios else ("-", 0)
        rows.append({
            "scen": scen, "step": step, "summ": summ, "light": light(worst[1], summ["failed"]), "worst": worst,
            "window": (s["start_utc"], s["end_utc"]), "rec": recovery.get((scen, step)), "health": health.get((scen, step), ""),
        })

    # 단계 창에 맞춘 컨테이너 피크·DB 최대
    def peaks(window):
        start, end = window
        peak = {c: [0.0, 0.0] for c in CONTAINERS}
        for r in stats_rows:
            if len(r) < 5 or not in_window(r[0], start, end):
                continue
            name = r[1].replace("terre-service-", "").rsplit("-", 1)[0]
            if name in peak:
                peak[name][0] = max(peak[name][0], pct(r[2]))
                peak[name][1] = max(peak[name][1], pct(r[4]))
        return peak

    def db_peak(window):
        start, end = window
        best = [0, 0, 0]
        for r in db_rows:
            if len(r) >= 4 and in_window(r[0], start, end) and r[1].isdigit():
                best = [max(best[0], int(r[1])), max(best[1], int(r[2])), max(best[2], int(r[3]))]
        return best

    WARMUP = "5"   # 데우기 단계. 요약·결론에서는 뺀다
    scen_order = []
    for r in rows:
        if r["scen"] not in scen_order:
            scen_order.append(r["scen"])
    step_order = []
    for r in rows:
        if r["step"] not in step_order and r["step"] != WARMUP:
            step_order.append(r["step"])
    step_order.sort(key=int)

    # 결론 한 줄
    conclusion = []
    for scen in scen_order:
        sr = [r for r in rows if r["scen"] == scen and r["step"] != WARMUP]
        ok = [r for r in sr if r["light"] == "🟢"]
        bad = [r for r in sr if r["light"] == "🔴"]
        last_ok = f"{ok[-1]['step']}명까지 여유" if ok else "여유 구간 없음"
        first_bad = f"{bad[0]['step']}명부터 기준 초과" if bad else "측정 범위 안에서 기준 초과 없음"
        conclusion.append(f"{NAMES.get(scen, scen)}: {last_ok}, {first_bad}")
    bottleneck = "-"
    if stats_rows and rows:
        allpeak = peaks((rows[0]["window"][0], rows[-1]["window"][1]))
        bottleneck = max(allpeak.items(), key=lambda kv: kv[1][0])
        bottleneck = f"{bottleneck[0]} (CPU 최고 {bottleneck[1][0]:.0f}%, 메모리 최고 {bottleneck[1][1]:.0f}%)"

    L = []
    L.append(f"# 부하 테스트 결과 ({out.name})")
    L.append("")
    L.append(f"**결론:** {' / '.join(conclusion)} / 가장 먼저 포화된 컨테이너: {bottleneck}")
    L.append("")
    L.append("## 1. 한눈에")
    L.append("")
    L.append("| 시나리오 | " + " | ".join(f"{s}명" for s in step_order) + " |")
    L.append("|---|" + "---|" * len(step_order))
    for scen in scen_order:
        cells = []
        for st in step_order:
            r = next((x for x in rows if x["scen"] == scen and x["step"] == st), None)
            cells.append(f"{r['light']} {r['summ']['failed']*100:.1f}%" if r else "⚪ 생략")
        L.append(f"| {NAMES.get(scen, scen)} | " + " | ".join(cells) + " |")
    L.append("")
    L.append("🟢 p95 가 기준의 70% 미만·에러율 1% 미만 / 🟡 기준 이내·에러율 10% 미만 / 🔴 기준 초과 또는 에러율 10% 이상 / ⚪ 앞 단계가 무너져 생략. 칸의 숫자는 에러율")
    L.append("")
    L.append("## 2. 측정 조건")
    L.append("")
    L.append("| 항목 | 값 |")
    L.append("|---|---|")
    L.append(f"| 대상 | {meta.get('base', '-')} |")
    L.append(f"| 배포 이미지 | {meta.get('image', '-')} |")
    L.append(f"| 시작(UTC) | {meta.get('started_utc', '-')} |")
    L.append(f"| 단계 | {meta.get('steps', '-')}명, 단계마다 {meta.get('hold', '-')} 유지, 순서 {meta.get('order', '-')} |")
    L.append(f"| 한가할 때 layers 응답 | {meta.get('baseline_ms', '-')}ms |")
    L.append("| 서버 | EC2 t3.xlarge (4 vCPU · 15GB), compose 5개, 메모리 상한 db 2g·backend 2g·screening 1g·redis 512m·web 256m |")
    L.append("| 실행 위치 | 내 PC 의 k6 (브라우저 캐시 없음 = 처음 연 사용자 기준) |")
    L.append("")
    L.append("## 3. 단계별 p95 (ms)")
    L.append("")
    for scen in scen_order:
        sr = [r for r in rows if r["scen"] == scen]
        seen = {g for r in sr for g in r["summ"]["groups"] if g != "login"}
        groups = [g for g in GROUP_LABEL if g in seen] + sorted(seen - set(GROUP_LABEL))
        L.append(f"### {NAMES.get(scen, scen)}")
        L.append("")
        L.append("| 단계 | 요청 수 | 초당 요청 | 에러율 | " + " | ".join(f"{GROUP_LABEL.get(g, g)} ({P95_LIMIT.get(g, DEFAULT_LIMIT)})" for g in groups) + " | 회복 |")
        L.append("|---|---|---|---|" + "---|" * len(groups) + "---|")
        for r in sr:
            s = r["summ"]
            cells = []
            for g in groups:
                v = s["groups"].get(g)
                if not v:
                    cells.append("-")
                    continue
                lim = P95_LIMIT.get(g, DEFAULT_LIMIT)
                mark = "**" if v["p95"] > lim else ""
                cells.append(f"{mark}{v['p95']:.0f}{mark}")
            rec = r["rec"]
            rec_txt = (f"{rec['seconds']}초" + ("" if rec["recovered"].lower() == "true" else " ❌")) if rec else "-"
            label = "데우기 5명" if r["step"] == WARMUP else f"{r['step']}명"
            L.append(f"| {r['light']} {label} | {s['reqs']:,} | {s['rps']:.1f} | {s['failed']*100:.2f}% | " + " | ".join(cells) + f" | {rec_txt} |")
        L.append("")
        L.append("굵은 글씨 = 기준 초과. 회복 = 부하가 끝난 뒤 layers 가 3번 연속 정상(한가할 때 ×3 이내)으로 돌아오기까지 걸린 시간")
        L.append("")
    if stats_rows:
        L.append("## 4. 컨테이너 피크 (단계 동안 최고 CPU% / 메모리% — 메모리는 상한 대비)")
        L.append("")
        L.append("| 단계 | " + " | ".join(CONTAINERS) + " | DB 연결 / 실행 중 / 잠금 대기 |")
        L.append("|---|" + "---|" * len(CONTAINERS) + "---|")
        for r in rows:
            pk = peaks(r["window"])
            dp = db_peak(r["window"])
            label = "데우기" if r["step"] == WARMUP else f"{r['step']}명"
            L.append(f"| {NAMES.get(r['scen'], r['scen'])[:1]} {label} | " + " | ".join(f"{pk[c][0]:.0f} / {pk[c][1]:.0f}" for c in CONTAINERS) + f" | {dp[0]} / {dp[1]} / {dp[2]} |")
        L.append("")
        L.append("CPU% 는 docker stats 기준(코어 1개 = 100%, 서버 전체 400%). DB 연결은 pg_stat_activity 의 현재 DB 연결 수")
        L.append("")
    L.append("## 5. 상태 변화")
    L.append("")
    L.append("| 항목 | 결과 |")
    L.append("|---|---|")
    restarts = re.findall(r"/terre-service-(\S+) restart=(\d+) oom=(\w+)", after)
    if restarts:
        L.append("| 재시작 횟수 / 메모리 초과 종료 | " + ", ".join(f"{n} {c}회/{o}" for n, c, o in restarts) + " |")
    else:
        L.append("| 재시작 횟수 / 메모리 초과 종료 | (after-server.txt 없음) |")
    L.append(f"| backend 오류 로그 줄 수 | {len(errors)} |")
    for (scen, step), h in health.items():
        L.append(f"| {NAMES.get(scen, scen)[:1]} {step}명 뒤 컨테이너 | {h.strip()} |")
    L.append("")
    if errors:
        L.append("backend 오류 로그 첫 5줄:")
        L.append("")
        L.append("```")
        L.extend(e[:160] for e in errors[:5])
        L.append("```")
        L.append("")
    L.append("## 6. 판정과 도입안 (사람이 채움)")
    L.append("")
    L.append("- 시연 목표(동시 50명) 충족 여부: ")
    L.append("- 병목 컨테이너와 근거: ")
    L.append("- 예상(DB 연결 풀 10개, t3 크레딧)과 맞았는지: ")
    L.append("")
    L.append("| 우선순위 | 도입안 | 근거(위 표의 수치) | Jira |")
    L.append("|---|---|---|---|")
    L.append("| 1 | | | |")
    L.append("| 2 | | | |")
    L.append("| 3 | | | |")
    L.append("| 4 | | | |")
    L.append("")
    L.append("원자료: 단계별 `<시나리오>-<단계>-report.html`(k6 그래프), `*-summary.json`, `stats.csv`, `db.csv`, `recovery-probes.csv`, `backend-errors.txt`")
    (out / "report.md").write_text("\n".join(L) + "\n", encoding="utf-8")
    print(f"보고서: {out / 'report.md'}")
    print("\n".join(L[:12]))


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit("사용법: python report.py <결과 폴더>")
    main(sys.argv[1])
