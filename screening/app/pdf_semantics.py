"""공시 지표의 요구 수량과 원문 측정치의 단위 차원을 대조한다."""
import re
import unicodedata

NUMBER = r"[-+]?(?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d+)?"
UNITS = {
    "concentration": r"(?:[munµμk]?g\s*/\s*(?:l|m[³3]|kg)|ppm|ppb|개\s*/\s*100\s*ml)",
    "area": r"(?:ha|헥타르|m[²2]|km[²2])",
    "volume": r"(?:m[³3]|ml|메가리터|리터|l)",
    "temperature": r"(?:°c|℃)",
    "mass": r"(?:tonnes?|tons?|톤|[munµμk]?g|t)",
    "count": r"(?:개체|개소|그루|주|마리|종|개)",
    "noise": r"(?:db\s*\(a\)|dba|db)",
    "ratio": r"(?:%|퍼센트)",
}
QUANTITY = re.compile(
    rf"(?<![\d.,]){NUMBER}(?:\s*[~∼〜–—-]\s*{NUMBER})?\s*"
    + "(?:" + "|".join(f"(?P<{dimension}>{unit})" for dimension, unit in UNITS.items()) + ")"
    + r"(?![a-z0-9²³/])",
    re.I,
)
MASS_SUBJECT = re.compile(
    r"배출|배출량|emiss|releas|오염물질|pm\s*[12]\d(?:\.\d)?|nox|sox|voc|tph|"
    r"질소산화물|황산화물|암모니아|비소|수은|카드뮴|벤젠|납",
    re.I,
)
WASTE_SUBJECT = re.compile(r"폐기물|폐유|재활용량|매립량|소각량", re.I)
MEDIA = re.compile(
    r"(?P<groundwater>지하수)|(?P<surface_water>지표수|하천수)|(?P<effluent>폐수|방류수|배출수|오수)"
    r"|(?P<air>대기|공기)|(?P<soil>토양)|(?P<waste>폐기물|폐유)"
)
AIR_METRIC = re.compile(r"pm\s*(?:10|2\.5)(?!\d)", re.I)

REFERENCE = re.compile(r"예시|예를\s*들|가정|허용\s*기준|기준값|표기\s*안내|단위\s*안내")
CONTENTS = re.compile(r"목\s*차|차\s*례|table\s+of\s+contents", re.I)
COVER = re.compile(r"표\s*지|cover\s+page", re.I)
FACT_VERB = re.compile(
    r"(?:설치|실시|완료|제거|이식|운영|측정|조사|시행|정화|복원)(?:하였|했|되었|됐|함|됨|하였다|했다)"
    r"|설치\s*예정|시행\s*예정|운영\s*중|설치\s*중|모니터링\s*중",
    re.I,
)


def normalized(text):
    return unicodedata.normalize("NFKC", text).lower().replace("ℓ", "l")


def expected_dimensions(indicator):
    name = normalized(indicator.name)
    requirements = normalized(indicator.requirements)
    if "면적" in name:
        return {"area"}
    if re.search(r"배출량|발생.*처리량|오염물질.*양", name) and "농도" not in name and re.search(
            r"톤|tonnes?|\btons?\b", requirements):
        return {"mass"}
    if "농도" in name or "농도" in requirements:
        dimensions = {"concentration"}
        if re.search(r"폐수|방류수|취수|물\s*소비", name + requirements):
            dimensions.add("volume")
        if "온도" in requirements:
            dimensions.add("temperature")
        return dimensions
    if re.search(r"취수량|물\s*소비량", name):
        return {"volume"}
    return set()


def source_quantities(source):
    previous_end = 0
    for match in QUANTITY.finditer(source):
        start = match.start()
        # 앞선 측정값의 물질명을 다음 수량의 이름으로 재사용하지 않는다.
        label = re.split(r"[\n;。]", source[max(previous_end, start - 60):start])[-1]
        previous_end = match.end()
        if REFERENCE.search(label):
            continue
        contexts = list(MEDIA.finditer(source[:start]))
        context = contexts[-1].lastgroup if contexts else None
        if AIR_METRIC.search(label):
            context = "air" if context in {None, "air"} else None
        yield match.lastgroup, label, context


METRIC_ALIASES = {
    "cod": r"(?<![a-z])cod(?![a-z])|(?<!생물)(?<!생)화학적산소요구량",
    "bod": r"(?<![a-z])bod(?![a-z])|생물화학적산소요구량|생화학적산소요구량|생물학적산소요구량",
    "ss": r"(?<![a-z])ss(?![a-z])|부유물질",
    "t-n": r"(?<![a-z])t-?n(?![a-z])|총질소",
    "t-p": r"(?<![a-z])t-?p(?![a-z])|총인",
    "temperature": r"temperature|온도",
    "noise": r"noise|소음",
    "water": r"(?<![a-z])water(?![a-z])|용수(?:사용량)?|물사용량|물소비량|취수량",
    "wastewater": r"wastewater|폐수(?:배출량)?|방류(?:수|량)",
    "area": r"(?<![a-z])area(?![a-z])|면적",
    "volume": r"(?<![a-z])volume(?![a-z])|부피",
    "rate": r"(?<![a-z])rate(?![a-z])|유량",
}


