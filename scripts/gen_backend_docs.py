"""현재 Java 코드에서 백엔드 도메인 문서를 생성한다.

    python scripts/gen_backend_docs.py

도메인 간 선은 import 문, 모델 안의 선은 같은 model 패키지 타입 참조를 뜻한다.
그림에는 최상위 Java 타입만 표시한다. 중첩 타입과 메서드는 가독성을 위해 생략한다.
"""

from collections import Counter, defaultdict
from pathlib import Path
import re
import sys

from render_backend_diagrams import embed_diagrams


REPO = Path(__file__).resolve().parent.parent
DOMAIN_ROOT = REPO / "backend/src/main/java/kr/terre/domain"
LAYERS = ("presentation", "application", "model", "infrastructure")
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
    r"^import\s+(?:static\s+)?kr\.terre\.domain\.([a-z]+)\.([a-z]+)\.[\w.*]+;",
    re.M,
)
DECL = re.compile(r"\b(class|interface|enum|record)\s+([A-Z]\w*)\b")
FINAL_FIELD = re.compile(r"\bprivate\s+final\s+([A-Z]\w*)\s+\w+\s*;")
IMPLEMENTS = re.compile(r"\bimplements\s+([A-Z]\w*)")
COMMENT = re.compile(r"/\*.*?\*/|//[^\n]*", re.S)
STRING = re.compile(r'"(?:\\.|[^"\\])*"')
MODEL_COLORS = {
    "value": "fill:#E8F0FE,stroke:#5278B7,color:#172B4D",
    "rules": "fill:#E8F5E9,stroke:#5C9361,color:#173B20",
    "port": "fill:#FFF3D6,stroke:#B98725,color:#493000",
    "state": "fill:#F3E8FF,stroke:#8863B2,color:#35204C",
}


def source_without_comments(text):
    text = STRING.sub('""', text)
    text = COMMENT.sub("", text)
    return re.sub(r"^import\s+.*$", "", text, flags=re.M)


def scan():
    counts = Counter()
    imports = Counter()
    direct_inner_imports = defaultdict(set)
    for path in sorted(DOMAIN_ROOT.rglob("*.java")):
        parts = path.relative_to(DOMAIN_ROOT).parts
        domain = parts[0]
        layer = parts[1] if len(parts) > 1 and parts[1] in LAYERS else "(기타)"
        counts[(domain, layer)] += 1
        for target, target_layer in IMPORT.findall(path.read_text(encoding="utf-8")):
            if target == domain:
                continue
            imports[(domain, target, target_layer)] += 1
            if target_layer in ("model", "infrastructure"):
                direct_inner_imports[(domain, target, target_layer)].add(
                    path.relative_to(DOMAIN_ROOT).as_posix()
                )
    return counts, imports, direct_inner_imports


def category(name, kind):
    if kind == "interface":
        return "port"
    if kind == "enum" or name.endswith("Exception"):
        return "state"
    if kind == "class" and name.endswith(("Rules", "Policy", "Validator", "Calculator")):
        return "rules"
    return "value"


def model_graph(domain):
    model_dir = DOMAIN_ROOT / domain / "model"
    sources = {}
    kinds = {}
    for path in sorted(model_dir.glob("*.java")):
        if path.stem == "package-info":
            continue
        clean = source_without_comments(path.read_text(encoding="utf-8"))
        declaration = next((kind for kind, name in DECL.findall(clean) if name == path.stem), None)
        if declaration is None:
            raise ValueError(f"최상위 타입을 찾지 못했습니다: {path}")
        sources[path.stem] = clean
        kinds[path.stem] = category(path.stem, declaration)

    edges = set()
    names = sorted(sources)
    for owner, text in sources.items():
        for target in names:
            if target != owner and re.search(rf"\b{re.escape(target)}\b", text):
                edges.add((owner, target))
    return kinds, sorted(edges)


