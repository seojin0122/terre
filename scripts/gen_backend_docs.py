"""백엔드 구조 문서를 코드에서 만들어 낸다.

    python scripts/gen_backend_docs.py

만드는 것:
  backend/README.md                                   계층 규칙 · 도메인 의존관계 · 도메인 목록
  backend/src/main/java/kr/terre/domain/*/README.md   도메인별 클래스 다이어그램

손으로 고치지 않는다. 구조를 바꿨으면 이 명령을 다시 돌려 문서를 코드에 맞춘다.
의존관계는 `import kr.terre.domain.*` 문에서, 클래스 사이 연결은 생성자 주입 필드
(`private final X x;`)와 `implements` 에서 읽는다. 주석이 아니라 코드가 근거다.
"""

import collections
import pathlib
import re
import sys

REPO = pathlib.Path(__file__).resolve().parent.parent
DOMAIN_ROOT = REPO / "backend/src/main/java/kr/terre/domain"
LAYERS = ("presentation", "application", "model", "infrastructure")

# 도메인 폴더 이름만으로는 무엇을 맡는지 모른다. 사람이 읽을 이름을 여기서 준다.
# 새 도메인을 만들면 여기에 한 줄 추가한다(없으면 생성기가 멈춘다).
NAMES = {
    "assessment": "진단",
    "disclosure": "공시 기준·지표",
    "evidence": "근거",
    "inquiry": "프로젝트 문의",
    "map": "지도 레이어",
    "member": "회원(계정)",
    "organization": "기업",
    "project": "고객 프로젝트",
    "protectedarea": "보호지역",
    "reference": "기준표",
    "region": "행정경계",
    "report": "보고서",
    "setting": "설정",
    "site": "사업장",
    "species": "생물종",
}

IMPORT = re.compile(
    r"^import\s+(?:static\s+)?kr\.terre\.domain\.([a-z]+)\.([a-z]+)\.[A-Za-z0-9_.]+;", re.M)
DECL = re.compile(r"^(?:public\s+|final\s+|abstract\s+|sealed\s+)*(class|interface|enum|record)\s+(\w+)", re.M)
FIELD = re.compile(r"^\s*(?:private|protected)\s+final\s+([A-Z]\w*)(?:<[^>]*>)?\s+\w+\s*;", re.M)
IMPLEMENTS = re.compile(r"\b(?:implements|extends)\s+([A-Z][\w.]*)")
IS_ENTITY = re.compile(r"@Entity\b")
COMPOSITE_ID = re.compile(r"\w+Id")


def layer_of(parts):
    return next((p for p in parts if p in LAYERS), "(기타)")


RECORD_HEAD = re.compile(r"public\s+record\s+(\w+)\s*\(", re.S)
ENUM_CONST = re.compile(r"^\s*([A-Z][A-Z0-9_]*)\s*[,;(]", re.M)
# 인터페이스 메서드는 public 을 생략한다. 수식어는 있어도 없어도 잡고, 반환형에서는 떼어 낸다.
PUBLIC_METHOD = re.compile(
    r"^[ \t]*(?:(?:public|default|static|final|abstract)\s+)*"
    r"(?!record\b|class\b|interface\b|enum\b|return\b|if\b|for\b|while\b|new\b)"
    r"([\w<>\[\], ?.]+?)\s+(\w+)\s*\(([^)]*)\)\s*[;{]", re.M)
MODIFIERS = re.compile(r"^(?:public|default|static|final|abstract)\s+")
PORT_SUFFIX = ("Repository", "Store", "Hasher", "Authenticator", "Reader", "Screener",
               "Calculator", "Catalog", "Analyzer", "Source", "Sources", "Gateway", "Client")


def split_components(text):
    """레코드 선언의 인자 목록을 깊이 0 의 쉼표로 자른다. List<A, B> 같은 제네릭을 쪼개지 않기 위해서다."""
    out, depth, buf = [], 0, ""
    for ch in text:
        if ch in "<([":
            depth += 1
        elif ch in ">)]":
            depth -= 1
        if ch == "," and depth == 0:
            out.append(buf.strip())
            buf = ""
        else:
            buf += ch
    if buf.strip():
        out.append(buf.strip())
    return out


def balanced(text, open_at):
    """open_at 의 여는 괄호와 짝이 되는 닫는 괄호 위치를 돌려준다."""
    depth = 0
    for i in range(open_at, len(text)):
        if text[i] in "<([":
            depth += 1
        elif text[i] in ">)]":
            depth -= 1
            if depth == 0:
                return i
    return -1


