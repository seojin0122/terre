import re
import unicodedata
from dataclasses import dataclass
from decimal import Decimal

from fastapi import HTTPException

from .pdf_models import Candidate, ScreenCandidate, VisualRange
from .pdf_semantics import YEARLESS_PERIOD_MARKER

NUMBER = r"(?:\d{1,3}(?:,\d{3})+|\d{1,14})(?:\.\d{1,8})?"
SEPARATOR = r"[~∼〜–—-]"
UNITS = r"mg/l|개/100ml|ug/m3|ppm|db\(a\)|mg/kg"
METRICS = r"bod|b0d|ss|t-n|t-p|(?:총)?대장균군|pm10|pm2\.5|no2|(?:공사|철도|주간|야간)?소음(?:도)?|주간|야간|tph"
PERIOD = re.compile(rf"(20\d{{2}}년?[1-4]분기){SEPARATOR}(20\d{{2}}년?[1-4]분기)")
HALF_YEAR = re.compile(rf"(20\d{{2}})년?(상반기|하반기){SEPARATOR}(?:(20\d{{2}})년?)?(상반기|하반기)")
CONSTRUCTION = re.compile(rf"(?:공사(?:시|기간)|사업기간)(?:\d+단계)?[:=]?\(?(?:{PERIOD.pattern}|{HALF_YEAR.pattern})\)?")
MEDIA = re.compile(r"방류수(?:질)?|지하수(?:질)?|지표수(?:질)?|하천수(?:질)?|대기질?|토양|소음|"
                   r"유입수(?:질)?|먹는물(?:수질)?|우수(?:수질)?|해수(?:수질)?")
STANDARD = re.compile(r"기준치|기준값|허용기준|환경기준|협의기준|수질기준|법정기준|관리기준|설계기준|목표치|목표값|"
                      r"(?:^|[;(])(?:기준|목표)(?=$|[);:])")
DATE_MARKER = re.compile(r"(?<!\d)20\d{2}(?:년|[./-])|" + YEARLESS_PERIOD_MARKER)
RANGE = re.compile(
    rf"(?<![a-z])(?P<metric>{METRICS})[은는이가]?[:=]?;*"
    rf"(?:\(?(?P<before>{UNITS})\)?[:=]?;*)?"
    rf"(?P<low>{NUMBER})(?P<low_unit>{UNITS})?{SEPARATOR}"
    rf"(?P<high>{NUMBER})(?:;*(?P<after>{UNITS}))?(?![a-z0-9./⁄×*^+\-·⋅%‰]|,\d)"
)
METRIC_START = re.compile(rf"^(?:o|ᄋ|[-○●•·])?(?:{METRICS})[은는이가:=(]?")
CANONICAL_UNITS = {"mg/l": "mg/L", "개/100ml": "개/100mL", "ug/m3": "µg/m³",
                   "ppm": "ppm", "db(a)": "dB(A)", "mg/kg": "mg/kg"}


@dataclass(frozen=True)
class RangeProposal:
    metric: str
    low: Decimal
    high: Decimal
    unit: str
    period: str | None
    medium: str | None


def normalized(text):
    text = unicodedata.normalize("NFKC", text).lower().replace("ℓ", "l").replace("μ", "u").replace("µ", "u")
    return re.sub(r"\s+", "", re.sub(r"[\r\n]+", ";", text))


def periods(text):
    pairs = PERIOD.findall(CONSTRUCTION.sub("", text))
    return [(start, end) for start, end in pairs if start[:4] + start[-3] <= end[:4] + end[-3]]


def format_period(pair):
    return " ~ ".join(f"{quarter[:4]}년 {quarter[-3:]}" for quarter in pair)


def unsupported_period(text):
    text = CONSTRUCTION.sub("", text)
    return bool(DATE_MARKER.search(HALF_YEAR.sub("", PERIOD.sub("", text))))