def model_groups(kinds, edges, domain=None):
    """연결된 타입을 우선 묶고, 큰 연결은 타입을 재사용해 작은 그림으로 나눈다."""
    limit = 4 if domain in ("reference", "assessment") else (11 if len(kinds) <= 11 else 9)
    neighbors = {name: set() for name in kinds}
    for owner, target in edges:
        neighbors[owner].add(target)
        neighbors[target].add(owner)
    remaining = set(kinds)
    components = []
    while remaining:
        start = min(remaining)
        stack = [start]
        component = set()
        while stack:
            current = stack.pop()
            if current in component:
                continue
            component.add(current)
            remaining.discard(current)
            stack.extend(neighbors[current] - component)
        components.append(component)
    components.sort(key=lambda group: (-len(group), min(group)))

    groups = []
    small = []
    degree = {name: len(neighbors[name]) for name in kinds}
    for component in components:
        if len(component) <= limit:
            small.append(component)
            continue
        remaining_edges = {edge for edge in edges if set(edge) <= component}
        while remaining_edges:
            seed = max(remaining_edges, key=lambda edge: (degree[edge[0]] + degree[edge[1]], edge))
            group = set(seed)
            remaining_edges.remove(seed)
            while True:
                candidates = [edge for edge in remaining_edges
                              if set(edge) & group and len(group | set(edge)) <= limit]
                if not candidates:
                    break
                next_edge = max(candidates, key=lambda edge: (
                    len(set(edge) & group), degree[edge[0]] + degree[edge[1]], edge))
                group.update(next_edge)
                remaining_edges.remove(next_edge)
            groups.append(group)

    current = set()
    for component in small:
        if current and len(current) + len(component) > limit:
            groups.append(current)
            current = set()
        current.update(component)
    if current:
        groups.append(current)

    # 큰 연결에서 떨어져 나온 작은 그림은 빈자리에 합쳐 그림 수를 줄인다.
    packed = []
    for group in sorted(groups, key=lambda part: (-len(part), min(part))):
        choices = [part for part in packed if len(part | group) <= limit]
        if choices:
            best = min(choices, key=lambda part: (len(part | group), -len(part & group)))
            best.update(group)
        else:
            packed.append(set(group))
    return packed


def model_flow(kinds, edges, group):
    lines = ["```mermaid", "flowchart LR"]
    for name in sorted(group):
        lines.append(f'  {name}["{name}"]')
    for owner, target in edges:
        if owner in group and target in group:
            lines.append(f"  {owner} --> {target}")
    for kind, color in MODEL_COLORS.items():
        lines.append(f"  classDef {kind} {color}")
        members = sorted(name for name in group if kinds[name] == kind)
        if members:
            lines.append(f"  class {','.join(members)} {kind}")
    lines.append("```")
    return "\n".join(lines)


def wiring_flow(nodes, links):
    """예시와 같은 네 계층 색, 호출/사용/구현 라벨로 작은 흐름을 그린다."""
    colors = {
        "presentation": MODEL_COLORS["value"],
        "application": MODEL_COLORS["rules"],
        "port": MODEL_COLORS["port"],
        "infrastructure": MODEL_COLORS["state"],
    }
    lines = ["```mermaid", "flowchart LR"]
    for name in sorted(nodes):
        lines.append(f'  {name}["{name}"]')
    for source, target, label, dashed in links:
        arrow = "-.->" if dashed else "-->"
        lines.append(f"  {source} {arrow}|{label}| {target}")
    for kind, color in colors.items():
        lines.append(f"  classDef {kind} {color}")
        members = sorted(name for name, role in nodes.items() if role == kind)
        if members:
            lines.append(f"  class {','.join(members)} {kind}")
    lines.append("```")
    return "\n".join(lines)


