"""Locate an OCR quotation for human review; never verify or rewrite evidence.

The display path tolerates at most 5% character edits (1..12), only for quotes
of 24+ non-space characters. Exact matches take precedence. This is a location
threshold, not an OCR accuracy score or permission to approve the quotation.
Columns are also searched separately, so a chart at the same height cannot
interrupt a paragraph. Matches produce per-block partial boxes, never a union.

Work is bounded: 5,000 blocks / 500,000 source characters / 5,000 quote chars,
24 anchored windows and 200 boxes per quote, 2,000,000 DP cells per page. When a
limit or an ambiguous duplicate is reached, return no location, not a guess.
The page normalization and anchor lookups are shared by all display candidates.
"""
from __future__ import annotations

from dataclasses import dataclass
import math
import unicodedata


MAX_BLOCKS = 5000
MAX_SOURCE_CHARS = 500_000
MAX_QUOTE_CHARS = 5000
MAX_WINDOWS = 24
MAX_CELLS = 2_000_000
MAX_REGIONS = 200
GRAM = 8


def _normal(text: str) -> str:
    return unicodedata.normalize("NFKC", text)


def _compact(text: str) -> str:
    return "".join(ch for ch in _normal(text) if not ch.isspace())


@dataclass
class _Block:
    id: int
    text: str
    compact: str
    offsets: list[int]
    region: tuple[float, float, float, float]


@dataclass
class _Stream:
    text: str
    blocks: list[_Block]
    # A character maps to an original OCR block and its normalized text offset.
    positions: list[tuple[int, int]]


@dataclass
class _Hit:
    edits: int
    segments: tuple[tuple[int, int, int], ...]