def period_labels(text):
    text = CONSTRUCTION.sub("", text)
    if unsupported_period(text):
        return []
    result = [format_period(pair) for pair in periods(text)]
    for year, first, end_year, last in HALF_YEAR.findall(text):
        end_year = end_year or year
        if (int(year), first == "하반기") <= (int(end_year), last == "하반기"):
            result.append(f"{year}년 {first} ~ {end_year}년 {last}")
    return list(dict.fromkeys(result))


def medium(label):
    if label.startswith("방류수"):
        return "effluent"
    if label.startswith("지하수"):
        return "groundwater"
    if label.startswith(("지표수", "하천수")):
        return "surface_water"
    return {"대기": "air", "대기질": "air", "소음": "noise", "토양": "soil"}.get(label)


def measurement_matches(text):
    text = re.sub(rf"(^|;)[oᄋ○●•·](?={METRICS})", r"\1", text)
    for match in RANGE.finditer(text):
        units = {value for value in (match["before"], match["low_unit"], match["after"]) if value}
        if len(units) != 1:
            continue
        clause = re.split(r"[;。]", text[:match.start()])[-1]
        annotation = re.match(r"[은는이가]?\([^)]{0,40}\)", text[match.end():])
        if (STANDARD.search(clause) or annotation and re.search(r"기준|목표", annotation[0])
                or re.match(rf"[은는이가]?(?:{STANDARD.pattern})", text[match.end():])):
            continue
        metric = match["metric"].removeprefix("총").upper()
        if metric == "B0D":
            metric = "BOD"
        if metric in {"주간", "야간"}:
            metric += " 소음"
        unit = CANONICAL_UNITS[next(iter(units))]
        numbers = [match[name].replace(",", "") for name in ("low", "high")]
        if any(len(number.split(".")[0]) > 14 for number in numbers):
            continue
        low, high = map(Decimal, numbers)
        if low <= high:
            yield match, metric, low, high, unit


def measurements(text):
    for _, metric, low, high, unit in measurement_matches(text):
        yield metric, low, high, unit


def period_after(text, previous=None):
    for row in text.split(";"):
        if unsupported_period(row):
            previous = None
            continue
        found = period_labels(row)
        row = CONSTRUCTION.sub("", row)
        if found or PERIOD.search(row) or HALF_YEAR.search(row):
            previous = found[0] if len(found) == 1 else None
    return previous


def period_measurements(text, previous=None):
    period, offset = previous, 0
    for match, metric, low, high, unit in measurement_matches(text):
        period = period_after(match.string[offset:match.start()], period)
        yield metric, low, high, unit, period
        offset = match.end()


def source_section(text):
    anchors = list(MEDIA.finditer(text))
    if not anchors:
        return text, None
    first = anchors[0]
    selected = medium(first[0])
    end = next((hit.start() for hit in anchors[1:] if medium(hit[0]) != selected), len(text))
    section = text[:end]
    pieces = section.split(";")
    for index, piece in enumerate(pieces):
        if STANDARD.search(piece) and not RANGE.search(piece):
            return ";".join(pieces[:index]), selected
    return section, selected


def implied_medium(metric, unit):
    if unit in {"µg/m³", "ppm"}:
        return "air"
    if unit == "dB(A)":
        return "noise"
    if unit == "mg/kg":
        return "soil"
    return None


def proposed_ranges(candidate):
    proposed = {}
    sources = [candidate.quote, *(visual.transcribedText or "" for visual in candidate.visualEvidence)]
    for source in sources:
        section, context = source_section(normalized(source))
        for metric, low, high, unit, period in period_measurements(section):
            proposal = RangeProposal(metric, low, high, unit, period, context or implied_medium(metric, unit))
            proposed[proposal] = None
    return list(proposed) if len(proposed) <= 50 else []


def same_column(region, anchor):
    overlap = min(region[2], anchor[2]) - max(region[0], anchor[0])
    return overlap >= 0.5 * min(region[2] - region[0], anchor[2] - anchor[0])


def joined_region(regions):
    return (min(r[0] for r in regions), min(r[1] for r in regions),
            max(r[2] for r in regions), max(r[3] for r in regions))


