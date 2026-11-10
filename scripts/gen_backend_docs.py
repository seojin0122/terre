"""현재 Java 코드에서 백엔드 도메인 문서를 생성한다.

    python scripts/gen_backend_docs.py

루트 README에는 도메인 간 import 관계를, 각 도메인 README에는 계층 연결 예시만 표시한다.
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
#: import 없이 본문에 완전수식명(kr.terre.domain.x.y.Z)으로 쓰는 경우가 있다.
#: import 만 읽으면 그런 참조를 통째로 놓쳐, 다른 도메인의 model 을 직접 부르는 것도 안 잡힌다.
QUALIFIED = re.compile(r"(?<!import )\bkr\.terre\.domain\.([a-z]+)\.([a-z]+)\.[A-Z]\w*")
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

# 화살표 라벨은 현재 코드의 호출 메서드와 가져오는 타입을 확인해 작성한다.
# 새 연결이 생기면 두 목록을 함께 갱신하도록 누락을 오류로 처리한다.
ROOT_ACTIONS = {
    ("assessment", "evidence"): "진단 근거 기록",
    ("assessment", "reference"): "업종·압력 기준 조회",
    ("assessment", "setting"): "이슈 접근 설정 확인",
    ("assessment", "site"): "사업장 입력·위치 조회",
    ("assessment", "species"): "승인 종·주변 종 조회",
    ("evidence", "disclosure"): "활성 지표 정의 조회",
    ("evidence", "organization"): "기업명 조회",
    ("evidence", "site"): "사업장 소속 확인",
    ("inquiry", "assessment"): "최신 진단·권고 조회",
    ("inquiry", "setting"): "이슈 접근 설정 확인",
    ("member", "disclosure"): "공시 체계 선택 저장",
    ("member", "organization"): "기업 생성·이름 조회",
    ("reference", "disclosure"): "공시 기준 반영",
    ("region", "species"): "지역별 종 조회",
    ("report", "assessment"): "진단·종 근거 조회",
    ("report", "disclosure"): "공시 지표·대응표 조회",
    ("report", "evidence"): "근거 조회·저장",
    ("report", "organization"): "기업명 조회",
    ("report", "reference"): "기준 버전·업종 조회",
    ("report", "region"): "행정경계 계층 조회",
    ("report", "setting"): "이슈 접근 설정 확인",
    ("report", "site"): "사업장 목록·정보 조회",
    ("setting", "species"): "종 표시 설정 검증",
    ("site", "organization"): "기업명 조회",
    ("site", "reference"): "업종·에너지원 조회",
    ("site", "region"): "행정경계 위치 조회",
    ("site", "setting"): "설정값 조회",
    ("site", "species"): "주변 종 요약 조회",
    ("species", "project"): "프로젝트 확인",
    ("species", "setting"): "설정값 조회",
}

WIRING_ACTIONS = {
    ("AssessmentController", "AssessmentService"): "진단 조회·저장",
    ("AssessmentService", "ActionRecommendationRepository"): "권고 저장",
    ("AssessmentService", "AssessmentRepository"): "진단 결과 조회·저장",
    ("AssessmentService", "HexMapRepository"): "격자 설정 조회",
    ("HexMapController", "HexMapService"): "격자 평가·조건 조회",
    ("HexMapService", "HexMapRepository"): "격자·종 분포 조회",
    ("AssessmentActionController", "AssessmentActionService"): "권고 조치 조회",
    ("AssessmentActionService", "ActionRecommendationRepository"): "권고 조회",
    ("FrameworkController", "FrameworkService"): "공시 체계 목록 조회",
    ("FrameworkService", "FrameworkRepository"): "공시 체계 조회",
    ("AdminFrameworkController", "AdminFrameworkService"): "공시 체계 등록·수정",
    ("AdminFrameworkService", "FrameworkRepository"): "공시 체계 등록·저장",
    ("OrgFrameworkController", "OrgFrameworkSelectionService"): "기업 공시 체계 조회·변경",
    ("SiteMaterialController", "SiteMaterialService"): "자료 등록·조회",
    ("SiteMaterialService", "MaterialPdfReader"): "PDF 페이지 수 확인",
    ("SiteMaterialService", "MaterialTransactionFailure"): "트랜잭션 복구 확인",
    ("SiteMaterialService", "SiteMaterialRepository"): "자료·요약 조회·저장",
    ("PdfAnalysisController", "PdfAnalysisService"): "PDF 분석·범위 등록",
    ("PdfAnalysisService", "PdfAnalysisRepository"): "분석 결과 조회·저장",
    ("PdfAnalysisService", "PdfScreener"): "PDF 분석·페이지 렌더링",
    ("PdfAnalysisService", "UploadRepository"): "업로드 파일 조회",
    ("CompanyReviewController", "CompanyReviewService"): "기업 검토 시작·조회",
    ("CompanyReviewService", "CompanyEvidenceSources"): "근거 자료 확보·열기",
    ("CompanyReviewService", "CompanyReviewRepository"): "검토 상태 조회·완료",
    ("CompanyReviewService", "PdfScreener"): "PDF 페이지 렌더링",
    ("InquiryController", "InquiryService"): "문의 등록",
    ("InquiryService", "InquiryRepository"): "문의 저장·사업장 잠금",
    ("TileController", "TileService"): "벡터 타일 요청",
    ("TileService", "TileRepository"): "벡터 타일 조회",
    ("MapLayerController", "MapLayerService"): "공개 지도 레이어 조회",
    ("MapLayerService", "MapLayerRepository"): "레이어·개정 정보 조회",
    ("DemTileController", "DemTileService"): "고도 타일 요청",
    ("DemTileService", "ElevationSource"): "고도 타일 읽기",
    ("OrganizationService", "OrganizationRepository"): "기업 생성·이름 조회",
    ("ObservationController", "ObservationService"): "관측점 조회·업로드",
    ("ObservationService", "ObservationRepository"): "관측점 조회·저장",
    ("ObservationService", "ProjectRepository"): "프로젝트 확인",
    ("ProjectController", "ProjectService"): "프로젝트 생성·조회",
    ("ProjectService", "ProjectRepository"): "프로젝트·고객 조회·저장",
    ("AdminIndustryMappingController", "AdminIndustryMappingService"): "업종 매핑 업로드·활성화",
    ("AdminIndustryMappingService", "CompanyIndustryMappingReader"): "업종 매핑 파일 읽기",
    ("AdminIndustryMappingService", "CompanyWorkbookApplyRepository"): "매핑 코드·버전 조회",
    ("DiagnosisReferenceController", "PressureTypeQueryService"): "압력 유형 조회",
    ("PressureTypeQueryService", "PressureTypeRepository"): "압력 유형 목록 조회",
    ("IndustryController", "IndustryQueryService"): "업종 검색·상세 조회",
    ("IndustryQueryService", "IndustryRepository"): "업종 분류·에너지원 조회",
    ("RegionController", "RegionService"): "행정경계·종 조회",
    ("RegionService", "RegionElevationRepository"): "지역 고도 조회",
    ("RegionService", "RegionRepository"): "행정경계·보호지역 조회",
    ("RegionReferenceService", "RegionReferenceRepository"): "행정경계 위치·계층 조회",
    ("ReportExportController", "ReportExportService"): "보고서 생성·다운로드",
    ("ReportExportService", "ReportExportStore"): "내보내기 상태 조회·저장",
    ("ReportExportService", "ReportFileStorage"): "보고서 파일 읽기",
    ("ReportItemsController", "ReportItemQueryService"): "보고서 항목 조회",
    ("ReportCrosswalkController", "ReportCrosswalkService"): "대응표 조회·재사용",
    ("ServiceSettingsController", "ServiceSettingsService"): "설정 조회·수정",
    ("ServiceSettingsService", "ServiceSettingsRepository"): "설정 일괄 저장",
    ("IssueAccessService", "IssueAccessRepository"): "이슈 접근 권한 조회",
    ("SiteController", "SiteService"): "사업장 등록·조회·수정·삭제",
    ("SiteService", "EnergySourceCatalog"): "에너지원 존재 확인",
    ("SiteService", "IndustryCatalog"): "업종·에너지 방식 조회",
    ("SiteService", "SiteGeometryCalculator"): "사업장 면적 계산",
    ("SiteNearbyController", "SiteNearbyService"): "사업장 주변 정보 조회",
    ("SiteNearbyService", "SiteNearbySpatialRepository"): "주변 보호지역·면적 조회",
    ("SiteNearbyService", "SiteRepository"): "사업장 조회",
    ("DocumentCandidateController", "DocumentCandidateService"): "문서 업로드",
    ("DocumentCandidateService", "CandidateRepository"): "후보 종·문서 저장",
    ("DocumentCandidateService", "DocumentSpeciesScreener"): "문서에서 종 추출",
    ("CandidateController", "CandidateService"): "후보 종 조회·검토",
    ("CandidateService", "CandidateDocumentStore"): "후보 문서 읽기",
    ("CandidateService", "CandidateRepository"): "후보 종 조회·검토 저장",
    ("RegionSpeciesService", "RegionSpeciesRepository"): "지역별 종 조회",
}


def action_for(source, target):
    try:
        return WIRING_ACTIONS[source, target]
    except KeyError as error:
        raise ValueError(f"계층 연결의 실제 동작을 확인해 라벨을 추가하세요: {source} → {target}") from error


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
        source = path.read_text(encoding="utf-8")
        imported = IMPORT.findall(source)
        # 본문에 완전수식명으로만 쓴 참조를 더한다. 이미 import 로 센 대상은 두 번 세지 않는다.
        qualified = sorted(set(QUALIFIED.findall(COMMENT.sub("", source))) - set(imported))
        for target, target_layer in imported + qualified:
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
    for path in sorted(model_dir.rglob("*.java")):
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
def wiring_flow(nodes, links):
    """예시와 같은 네 계층 색과 실제 동작 라벨로 작은 흐름을 그린다."""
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


#: member 는 자동 추출이 잘 되지 않아 아래 두 그림만 손으로 적었다.
#: 손으로 적은 그림은 코드가 바뀌어도 조용히 틀려지므로, 여기 적은 타입이 실제로 있는지 검사한다.
MEMBER_WIRING_TYPES = {
    "AuthController", "LoginService", "CredentialsAuthenticator", "SpringCredentialsAuthenticator",
    "LoginSessionService", "AccessTokenIssuer", "TokenStore",
    "AccessTokenActiveValidator", "TokenStoreAdapter",
}


def check_member_wiring():
    """손으로 적은 member 그림의 타입이 코드에 실제로 있는지 본다. 없으면 그림이 거짓말이다.

    토큰 발급(AccessTokenIssuer)처럼 global 에 사는 타입도 그림에 나오므로 거기까지 본다.
    """
    roots = [DOMAIN_ROOT / "member", DOMAIN_ROOT.parent / "global"]
    found = {path.stem for root in roots for path in root.rglob("*.java")}
    missing = sorted(MEMBER_WIRING_TYPES - found)
    if missing:
        raise ValueError(
            "member 그림은 손으로 적은 것인데 코드에 없는 타입을 가리킵니다: "
            + ", ".join(missing)
            + " — gen_backend_docs.py 의 wiring_sections(\"member\") 를 코드에 맞게 고치세요.")


def wiring_sections(domain):
    """대표적인 Controller → Service → Port ← Adapter 연결을 코드에서 찾는다."""
    if domain == "member":
        check_member_wiring()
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
            links.append((caller, service, action_for(caller, service), False))
        for port in selected_ports:
            nodes[port] = "port"
            links.append((service, port, action_for(service, port), False))
            for adapter in adapters[port][:1]:
                nodes[adapter] = "infrastructure"
                links.append((adapter, port, "구현", True))
        sections.append((service, wiring_flow(nodes, links)))
    return sections


#: 도메인 README 첫머리에 두는 설명. 제목의 단어가 무엇인지와 그 도메인이 하는 일을 짧게 적는다.
#: README 는 이 스크립트가 다시 만들므로, 설명을 바꿀 때는 README 가 아니라 여기를 고친다.
DESCRIPTIONS = {
    "assessment": [
        "진단은 사업장 하나가 자연에 주는 압력과 그 위치의 민감도를 따져, 어떤 자연 이슈를 먼저 확인해야 할지 정하는 일이다.",
        "업종·발전원으로 압력 13개의 수준을 계산하고, 보호지역·보호종과의 거리로 위치 민감도를 판정해 이슈마다 확인 우선 그룹을 매긴다.",
        "결과는 그때 쓴 대조표 버전·입력과 함께 스냅샷으로 저장하고, 진단 결과의 핵사곤 지도와 추천 활동 조회도 맡는다.",
    ],
    "disclosure": [
        "공시 기준은 기업이 자연 관련 정보를 보고할 때 따르는 틀(TNFD 등)이고, 지표는 그 틀이 요구하는 보고 항목이다.",
        "공시 기준은 관리자가 등록·수정하고, 지표는 기준표 파일을 적용할 때 함께 들어온다. 기업이 따를 공시 기준도 여기서 고른다.",
        "다른 도메인에는 지표의 입력 방식과 공시 기준 사이의 대응(대조표)을 알려 준다.",
    ],
    "evidence": [
        "근거는 공시 지표를 채웠다는 것을 보여 주는 자료(글·숫자·첨부 파일)다.",
        "기업이 근거항목에 근거를 넣거나 못 채운 이유를 적게 하고, 근거 파일 올리기·내려받기를 맡는다.",
        "진단을 저장할 때 지도·진단·사업장 지표의 자동 근거를 남기고, 올린 PDF 를 분석해 근거가 될 부분을 찾는 일도 한다.",
    ],
    "inquiry": [
        "프로젝트 문의는 기업이 진단 결과나 대응 방법을 두고 컨설턴트에게 상담을 요청하는 것이다.",
        "상담 내용과 맥락을 받아 일별 접수번호를 붙여 저장한다.",
        "진단에 연결하는 문의는 그 사업장의 가장 최근이면서 지금 입력과 같은 진단에만 걸고, 일반 상담은 진단이 없어도 받는다.",
    ],
    "map": [
        "지도 레이어는 지도 화면에 겹쳐 보이는 공간 자료(보호지역·행정경계 등)다.",
        "공개할 레이어 목록을 주고, 화면에 보이는 벡터 타일(MVT)과 지형용 고도 타일(PNG)을 내려준다.",
    ],
    "member": [
        "회원은 서비스에 로그인하는 계정이다(기업 담당자·컨설턴트·관리자).",
        "가입·로그인·로그아웃·세션 갱신과 첫 설정(온보딩), 내 정보 조회를 맡는다. 가입할 때 새 기업도 함께 만든다.",
    ],
    "organization": [
        "기업은 사업장과 회원이 속한 회사 단위다.",
        "다른 도메인이 기업을 만들거나 이름을 읽을 때 쓰는 공개 서비스만 둔다(자체 API 는 없다).",
    ],
    "project": [
        "고객 프로젝트는 컨설턴트가 고객 기업 한 곳의 대상 지역을 맡아 진행하는 일의 단위다.",
        "프로젝트 등록·목록·상세와 고객 기업 목록, 대상 지역의 관측 자료 올리기·지점 조회를 맡는다.",
        "다른 도메인에는 프로젝트의 기업 번호와 대상 지역만 알려 준다.",
    ],
    "protectedarea": [
        "보호지역은 법이나 협약으로 지정해 보호하는 지역(국립공원·습지보호지역 등)이다.",
        "보호지역·종류·습지 이름 자료를 담는 엔티티와 저장소만 두고, 거리 계산 같은 공간 조회는 사업장·지도 쪽에서 한다.",
    ],
    "reference": [
        "기준표는 진단이 쓰는 기준 자료(업종·발전원·압력 종류, 업종-압력·이슈-활동 대조표 등)다.",
        "관리자가 기준표 파일을 검증·적용하고 버전을 바꿔 활성화하게 한다.",
        "다른 도메인에는 업종 검색·압력 종류·지금 활성인 대조표 버전을 공개 서비스로 알려 준다.",
    ],
    "region": [
        "행정경계는 시도·시군구·읍면동 같은 행정 구역이다.",
        "지역 검색·하위 지역 목록과 지역별 요약·보호종 현황 조회를 맡고, 다른 도메인에는 위치가 어느 행정동에 속하는지 알려 준다.",
    ],
    "report": [
        "보고서는 기업이 고른 공시 기준에 맞춰 근거를 모아 정리한 결과물이다.",
        "근거항목마다 충족·설명 완료·미충족을 판정하고, 대응률 요약과 공시 기준 사이의 대응을 보여 준다.",
        "생성 시점의 자료를 고정해 보고서 파일(PDF 등)을 만들고 내려받게 한다.",
    ],
    "setting": [
        "설정은 서비스가 쓰는 기준 값(분석 반경, 무료 이용 범위, 역할별 보호종 표시 항목 등)이다.",
        "관리자 화면에서는 무료 이용 범위와 역할별 보호종 표시 항목을 바꾸고, 분석 반경 같은 값은 설정표에서 읽기만 한다.",
        "다른 도메인에는 설정값과 이슈 열람 가능 여부를 알려 준다.",
    ],
    "site": [
        "사업장은 기업이 운영하는 공장·발전소 같은 현장 한 곳이다.",
        "사업장 목록·상세·등록·수정·삭제를 맡고, 사업장 주변의 보호지역·보호종을 반경별로 모아 보여 준다.",
        "다른 도메인에는 소유권을 확인한 뒤 사업장의 업종·위치·입력 정보를 알려 준다.",
    ],
    "species": [
        "생물종은 멸종위기종처럼 보호가 필요한 종과 그 관측 기록이다.",
        "문서에서 찾은 보호종 후보를 컨설턴트가 검토·승인하게 하고, 지역별 보호종 현황을 보여 준다.",
        "다른 도메인에는 위치 주변의 반경별 보호종 수와 승인된 종 목록을 알려 준다.",
    ],
}


def domain_readme(domain):
    lines = [f"# {NAMES[domain]} (`{domain}`)", "", *DESCRIPTIONS[domain], "", "## 계층 연결 예시", ""]
    sections = wiring_sections(domain)
    if sections:
        lines += ["파랑은 Controller, 초록은 Service, 노랑은 model 포트, 보라는 인프라 어댑터다.",
                  "실선의 라벨은 코드에서 확인한 대표 동작, 점선은 포트 구현을 뜻한다. 복잡한 도메인은 대표 연결만 표시한다.", ""]
        for title, diagram in sections:
            lines += [f"### {title}", "", diagram, ""]
    else:
        lines += ["현재 표시할 계층 연결 예시가 없다.", ""]
    with (DOMAIN_ROOT / domain / "README.md").open("w", encoding="utf-8", newline="\n") as output:
        output.write("\n".join(lines))


PANELS = (
    ("회원", ("member",)),
    ("사업장·지역", ("site", "region")),
    ("설정", ("setting",)),
    ("생물종", ("species",)),
    ("기준표·근거", ("reference", "evidence")),
    ("진단·문의", ("assessment", "inquiry")),
    ("보고서", ("report",)),
)


def dependency_panels(imports):
    pairs = defaultdict(set)
    for source, target, layer in imports:
        pairs[(source, target)].add(layer)
    if set(pairs) != set(ROOT_ACTIONS):
        raise ValueError(f"도메인 간 실제 동작 라벨을 확인하세요. 추가: {set(pairs) - set(ROOT_ACTIONS)}, 제거: {set(ROOT_ACTIONS) - set(pairs)}")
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
            lines.append(f"  {source} -->|{ROOT_ACTIONS[source, target]}| {target}")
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
        "화살표는 출발 도메인이 도착 도메인의 Java 타입을 import한다는 뜻이다. 라벨은 코드에서 확인한 대표 동작이다.",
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
    lines += ["", "### 계층 규칙과 다른 직접 참조", "",
              "다른 도메인은 그 도메인의 `application` 공개 서비스로만 부른다.",
              "다만 **그 서비스가 돌려주는 타입을 이름으로 쓰는 것은 계약의 일부라 허용한다** —",
              "같은 파일이 그 도메인의 `application` 도 함께 쓰고 있으면 그 경우다.",
              "막는 것은 서비스를 건너뛰고 포트·저장소·엔티티를 직접 부르는 것이다.", ""]
    if direct_inner_imports:
        lines += ["| 파일 | 가져오는 계층 | 판정 |", "| --- | --- | --- |"]
        for (source, target, layer), paths in sorted(direct_inner_imports.items()):
            for path in sorted(paths):
                # 그 도메인의 application 도 같이 쓰면 공개 서비스의 반환 타입을 받는 것이다.
                contract = imports.get((source, target, "application"), 0) > 0
                verdict = "계약 타입 — 공개 서비스도 함께 쓴다" if contract else "⚠️ 고칠 것 — 서비스를 건너뛴다"
                lines.append(f"| `{path}` | `{target}.{layer}` | {verdict} |")
    else:
        lines.append("없음.")
    lines += ["", "## 도메인별 계층 연결 예시", "",
              "각 README는 해당 도메인의 계층 연결 예시만 다룬다.", "",
              "| 도메인 | 이름 | Java 파일 |", "| --- | --- | ---: |"]
    for domain in sorted(NAMES):
        total = sum(n for (name, _), n in counts.items() if name == domain)
        lines.append(f"| [`{domain}`](src/main/java/kr/terre/domain/{domain}/README.md) | {NAMES[domain]} | {total} |")
    lines += ["", "## 다시 생성하기", "", "```bash", "python scripts/gen_backend_docs.py", "```", "",
              "코드의 타입이나 import가 바뀌면 이 명령을 다시 실행한다.",
              "**이 문서와 도메인별 README는 손으로 고치지 않는다.** 고쳐도 다음 실행 때 사라진다.",
              "내용을 바꾸려면 생성기(`scripts/gen_backend_docs.py`)를 고친다.", ""]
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
    if set(DESCRIPTIONS) != set(NAMES):
        raise ValueError(f"DESCRIPTIONS 에 도메인 설명을 맞춰 넣으세요: {sorted(set(DESCRIPTIONS) ^ set(NAMES))}")
    counts, imports, direct_inner_imports = scan()
    if not root_only:
        for domain in sorted(NAMES):
            domain_readme(domain)
    backend_readme(counts, imports, direct_inner_imports)
    readmes = [REPO / "backend/README.md"]
    if not root_only:
        readmes += [DOMAIN_ROOT / d / "README.md" for d in sorted(NAMES)]
    diagram_count = sum(embed_diagrams(path) for path in readmes)
    target = "backend/README.md" if root_only else f"backend/README.md와 도메인 README {len(NAMES)}개"
    print(f"{target}, SVG 그림 {diagram_count}개 생성 완료")


if __name__ == "__main__":
    main()