def metric_text(text):
    text = re.sub(r"(?<=[a-z])\s+(?=[a-z])", "|", normalized(text))
    return re.sub(r"\s+", "", text)


def metric_key(text):
    text = metric_text(text)
    return next((key for key, pattern in METRIC_ALIASES.items() if re.search(pattern, text)), text.removesuffix("규모"))


def metric_matches(metric, prefix, suffix=""):
    expected = metric_key(metric)
    if not expected:
        return False
    source = metric_text(prefix)
    patterns = {**METRIC_ALIASES, expected: METRIC_ALIASES.get(expected, re.escape(expected))}
    anchors = [(match.end(), key) for key, pattern in patterns.items() for match in re.finditer(pattern, source)]
    if not anchors:
        return bool(re.match(r"^(?:규모)?의" + patterns[expected], metric_text(suffix)))
    if max(anchors)[1] != expected:
        return False
    local = re.split(r"[\n;]|(?<=[.!?。])\s+", normalized(prefix))[-1]
    local = metric_text(local)
    if any(re.search(pattern, local) for pattern in patterns.values()):
        return True
    # 표의 값 행은 앞선 항목 헤더를 승계하되 새로운 미지원 항목명은 넘지 않는다.
    local = re.sub(r"\d{4}년?|\d{1,2}(?:[~∼–—-]\d{1,2})?월|[1-4]분기|연간|상반기|하반기", "", local)
    local = re.sub(r"기준실적|참고실적|당기실적|기준연도|목표연도|목표|기준|실적|농도|측정값|값", "", local)
    return not re.search(r"[a-z가-힣]", local)


MEASUREMENT_KIND = re.compile(
    r"(?P<BASELINE>기준연도|기준실적|참고실적)|(?P<TARGET>목표(?:연도|치|값)?)|"
    r"(?P<LIMIT>법정기준|허용기준|환경기준|협의기준|수질기준|관리기준|설계기준|기준치|기준값)|"
    r"(?P<REFERENCE>(?<![가-힣])기준(?=$|[^가-힣]|[은는이가을를]|으로|로|임|입))|"
    r"(?P<ACTUAL>당기실적|실측|측정(?:결과|치|값|농도)?|조사결과|실제(?:값|농도)?|실적)"
)
COMPARISON = re.compile(r"\s*(?:이하|이상|미만|초과|[을를]?\s*(?:준수|충족))")


def measurement_kind_matches(kind, prefix, suffix=""):
    if kind not in {"ACTUAL", "BASELINE", "TARGET"}:
        return True
    prefix = re.split(r"[;。]|(?<=[.!?])\s+", normalized(prefix))[-1]
    previous_values = list(QUANTITY.finditer(prefix))
    labels = [label for label in MEASUREMENT_KIND.finditer(prefix) if not any(
        value.start() >= label.end() and "\n" not in prefix[label.end():value.start()]
        for value in previous_values)]
    suffix = re.sub(r"^\s*[은는이가인을를로:：]*\s*\(?\s*", "", normalized(suffix))
    trailing = MEASUREMENT_KIND.match(suffix)
    if (trailing and not COMPARISON.match(suffix[trailing.end():])
            and not re.match(r"\s*[-+−－]?\d", suffix[trailing.end():])):
        expected = trailing.lastgroup
    elif labels:
        label = labels[-1]
        if label.lastgroup in {"LIMIT", "REFERENCE"} and COMPARISON.match(prefix[label.end():]):
            return True
        expected = label.lastgroup
    else:
        return True
    return kind == expected or expected == "REFERENCE" and kind == "BASELINE"


def period_normalized(text):
    text = normalized(text)
    text = re.sub(r"(\d{4})\s*년?\s*([1-4])\s*분기", r"\1q\2", text)
    text = re.sub(r"\s+", "", text)
    return re.sub(r"[~∼〜–—]", "-", text)


YEARLESS_PERIOD_MARKER = (
    r"(?<!\d)[1-4](?:-[1-4])?분기|상반기|하반기|"
    r"(?<!\d)(?:1[0-2]|[1-9])(?:-(?:1[0-2]|[1-9]))?월|q[1-4](?!\d)"
)
PERIOD_CHANGE = re.compile(
    r"(?<!\d)\d{4}(?:년|연간|q[1-4](?!\d)|[./-]\d{1,2}[./-]\d{1,2}(?!\d))|"
    r"(?:^|;)(?:19|20)\d{2}(?:[./-]\d{1,2}|-\d{4})?(?=;|$)|" + YEARLESS_PERIOD_MARKER
)