def wiring_sections(domain):
    """대표적인 Controller → Service → Port ← Adapter 연결을 코드에서 찾는다."""
    if domain == "member":
        login = wiring_flow(
            {"AuthController": "presentation", "LoginService": "application",
             "CredentialsAuthenticator": "port", "SpringCredentialsAuthenticator": "infrastructure"},
            [("AuthController", "LoginService", "로그인 요청", False),
             ("LoginService", "CredentialsAuthenticator", "인증 요청", False),
             ("SpringCredentialsAuthenticator", "CredentialsAuthenticator", "구현", True)],
        )
        session = wiring_flow(
            {"AuthController": "presentation", "LoginSessionService": "application",
             "AccessTokenIssuer": "port", "TokenStore": "port",
             "AccessTokenActiveValidator": "infrastructure", "TokenStoreAdapter": "infrastructure"},
            [("AuthController", "LoginSessionService", "시작 · 갱신 · 종료", False),
             ("LoginSessionService", "AccessTokenIssuer", "토큰 발급", False),
             ("LoginSessionService", "TokenStore", "저장 · 폐기", False),
             ("AccessTokenActiveValidator", "TokenStore", "활성 여부 확인", False),
             ("TokenStoreAdapter", "TokenStore", "구현", True)],
        )
        return [("로그인 인증", login), ("세션과 토큰", session)]

    base = DOMAIN_ROOT / domain
    types = {}
    fields = {}
    implemented = {}
    for layer in LAYERS:
        for path in (base / layer).rglob("*.java"):
            if path.stem == "package-info":
                continue
            clean = source_without_comments(path.read_text(encoding="utf-8"))
            types[path.stem] = layer
            fields[path.stem] = set(FINAL_FIELD.findall(clean))
            implemented[path.stem] = set(IMPLEMENTS.findall(clean))
    model_kinds, _ = model_graph(domain)
    ports = {name for name, role in model_kinds.items() if role == "port"}
    controllers = sorted(name for name, layer in types.items() if layer == "presentation" and name.endswith("Controller"))
    services = sorted(name for name, layer in types.items() if layer == "application" and name.endswith("Service"))
    candidates = []
    for service in services:
        callers = [name for name in controllers if service in fields[name]]
        used_ports = sorted(fields[service] & ports)
        adapters = {port: sorted(name for name, layer in types.items()
                                 if layer == "infrastructure" and port in implemented[name])
                    for port in used_ports}
        score = (bool(callers), bool(used_ports), sum(bool(names) for names in adapters.values()), len(used_ports))
        if callers or used_ports:
            candidates.append((score, service, callers, used_ports, adapters))
    candidates.sort(key=lambda item: (item[0], item[1]), reverse=True)

    sections = []
    for _, service, callers, used_ports, adapters in candidates[:3]:
        selected_ports = used_ports[:3]
        nodes = {service: "application"}
        links = []
        for caller in callers[:1]:
            nodes[caller] = "presentation"
            links.append((caller, service, "호출", False))
        for port in selected_ports:
            nodes[port] = "port"
            links.append((service, port, "사용", False))
            for adapter in adapters[port][:1]:
                nodes[adapter] = "infrastructure"
                links.append((adapter, port, "구현", True))
        sections.append((service, wiring_flow(nodes, links)))
    return sections


