"""Render the generated Mermaid subset as fixed, light-background SVG diagrams.

The renderer intentionally supports only the flowchart syntax emitted by
gen_backend_docs.py. It uses the standard library so regenerating README images
does not require a browser, Mermaid CLI, or a network connection.
"""

from collections import defaultdict
from hashlib import sha256
from html import escape
from pathlib import Path
import re
import unicodedata


NODE = re.compile(r'^\s*([A-Za-z]\w*)\["(.*?)"\]\s*$')
EDGE = re.compile(r'^\s*([A-Za-z]\w*)\s+(-->|-\.->)(?:\|([^|]*)\|)?\s+([A-Za-z]\w*)\s*$')
CLASS_DEF = re.compile(r'^\s*classDef\s+(\w+)\s+(.+)$')
CLASS = re.compile(r'^\s*class\s+([\w,]+)\s+(\w+)\s*$')
LINK_STYLE = re.compile(r'^\s*linkStyle\s+([\d,]+)\s+(.+)$')
DIAGRAM = re.compile(r'```mermaid\n(.*?)\n```', re.S)


def text_width(value, size=17):
    units = sum(1.75 if unicodedata.east_asian_width(ch) in "WF" else 1
                for ch in value)
    return units * size * 0.58


def parse_mermaid(source):
    nodes, edges, classes, palettes, red_links = {}, [], {}, {}, set()
    for line in source.splitlines():
        if match := NODE.match(line):
            nodes[match[1]] = re.sub(r'<br\s*/?>', '\n', match[2])
        elif match := EDGE.match(line):
            edges.append((match[1], match[4], match[3] or "", match[2] == "-.->"))
        elif match := CLASS_DEF.match(line):
            palettes[match[1]] = dict(part.split(":", 1) for part in match[2].split(",") if ":" in part)
        elif match := CLASS.match(line):
            for name in match[1].split(","):
                classes[name] = match[2]
        elif match := LINK_STYLE.match(line):
            if "#C0392B" in match[2] or "#c0392b" in match[2]:
                red_links.update(int(i) for i in match[1].split(","))
    for source_id, target_id, _, _ in edges:
        if source_id not in nodes or target_id not in nodes:
            raise ValueError(f"Undeclared diagram node: {source_id} -> {target_id}")
    return nodes, edges, classes, palettes, red_links


def ranks_for(nodes, edges):
    """Collapse cycles, then place dependencies in columns from left to right."""
    adjacency = {name: set() for name in nodes}
    for source, target, _, _ in edges:
        adjacency[source].add(target)
    index, low, stack, active, components = {}, {}, [], set(), []

    def visit(name):
        index[name] = low[name] = len(index)
        stack.append(name)
        active.add(name)
        for target in sorted(adjacency[name]):
            if target not in index:
                visit(target)
                low[name] = min(low[name], low[target])
            elif target in active:
                low[name] = min(low[name], index[target])
        if low[name] == index[name]:
            component = []
            while True:
                target = stack.pop()
                active.remove(target)
                component.append(target)
                if target == name:
                    break
            components.append(component)

    for name in sorted(nodes):
        if name not in index:
            visit(name)
    belonging = {name: i for i, group in enumerate(components) for name in group}
    incoming = defaultdict(set)
    for source, target, _, _ in edges:
        if belonging[source] != belonging[target]:
            incoming[belonging[target]].add(belonging[source])
    cache = {}

    def rank(component):
        if component not in cache:
            cache[component] = max((rank(parent) + 1 for parent in incoming[component]), default=0)
        return cache[component]

    result = {name: rank(belonging[name]) for name in nodes}
    # An adapter belongs next to the service that uses its port.
    for source, target, _, dashed in edges:
        if dashed:
            result[source] = max(0, result[target] - 1)
    return result