DECL_ANY = re.compile(
    r"(?:^|\s)(?:public\s+|static\s+|final\s+|abstract\s+|sealed\s+)*"
    r"(record|enum|interface|class)\s+(\w+)")
JAVA_KEYWORDS = {"record", "class", "interface", "enum", "private", "protected", "public",
                 "static", "final", "abstract", "return", "new", "throw", "this", "super"}
CONTROL = {"for", "if", "while", "switch", "catch", "do", "else", "try", "synchronized"}


def clean_methods(raw):
    """정규식이 메서드로 착각한 것(중첩 선언 · 제어문 · 생성자)을 걷어 낸다."""
    out = []
    for ret, mname in raw:
        ret = MODIFIERS.sub("", ret).strip()
        if mname in CONTROL or not ret:
            continue
        if any(w in JAVA_KEYWORDS for w in ret.split()):
            continue
        out.append((mname, ret))
    return out


def read_model_types(path, text):
    """model 패키지 파일 하나에서 도메인 타입을 모두 읽는다.

    여기가 진짜 도메인이다. 바깥 타입뿐 아니라 안에 중첩한 record 도 업무를 나타내는 값이라
    따로 꺼낸다(예: IssuePriorityRules 안의 IssueResult).
    """
    items = []
    for decl in DECL_ANY.finditer(text):
        kind, name = decl.group(1), decl.group(2)
        item = {"name": name, "kind": kind, "fields": [], "methods": [], "constants": [], "refs": []}
        after = text[decl.end():]

        if kind == "record":
            open_at = text.index("(", decl.end() - 1)
            close = balanced(text, open_at)
            for comp in split_components(text[open_at + 1:close]):
                comp = re.sub(r"@\w+(\([^)]*\))?\s*", "", comp).strip()
                bits = comp.rsplit(" ", 1)
                if len(bits) == 2 and bits[1].isidentifier():
                    ctype, cname = bits[0].strip(), bits[1].strip()
                    item["fields"].append((ctype, cname))
                    item["refs"].append(re.sub(r"^.*<|>.*$", "", ctype).split(".")[-1].rstrip("[]"))
            body = text[close:close + 2500]
            names = {c for _t, c in item["fields"]}
            item["methods"] = [(m, r) for m, r in clean_methods(
                [(g[0], g[1]) for g in PUBLIC_METHOD.findall(body)]) if m not in names and m != name]
        elif kind == "enum":
            item["constants"] = ENUM_CONST.findall(after[:1200])[:12]
        else:
            item["methods"] = [(m, r) for m, r in clean_methods(
                [(g[0], g[1]) for g in PUBLIC_METHOD.findall(after)]) if m != name]
        items.append(item)
    return items


def stereotype_of(item):
    if item["kind"] == "enum":
        return "enum"
    if item["kind"] == "interface":
        return "port" if item["name"].endswith(PORT_SUFFIX) else "interface"
    if item["kind"] == "record":
        return "value"
    if item["name"].endswith("Exception"):
        return "exception"
    return "rules"


def is_major(name, kind, layer, entity):
    """계층 배선 그림에 쓸 타입. 도메인 모델 그림은 model 패키지를 통째로 읽는다."""
    if name.endswith("Controller"):
        return True
    if layer == "application":
        return name.endswith(("Service", "Settings", "Catalog", "Versions")) or (
            kind == "class" and name.endswith("View"))
    if layer == "model":
        return kind in ("interface", "enum") or name.endswith(("Rules", "Policy"))
    if layer == "infrastructure":
        return (not entity and kind != "record"
                and not name.endswith("JpaRepository")
                and not COMPOSITE_ID.fullmatch(name))
    return False