def fragments(rows):
    # Adjacent cells may hold the metric, the range, and the unit separately.
    for index, (text, region) in enumerate(rows):
        yield text, region
        if list(measurements(text)) or not METRIC_START.match(text):
            continue
        parts = [text]
        regions = [region]
        for following, box in rows[index + 1:index + 4]:
            overlap = min(region[3], box[3]) - max(region[1], box[1])
            same_row = overlap >= 0.5 * min(region[3] - region[1], box[3] - box[1])
            same_line_flow = 0 <= box[1] - regions[-1][3] <= 0.015 and same_column(box, region)
            next_cell = same_row and 0 <= box[0] - regions[-1][2] <= 0.05
            if not (next_cell or same_line_flow) or METRIC_START.match(following) or MEDIA.search(following):
                break
            parts.append(following)
            regions.append(box)
            combined = "".join(parts)
            if list(measurements(combined)):
                yield combined, joined_region(regions)
                break


def matched_regions(blocks):
    reliable = sorted(((normalized(b.text), b.region) for b in blocks
                       if b.confidence is not None and b.confidence >= 0.8),
                      key=lambda row: (row[1][1], row[1][0]))
    matches = {}
    for index, (title, anchor) in enumerate(reliable):
        headers = list(MEDIA.finditer(title))
        if not headers or STANDARD.search(title):
            continue
        context = medium(headers[0][0])
        if context is None:
            continue
        period = None
        for text, region in reversed(reliable[max(0, index - 2):index]):
            if (same_column(region, anchor) and 0 <= anchor[1] - region[3] <= 0.025
                    and not MEDIA.search(text)):
                preceding = period_labels(text)
                if len(preceding) == 1:
                    period = preceding[0]
                    break
        last_bottom = anchor[3]
        selected = []
        for text, region in reliable[index:]:
            if not same_column(region, anchor):
                continue
            if region[1] - last_bottom > 0.06:
                break
            header = MEDIA.search(text)
            if header and medium(header[0]) != context:
                break
            if STANDARD.search(text) and not RANGE.search(text):
                break
            last_bottom = max(last_bottom, region[3])
            selected.append((text, region))
        for text, region in fragments(selected):
            for metric, low, high, unit, measured_period in period_measurements(text, period):
                if measured_period:
                    key = RangeProposal(metric, low, high, unit, measured_period, context)
                    matches.setdefault(key, set()).add(region)
            period = period_after(text, period)
    return matches


def enrich_ranges(candidate: Candidate, blocks, proposed) -> ScreenCandidate:
    if candidate.evidenceType == "OCR" and proposed:
        from .pdf_screen import literal_spans

        spans = list(literal_spans(candidate.quote, "\n".join(b.text for b in blocks), 0))
        selected = []
        if len(spans) == 1:
            begin, end = spans[0]
            offset = 0
            for block in blocks:
                if offset < end and begin < offset + len(block.text):
                    selected.append(block.model_copy(update={
                        "text": block.text[max(0, begin-offset):end-offset]}))
                offset += len(block.text) + 1
        # 다른 사업장의 동일 수치로 인용 위치의 낮은 판독 신뢰도를 보완하지 않는다.
        blocks = selected
    matches = matched_regions(blocks) if proposed else {}
    ranges = []
    for proposal in proposed:
        regions = matches.get(proposal, set())
        region = next(iter(regions)) if len(regions) == 1 else None
        ranges.append(VisualRange(metric=proposal.metric, lowerBound=proposal.low, upperBound=proposal.high,
                                  unit=proposal.unit, period=proposal.period, page=candidate.page, region=region,
                                  status="OCR_MATCHED" if region else "REVIEW_REQUIRED"))
    return ScreenCandidate(**candidate.model_dump(exclude={"visualRanges"}), visualRanges=ranges)