def domain_readme(domain, counts, imports):
    kinds, edges = model_graph(domain)
    lines = [f"# {NAMES[domain]} (`{domain}`)", "", "## 계층별 파일 수", "",
             "`package-info.java`를 포함한 파일 수다.", "",
             "| 계층 | Java 파일 |", "| --- | ---: |"]
    for layer in LAYERS:
        if counts[(domain, layer)]:
            lines.append(f"| `{layer}` | {counts[(domain, layer)]} |")
    total = sum(n for (name, _), n in counts.items() if name == domain)
    lines += [f"| **합계** | **{total}** |", "", "## `model` 타입 관계", ""]
    if kinds:
        lines += [
            "상자는 최상위 Java 타입이다. 화살표는 출발 타입의 코드가 도착 타입을 직접 참조한다는 뜻이다.",
            "필드와 메서드, 중첩 타입은 그림의 크기를 줄이기 위해 생략했다. 큰 연결의 공통 타입은 여러 그림에 다시 나타난다.",
            "**파랑** 값·객체 · **초록** 규칙 · **노랑** 포트(인터페이스) · **보라** 상태·예외.",
            "",
        ]
        groups = model_groups(kinds, edges, domain)
        for i, group in enumerate(groups, 1):
            if len(groups) > 1:
                lines += [f"### 모델 묶음 {i}", ""]
            lines += [model_flow(kinds, edges, group), ""]
    else:
        lines += ["현재 `model` 패키지에는 최상위 Java 타입이 없다.", ""]

    sections = wiring_sections(domain)
    if sections:
        lines += ["## 계층 연결 예시", "",
                  "파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.",
                  "실선은 호출·사용, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.", ""]
        for title, diagram in sections:
            lines += [f"### {title}", "", diagram, ""]

    outgoing = sorted((dst, layer, n) for (src, dst, layer), n in imports.items() if src == domain)
    incoming = sorted((src, layer, n) for (src, dst, layer), n in imports.items() if dst == domain)
    lines += ["## 다른 도메인과의 연결", ""]
    if outgoing:
        lines += ["이 도메인이 가져다 쓰는 타입:", ""]
        for dst, layer, n in outgoing:
            warning = " ⚠️" if layer in ("model", "infrastructure") else ""
            lines.append(f"- `{dst}`의 `{layer}`: import {n}개{warning}")
        lines.append("")
    if incoming:
        lines += ["이 도메인의 타입을 가져다 쓰는 곳:", ""]
        for src, layer, n in incoming:
            lines.append(f"- `{src}` → `{layer}`: import {n}개")
        lines.append("")
    if not outgoing and not incoming:
        lines += ["다른 도메인과 직접 import 관계가 없다.", ""]
    lines += [
        "전체 관계와 ⚠️ 표시는 [백엔드 README](../../../../../../../README.md)를 참고한다.",
        "이 문서는 `python scripts/gen_backend_docs.py`로 생성한다.", "",
    ]
    with (DOMAIN_ROOT / domain / "README.md").open("w", encoding="utf-8", newline="\n") as output:
        output.write("\n".join(lines))


PANELS = (
    ("회원", ("member",)),
    ("사업장·지역", ("site", "region")),
    ("생물종·설정", ("species", "setting")),
    ("기준표·근거", ("reference", "evidence")),
    ("진단·문의", ("assessment", "inquiry")),
    ("보고서", ("report",)),
)


def dependency_panels(imports):
    pairs = defaultdict(set)
    for source, target, layer in imports:
        pairs[(source, target)].add(layer)
    result = []
    covered = set()
    for title, sources in PANELS:
        links = sorted((src, dst, layers) for (src, dst), layers in pairs.items() if src in sources)
        covered.update((src, dst) for src, dst, _ in links)
        nodes = set(sources) | {dst for _, dst, _ in links}
        lines = [f"### {title}", "", "```mermaid", "flowchart LR"]
        for domain in sorted(nodes):
            lines.append(f'  {domain}["{NAMES[domain]}<br/>{domain}"]')
        broken = []
        for i, (source, target, layers) in enumerate(links):
            lines.append(f"  {source} --> {target}")
            if layers - {"application"}:
                broken.append(i)
        lines.append("  classDef domain fill:#E8F0FE,stroke:#5278B7,color:#172B4D")
        lines.append("  classDef cycle fill:#FCE8EE,stroke:#BB5B7A,color:#572337")
        ordinary = sorted(nodes - {"setting", "species"})
        if ordinary:
            lines.append(f"  class {','.join(ordinary)} domain")
        cyclic = sorted(nodes & {"setting", "species"})
        if cyclic:
            lines.append(f"  class {','.join(cyclic)} cycle")
        if broken:
            lines.append(f"  linkStyle {','.join(map(str, broken))} stroke:#C0392B,stroke-width:2px")
        lines += ["```", ""]
        result.extend(lines)
    if covered != set(pairs):
        raise ValueError(f"도메인 관계 그림에서 누락된 연결: {set(pairs) - covered}")
    return result