def scan():
    files = collections.Counter()
    edges = collections.Counter()          # (쓰는 도메인, 쓰이는 도메인, 쓰이는 계층) -> 곳 수
    major = collections.defaultdict(dict)  # 도메인 -> 타입명 -> (계층, kind, implements)
    uses = collections.defaultdict(list)   # 도메인 -> [(가진 쪽, 가진 타입)]
    model_hits = collections.defaultdict(list)  # (쓰는 도메인, 쓰이는 도메인) -> [어긴 파일]

    for path in sorted(DOMAIN_ROOT.rglob("*.java")):
        parts = path.relative_to(DOMAIN_ROOT).parts
        domain, layer = parts[0], layer_of(parts)
        files[(domain, layer)] += 1
        if path.stem == "package-info":
            continue
        text = path.read_text(encoding="utf-8")

        for to_domain, to_layer in IMPORT.findall(text):
            if to_domain == domain:
                continue
            edges[(domain, to_domain, to_layer)] += 1
            if to_layer in ("model", "infrastructure"):
                model_hits[(domain, to_domain, to_layer)].append(
                    str(path.relative_to(DOMAIN_ROOT)).replace("\\", "/"))

        decl = DECL.search(text)
        if not decl:
            continue
        kind, name = decl.group(1), decl.group(2)
        if not is_major(name, kind, layer, bool(IS_ENTITY.search(text))):
            continue
        major[domain][name] = (layer, kind,
                               [m for m in IMPLEMENTS.findall(text) if not m.startswith(("Base", "Jpa"))])
        for ftype in FIELD.findall(text):
            uses[domain].append((name, ftype))
    return files, edges, major, uses, model_hits


def render_types(items, order):
    """타입 묶음 하나를 mermaid classDiagram 한 장으로 그린다."""
    out = ["```mermaid", "classDiagram", "  direction LR"]
    for name in order:
        item = items[name]
        out.append(f"  class {name} {{")
        out.append(f"    <<{stereotype_of(item)}>>")
        for ctype, cname in item["fields"][:12]:
            out.append(f"    +{ctype.replace('<', '~').replace('>', '~')} {cname}")
        for const in item["constants"]:
            out.append(f"    {const}")
        for mname, ret in item["methods"][:8]:
            out.append(f"    +{mname}() {ret.replace('<', '~').replace('>', '~')}")
        out.append("  }")
    drawn = set()
    inside = set(order)
    for name in order:
        for ref in items[name]["refs"]:
            if ref in inside and ref != name and (name, ref) not in drawn:
                drawn.add((name, ref))
                out.append(f"  {name} --> {ref}")
    out.append("```")
    return "\n".join(out)


# 한 장에 이보다 많이 그리면 읽을 수 없다. 넘으면 파일(=애그리게이트) 단위로 나눈다.
MAX_PER_DIAGRAM = 20


def model_sections(domain):
    """도메인 모델을 읽을 수 있는 크기의 그림 여러 장으로 나눈다.

    model 패키지가 이 도메인의 업무 그 자체다. 작은 도메인은 한 장으로 충분하고,
    큰 도메인은 파일 하나가 보통 애그리게이트 하나라서 파일 단위로 끊는 게 자연스럽다.
    """
    model_dir = DOMAIN_ROOT / domain / "model"
    if not model_dir.is_dir():
        return []
    items, by_file = {}, []
    for path in sorted(model_dir.glob("*.java")):
        if path.stem == "package-info":
            continue
        names = []
        for item in read_model_types(path, path.read_text(encoding="utf-8")):
            if item["name"] not in items:
                items[item["name"]] = item
                names.append(item["name"])
        if names:
            by_file.append((path.stem, names))
    if not items:
        return []
    if len(items) <= MAX_PER_DIAGRAM:
        return [(None, render_types(items, sorted(items)))]

    sections, plain = [], []
    for stem, names in by_file:
        simple = len(names) == 1 and not items[names[0]]["fields"]
        (plain if simple else sections).append((stem, names))
    out = [(stem, render_types(items, sorted(names))) for stem, names in sections]
    if plain:
        flat = sorted(n for _s, ns in plain for n in ns)
        out.append(("포트와 상태값", render_types(items, flat)))
    return out


def stereotype(layer, kind):

    if layer != "model":
        return layer
    return {"interface": "port", "enum": "enum"}.get(kind, "rules")


def class_diagram(types, pairs):
    if not types:
        return None
    out = ["```mermaid", "classDiagram", "  direction LR"]
    for layer in LAYERS:
        for name, (lyr, kind, _impl) in sorted(types.items()):
            if lyr == layer:
                out += [f"  class {name} {{", f"    <<{stereotype(layer, kind)}>>", "  }"]
    drawn = set()
    for name, (_lyr, _kind, impls) in sorted(types.items()):
        for impl in impls:
            if impl in types and (name, impl) not in drawn:
                drawn.add((name, impl))
                out.append(f"  {name} ..|> {impl}")
    for owner, ftype in pairs:
        if owner in types and ftype in types and owner != ftype and (owner, ftype) not in drawn:
            drawn.add((owner, ftype))
            out.append(f"  {owner} --> {ftype}")
    out.append("```")
    return "\n".join(out)