class QuoteLocator:
    def __init__(self, blocks: list[dict]):
        self.blocks: dict[int, _Block] = {}
        self.streams: list[_Stream] = []
        self.cache: dict[str, list[list[float]]] = {}
        self.anchors: dict[tuple[int, str], tuple[int, ...] | None] = {}
        self.cells = 0
        if not isinstance(blocks, list) or len(blocks) > MAX_BLOCKS:
            return
        total = 0
        for i, raw in enumerate(blocks):
            if not isinstance(raw, dict) or not isinstance(raw.get("text"), str):
                continue
            region = raw.get("region")
            if not isinstance(region, (list, tuple)) or len(region) != 4:
                continue
            if any(isinstance(v, bool) or not isinstance(v, (int, float)) or not math.isfinite(v)
                   or not 0 <= v <= 1 for v in region):
                continue
            if region[0] >= region[2] or region[1] >= region[3]:
                continue
            if len(raw["text"]) > MAX_SOURCE_CHARS - total:
                self.blocks.clear()
                return
            text = _normal(raw["text"])
            offsets = [k for k, ch in enumerate(text) if not ch.isspace()]
            compact = "".join(text[k] for k in offsets)
            total += len(text)
            if total > MAX_SOURCE_CHARS:
                self.blocks.clear()
                return
            if compact:
                self.blocks[i] = _Block(i, text, compact, offsets, tuple(region))
        ordered = sorted(self.blocks.values(), key=lambda b: (round(b.region[1], 2), b.region[0]))
        # Left aligned text in the same column stays together even when chart
        # labels occur between those lines in the full page's y/x order.
        lanes: list[list[_Block]] = []
        for block in sorted(ordered, key=lambda b: b.region[0]):
            lane = next((v for v in lanes if abs(v[0].region[0] - block.region[0]) <= .065), None)
            if lane is None:
                lanes.append([block])
            else:
                lane.append(block)
        for lane in lanes:
            self._add_stream(sorted(lane, key=lambda b: (round(b.region[1], 2), b.region[0])))
        self._add_stream(ordered)

    def _add_stream(self, blocks: list[_Block]) -> None:
        ids = tuple(b.id for b in blocks)
        if not ids or any(tuple(b.id for b in s.blocks) == ids for s in self.streams):
            return
        self.streams.append(_Stream("".join(b.compact for b in blocks), blocks,
                                    [(b.id, offset) for b in blocks for offset in b.offsets]))

    @staticmethod
    def _hit(stream: _Stream, start: int, end: int, edits: int) -> _Hit:
        parts: list[tuple[int, int, int]] = []
        for block, offset in stream.positions[start:end]:
            if parts and parts[-1][0] == block:
                parts[-1] = (block, parts[-1][1], offset + 1)
            else:
                parts.append((block, offset, offset + 1))
        return _Hit(edits, tuple(parts))

    def _boxes(self, hit: _Hit) -> list[list[float]]:
        if len(hit.segments) > MAX_REGIONS:
            return []
        boxes = []
        for bid, start, end in hit.segments:
            b = self.blocks[bid]
            weights = [2 if unicodedata.east_asian_width(ch) in {"W", "F"} else 1 for ch in b.text]
            total = sum(weights) or 1
            x0, y0, x1, y1 = b.region
            boxes.append([x0 + (x1 - x0) * sum(weights[:start]) / total, y0,
                          x0 + (x1 - x0) * sum(weights[:end]) / total, y1])
        return boxes

    @staticmethod
    def _same_place(a: _Hit, b: _Hit) -> bool:
        if tuple(p[0] for p in a.segments) != tuple(p[0] for p in b.segments):
            return False
        # Alternate anchor windows can differ by boundary punctuation. They are
        # one location, but a repeated sentence elsewhere is a separate match.
        slack = max(a.edits, b.edits) + 1
        return (abs(a.segments[0][1] - b.segments[0][1]) <= slack
                and abs(a.segments[-1][2] - b.segments[-1][2]) <= slack)

    def _unique(self, hits: list[_Hit]) -> _Hit | None:
        if not hits:
            return None
        hits.sort(key=lambda h: (h.edits, sum(p[2] - p[1] for p in h.segments)))
        best = hits[0]
        # A separate place within one character edit of the best is too close
        # to choose reliably. Do not let source order decide the highlighted area.
        return best if all(self._same_place(best, h) for h in hits if h.edits <= best.edits + 1) else None

    def _anchor_positions(self, sid: int, gram: str) -> tuple[int, ...] | None:
        key = sid, gram
        if key not in self.anchors:
            source, pos, found = self.streams[sid].text, 0, []
            while len(found) <= 64:
                pos = source.find(gram, pos)
                if pos < 0:
                    break
                found.append(pos)
                pos += 1
            self.anchors[key] = tuple(found) if len(found) <= 64 else None
        return self.anchors[key]

    def _align(self, quote: str, source: str, limit: int) -> tuple[int, int, int] | None:
        """Banded semiglobal edit distance; source has at most 2*limit padding."""
        n, m = len(quote), len(source)
        inf = limit + 1
        prev = {j: (0, j) for j in range(min(m, 2 * limit) + 1)}
        for i, ch in enumerate(quote, 1):
            lo, hi = max(0, i - limit), min(m, i + 3 * limit)
            self.cells += hi - lo + 1
            if self.cells > MAX_CELLS:
                return None
            row = {}
            for j in range(lo, hi + 1):
                options = []
                if j and j - 1 in prev:
                    d, start = prev[j - 1]
                    options.append((d + (ch != source[j - 1]), start))
                if j in prev:
                    d, start = prev[j]
                    options.append((d + 1, start))
                if j and j - 1 in row:
                    d, start = row[j - 1]
                    options.append((d + 1, start))
                if options:
                    best = min(options)
                    if best[0] <= limit:
                        row[j] = best
            if not row:
                return None
            prev = row
        choices = [(d, start, end) for end, (d, start) in prev.items() if d <= limit and start < end]
        return min(choices) if choices else None

    def locate(self, quote: str) -> list[list[float]]:
        if not isinstance(quote, str) or len(quote) > MAX_QUOTE_CHARS:
            return []
        q = _compact(quote)
        if len(q) < 4 or not self.streams:
            return []
        if q in self.cache:
            return [b[:] for b in self.cache[q]]
        exact = []
        for stream in self.streams:
            pos = stream.text.find(q)
            while pos >= 0:
                hit = self._hit(stream, pos, pos + len(q), 0)
                if not any(h.segments == hit.segments for h in exact):
                    exact.append(hit)
                    if len(exact) > 1:
                        self.cache[q] = []
                        return []
                pos = stream.text.find(q, pos + 1)
        if exact:
            result = self._boxes(exact[0])
        elif len(q) < 24 or self.cells >= MAX_CELLS:
            result = []
        else:
            limit = min(12, max(1, len(q) // 20))
            # Disjoint anchors: with <=limit edits, at least two can survive
            # even if every edit hits a different sampled anchor.
            count = limit + 2
            offsets = sorted({round(i * (len(q) - GRAM) / (count - 1)) for i in range(count)})
            windows: list[tuple[int, int, int]] = []
            for sid, stream in enumerate(self.streams):
                starts: dict[int, set[int]] = {}
                for offset in offsets:
                    positions = self._anchor_positions(sid, q[offset:offset + GRAM])
                    for position in positions or ():
                        start = position - offset
                        # Group small start shifts caused by earlier OCR edits.
                        key = next((s for s in starts if abs(s - start) <= limit), start)
                        starts.setdefault(key, set()).add(offset)
                windows.extend((len(votes), sid, start) for start, votes in starts.items() if len(votes) >= 2)
            windows.sort(reverse=True)
            # Highly repetitive text cannot safely be narrowed to a few windows.
            if len(windows) > MAX_WINDOWS:
                result = []
            else:
                hits = []
                for _, sid, start in windows[:MAX_WINDOWS]:
                    stream = self.streams[sid]
                    left, right = max(0, start - limit), min(len(stream.text), start + len(q) + 2 * limit)
                    aligned = self._align(q, stream.text[left:right], limit)
                    if self.cells > MAX_CELLS:
                        # A later location may be an equally good duplicate.
                        # Never choose an earlier hit after an incomplete search.
                        self.cache[q] = []
                        return []
                    if aligned:
                        edits, begin, end = aligned
                        hits.append(self._hit(stream, left + begin, left + end, edits))
                hit = self._unique(hits)
                result = self._boxes(hit) if hit else []
        if len(self.cache) < 300:
            self.cache[q] = result
        return [b[:] for b in result]