def layout(nodes, edges, classes, title):
    sizes = {}
    for name, label in nodes.items():
        if "\n" not in label and len(label) > 24 and title not in ("로그인 인증", "세션과 토큰"):
            words = re.findall(r'[A-Z]+(?=[A-Z][a-z]|$)|[A-Z]?[a-z0-9]+', label)
            if len(words) > 1:
                split = min(range(1, len(words)), key=lambda i: abs(len(''.join(words[:i])) - len(''.join(words[i:]))))
                label = ''.join(words[:split]) + "\n" + ''.join(words[split:])
                nodes[name] = label
        lines = label.split("\n")
        width = min(340, max(170, max(text_width(line) for line in lines) + 42))
        sizes[name] = (width, 76 if len(lines) > 1 else 62)

    if title == "로그인 인증" and {"AuthController", "LoginService", "CredentialsAuthenticator", "SpringCredentialsAuthenticator"} <= nodes.keys():
        positions = {"AuthController": (45, 105), "LoginService": (385, 105),
                     "CredentialsAuthenticator": (910, 105),
                     "SpringCredentialsAuthenticator": (470, 255)}
    elif title == "세션과 토큰" and {"AuthController", "LoginSessionService", "TokenStore", "AccessTokenIssuer"} <= nodes.keys():
        positions = {"AuthController": (45, 340), "LoginSessionService": (410, 340),
                     "AccessTokenIssuer": (1080, 340), "TokenStore": (1080, 205),
                     "AccessTokenActiveValidator": (625, 70),
                     "TokenStoreAdapter": (625, 205)}
    else:
        ranks = ranks_for(nodes, edges)
        columns = defaultdict(list)
        priority = {"presentation": 0, "application": 1, "infrastructure": 2,
                    "value": 3, "rules": 3, "domain": 3, "cycle": 3,
                    "port": 4, "state": 5}
        for name, rank in ranks.items():
            columns[rank].append(name)
        for group in columns.values():
            group.sort(key=lambda name: (priority.get(classes.get(name), 6), name))
        x_by_rank, x = {}, 45
        column_gap = 200 if any(label for _, _, label, _ in edges) else 95
        for rank in sorted(columns):
            x_by_rank[rank] = x
            x += max(sizes[name][0] for name in columns[rank]) + column_gap
        heights = {rank: sum(sizes[name][1] for name in group) + 40 * (len(group) - 1)
                   for rank, group in columns.items()}
        max_height = max(heights.values(), default=0)
        positions = {}
        for rank, group in columns.items():
            y = 45 + (max_height - heights[rank]) / 2
            for name in group:
                positions[name] = (x_by_rank[rank], y)
                y += sizes[name][1] + 40

    width = max((positions[name][0] + sizes[name][0] for name in nodes), default=0) + 55
    height = max((positions[name][1] + sizes[name][1] for name in nodes), default=0) + 55
    return positions, sizes, int(width), int(height)


def curve(source, target, positions, sizes):
    sx, sy = positions[source]
    tx, ty = positions[target]
    sw, sh = sizes[source]
    tw, th = sizes[target]
    if tx > sx + sw + 20:
        p0 = (sx + sw, sy + sh / 2)
        p3 = (tx, ty + th / 2)
        bend = max(45, (p3[0] - p0[0]) * 0.42)
        p1 = (p0[0] + bend, p0[1])
        p2 = (p3[0] - bend, p3[1])
    else:
        down = ty >= sy
        p0 = (sx + sw * .72, sy + (sh if down else 0))
        p3 = (tx + tw * .28, ty + (0 if down else th))
        offset = 60 if down else -60
        p1 = (p0[0] + 65, p0[1] + offset)
        p2 = (p3[0] - 65, p3[1] - offset)
    return p0, p1, p2, p3


def bezier_at(points, t):
    p0, p1, p2, p3 = points
    return tuple((1-t)**3*p0[i] + 3*(1-t)**2*t*p1[i] +
                 3*(1-t)*t*t*p2[i] + t**3*p3[i] for i in (0, 1))


def overlap_area(a, b):
    return max(0, min(a[0] + a[2], b[0] + b[2]) - max(a[0], b[0])) * max(
        0, min(a[1] + a[3], b[1] + b[3]) - max(a[1], b[1]))


def place_pills(pending, positions, sizes, width, height):
    """선 위의 후보 지점 중 상자·다른 라벨과 겹치지 않는 곳을 고른다."""
    node_boxes = [(x - 5, y - 5, sizes[name][0] + 10, sizes[name][1] + 10)
                  for name, (x, y) in positions.items()]
    placed = []
    result = [None] * len(pending)
    for index in sorted(range(len(pending)), key=lambda i: -text_width(pending[i][1], 14)):
        points, label = pending[index]
        pill_w = max(50, text_width(label, 14) + 22)
        candidates = []
        for t in (.5, .35, .65, .2, .8):
            mx, my = bezier_at(points, t)
            for dy in (0, -30, 30, -60, 60):
                box = (max(8, min(width - pill_w - 8, mx - pill_w / 2)),
                       max(8, min(height - 36, my - 14 + dy)), pill_w, 28)
                pill_overlap = sum(overlap_area(box, old) for old in placed)
                node_overlap = sum(overlap_area(box, node) for node in node_boxes)
                score = pill_overlap * 10 + node_overlap * 20 + abs(t - .5) * 120 + abs(dy)
                candidates.append((score, box))
        _, box = min(candidates, key=lambda item: item[0])
        placed.append(box)
        result[index] = (*box[:3], label)
    return result