def write_domain(domain, files, edges, types, pairs):
    counts = collections.Counter()
    for (d, layer), n in files.items():
        if d == domain:
            counts[layer] += n
    table = ["| 계층 | 파일 |", "| --- | --- |"]
    for layer in LAYERS + ("(기타)",):
        if counts.get(layer):
            table.append(f"| {layer} | {counts[layer]} |")
    table.append(f"| **합계** | **{sum(counts.values())}** |")

    sections = model_sections(domain)
    wiring = class_diagram(types, pairs)
    body = [f"# {NAMES[domain]} ({domain})", ""]
    if not sections:
        body += ["`model` 이 비어 있다. 적재한 자료를 담는 JPA 엔티티만 있고,",
                 "읽기는 다른 도메인이 자기 저장소에서 직접 한다.", ""]
    body += ["## 계층별 파일 수", "", "\n".join(table), "", "## 도메인 모델", ""]
    if sections:
        body += ["`model` 패키지가 이 도메인의 업무 그 자체다. 값·상태·규칙과 바깥을 부르는 포트가 여기 있다.",
                 "Spring · JPA · HTTP 를 모르는 순수 Java 다.", ""]
        if len(sections) > 1:
            body += ["한 장에 다 그리면 읽을 수 없어 파일 단위로 끊었다. 파일 하나가 대체로 묶음 하나다.", ""]
        for heading, diagram in sections:
            if heading:
                body += [f"### {heading}", ""]
            body += [diagram, ""]
    else:
        body += ["그릴 모델이 없다.", ""]
    if wiring:
        body += ["## 계층 배선", "",
                 "어느 컨트롤러가 어느 서비스를 부르고, 어느 어댑터가 어느 포트를 구현하는지.",
                 "", wiring, ""]

    outgoing = sorted((b, lyr, n) for (a, b, lyr), n in edges.items() if a == domain)
    incoming = sorted((a, lyr, n) for (a, b, lyr), n in edges.items() if b == domain)
    body += ["## 다른 도메인과의 연결", ""]
    if outgoing:
        body += ["이 도메인이 쓰는 것:", ""]
        for dst, layer, n in outgoing:
            warn = "  ⚠️ **규칙 위반 — 다른 도메인은 `application` 으로만 부른다**" if layer != "application" else ""
            body.append(f"- `{dst}` 의 `{layer}` ({n}곳){warn}")
        body.append("")
    if incoming:
        body += ["이 도메인을 쓰는 곳:", ""]
        for src, layer, n in incoming:
            body.append(f"- `{src}` → 우리 `{layer}` ({n}곳)")
        body.append("")
    if not outgoing and not incoming:
        body += ["다른 도메인과 직접 연결이 없다.", ""]
    body += ["---", "",
             "계층 규칙과 전체 의존관계는 [백엔드 README](../../../../../../../README.md)를 본다.",
             "이 문서는 `python scripts/gen_backend_docs.py` 가 만든다. 손으로 고치지 않는다.", ""]
    (DOMAIN_ROOT / domain / "README.md").write_text("\n".join(body), encoding="utf-8")


def tangles(adjacency):
    """서로 물고 도는 도메인 묶음(강한 연결 요소)을 찾는다. 순환이 있으면 층으로 세울 수 없다."""
    index, low, on_stack, stack, found, counter = {}, {}, set(), [], [], [0]

    def visit(v):
        index[v] = low[v] = counter[0]
        counter[0] += 1
        stack.append(v)
        on_stack.add(v)
        for w in adjacency[v]:
            if w not in index:
                visit(w)
                low[v] = min(low[v], low[w])
            elif w in on_stack:
                low[v] = min(low[v], index[w])
        if low[v] == index[v]:
            group = []
            while True:
                w = stack.pop()
                on_stack.discard(w)
                group.append(w)
                if w == v:
                    break
            found.append(sorted(group))

    sys.setrecursionlimit(5000)
    for v in sorted(NAMES):
        if v not in index:
            visit(v)
    return [g for g in found if len(g) > 1]


