"""원문 대조 규칙. AI 가 낸 인용 · 숫자 · 단위 · 기간 · 대상을 원문(PDF 글자 또는 글자 인식 결과)과 맞춰 본다.

- 인용문은 그 쪽 원문에 이어진 글자로 있어야 한다. 저장하는 인용문은 원문에서 그 자리 글자로 되살린다
- 측정값은 숫자와 단위가 인용문 안에 함께 있어야 한다. 범위(1.5~3.25)를 한쪽 끝이나 평균으로 바꾸지 않는다
- 농도 단위(mg/L · ppm · µg/m³ · mg/kg)를 배출량(톤) 항목의 값으로 쓰지 않는다
- 계획 · 목표 · 하지 않음 · 미측정 서술은 실적 값으로 미리 채우지 않는다
- 기간 · 대상은 인용문이나 그 글이 속한 제목에 있을 때만 남긴다. 없으면 비우고 확인 메모를 단다
"""
from __future__ import annotations

import difflib
import re
import unicodedata

NUM = r"[-+]?\d{1,3}(?:,\d{3})+(?:\.\d+)?|[-+]?\d+(?:\.\d+)?"
NUM_RE = re.compile(NUM)
RANGE_RE = re.compile(rf"({NUM}|불검출|N\.?D\.?)\s*[~∼〜\-–]\s*({NUM})")
CONCENTRATION_UNITS = ("mg/l", "㎎/ℓ", "mg/ℓ", "ppm", "ppb", "µg/m³", "μg/m³", "ug/m3", "㎍/㎥", "mg/kg", "㎎/㎏", "개/100ml", "mpn/100ml", "db(a)", "db")
MASS_HINTS = ("배출량", "톤", "tco2", "ton", "kg ", "배출 총량", "폐기물 발생량")
NOT_ACTUAL = {"PLANNED", "NEGATIVE", "NOT_MEASURED"}
TOC_RE = re.compile(r"(\.{3,}|·{3,}|…{2,})\s*\d{1,3}\s*$")


def nfkc(s: str) -> str:
    return unicodedata.normalize("NFKC", s or "")


def squash(s: str) -> str:
    """공백을 모두 뺀 비교용 글자열"""
    return "".join(ch for ch in nfkc(s) if not ch.isspace())


def _squash_index(text: str) -> tuple[str, list[int]]:
    out, idx = [], []
    t = nfkc(text)
    for i, ch in enumerate(t):
        if not ch.isspace():
            out.append(ch)
            idx.append(i)
    return "".join(out), idx


def find_in_source(source: str, quote: str) -> tuple[int, int] | None:
    """공백 차이를 무시하고 원문에서 인용문 자리를 찾는다. (시작, 끝) 원문(NFKC) 글자 번호"""
    sq, idx = _squash_index(source)
    q = squash(quote)
    if len(q) < 4:
        return None
    pos = sq.find(q)
    if pos < 0:
        return None
    return idx[pos], idx[pos + len(q) - 1] + 1


def restore(source: str, span: tuple[int, int]) -> str:
    t = nfkc(source)[span[0]:span[1]]
    return re.sub(r"\s+", " ", t).strip()


def numbers(s: str) -> list[str]:
    return [n.replace(",", "") for n in NUM_RE.findall(nfkc(s))]


def has_unit(text: str, unit: str | None) -> bool:
    if not unit:
        return True
    return squash(unit).lower() in squash(text).lower()


def is_concentration(unit: str | None) -> bool:
    u = squash(unit or "").lower()
    return any(squash(c).lower() == u or squash(c).lower() in u for c in CONCENTRATION_UNITS) if u else False


def wants_mass(indicator: dict) -> bool:
    text = " ".join(str(indicator.get(k) or "") for k in ("name", "requirements", "disclosure")).lower()
    return any(h in text for h in MASS_HINTS)


