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


def is_major(name, kind, layer, entity):
    """구조를 설명하는 타입만 남긴다.

    DTO(record) · JPA 엔티티 · 복합키는 개수만 많고 "무엇이 무엇을 부르는지"를 말해 주지 않는다.
    """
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

    diagram = class_diagram(types, pairs)
    body = [f"# {NAMES[domain]} ({domain})", ""]
    if diagram is None:
        body += ["컨트롤러·서비스·포트가 없다. 적재한 자료를 담는 JPA 엔티티만 있고,",
                 "읽기는 다른 도메인이 자기 저장소에서 직접 한다.", ""]
    body += ["## 계층별 파일 수", "", "\n".join(table), "", "## 클래스 다이어그램", ""]
    body += ([
        "주요 타입만 그린다 — DTO(record) · JPA 엔티티 · 복합키는 개수가 많고 구조를 설명하지 않아 뺐다.",
        "", diagram, ""] if diagram else ["그릴 주요 타입이 없다.", ""])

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


def write_backend(files, edges, model_hits):
    flow = ["```mermaid", "flowchart LR"]
    for d in sorted(NAMES):
        flow.append(f'  {d}["{NAMES[d]}<br/><code>{d}</code>"]')
    for (src, dst, layer), _n in sorted(edges.items()):
        flow.append(f"  {src} -.->|{layer} 직접| {dst}" if layer != "application"
                    else f"  {src} --> {dst}")
    flow.append("```")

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

## 도메인 의존관계

실선은 `application` 을 거친 정상 연결, 점선은 규칙을 어기고 안쪽 계층을 직접 부르는 연결이다.

{nl.join(flow)}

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