def dependency_flow(edges):
    """도메인 의존관계를 층으로 세워 그린다.

    선이 엉키는 건 그리는 방식 탓이 아니라 그래프에 순환이 있어서다. 순환 묶음을 한 상자로
    접으면 나머지는 깔끔하게 층이 선다. 선 위의 글자 라벨은 폭을 벌려 더 엉키게 하므로
    쓰지 않고, 규칙을 어긴 선은 색으로만 구분한다.
    """
    adjacency = collections.defaultdict(set)
    for (src, dst, _layer) in edges:
        adjacency[src].add(dst)

    knots = tangles(adjacency)
    knot = set(knots[0]) if knots else set()

    def group_of(d):
        return "knot" if d in knot else d

    folded = collections.defaultdict(set)
    for src in adjacency:
        for dst in adjacency[src]:
            if group_of(src) != group_of(dst):
                folded[group_of(src)].add(group_of(dst))

    depth = {}

    def depth_of(node, seen=()):
        if node in depth:
            return depth[node]
        if node in seen:
            return 0
        depth[node] = 1 + max((depth_of(m, seen + (node,)) for m in folded[node]), default=-1)
        return depth[node]

    nodes = {group_of(d) for d in NAMES}
    for node in nodes:
        depth_of(node)

    out = ["```mermaid", "flowchart TD"]
    if knot:
        # subgraph 안에 direction 을 쓰면 오래된 mermaid 에서 그림 전체가 안 그려진다. 쓰지 않는다.
        out.append('  subgraph knot["⚠️ 순환 — 서로를 부른다"]')
        for d in sorted(knot):
            out.append(f'    {d}["{NAMES[d]}<br/><code>{d}</code>"]')
        out.append("  end")
    for d in sorted(set(NAMES) - knot):
        out.append(f'  {d}["{NAMES[d]}<br/><code>{d}</code>"]')

    # 같은 두 도메인 사이에 application 과 model 두 줄이 잡히면 선이 겹쳐 그려진다.
    # 선은 한 번만 긋고, 한 겹이라도 규칙을 어겼으면 그 선을 빨갛게 둔다.
    pairs = {}
    for (src, dst, layer) in sorted(edges):
        pairs[(src, dst)] = pairs.get((src, dst), False) or layer != "application"
    broken = []
    for i, ((src, dst), bad_link) in enumerate(sorted(pairs.items())):
        out.append(f"  {src} --> {dst}")
        if bad_link:
            broken.append(i)
    out.append("```")
    if broken:
        out.insert(-1, f"  linkStyle {','.join(str(i) for i in broken)} stroke:#c0392b,stroke-width:2px")
    return out, sorted(knot), {d: depth[group_of(d)] for d in NAMES}


