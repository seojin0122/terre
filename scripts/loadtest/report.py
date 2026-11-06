"""부하 테스트 결과 폴더 → report.md (S15P31C107-126).

    python scripts/loadtest/report.py scripts/loadtest/results/<시각>

run.ps1 이 끝날 때 자동으로 부른다. 읽는 파일: meta.csv, steps.csv, recovery.csv, health.csv, <시나리오>-<단계>-summary.json,
stats.csv·db.csv(서버 관찰, 로컬 실행이면 없음), before/after-server.txt, backend-errors.txt, <시나리오>-<단계>-k6.err.log.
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


# 시나리오가 "실제로 수행됐다" 고 보려면 이 경로들에 요청이 있어야 한다 (!138 리뷰: 빈 목록 200 만 받고 일찍 끝나도 "여유" 로 판정됐음)
REQUIRED_GROUPS = {"a": ["index", "layers", "tile_protected"], "b": ["sites", "site", "nearby", "hex_eval"]}


def light(p95_ratio, failed, checks_fail=0.0, valid=True, complete=True):
    """신호등. p95_ratio = p95/기준 중 최대값, checks_fail = 기능 check 실패율.
    ⚪ = 측정 무효(파일 없음·요청 0건·k6 오류) 또는 불완전(필수 경로 미수행) — 처리 가능 인원의 근거로 쓰지 않는다.
    단, 에러율·check 실패가 기준을 넘긴 결과는 불완전해도 🔴 (한계에 닿아 일찍 끝난 것이므로 유효한 실패)."""
    if not valid:
        return "⚪"
    if failed >= 0.10 or p95_ratio > 1.0 or checks_fail >= 0.10:
        return "🔴"
    if not complete:
        return "⚪"
    if failed >= 0.01 or p95_ratio > 0.7 or checks_fail >= 0.01:
        return "🟡"
    return "🟢"


def load_summary(path):
    """k6 --summary-export → {groups: {name: {p50,p95,max,failed}}, failed, reqs, rps, checks}"""
    m = json.loads(path.read_text(encoding="utf-8"))["metrics"]
    groups = {}
    for key, val in m.items():
        mm = re.match(r"http_req_duration\{name:([^}]+)\}", key)
        if mm:
            groups[mm.group(1)] = {"p50": val.get("p(50)", 0), "p95": val.get("p(95)", 0), "max": val.get("max", 0), "failed": None}
    for key, val in m.items():  # lib.js thresholds() 가 이름별 http_req_failed 를 넣어 두면 여기서 읽힘
        mm = re.match(r"http_req_failed\{name:([^}]+)\}", key)
        if mm and mm.group(1) in groups:
            groups[mm.group(1)]["failed"] = val.get("value", 0.0)
    ck = m.get("checks", {})
    return {
        "groups": groups,
        "failed": m.get("http_req_failed", {}).get("value", 0.0),
        "reqs": int(m.get("http_reqs", {}).get("count", 0)),
        "rps": m.get("http_reqs", {}).get("rate", 0.0),
        "checks": (int(ck.get("passes", 0)), int(ck.get("fails", 0))),
    }


# backend 로그 한 줄: 시각 LEVEL pid --- [app] [thread] logger : 메시지
LOG_RE = re.compile(r"^(\S+)\s+(WARN|ERROR)\s+\d+\s+---\s+\[[^\]]*\]\s+\[[^\]]*\]\s+(\S+)\s*:\s*(.*)$")
# 아는 메시지의 뜻. (정규화한 메시지의 앞부분, 설명)
ERROR_MEANING = [
    ("HikariPool-1 - Connection is not available", "DB 연결 풀(10개)이 다 쓰여 30초 기다리다 포기 → 그 요청은 503 또는 500 응답"),
    ("저장소 접근 실패", "위 DB 연결 실패를 GlobalExceptionHandler 가 받아 503 으로 돌려준 기록(같은 사건)"),
    ("Could not open JPA EntityManager", "트랜잭션 시작 단계에서 DB 연결을 못 받음. 핸들러가 못 잡아 500 으로 나감(같은 사건)"),
    ("Servlet.service() for servlet", "요청 처리 중 예외(대부분 위 DB 연결 실패의 스택) → 500"),
    ("Could not write JSON","응답을 쓰기 전에 클라이언트가 끊음(k6 60초 타임아웃·브라우저 취소)"),
    ("Health contributor", "docker 헬스체크의 DB 핑까지 느려짐(수 초). 연속 실패하면 unhealthy"),
    ("DataSource health check failed", "헬스체크가 DB 연결을 못 받아 실패. 3번 연속이면 컨테이너가 unhealthy 로 표시됨"),
    ("OutOfMemory", "JVM 메모리 부족 — 컨테이너 재시작 필요"),
]


def normalize_msg(msg):
    msg = re.sub(r"\d+ms", "Nms", msg)
    msg = re.sub(r"(total|active|idle|waiting)=\d+", r"\1=N", msg)
    msg = re.sub(r"\[Request processing failed: ([^\]]*)\].*", r"[\1]", msg)
    return msg[:140]


def meaning_of(msg):
    for head, why in ERROR_MEANING:
        if head in msg:
            return why
    return ""


def parse_backend_errors(lines):
    """→ [(utc 'HH:MM:SS', level, 정규화 메시지, 원문)]"""
    from datetime import datetime, timezone
    out = []
    for ln in lines:
        m = LOG_RE.match(ln.strip())
        if not m:
            continue
        ts, level, _logger, msg = m.groups()
        try:
            utc = datetime.fromisoformat(ts).astimezone(timezone.utc).strftime("%H:%M:%S")
        except ValueError:
            utc = ts[11:19]
        out.append((utc, level, normalize_msg(msg), ln.strip()))
    return out


def parse_k6_errors(path):
    """k6 stderr 의 Request Failed 줄 → Counter[(요청 종류, 오류 종류)]"""
    from collections import Counter
    c = Counter()
    if not path.exists():
        return c
    for ln in path.read_text(encoding="utf-8", errors="replace").splitlines():
        m = re.search(r'error="(\w+) \\"([^\\"]+)\\": (.*?)"', ln)
        if not m:
            continue
        method, url, err = m.groups()
        url = re.sub(r"^https?://[^/]+", "", url)
        url = re.sub(r"/\d+", "/N", url)
        url = re.sub(r"\?.*", "", url)
        c[(f"{method} {url}", err)] += 1
    return c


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
        # 파일이 없거나 깨져도 행을 남긴다 — 빠뜨리면 "그 단계는 없었던 것" 이 돼 무효가 숨는다 (!138 리뷰)
        try:
            summ = load_summary(sp) if sp.exists() else None
        except (ValueError, KeyError, OSError):
            summ = None
        valid = str(s.get("valid", "True")).strip().lower() != "false" and summ is not None and summ["reqs"] > 0
        reason = (s.get("reason") or "").strip()
        if summ is None:
            reason = reason or ("summary 파일 손상" if sp.exists() else "summary 파일 없음")
            summ = {"groups": {}, "failed": 0.0, "reqs": 0, "rps": 0.0, "checks": (0, 0)}
        elif summ["reqs"] <= 0:
            reason = reason or "요청 0건"
        present = {g for g, v in summ["groups"].items() if v["p95"] > 0 or v["max"] > 0}
        missing = [g for g in REQUIRED_GROUPS.get(scen, []) if g not in present]
        complete = not missing
        passes, fails = summ["checks"]
        checks_fail = fails / (passes + fails) if (passes + fails) > 0 else 0.0
        ratios = {g: v["p95"] / P95_LIMIT.get(g, DEFAULT_LIMIT) for g, v in summ["groups"].items() if g != "login"}
        worst = max(ratios.items(), key=lambda kv: kv[1]) if ratios else ("-", 0)
        lt = light(worst[1], summ["failed"], checks_fail, valid, complete)
        # 실제 기준 위반(lib.js thresholds 와 같은 선): 에러율 ≥1%, p95 > 기준, 체크 실패 ≥1%. 색(🟡)과 별개로 "첫 한계 단계" 계산에 쓴다 (!138 리뷰)
        over = valid and (summ["failed"] >= 0.01 or worst[1] > 1.0 or checks_fail >= 0.01)
        status = ""
        if not valid:
            status = f"무효({reason})" if reason else "무효"
        elif lt == "⚪":
            status = "불완전(미수행: " + ", ".join(GROUP_LABEL.get(g, g) for g in missing) + ")"
        rows.append({
            "scen": scen, "step": step, "summ": summ, "light": lt, "worst": worst, "checks_fail": checks_fail,
            "valid": valid, "complete": complete, "missing": missing, "status": status, "over": over,
            "window": (s["start_utc"], s["end_utc"]),
            # 데우기 회복 기록은 예전 run.ps1 이 'warmup' 키로 남겼음(!138 리뷰). 지금은 단계 키(5)와 같지만 옛 결과도 읽히게 둘 다 본다
            "rec": recovery.get((scen, step)) or (recovery.get((scen, "warmup")) if step == "5" else None),
            "health": health.get((scen, step), ""),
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
        bad = [r for r in sr if r["over"]]   # 색이 아니라 실제 위반으로. 🟡(에러율 1~10%)도 기준 초과
        last_ok = f"{ok[-1]['step']}명까지 여유" if ok else "여유 구간 없음"
        first_bad = f"{bad[0]['step']}명부터 기준 초과" if bad else "측정 범위 안에서 기준 초과 없음"
        odd = [r for r in sr if r["light"] == "⚪"]
        note = ("; " + ", ".join(f"{r['step']}명 측정 {r['status']}" for r in odd)) if odd else ""
        conclusion.append(f"{NAMES.get(scen, scen)}: {last_ok}, {first_bad}{note}")
    bottleneck = "-"
    if stats_rows and rows:
        allpeak = peaks((rows[0]["window"][0], rows[-1]["window"][1]))
        bottleneck = max(allpeak.items(), key=lambda kv: kv[1][0])
        bottleneck = f"{bottleneck[0]} (CPU 최고 {bottleneck[1][0]:.0f}%, 메모리 최고 {bottleneck[1][1]:.0f}%)"

    L = []
    L.append(f"# {meta.get('title') or '부하 테스트 결과'} ({out.name})")   # meta.csv 에 title 줄을 넣으면 제목이 바뀜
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
            if not r:
                cells.append("⚪ 생략")
            elif r["light"] == "⚪":
                cells.append(f"⚪ {r['status']}")
            else:
                cf = f" · 체크 실패 {r['checks_fail']*100:.0f}%" if r["checks_fail"] >= 0.01 else ""
                cells.append(f"{r['light']} {r['summ']['failed']*100:.1f}%{cf}")
        L.append(f"| {NAMES.get(scen, scen)} | " + " | ".join(cells) + " |")
    L.append("")
    L.append("🟢 p95 가 기준의 70% 미만·에러율 1% 미만·기능 체크 실패 1% 미만 / 🟡 기준 이내·에러율 10% 미만 / 🔴 기준 초과 또는 에러율·체크 실패 10% 이상 / "
             "⚪ 생략(앞 단계가 무너짐)·무효(파일 없음·요청 0건·k6 오류)·불완전(필수 경로 미수행) — ⚪ 는 처리 가능 인원의 근거로 쓰지 않음. 칸의 숫자는 에러율")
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
                if v["p95"] == 0 and v["max"] == 0:
                    cells.append("-")   # 요청이 한 번도 안 감(자동 중단 등). 0ms 가 아님
                    continue
                lim = P95_LIMIT.get(g, DEFAULT_LIMIT)
                mark = "**" if v["p95"] > lim else ""
                cells.append(f"{mark}{v['p95']:.0f}{mark}")
            rec = r["rec"]
            rec_txt = (f"{rec['seconds']}초" + ("" if rec["recovered"].lower() == "true" else " ❌")) if rec else "-"
            label = "데우기 5명" if r["step"] == WARMUP else f"{r['step']}명"
            if r["status"]:
                label += f" ({r['status']})"
            L.append(f"| {r['light']} {label} | {s['reqs']:,} | {s['rps']:.1f} | {s['failed']*100:.2f}% | " + " | ".join(cells) + f" | {rec_txt} |")
        L.append("")
        L.append("굵은 글씨 = 기준 초과. `-` = 그 단계에서 요청이 한 번도 안 감(자동 중단 등). 회복 = 부하가 끝난 뒤 layers 가 3번 연속 정상(한가할 때 ×3 이내)으로 돌아오기까지 걸린 시간")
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
        # 4-2. 단계별 평균 CPU — t3 는 4 vCPU 의 40%(=160%) 를 넘게 쓰면 CPU 크레딧이 깎인다
        CREDIT_LINE = 160.0
        def avg_cpu(window):
            start, end = window
            tot, dbv = defaultdict(float), []
            for r in stats_rows:
                if len(r) < 5 or not in_window(r[0], start, end) or not r[1].startswith("terre-service"):
                    continue
                tot[r[0]] += pct(r[2])
                if "db-1" in r[1]:
                    dbv.append(pct(r[2]))
            if not tot:
                return None
            return sum(tot.values()) / len(tot), (sum(dbv) / len(dbv) if dbv else 0.0)
        L.append("### 4-2. 단계별 평균 CPU 와 크레딧 (t3 기준선 160% = 4 vCPU 의 40%)")
        L.append("")
        L.append("| 단계 | 전체 CPU 평균 | db 평균 | 초당 요청 | 크레딧 |")
        L.append("|---|---|---|---|---|")
        for r in rows:
            a = avg_cpu(r["window"])
            if not a:
                continue
            label = "데우기 5명" if r["step"] == WARMUP else f"{r['step']}명"
            credit = "안 깎임 ✅" if a[0] < CREDIT_LINE else f"깎임 (약 {(a[0]-CREDIT_LINE)/100:.1f}크레딧/분)"
            L.append(f"| {NAMES.get(r['scen'], r['scen'])[:1]} {label} | {a[0]:.0f}% | {a[1]:.0f}% | {r['summ']['rps']:.0f} | {credit} |")
        L.append("")
        L.append("크레딧 1개 = CPU 1개를 1분 동안 100% 쓰는 양. 쉴 때 시간당 96개가 차고 최대 2,304개(24시간분)까지 쌓임. "
                 "잔액이 최대치 근처면 4 vCPU 를 꽉 쓰는 측정도 1시간에 144개(6%)만 쓰므로 1~3시간 측정은 낮에 해도 됨. "
                 "잔액·Unlimited 모드 여부는 AWS 콘솔 EC2 모니터링의 CPUCreditBalance 에서만 확인 가능")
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
    L.append("## 6. 판정과 도입안 (사람이 채움)")
    L.append("")
    # 사람이 쓴 판정·도입안(decision.md)이 결과 폴더에 있으면 그것을 쓰고, 없으면 빈 양식을 남긴다
    decision = out / "decision.md"
    if decision.exists():
        L.extend(decision.read_text(encoding="utf-8-sig").rstrip("\n").splitlines())
        L.append("")
    else:
        L.append("- 시연 목표(동시 50명) 충족 여부:")
        L.append("- 병목 컨테이너와 근거:")
        L.append("- 예상(DB 연결 풀 10개, t3 크레딧)과 맞았는지:")
        L.append("")
        L.append("| 우선순위 | 도입안 | 근거(위 표의 수치) | Jira |")
        L.append("|---|---|---|---|")
        L.append("| 1 | | | |")
        L.append("| 2 | | | |")
        L.append("| 3 | | | |")
        L.append("| 4 | | | |")
        L.append("")
    # 7. 에러 상세 — 단계별로 "몇 건이, 어디서, 왜" 를 k6 쪽과 backend 로그 쪽에서 맞춰 본다
    parsed = parse_backend_errors(errors)
    L.append("## 7. 에러 상세")
    L.append("")
    L.append("### 7-1. 단계별 집계")
    L.append("")
    L.append("| 단계 | 실패 요청(k6) | 이름별 실패율 | 체크 실패 | k6 타임아웃·연결 오류 | backend WARN / ERROR 줄 | 가장 많은 backend 메시지 |")
    L.append("|---|---|---|---|---|---|---|")
    step_errs = {}
    for r in rows:
        s = r["summ"]
        n_fail = round(s["reqs"] * s["failed"])
        by_name = [(g, v["failed"]) for g, v in s["groups"].items() if v.get("failed")]
        by_name_txt = ", ".join(f"{GROUP_LABEL.get(g, g)} {f*100:.1f}%" for g, f in sorted(by_name, key=lambda x: -x[1])[:4]) or "-"
        k6e = parse_k6_errors(out / f"{r['scen']}-{r['step']}-k6.err.log")
        k6_txt = ", ".join(f"{u} {e} {n}건" for (u, e), n in k6e.most_common(3)) or "-"
        start, end = r["window"]
        inwin = [p for p in parsed if in_window(p[0], start, end)]
        step_errs[(r["scen"], r["step"])] = inwin
        n_warn = sum(1 for p in inwin if p[1] == "WARN")
        n_err = sum(1 for p in inwin if p[1] == "ERROR")
        top = defaultdict(int)
        for p in inwin:
            top[p[2]] += 1
        top_txt = max(top.items(), key=lambda kv: kv[1]) if top else None
        top_txt = f"{top_txt[0][:60]} ({top_txt[1]}건)" if top_txt else "-"
        label = "데우기 5명" if r["step"] == WARMUP else f"{r['step']}명"
        L.append(f"| {NAMES.get(r['scen'], r['scen'])[:1]} {label} | {n_fail:,} / {s['reqs']:,} ({s['failed']*100:.2f}%) | {by_name_txt} | {s['checks'][1]} / {sum(s['checks'])} | {k6_txt} | {n_warn} / {n_err} | {top_txt} |")
    L.append("")
    L.append("실패 요청 = k6 가 센 http_req_failed(4xx·5xx·타임아웃·연결 오류). 이름별 실패율은 lib.js thresholds() 가 넣는 `http_req_failed{name}` 이 있을 때만 채워짐. "
             "체크 실패 = 스크립트의 check() 가 틀린 횟수(로그인·응답 모양). backend 줄 수는 그 단계 시간 창(UTC) 안의 WARN/ERROR 로그")
    L.append("")
    # nginx 접근 로그 집계(run.ps1 이 nginx-status.txt / nginx-total.txt 로 수거)
    STATUS_MEANING = {
        "499": "클라이언트가 먼저 끊음(k6 60초 타임아웃·단계 끝 정리). 서버 잘못 아님",
        "500": "서버 내부 오류(트랜잭션 시작에 DB 연결 못 받음 등)",
        "503": "저장소 접근 실패 — GlobalExceptionHandler 가 DB 연결 실패를 503 으로 답함",
        "502": "backend 가 응답 안 함(죽었거나 재시작 중)",
        "504": "nginx 가 backend 응답을 기다리다 포기",
        "401": "인증 실패(테스트 계정 준비 때 '로그인 → 없으면 가입' 순서라 처음 10건은 정상)",
        "404": "없는 주소",
    }
    ngx = (out / "nginx-status.txt")
    if ngx.exists():
        total = {}
        for ln in (out / "nginx-total.txt").read_text(encoding="utf-8-sig", errors="replace").splitlines() if (out / "nginx-total.txt").exists() else []:
            p = ln.split(None, 1)
            if len(p) == 2 and p[0].isdigit():
                total[p[1].strip()] = int(p[0])
        per_api = defaultdict(lambda: defaultdict(int))
        for ln in ngx.read_text(encoding="utf-8-sig", errors="replace").splitlines():
            p = ln.split(None, 2)
            if len(p) == 3 and p[0].isdigit():
                per_api[p[2].strip()][p[1]] += int(p[0])
        L.append("### 7-2. API 별 실패 응답 (nginx 접근 로그, 전체 측정 시간)")
        L.append("")
        L.append("| API | 전체 요청 | 실패(4xx·5xx) | 실패율 | 상태 코드별 | 끊김(499) |")
        L.append("|---|---|---|---|---|---|")
        def api_key(kv):
            api, codes = kv
            return -sum(n for c, n in codes.items() if c != "499")
        for api, codes in sorted(per_api.items(), key=api_key):
            tot = total.get(api, 0)
            fail = sum(n for c, n in codes.items() if c != "499")
            codes_txt = ", ".join(f"{c} {n}" for c, n in sorted(codes.items()) if c != "499") or "-"
            rate = f"{fail / tot * 100:.1f}%" if tot else "-"
            L.append(f"| `{api}` | {tot:,} | {fail} | {rate} | {codes_txt} | {codes.get('499', 0)} |")
        L.append("")
        L.append("| 코드 | 뜻 |")
        L.append("|---|---|")
        for c in sorted({c for codes in per_api.values() for c in codes}):
            L.append(f"| {c} | {STATUS_MEANING.get(c, '')} |")
        L.append("")
        L.append("499 는 k6 의 실패 집계에 타임아웃으로만 일부 들어가고, 단계가 끝나며 끊긴 요청은 들어가지 않음. 전체 요청에는 setup·회복 측정 요청도 포함")
        L.append("")
    L.append("### 7-3. backend 메시지 종류별 (전체 측정 시간)")
    L.append("")
    if parsed:
        kinds = defaultdict(lambda: {"n": 0, "first": None, "first_step": "", "level": "", "raw": ""})
        for utc, level, msg, raw in parsed:
            k = kinds[msg]
            k["n"] += 1
            if k["first"] is None or utc < k["first"]:
                k["first"], k["level"], k["raw"] = utc, level, raw
                k["first_step"] = next((f"{NAMES.get(r['scen'], r['scen'])[:1]} {r['step']}명" for r in rows if in_window(utc, *r["window"])), "단계 사이")
        L.append("| 건수 | 수준 | 메시지 | 처음 나온 때(UTC) | 뜻 |")
        L.append("|---|---|---|---|---|")
        for msg, k in sorted(kinds.items(), key=lambda kv: -kv[1]["n"]):
            L.append(f"| {k['n']} | {k['level']} | `{msg.replace('|', '¦')}` | {k['first']} ({k['first_step']}) | {meaning_of(msg)} |")
        L.append("")
        L.append("### 7-4. 분 단위 타임라인 (backend WARN+ERROR 수, 에러가 있던 분만)")
        L.append("")
        per_min = defaultdict(int)
        for utc, _level, _msg, _raw in parsed:
            per_min[utc[:5]] += 1
        L.append("| 분(UTC) | 단계 | 건수 | 막대 |")
        L.append("|---|---|---|---|")
        for minute in sorted(per_min):
            n = per_min[minute]
            t = minute + ":30"
            step_label = next((f"{NAMES.get(r['scen'], r['scen'])[:1]} {r['step']}명" for r in rows if in_window(t, *r["window"])), "회복·사이")
            L.append(f"| {minute} | {step_label} | {n} | {'█' * min(40, max(1, n // 5))} |")
        L.append("")
        L.append("### 7-5. 원문 보기")
        L.append("")
        L.append("`backend-errors.txt` 에 전체 줄이 있음(시각은 서버 시간 KST). 찾는 법:")
        L.append("")
        L.append("```")
        L.append("rg 'Connection is not available' backend-errors.txt        # 종류로")
        L.append("rg '^2026-..-..T12:2[2-4]' backend-errors.txt               # 시간(KST)으로")
        L.append("rg 'ERROR' backend-errors.txt | head                        # ERROR 만")
        L.append("```")
        L.append("")
        L.append("종류별 원문 한 줄씩:")
        L.append("")
        L.append("```")
        for msg, k in sorted(kinds.items(), key=lambda kv: -kv[1]["n"])[:8]:
            L.append(k["raw"][:220])
        L.append("```")
    else:
        L.append("backend 로그에 WARN/ERROR 없음")
    L.append("")
    L.append("원자료: 단계별 `<시나리오>-<단계>-report.html`(k6 그래프), `*-summary.json`, `*-k6.err.log`(k6 쪽 실패), `stats.csv`, `db.csv`, `recovery-probes.csv`, `backend-errors.txt`, `nginx-status.txt`·`nginx-total.txt`(API 별 상태 코드)")
    # 사람이 쓴 문제 목록(triage.md)이 결과 폴더에 있으면 제목 바로 아래, 맨 위에 끼워 넣는다 (decision.md 는 6절 아래)
    triage = out / "triage.md"
    if triage.exists():
        L[2:2] = triage.read_text(encoding="utf-8-sig").rstrip("\n").splitlines() + [""]
    # 줄 끝 공백 제거 — CI 의 docs-check(git diff --check)가 문서의 끝 공백을 실패로 본다
    (out / "report.md").write_text("\n".join(l.rstrip() for l in L) + "\n", encoding="utf-8")
    print(f"보고서: {out / 'report.md'}")
    print("\n".join(L[:12]))


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit("사용법: python report.py <결과 폴더>")
    main(sys.argv[1])