def period_matches(value, source, *, before=None):
    from .pdf_ranges import CONSTRUCTION, normalized as range_normalized

    source = CONSTRUCTION.sub("", range_normalized(source))
    source = period_normalized(source)
    claims = re.split(r"[;,]|및", period_normalized(value))
    for claim in claims:
        claim = re.sub(r"^(?:기준연도|목표연도|참고실적|당기실적|조사기간|보고기간|기간)[:：]?", "", claim)
        claim = re.sub(r"(?:목표|실적)$", "", claim)
        if not claim or claim not in source:
            return False
        if before is not None:
            prefix = period_normalized(CONSTRUCTION.sub("", range_normalized(before)))
            end = prefix.rfind(claim)
            if end < 0 or PERIOD_CHANGE.search(prefix[end + len(claim):]):
                return False
    return True


LOCATION_MARKER = re.compile(r"사업장|시설|공장|공구|(?i:\b(?:site|plant|facility))(?:\b|(?=[A-Z0-9]))")


def scope_pattern(value):
    return re.compile(r"\s*".join(re.escape(part) for part in
                      unicodedata.normalize("NFKC", value).strip().split()), re.I)


def scope_matches(value, source, *, before=None):
    if not value.strip():
        return False
    pattern = scope_pattern(value)
    source = unicodedata.normalize("NFKC", source)
    if not pattern.search(source):
        return False
    if before is not None:
        before = unicodedata.normalize("NFKC", before)
        anchors = list(pattern.finditer(before))
        if anchors:
            return not LOCATION_MARKER.search(before[anchors[-1].end():])
        return not LOCATION_MARKER.search(pattern.sub("", source))
    return True


def sanitize_metadata(candidate):
    from .pdf_screen import compact, literal_spans, measured_pairs
    from decimal import Decimal

    changed = False
    if candidate.period and not period_matches(candidate.period, candidate.quote):
        candidate.period = None
        changed = True
    if candidate.scope and not scope_matches(candidate.scope, candidate.quote):
        candidate.scope = None
        changed = True
    if candidate.scope and candidate.measurements:
        remaining = scope_pattern(candidate.scope).sub("", unicodedata.normalize("NFKC", candidate.quote))
        if LOCATION_MARKER.search(remaining):
            candidate.scope = None
            changed = True
    common_period_supported = True
    for measurement in candidate.measurements:
        spans = list(literal_spans(measurement.sourceQuote, candidate.quote, 0))
        prefixes = [candidate.quote[:end] for _, end in spans]
        if measurement.value is not None:
            prefixes = [candidate.quote[:start] for value, unit, start, end in measured_pairs(candidate.quote)
                        if value == Decimal(measurement.value) and unit == compact(measurement.unit or "")
                        and any(a <= start < end <= b
                                and metric_matches(measurement.metric, candidate.quote[:start], candidate.quote[end:b])
                                and measurement_kind_matches(measurement.kind, candidate.quote[:start], candidate.quote[end:])
                                for a, b in spans)]
        if measurement.period and not any(period_matches(measurement.period, candidate.quote, before=prefix)
                                          for prefix in prefixes):
            measurement.period = None
            changed = True
        if candidate.period and measurement.kind == "ACTUAL" and measurement.value is not None:
            if not any(period_matches(candidate.period, candidate.quote, before=prefix) for prefix in prefixes):
                common_period_supported = False
            if measurement.period and not (period_matches(candidate.period, measurement.period)
                                           and period_matches(measurement.period, candidate.period)):
                common_period_supported = False
        shared_scope = candidate.scope if candidate.scope and metric_text(candidate.scope) == metric_text(measurement.scope or "") else ""
        scope_sources = measurement.sourceQuote + "\n" + shared_scope
        if measurement.scope and not any(scope_matches(measurement.scope, scope_sources, before=prefix)
                                         for prefix in prefixes):
            measurement.scope = None
            changed = True
    if candidate.period and not common_period_supported:
        candidate.period = None
        changed = True
    return changed


def validate_indicator(candidate, indicator):
    from .pdf_screen import AnalysisError
    from .pdf_ranges import proposed_ranges

    sources = [candidate.quote, *(visual.transcribedText or "" for visual in candidate.visualEvidence)]
    quantities = [quantity for source in sources for quantity in source_quantities(normalized(source))]
    for proposal in proposed_ranges(candidate):
        dimension = "noise" if proposal.unit == "dB(A)" else "concentration"
        quantities.append((dimension, proposal.metric.lower(), proposal.medium))
    actual_text = "\n".join(sources)
    if (CONTENTS.search(actual_text) or COVER.search(actual_text)) and not (
            quantities or FACT_VERB.search(actual_text)):
        raise AnalysisError("UNGROUNDED_CANDIDATE")

    expected = expected_dimensions(indicator)
    if not expected:
        return
    name = normalized(indicator.name)
    media = list(MEDIA.finditer(name))
    expected_media = {match.lastgroup for match in media}
    mass_subject = WASTE_SUBJECT if "폐기물" in name else MASS_SUBJECT
    for dimension, label, context in quantities:
        if (dimension in expected and (dimension != "mass" or mass_subject.search(label))
                and (not expected_media or context in expected_media)):
            return
    raise AnalysisError("INDICATOR_QUANTITY_MISMATCH")