def enrich_candidates(candidates, request, root, cache, deadline):
    from time import monotonic
    from .pdf_ocr import OcrRequest, extract_pdf_region

    for candidate in candidates:
        proposed = proposed_ranges(candidate)
        if candidate.evidenceType == "TEXT" and not candidate.visualEvidence:
            yield enrich_ranges(candidate, [], proposed)
            continue
        if proposed and candidate.page not in cache and monotonic() < deadline:
            try:
                cache[candidate.page] = extract_pdf_region(OcrRequest(filePath=request.filePath,
                    fileName=request.fileName, page=candidate.page), root).blocks
            except HTTPException:
                cache[candidate.page] = []
        yield enrich_ranges(candidate, cache.get(candidate.page, []), proposed)


def indicator_matches_medium(indicator, context):
    description = normalized(indicator.name + " " + indicator.requirements)
    if re.search(r"운영데이터|운영.*영향.*지표|지표[·,]?측정치", description):
        return True
    topics = {
        "effluent": r"폐수|방류수|배출수",
        "groundwater": r"지하수",
        "surface_water": r"지표수|하천수",
        "air": r"대기|미세먼지|질소산화물|황산화물|암모니아|pm10|pm2\.5|voc",
        "noise": r"소음|진동",
        "soil": r"토양",
    }
    return context in topics and bool(re.search(topics[context], description))


def range_source_quote(page_text, blocks, context, period, regions):
    covered = [index for index, block in enumerate(blocks) if any(
        region[0] <= block.region[0] + 1e-8 and region[1] <= block.region[1] + 1e-8
        and block.region[2] <= region[2] + 1e-8 and block.region[3] <= region[3] + 1e-8
        for region in regions)]
    if not covered:
        return None
    first, last = min(covered), max(covered)
    header = None
    for index in range(first, -1, -1):
        text = normalized(blocks[index].text)
        found = MEDIA.search(text)
        if found and medium(found[0]) == context and same_column(blocks[first].region, blocks[index].region):
            header = index
            break
    if header is None:
        return None
    for index in range(header - 1, max(-1, header - 3), -1):
        previous = blocks[index]
        anchor = blocks[header]
        if (same_column(previous.region, anchor.region) and 0 <= anchor.region[1] - previous.region[3] <= 0.025
                and period_labels(normalized(previous.text)) == [period] and not MEDIA.search(normalized(previous.text))):
            header = index
            break
    quote = "\n".join(block.text for block in blocks[header:last + 1]).strip()
    text = normalized(quote)
    contexts = {medium(hit[0]) for hit in MEDIA.finditer(text)}
    if (not quote or len(quote) > 6000 or contexts != {context}
            or not any(found_period == period for *_, found_period in period_measurements(text))):
        return None
    needle, source = "".join(quote.split()), "".join(page_text.split())
    if quote not in page_text or source.find(needle) != source.rfind(needle):
        return None
    return quote


def source_range_candidates(req, texts, first_page, ocr_pages, cache):
    from .pdf_screen import AnalysisError
    from .pdf_semantics import validate_indicator

    candidates = []
    for page in range(first_page, first_page + len(texts)):
        if page not in ocr_pages:
            continue
        blocks = cache.get(page, [])
        page_text = texts[page - first_page]
        if not blocks or "\n".join(block.text for block in blocks) != page_text:
            continue
        groups = {}
        for proposal, locations in matched_regions(blocks).items():
            if proposal.medium and proposal.period and len(locations) == 1:
                groups.setdefault((proposal.medium, proposal.period), set()).update(locations)
        for (context, period), locations in groups.items():
            quote = range_source_quote(page_text, blocks, context, period, locations)
            if quote is None:
                continue
            for indicator in req.indicators:
                if not indicator_matches_medium(indicator, context):
                    continue
                candidate = Candidate(indicatorId=indicator.id, page=page, quote=quote, valueText=quote,
                    statementKind="UNCLEAR", period=None, scope=None, measurements=[],
                    evidenceType="OCR", visualEvidence=[])
                try:
                    validate_indicator(candidate, indicator)
                except AnalysisError:
                    continue
                candidates.append(candidate)
    return candidates