def write_backend(files, edges, model_hits):
    flow, knot, depth = dependency_flow(edges)

    tiers = collections.defaultdict(list)
    for d, lvl in depth.items():
        tiers[lvl].append(d)
    tier_rows = ["| 층 | 도메인 |", "| --- | --- |"]
    for lvl in sorted(tiers, reverse=True):
        tier_rows.append(f"| {lvl} | {' · '.join(f'`{d}`' for d in sorted(tiers[lvl]))} |")

    if knot:
        knot_note = (
            "### ⚠️ 순환 의존 — 고쳐야 할 문제\n\n"
            f"`{'` · `'.join(knot)}` 가 서로를 부른다. **도메인끼리 서로를 부르면 안 된다.**\n\n"
            "순환이 있으면 이런 일이 생긴다.\n\n"
            "- 누가 먼저인지 정할 수 없어 층으로 세울 수 없다. 그림의 선이 엉키는 것도 이것 때문이다.\n"
            "- 하나를 고치면 나머지가 같이 흔들린다. 떼어 내 혼자 시험할 수도 없다.\n"
            "- 어느 쪽이 상위 개념인지 코드가 답하지 못한다.\n\n"
            "보통 **소속이 애매한 클래스 하나**가 원인이다. 두 도메인이 같이 쓰는 것이면 "
            "`global` 로 올리고, 한쪽 것이면 그 도메인으로 옮겨 호출 방향을 한쪽으로 만든다.\n\n"
            "아래 층은 이 묶음을 한 덩어리로 접고 센 것이다. 순환을 끊으면 묶음이 풀려 제 층을 찾는다.\n\n"
            + "\n".join(tier_rows))
    else:
        knot_note = ("순환이 없다. 의존 방향이 한쪽으로만 흐르고, 모든 도메인이 층으로 선다.\n\n"
                     + "\n".join(tier_rows))

    rows = ["| 쓰는 쪽 | 쓰이는 쪽 | 거쳐 가는 계층 | 곳 |", "| --- | --- | --- | --- |"]
    for (src, dst, layer), n in sorted(edges.items(), key=lambda x: (-x[1], x[0])):
        rows.append(f"| `{src}` | `{dst}` | `{layer}`{' ⚠️' if layer != 'application' else ''} | {n} |")

    bad = ["| 어기는 파일 | 가져다 쓰는 것 |", "| --- | --- |"]
    for (_src, dst, layer), paths in sorted(model_hits.items()):
        for p in sorted(set(paths)):
            bad.append(f"| `{p}` | `{dst}` 의 `{layer}` |")
    if len(bad) == 2:
        bad = ["없다. 모든 도메인이 `application` 으로만 서로를 부른다."]

    index = ["| 도메인 | 이름 | 파일 |", "| --- | --- | --- |"]
    for d in sorted(NAMES):
        total = sum(n for (dom, _l), n in files.items() if dom == d)
        index.append(f"| [`{d}`](src/main/java/kr/terre/domain/{d}/README.md) | {NAMES[d]} | {total} |")

    nl = "\n"
    (REPO / "backend/README.md").write_text(f"""# Terre 백엔드

Spring Boot · Java 17 · PostgreSQL(PostGIS) · Flyway. 도메인 {len(NAMES)}개로 나뉜다.

규칙의 원본은 [docs/06-backend-ddd.md](../docs/06-backend-ddd.md)다.
이 문서는 **지금 코드가 실제로 어떤 모양인지**를 보여 준다 — 그래야 규칙과 현실이 갈릴 때 보인다.

## 계층

```
presentation → application → model ← infrastructure
```

| 계층 | 두는 것 | 두지 않는 것 |
| --- | --- | --- |
| presentation | 요청 검증 · 응답 변환 · HTTP 상태 | 업무 규칙 · 권한 판단 · 저장소 직접 호출 |
| application | 유스케이스 · 트랜잭션 경계 · 권한 판단 | 업무 규칙의 세부 계산 |
| model | 업무 규칙 · 값 객체 · 포트(interface) | Spring · JPA · Jackson · HTTP |
| infrastructure | 포트 구현 · SQL · 외부 연동 | 업무 판단 |

`model` 은 아무것도 모른다. `infrastructure` 와 `presentation` 은 안쪽을 향해서만 의존하고 서로는 모른다.

**다른 도메인은 그 도메인의 `application` 공개 서비스로만 부른다.**

**도메인끼리 서로를 부르지 않는다.** A 가 B 를 부르면 B 는 A 를 부르지 않는다. 의존은 한쪽으로만
흘러야 층이 서고, 한 도메인을 떼어 내 혼자 고치거나 시험할 수 있다. 두 도메인이 같은 것을 써야 하면
`global` 로 올린다 — 서로 부르는 것으로 풀지 않는다.

## 도메인 의존관계

빨간 선은 규칙을 어기고 다른 도메인의 안쪽 계층을 직접 부르는 연결이다.

{nl.join(flow)}

{knot_note}

### 연결 목록

{nl.join(rows)}

### 지금 규칙을 어기는 곳

{nl.join(bad)}

## 도메인 목록

{nl.join(index)}

## 이 문서 다시 만들기

```bash
python scripts/gen_backend_docs.py
```

손으로 고치지 않는다. 구조를 바꾸면 이 명령을 다시 돌려 코드와 맞춘다.
""", encoding="utf-8")


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    missing = sorted({p.parts[0] for p in
                      (q.relative_to(DOMAIN_ROOT) for q in DOMAIN_ROOT.rglob("*.java"))} - set(NAMES))
    if missing:
        sys.exit(f"NAMES 에 한국어 이름이 없는 도메인: {', '.join(missing)}")
    files, edges, major, uses, model_hits = scan()
    for domain in sorted(NAMES):
        write_domain(domain, files, edges, major[domain], uses[domain])
    write_backend(files, edges, model_hits)
    print(f"도메인 {len(NAMES)}개 문서와 backend/README.md 를 다시 만들었다.")
    if model_hits:
        print(f"규칙 위반 {sum(len(set(v)) for v in model_hits.values())}건 — backend/README.md 참고")


if __name__ == "__main__":
    main()