def backend_readme(counts, imports, direct_inner_imports):
    lines = [
        "# Terre 백엔드", "",
        f"현재 Java 코드는 {len(NAMES)}개 도메인으로 나뉜다. 구조 규칙은 [DDD 안내](../docs/06-backend-ddd.md)를 참고한다.",
        "", "## 계층 방향", "", "```text",
        "presentation → application → model ← infrastructure", "```", "",
        "## 도메인 간 의존관계", "",
        "화살표는 출발 도메인이 도착 도메인의 Java 타입을 import한다는 뜻이다.",
        "한 도메인이 여러 그림에 다시 나타날 수 있다. 빨간 선은 상대 도메인의 `model` 또는 `infrastructure`를 직접 가져오는 관계다.",
        "분홍색 `setting`·`species`는 서로를 참조하는 순환 관계다.", "",
    ]
    lines.extend(dependency_panels(imports))
    linked = {name for source, target, _ in imports for name in (source, target)}
    unlinked = sorted(set(NAMES) - linked)
    if unlinked:
        lines += ["### 다른 도메인과 직접 import가 없는 곳", "",
                  " · ".join(f"`{d}`" for d in unlinked), ""]
    lines += ["### 연결 목록", "",
              "숫자는 코드의 import 구문 수다. 같은 두 도메인 사이에 여러 계층의 관계가 있으면 각각 표시한다.", "",
              "| 쓰는 쪽 | 쓰이는 쪽 | 계층 | import 수 |", "| --- | --- | --- | ---: |"]
    for (source, target, layer), count in sorted(imports.items()):
        warning = " ⚠️" if layer in ("model", "infrastructure") else ""
        lines.append(f"| `{source}` | `{target}` | `{layer}`{warning} | {count} |")
    lines += ["", "### 계층 규칙과 다른 직접 참조", ""]
    if direct_inner_imports:
        lines += ["| 파일 | 가져오는 계층 |", "| --- | --- |"]
        for (_, target, layer), paths in sorted(direct_inner_imports.items()):
            for path in sorted(paths):
                lines.append(f"| `{path}` | `{target}.{layer}` |")
    else:
        lines.append("없음.")
    lines += ["", "## 도메인별 모델 그림", "",
              "각 README에는 해당 `model` 패키지의 최상위 타입이 색상별로 표시된다.", "",
              "| 도메인 | 이름 | Java 파일 |", "| --- | --- | ---: |"]
    for domain in sorted(NAMES):
        total = sum(n for (name, _), n in counts.items() if name == domain)
        lines.append(f"| [`{domain}`](src/main/java/kr/terre/domain/{domain}/README.md) | {NAMES[domain]} | {total} |")
    lines += ["", "## 다시 생성하기", "", "```bash", "python scripts/gen_backend_docs.py", "```", "",
              "코드의 타입이나 import가 바뀌면 이 명령을 다시 실행한다.", ""]
    with (REPO / "backend/README.md").open("w", encoding="utf-8", newline="\n") as output:
        output.write("\n".join(lines))


def main():
    options = set(sys.argv[1:])
    if options - {"--root-only"}:
        raise SystemExit(f"알 수 없는 옵션: {', '.join(sorted(options - {'--root-only'}))}")
    root_only = "--root-only" in options
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    domains = {path.name for path in DOMAIN_ROOT.iterdir() if path.is_dir()}
    if domains != set(NAMES):
        raise ValueError(f"도메인 이름 목록을 확인하세요: {sorted(domains ^ set(NAMES))}")
    counts, imports, direct_inner_imports = scan()
    if not root_only:
        for domain in sorted(NAMES):
            domain_readme(domain, counts, imports)
    backend_readme(counts, imports, direct_inner_imports)
    readmes = [REPO / "backend/README.md"]
    if not root_only:
        readmes += [DOMAIN_ROOT / d / "README.md" for d in sorted(NAMES)]
    diagram_count = sum(embed_diagrams(path) for path in readmes)
    target = "backend/README.md" if root_only else f"backend/README.md와 도메인 README {len(NAMES)}개"
    print(f"{target}, SVG 그림 {diagram_count}개 생성 완료")


if __name__ == "__main__":
    main()