def looks_like_toc(quote: str) -> bool:
    lines = [ln for ln in nfkc(quote).splitlines() if ln.strip()]
    return bool(lines) and sum(1 for ln in lines if TOC_RE.search(ln)) >= max(1, len(lines) // 2)


def in_context(value: str | None, quote: str, heading: str | None, page_text: str | None) -> bool:
    """기간 · 대상 값이 인용문이나, 원문에 실제로 있는 제목 안에 있는지"""
    if not value:
        return True
    v = squash(value)
    if not v:
        return True
    ctx = squash(quote)
    if heading and (page_text is None or squash(heading) in squash(page_text)):
        ctx += squash(heading)
    if v in ctx:
        return True
    # 'DS부문 지속가능경영위원회'처럼 원문 낱말을 이어 붙인 값: 두 글자 이상 낱말이 모두 원문에 있어야 한다
    words = [squash(w) for w in re.split(r"[\s,·/()]+", nfkc(value)) if len(squash(w)) >= 2]
    return bool(words) and all(w in ctx for w in words)


def check_candidate(c: dict, indicator: dict, page_text: str | None, source: str) -> dict | None:
    """후보 하나를 원문과 대조한다. 버릴 후보면 None. 남길 후보는 고친 값과 확인 메모(reviewNotes)를 붙여 돌려준다.

    source: TEXT(PDF 글자로 대조) · IMAGE(그림에서 읽음: 글자 인식이 오기 전까지 대조할 원문이 없다)
    """
    notes: list[str] = list(c.get("reviewNotes") or [])
    quote = (c.get("quote") or "").strip()
    if not quote or looks_like_toc(quote):
        return None
    if source == "TEXT":
        span = find_in_source(page_text or "", quote)
        if span is None:
            return None                       # 원문에 없는 인용: 저장하지 않는다
        quote = restore(page_text or "", span)
    out = dict(c)
    out["quote"] = quote
    kind = c.get("statementKind") or "UNCLEAR"

    # 측정값: 숫자와 단위가 인용문 안에 함께 있어야 한다. 범위의 한쪽 끝만 고르지 않는다
    kept, ranges = [], list(c.get("ranges") or [])
    quote_nums = set(numbers(quote))
    quote_ranges = [(m.group(1), m.group(2)) for m in RANGE_RE.finditer(nfkc(quote))]
    for m in c.get("measurements") or []:
        value = str(m.get("value") or "").replace(",", "").strip()
        unit = m.get("unit")
        if not value or not (value in quote_nums or squash(value) in squash(quote)) or not has_unit(quote, unit):
            notes.append(f"'{m.get('metric') or '측정값'}' 값({m.get('value')} {unit or ''})이 인용문에서 단위와 함께 확인되지 않아 뺐습니다.".replace("  ", " "))
            continue
        hit = next(((lo, hi) for lo, hi in quote_ranges if value in (lo.replace(",", ""), hi.replace(",", ""))), None)
        if hit:
            notes.append(f"'{m.get('metric') or '측정값'}'은 범위({hit[0]}~{hit[1]})라 한 값으로 채우지 않았습니다.")
            ranges.append({"metric": m.get("metric"), "lower": hit[0], "upper": hit[1], "unit": unit, "period": m.get("period")})
            continue
        if is_concentration(unit) and wants_mass(indicator):
            notes.append(f"'{m.get('metric') or '측정값'}'은 농도({unit})라 배출량 항목의 값으로 쓰지 않습니다.")
            continue
        kept.append(m)
    out["measurements"] = kept
    out["ranges"] = ranges

    # 미리 채울 값: 실적 서술일 때만
    if kind in NOT_ACTUAL:
        if out.get("valueText"):
            notes.append({"PLANNED": "계획 · 목표 서술이라 실적 값으로 채우지 않았습니다.",
                          "NEGATIVE": "하지 않았다는 서술이라 실적 값으로 채우지 않았습니다.",
                          "NOT_MEASURED": "측정하지 않았다는 서술이라 값으로 채우지 않았습니다."}[kind])
        out["valueText"] = None
    elif out.get("valueText") and indicator.get("inputType") == "number":
        if not kept:
            out["valueText"] = None
        else:
            m = kept[0]
            out["valueText"] = f"{m.get('value')} {m.get('unit') or ''}".strip()

    # 기간 · 대상: 인용문이나 원문에 실제로 있는 제목에 있을 때만
    heading = c.get("heading")
    for field, label in (("period", "기간"), ("scope", "대상")):
        if not in_context(out.get(field), quote, heading, page_text if source == "TEXT" else None):
            notes.append(f"{label}('{out.get(field)}')이 인용문과 그 제목에서 확인되지 않아 비웠습니다.")
            out[field] = None
    out["reviewNotes"] = list(dict.fromkeys(notes))
    return out


# ── 글자 인식(OCR) 대조 ─────────────────────────────────────

def ocr_lines(blocks: list[dict]) -> list[dict]:
    """OCR 블록을 읽는 순서(위 → 아래, 왼 → 오른)로 줄로 묶는다"""
    bs = sorted(blocks, key=lambda b: (round(b["region"][1], 2), b["region"][0]))
    lines: list[list[dict]] = []
    for b in bs:
        mid = (b["region"][1] + b["region"][3]) / 2
        if lines:
            last = lines[-1]
            top = min(x["region"][1] for x in last)
            bot = max(x["region"][3] for x in last)
            if top <= mid <= bot:
                last.append(b)
                continue
        lines.append([b])
    out = []
    for ln in lines:
        ln.sort(key=lambda b: b["region"][0])
        out.append({"text": " ".join(b["text"] for b in ln), "blocks": ln})
    return out


def check_ocr(c: dict, blocks: list[dict]) -> dict:
    """그림에서 읽은 후보를 글자 인식 결과와 대조한다"""
    lines = ocr_lines(blocks)
    full = "\n".join(ln["text"] for ln in lines)
    quote = c.get("quote") or ""
    notes = [n for n in (c.get("reviewNotes") or []) if not str(n).startswith("글자 인식")]
    q = squash(quote)
    # 인용이 들어 있는 줄들을 찾는다(정확히 같으면 대조됨)
    sq, idx = _squash_index(full)
    pos = sq.find(q) if q else -1
    if pos >= 0:
        start, end = idx[pos], idx[pos + len(q) - 1] + 1
        regions = _regions_for(lines, start, end)
        return {"ordinal": c["ordinal"], "checkState": "OCR_MATCHED", "regions": regions, "ocrReading": None, "reviewNotes": notes}
    # 가장 비슷한 구간을 찾아 다르게 읽은 숫자를 보여 준다
    best, best_ratio, best_lines = "", 0.0, []
    for i in range(len(lines)):
        acc = ""
        for j in range(i, min(len(lines), i + 6)):
            acc = (acc + " " + lines[j]["text"]).strip()
            r = difflib.SequenceMatcher(None, q, squash(acc)).ratio()
            if r > best_ratio:
                best, best_ratio, best_lines = acc, r, lines[i:j + 1]
    # A similar reading helps a person compare the text, but does not locate the
    # actual quotation. In particular a row can contain both body and chart text.
    # Do not paint a bounding rectangle across those unrelated blocks.
    regions = []
    a_nums, o_nums = numbers(quote), numbers(best)
    diff = [f"{x} / {y}" for x, y in zip(a_nums, o_nums) if x != y]
    if best_ratio >= 0.6:
        msg = "글자 인식과 다르게 읽은 부분이 있습니다" + (f"(AI / 글자 인식: {', '.join(diff[:4])})" if diff else "") + ". 원문 쪽을 보고 확인해 주세요."
        reading = best
    else:
        msg = "글자 인식 결과에서 이 문장을 찾지 못했습니다. 원문 쪽을 보고 확인해 주세요."
        reading = None
    return {"ordinal": c["ordinal"], "checkState": "OCR_MISMATCH", "regions": regions, "ocrReading": reading, "reviewNotes": notes + [msg]}


# ── 숫자 순서 대조(스캔 표 쪽) ──────────────────────────────
# 표가 많은 스캔 쪽은 글자 인식이 기호 · 단위를 자주 틀린다(㎍/㎥ → μg/m, 1.0 → 1.O, 이하 → 이해, Ia → la).
# 그래서 문장 전체가 같지 않아도, 근거에서 가장 중요한 숫자들이 그 쪽 글자 인식에 같은 순서로 모두 있으면
# '숫자는 글자 인식과 같음'으로 본다. 숫자 하나라도 없으면 그 숫자를 알려 준다.
_O_IN_NUM = re.compile(r"(?<=[\d.])[Oo](?=[\d.%]|[^\w]|[a-zA-Z㎎㎍μ]|$)")
_SUBSCRIPT = re.compile(r"(?<=[A-Za-zμ])\d(?![\d.])")      # m3 · NO2 · Cr6 같은 단위 · 화학식 아래첨자는 숫자로 세지 않는다
_THOUSANDS = re.compile(r"(?<=\d),(?=\d{3}(?!\d))")
# 앞에 글자 · 숫자 · 닫는 괄호가 없는 "-" 는 음수 부호로 읽는다(PM-10 · 0.5-9.1 · US1-23 의 "-" 는 부호가 아니다)
_PLAIN_NUM = re.compile(r"(?:(?<![\w.)\]%])-)?\d+(?:\.\d+)?")


def ocr_numbers(s: str) -> list[str]:
    return [value for value, _, _ in _number_occurrences(s)]


def _number_occurrences(s: str) -> list[tuple[str, int, int]]:
    """Numbers plus their character offsets in the NFKC OCR block.

    Keep the existing numeric comparison rules, while retaining positions through
    removed chemical subscripts and thousands separators for narrow highlights.
    """
    text = _O_IN_NUM.sub("0", nfkc(s).replace("\u2212", "-"))
    indexes = list(range(len(text)))
    for pattern in (_SUBSCRIPT, _THOUSANDS):
        removed = {i for match in pattern.finditer(text) for i in range(*match.span())}
        indexes = [index for i, index in enumerate(indexes) if i not in removed]
        text = "".join(ch for i, ch in enumerate(text) if i not in removed)
    return [(match.group(), indexes[match.start()], indexes[match.end() - 1] + 1)
            for match in _PLAIN_NUM.finditer(text)]


def _partial_box(block: dict, start: int, end: int) -> list[float]:
    """Clip a line-level OCR box to the matched text span, without merging rows.

    OCR supplies a box per text block rather than per glyph. Character advance
    weights (wide CJK vs narrow digits/Latin) provide a bounded position inside
    that block; neighbouring blocks and columns can never enter the rectangle.
    """
    text = nfkc(block["text"])
    weights = [2 if unicodedata.east_asian_width(ch) in {"W", "F"} else 1 for ch in text]
    total = sum(weights) or 1
    x0, top, x1, bottom = block["region"]
    width = x1 - x0
    return [x0 + width * sum(weights[:start]) / total, top,
            x0 + width * sum(weights[:end]) / total, bottom]


def _number_context(text: str, start: int, end: int) -> set[str]:
    text = nfkc(text)
    left = "".join(ch for ch in text[max(0, start - 24):start] if ch.isalpha())[-12:]
    right = "".join(ch for ch in text[end:end + 24] if ch.isalpha())[:12]
    return {part[i:i + 2] for part in (left, right) for i in range(len(part) - 1)}


def _same(want: str, have: str) -> bool:
    """AI 가 음수로 옮긴 숫자는 글자 인식에도 음수가 있어야 같다(-1.2 와 1.2 는 다르다).
    글자 인식 쪽에만 붙은 '-' 는 글머리 줄표('- 2024년' → '-2024')인 일이 많아 무시한다"""
    return have == want if want.startswith("-") else have.lstrip("-") == want


def _unmatched(want: list[str], have: list[str]) -> list[str]:
    """순서를 지켜 가장 많이 짝지었을 때(최장 공통 부분열) 짝이 없는 인용문 숫자"""
    n, m = len(want), len(have)
    dp = [[0] * (m + 1) for _ in range(n + 1)]
    for i in range(n - 1, -1, -1):
        for j in range(m - 1, -1, -1):
            dp[i][j] = dp[i + 1][j + 1] + 1 if _same(want[i], have[j]) else max(dp[i + 1][j], dp[i][j + 1])
    out, i, j = [], 0, 0
    while i < n:
        if j < m and _same(want[i], have[j]):
            i, j = i + 1, j + 1
        elif j < m and dp[i][j + 1] >= dp[i + 1][j]:
            j += 1
        else:
            out.append(want[i])
            i += 1
    return out


def numbers_in_order(quote: str, blocks: list[dict]) -> dict:
    """인용문 숫자가 그 쪽 글자 인식(읽는 순서)에 같은 순서로 모두 있는지.
    있으면 실제 짝지은 숫자의 좁은 상자만, 없으면 순서대로 짝짓지 못한 숫자를 돌려준다.
    같은 숫자가 차트에도 있으면 인용문의 주변 글자와 맞는 위치를 우선한다.
    숫자만 같고 주변 글자에서 위치를 뒷받침하지 못하면 강조하지 않는다.
    사진 여러 장 · 칸 여러 개를 ' / ' 로 이어 붙인 인용은 AI 가 조각 순서를 바꿔 적기도 해서(예: 준설 전 / 중 / 후),
    전체 순서가 맞지 않으면 조각마다 따로 순서를 본다"""
    lines = ocr_lines(blocks)
    whole = _in_order(quote, lines)
    parts = [x for x in re.split(r"\s+/\s+", quote) if ocr_numbers(x)]
    if whole["ok"] or len(parts) < 2:
        return whole
    each = [_in_order(x, lines) for x in parts]
    if all(r["ok"] for r in each):
        return {"ok": True, "count": whole["count"], "missing": [], "regions": [b for r in each for b in r["regions"]]}
    return {**whole, "missing": [n for r in each for n in r["missing"]]}


def _in_order(quote: str, lines: list[dict]) -> dict:
    desired = _number_occurrences(quote)
    want = [value for value, _, _ in desired]
    seq = [(value, block, start, end)
           for line in lines for block in line["blocks"]
           for value, start, end in _number_occurrences(block["text"])]
    if not want:
        return {"ok": False, "count": 0, "missing": [], "regions": []}
    # A path keeps all requested numbers in order. Context takes precedence over
    # proximity so two nearby chart years do not beat the corresponding prose.
    # Only comparison positions change; unmatched-number rejection is unchanged.
    paths = {}
    for step, (value, qstart, qend) in enumerate(desired):
        qcontext = _number_context(quote, qstart, qend)
        previous = paths
        paths = {}
        prefix = None
        for index, (have, block, start, end) in enumerate(seq):
            if step:
                earlier = previous.get(index - 1)
                if earlier is not None:
                    rank = (earlier[0], earlier[1][0])
                    if prefix is None or rank > (prefix[0], prefix[1][0]):
                        prefix = earlier
                    elif rank == (prefix[0], prefix[1][0]) and earlier[1] != prefix[1]:
                        prefix = (prefix[0], prefix[1], True)
            if not _same(value, have) or (step and prefix is None):
                continue
            quality = len(qcontext & _number_context(block["text"], start, end))
            paths[index] = ((prefix[0] if prefix else 0) + quality,
                            (*prefix[1], index) if prefix else (index,),
                            prefix[2] if prefix else False)
        if not paths:
            return {"ok": False, "count": len(want),
                    "missing": _unmatched(want, [item[0] for item in seq]), "regions": []}
    ranked = sorted(paths.values(), key=lambda path: (path[0], -(path[1][-1] - path[1][0])), reverse=True)
    best = ranked[0]
    rank = (best[0], best[1][-1] - best[1][0])
    ambiguous = best[2] or any((p[0], p[1][-1] - p[1][0]) == rank and p[1] != best[1] for p in ranked[1:])
    supported = best[0] > 0 or not any(ch.isalpha() for ch in nfkc(quote))
    regions = [] if ambiguous or not supported else [
        _partial_box(seq[index][1], seq[index][2], seq[index][3]) for index in best[1]]
    return {"ok": True, "count": len(want), "missing": [], "regions": regions}


def _box(blocks: list[dict]) -> list[float]:
    return [min(b["region"][0] for b in blocks), min(b["region"][1] for b in blocks),
            max(b["region"][2] for b in blocks), max(b["region"][3] for b in blocks)]


def _regions_for(lines: list[dict], start: int, end: int) -> list[list[float]]:
    """Exact overlapping spans inside each block, excluding other row content."""
    out, pos = [], 0
    for ln in lines:
        text = nfkc(ln["text"])
        lo, hi = pos, pos + len(text)
        if hi > start and lo < end:
            offset = lo
            for block in ln["blocks"]:
                limit = offset + len(nfkc(block["text"]))
                first, last = max(offset, start), min(limit, end)
                if first < last:
                    out.append(_partial_box(block, first - offset, last - offset))
                offset = limit + 1  # ocr_lines joins blocks with one space
        pos = hi + 1
    return out


def regions_for_quote(quote: str, blocks: list[dict]) -> list[list[float]]:
    """Locate an exact quotation conservatively, without fuzzy inferred areas."""
    lines = ocr_lines(blocks)
    source = "\n".join(line["text"] for line in lines)
    span = find_in_source(source, quote)
    return _regions_for(lines, *span) if span else []


def display_regions(candidates: list[dict], blocks: list[dict]) -> list[dict]:
    """Re-project stored highlights only; never rejudge or modify past evidence.

    Old results can contain paragraph-wide regions. Their saved check state stays
    intact: NUMBERS only paints matched digits, and uncertain readings paint no
    purportedly verified quotation area. This function calls no OCR/LLM service.
    """
    out = []
    for candidate in candidates:
        regions = []
        try:
            if candidate.get("source") == "IMAGE":
                if candidate.get("checkState") == "OCR_MATCHED":
                    regions = regions_for_quote(candidate.get("quote") or "", blocks)
                elif candidate.get("checkState") == "OCR_NUMBERS":
                    result = numbers_in_order(candidate.get("quote") or "", blocks)
                    regions = result["regions"] if result["ok"] else []
        except (TypeError, ValueError, KeyError, AttributeError, IndexError):
            # A missing or malformed historical position never restores the old
            # oversized box or changes the evidence's saved verification state.
            regions = []
        out.append({"ordinal": candidate["ordinal"], "regions": regions})
    return out