def render_reference_evidence(nodes, edges, title, red_links):
    """기준표·근거의 다섯 상자를 한 번씩만 두고 네 선을 서로 다른 높이로 보낸다."""
    routes = {
        ("reference", "disclosure"): ("M 275,95 L 950,95", 615, 95),
        ("evidence", "disclosure"): (
            "M 160,295 L 160,215 Q 160,205 170,205 L 1062,205 "
            "Q 1072,205 1072,195 L 1072,140", 615, 205),
        ("evidence", "organization"): ("M 275,340 L 950,340", 615, 340),
        ("evidence", "site"): (
            "M 160,385 L 160,465 Q 160,475 170,475 L 1062,475 "
            "Q 1072,475 1072,485 L 1072,530", 615, 475),
    }
    if set(nodes) != {"reference", "evidence", "disclosure", "organization", "site"} or (
            len(edges) != len(routes) or {(start, end) for start, end, _, _ in edges} != set(routes)):
        raise ValueError("기준표·근거 그림의 도메인 관계가 바뀌었습니다. 선 배치를 확인하세요.")

    positions = {"reference": (45, 50, 230, 90), "evidence": (45, 295, 230, 90),
                 "disclosure": (950, 50, 245, 90), "organization": (950, 295, 245, 90),
                 "site": (950, 530, 245, 90)}
    parts = [
        '<svg xmlns="http://www.w3.org/2000/svg" width="1240" height="670" viewBox="0 0 1240 670" role="img" '
        f'aria-label="{escape(title)}">',
        f'<title>{escape(title)}</title>',
        '<defs><marker id="arrow" markerWidth="9" markerHeight="9" refX="8" refY="4.5" orient="auto">'
        '<path d="M0,0 L9,4.5 L0,9 Z" fill="#97A0A9"/></marker>',
        '<marker id="arrow-red" markerWidth="9" markerHeight="9" refX="8" refY="4.5" orient="auto">'
        '<path d="M0,0 L9,4.5 L0,9 Z" fill="#C0392B"/></marker></defs>',
        '<rect x="0" y="0" width="1240" height="670" fill="#FFFFFF"/>',
    ]
    pills = []
    for index, (start, end, label, dashed) in enumerate(edges):
        path, center_x, center_y = routes[start, end]
        color = "#C0392B" if index in red_links else "#97A0A9"
        marker = "arrow-red" if index in red_links else "arrow"
        dash = ' stroke-dasharray="5 5"' if dashed else ""
        parts.append(f'<path d="{path}" fill="none" stroke="{color}" stroke-width="2"{dash} '
                     f'marker-end="url(#{marker})"/>')
        pill_w = max(55, text_width(label, 17) + 28)
        pills.append((center_x - pill_w / 2, center_y - 17, pill_w, label))
    for name, (x, y, w, h) in positions.items():
        parts.append(f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="16" ry="16" '
                     'fill="#E8F0FE" stroke="#5278B7" stroke-width="2"/>')
        for line_index, line in enumerate(re.sub(r'<br\s*/?>', '\n', nodes[name]).split('\n')):
            baseline = y + h / 2 + (line_index - .5) * 27 + 7
            parts.append(f'<text x="{x+w/2:.1f}" y="{baseline:.1f}" text-anchor="middle" '
                         'font-family="Arial, Malgun Gothic, sans-serif" font-size="20" font-weight="600" '
                         f'fill="#172B4D">{escape(line)}</text>')
    for x, y, pill_w, label in pills:
        parts.append(f'<rect x="{x:.1f}" y="{y:.1f}" width="{pill_w:.1f}" height="34" rx="17" '
                     'fill="#F8FBFF" stroke="#CBD8E7" stroke-width="1"/>')
        parts.append(f'<text x="{x+pill_w/2:.1f}" y="{y+23:.1f}" text-anchor="middle" '
                     'font-family="Arial, Malgun Gothic, sans-serif" font-size="17" font-weight="600" '
                     f'fill="#345694">{escape(label)}</text>')
    parts.append("</svg>")
    return "\n".join(parts) + "\n"


def render_svg(source, title):
    nodes, edges, classes, palettes, red_links = parse_mermaid(source)
    if title == "기준표·근거":
        return render_reference_evidence(nodes, edges, title, red_links)
    positions, sizes, width, height = layout(nodes, edges, classes, title)
    parts = [
        f'<svg xmlns="http://www.w3.org/2000/svg" width="{width}" height="{height}" viewBox="0 0 {width} {height}" role="img" aria-label="{escape(title)}">',
        f'<title>{escape(title)}</title>',
        '<defs><marker id="arrow" markerWidth="9" markerHeight="9" refX="8" refY="4.5" orient="auto"><path d="M0,0 L9,4.5 L0,9 Z" fill="#97A0A9"/></marker>',
        '<marker id="arrow-red" markerWidth="9" markerHeight="9" refX="8" refY="4.5" orient="auto"><path d="M0,0 L9,4.5 L0,9 Z" fill="#C0392B"/></marker></defs>',
        f'<rect x="0" y="0" width="{width}" height="{height}" fill="#FFFFFF"/>',
    ]
    pending_pills = []
    for index, (start, end, label, dashed) in enumerate(edges):
        points = curve(start, end, positions, sizes)
        p0, p1, p2, p3 = points
        color = "#C0392B" if index in red_links else "#97A0A9"
        marker = "arrow-red" if index in red_links else "arrow"
        dash = ' stroke-dasharray="5 5"' if dashed else ""
        parts.append(f'<path d="M {p0[0]:.1f},{p0[1]:.1f} C {p1[0]:.1f},{p1[1]:.1f} {p2[0]:.1f},{p2[1]:.1f} {p3[0]:.1f},{p3[1]:.1f}" fill="none" stroke="{color}" stroke-width="1.8"{dash} marker-end="url(#{marker})"/>')
        if label:
            pending_pills.append((points, label))
    for name, label in nodes.items():
        x, y = positions[name]
        w, h = sizes[name]
        style = palettes.get(classes.get(name), {})
        fill = style.get("fill", "#F8FAFC")
        stroke = style.get("stroke", "#98A5B3")
        color = style.get("color", "#263747")
        parts.append(f'<rect x="{x:.1f}" y="{y:.1f}" width="{w:.1f}" height="{h:.1f}" rx="16" ry="16" fill="{fill}" stroke="{stroke}" stroke-width="1.6"/>')
        lines = label.split("\n")
        for line_index, line in enumerate(lines):
            baseline = y + h / 2 + (line_index - (len(lines) - 1) / 2) * 23 + 6
            parts.append(f'<text x="{x+w/2:.1f}" y="{baseline:.1f}" text-anchor="middle" font-family="Arial, Malgun Gothic, sans-serif" font-size="17" font-weight="600" fill="{color}">{escape(line)}</text>')
    for x, y, pill_w, label in place_pills(pending_pills, positions, sizes, width, height):
        parts.append(f'<rect x="{x:.1f}" y="{y:.1f}" width="{pill_w:.1f}" height="28" rx="14" fill="#F8FBFF" stroke="#CBD8E7" stroke-width="1"/>')
        parts.append(f'<text x="{x+pill_w/2:.1f}" y="{y+19:.1f}" text-anchor="middle" font-family="Arial, Malgun Gothic, sans-serif" font-size="14" font-weight="600" fill="#345694">{escape(label)}</text>')
    parts.append("</svg>")
    return "\n".join(parts) + "\n"


def embed_diagrams(readme):
    """Replace Mermaid previews with committed images next to each README."""
    text = readme.read_text(encoding="utf-8")
    matches = list(DIAGRAM.finditer(text))
    if not matches:
        image_dir = readme.parent / "diagrams"
        if image_dir.exists():
            for old in image_dir.glob("diagram-*.svg"):
                old.unlink()
        return 0
    image_dir = readme.parent / "diagrams"
    image_dir.mkdir(exist_ok=True)
    created = set()
    for index, match in reversed(list(enumerate(matches, 1))):
        before = text[:match.start()]
        headings = re.findall(r'^#{2,3}\s+(.+)$', before, re.M)
        title = headings[-1] if headings else f"다이어그램 {index}"
        alt = title.replace("`", "")
        if not alt.endswith("그림"):
            alt += " 그림"
        svg = render_svg(match.group(1), title)
        # SVG 내용이 바뀌면 IntelliJ가 이전 그림을 캐시할 수 있으므로
        # 모든 README에서 내용 해시가 포함된 이미지 주소를 사용한다.
        filename = f"diagram-{index:02d}-{sha256(svg.encode('utf-8')).hexdigest()[:8]}.svg"
        created.add(filename)
        with (image_dir / filename).open("w", encoding="utf-8", newline="\n") as output:
            output.write(svg)
        text = text[:match.start()] + f"![{alt}](diagrams/{filename})" + text[match.end():]
    for old in image_dir.glob("diagram-*.svg"):
        if old.name not in created:
            old.unlink()
    with readme.open("w", encoding="utf-8", newline="\n") as output:
        output.write(text)
    return len(matches)
