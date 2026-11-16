package kr.terre.renewal.docai;

import kr.terre.domain.evidence.model.CompanyReviewRules;
import kr.terre.domain.disclosure.application.OrgFrameworkSelection;
import kr.terre.domain.disclosure.application.OrgFrameworkSelectionService;
import kr.terre.domain.disclosure.application.IndicatorInputService;
import kr.terre.domain.evidence.model.CorpEvidence;
import kr.terre.domain.report.application.ReportItemQueryService;
import kr.terre.domain.report.application.ReportItemQueryService.AnalysisTarget;
import kr.terre.renewal.RenewalProperties;
import kr.terre.renewal.common.ApiException;
import kr.terre.renewal.docai.DocAnalysisRepository.Run;
import kr.terre.renewal.material.MaterialAccess;
import kr.terre.renewal.material.MaterialKinds;
import kr.terre.renewal.material.MaterialEvidencePolicy;
import kr.terre.renewal.material.MaterialRepository;
import kr.terre.renewal.material.MaterialService;
import kr.terre.renewal.material.MaterialRepository.StoredFile;
import kr.terre.renewal.material.UploadRules;
import kr.terre.renewal.report.CoverageService;
import kr.terre.renewal.report.EvidenceInputService;
import kr.terre.renewal.report.dto.IndicatorRow;
import kr.terre.renewal.security.Actor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * AI 문서 분석의 사용자 쪽 일: 분석 맡기기 · 진행과 결과 보기 · 다시 · 후보 빼기 · 쪽 그림.
 * - 대상: 사업장 자료의 일반 문서(DOCUMENT)와 사후환경영향조사 원본 PDF(사용자가 직접 요청할 때만).
 *   IBAT · WWF BRF 파일은 유료 자료 약관이 확인되지 않아 외부 AI 로 보내지 않는다.
 * - 컨설턴트는 자신이 담당하는 프로젝트에 고객사가 공유한 문서의 현재 판만 분석하고 본다.
 * - 분석은 후보를 만든다. 담당자가 원문을 확인하고 승인해야 공시 근거가 된다.
 */
@Service("renewalDocAnalysisService")
public class DocAnalysisService {

    /** 분석 방식이 바뀌면 올린다(새 실행으로 구분). 모델 이름은 설정에서 붙인다 */
    static final String ANALYZER = "terre-docai-v3";
    static final int MAX_INDICATORS = 100;

    private final DocAnalysisRepository repo;
    private final MaterialRepository materials;
    private final CoverageService coverage;
    private final DocScreeningClient screening;
    private final RenewalProperties props;
    private final ObjectMapper json;
    private final OrgFrameworkSelectionService selections;
    private final ReportItemQueryService reports;
    private final IndicatorInputService indicators;
    private final MaterialService materialService;
    private final EvidenceInputService evidenceInput;

    public DocAnalysisService(DocAnalysisRepository repo, MaterialRepository materials, CoverageService coverage,
                              DocScreeningClient screening, RenewalProperties props, ObjectMapper json,
                              OrgFrameworkSelectionService selections, ReportItemQueryService reports,
                              IndicatorInputService indicators, MaterialService materialService, EvidenceInputService evidenceInput) {
        this.repo = repo;
        this.materials = materials;
        this.coverage = coverage;
        this.screening = screening;
        this.props = props;
        this.json = json;
        this.selections = selections;
        this.reports = reports;
        this.indicators = indicators;
        this.materialService = materialService;
        this.evidenceInput = evidenceInput;
    }

    public record RequestBody(String framework, List<Long> indicatorIds, Long fileId) {
    }

    String version() {
        String model = props.llmModel() == null || props.llmModel().isBlank() ? "unset" : props.llmModel().trim();
        return "gms:" + model + ":" + ANALYZER;
    }

    private void enabled() {
        if (!props.docAnalysisEnabled()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "DOC_ANALYSIS_OFF", "AI 문서 분석이 꺼져 있습니다");
        }
    }

    /** 분석 맡기기. 같은 파일 · 같은 항목 정의 · 같은 분석 버전이면 기존 실행을 돌려준다 */
    @Transactional
    public DocAnalysisViews.Detail request(Actor actor, long materialId, RequestBody req) {
        var head = actor.isConsultant()
                ? materials.lockConsultantDocument(actor.userId(), materialId, null).orElseThrow(DocAnalysisService::missingDocument)
                : requestable(actor, materialId);
        Long projectId = actor.isConsultant() ? materials.consultantProject(head.currentRevisionId()) : null;
        if (actor.isConsultant() && projectId == null) throw missingDocument();
        enabled();
        if (MaterialKinds.IBAT.equals(head.kind()) || MaterialKinds.WWF_BRF.equals(head.kind())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MATERIAL_ANALYSIS_NOT_ALLOWED",
                    "IBAT · WWF BRF 는 유료 자료라 AI 분석으로 보내지 않습니다");
        }
        if (head.currentRevisionId() == null) throw new ApiException(HttpStatus.NOT_FOUND, "문서 파일이 없습니다");
        List<StoredFile> files = materials.storedFiles(head.currentRevisionId()).stream()
                .filter(f -> MaterialKinds.ORIGINAL.equals(f.role()) && (f.fileName().toLowerCase().endsWith(".pdf")
                        || (MaterialKinds.DOCUMENT.equals(head.kind()) && UploadRules.isOcrImage(f.mime()))))
                .filter(f -> !actor.isConsultant() || "application/pdf".equals(f.mime())
                        || (MaterialKinds.DOCUMENT.equals(head.kind()) && UploadRules.isOcrImage(f.mime())))
                .toList();
        StoredFile file = req.fileId() == null ? files.stream().findFirst().orElse(null)
                : files.stream().filter(f -> f.id() == req.fileId()).findFirst().orElse(null);
        if (file == null) throw new ApiException(HttpStatus.BAD_REQUEST, "UNSUPPORTED", "분석할 수 있는 원본이 없습니다");
        String framework = req.framework() == null ? "" : req.framework().trim();
        // 예전 클라이언트의 글자 읽기 요청은 유지한다. 새 화면은 이미지도 공시 기준을 골라 분석한다.
        if (UploadRules.isOcrImage(file.mime()) && framework.isEmpty() && !actor.isConsultant()) {
            if (req.indicatorIds() != null && !req.indicatorIds().isEmpty())
                throw new ApiException(HttpStatus.BAD_REQUEST, "공시 기준을 골라 주세요");
            var current = lockImageMaterial(head.id());
            if (!Objects.equals(head.currentRevisionId(), current.currentRevisionId())) {
                throw new ApiException(HttpStatus.CONFLICT, "문서가 새 판으로 바뀌었습니다. 지금 판에서 다시 요청해 주세요");
            }
            long id = repo.requestImageOcr(head.orgId(), head.siteId(), head.id(), file.id(), file.sha256(), actor.userId());
            return detail(actor, id);
        }
        if (framework.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "공시 기준을 골라 주세요");

        List<AnalysisTarget> targets = analysisTargets(actor, head, framework, req.indicatorIds());
        if (targets.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "NO_TARGET", "찾을 미충족 항목이 없습니다");
        if (targets.size() > MAX_INDICATORS) targets = targets.subList(0, MAX_INDICATORS);

        Map<Long, String[]> texts = repo.indicatorTexts(targets.stream().map(AnalysisTarget::id).toList());
        List<Map<String, Object>> defs = targets.stream().sorted(Comparator.comparingLong(AnalysisTarget::id)).map(r -> {
            String[] t = texts.getOrDefault(r.id(), new String[]{framework, null, null});
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("id", r.id());
            d.put("framework", t[0] == null ? framework : t[0]);
            d.put("code", r.code());
            d.put("name", r.name());
            // 팀 엔진과 같이 요구자료 + 요약(수량 차원 · 매체 판정이 이 글을 읽는다)
            d.put("requirements", requirements(t));
            d.put("disclosure", r.disclosureName());
            d.put("inputType", r.inputType());
            d.put("siteScoped", r.siteScoped());
            return d;
        }).toList();
        String defsJson = json.writeValueAsString(defs);
        String hash = sha256(framework + "\n" + defsJson
                + (projectId == null ? "" : "\nconsultant:" + actor.userId() + ":" + projectId));
        String analyzerVersion = version() + (UploadRules.isOcrImage(file.mime()) ? ":image-evidence-v2" : "");
        long id = repo.sameRun(file.id(), hash, analyzerVersion).orElseGet(() -> repo.insertRun(head.orgId(), head.siteId(), head.id(),
                file.id(), file.sha256(), framework, defsJson, hash, analyzerVersion, actor.userId(), projectId));
        if (actor.isConsultant()) {
            repo.resumeRevoked(id);
            repo.resumeAccessRevokedOcr(id);
        }
        return detail(actor, id);
    }

    private MaterialRepository.MaterialHead requestable(Actor actor, long materialId) {
        if (!actor.isConsultant()) MaterialAccess.requireCorp(actor);
        return material(actor, materialId, false);
    }

    private MaterialRepository.MaterialHead material(Actor actor, long materialId, boolean allowArchived) {
        var head = actor.isConsultant() ? materials.consultantDocument(actor.userId(), materialId)
                : materials.head(materialId).filter(h -> (allowArchived || !h.archived()) && MaterialAccess.canRead(actor, h.orgId(), h.kind()));
        return head.orElseThrow(DocAnalysisService::missingDocument);
    }

    private static ApiException missingDocument() {
        return new ApiException(HttpStatus.NOT_FOUND, "문서를 찾을 수 없습니다");
    }

    public List<OrgFrameworkSelection> frameworks(Actor actor, long materialId) {
        var head = requestable(actor, materialId);
        return selections.frameworks(actor.toNative(), head.orgId());
    }

    private List<AnalysisTarget> analysisTargets(Actor actor, MaterialRepository.MaterialHead head, String framework, List<Long> requested) {
        Set<Long> want = requested == null ? Set.of() : Set.copyOf(requested);
        if (actor.isConsultant()) {
            if (selections.frameworks(actor.toNative(), head.orgId()).stream().noneMatch(f -> f.code().equals(framework))) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "이 기업에서 선택한 공시 기준을 골라 주세요");
            }
            var available = reports.openInputTargets(actor.toNative(), head.orgId(), framework, head.siteId());
            if (want.isEmpty()) return available;
            var selected = available.stream().filter(r -> want.contains(r.id())).toList();
            if (selected.size() != want.size()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "고른 항목 중 분석할 수 없는 항목이 있습니다");
            }
            return selected;
        }
        var rows = coverage.indicators(actor, head.orgId(), framework, head.siteId());
        var selected = want.isEmpty() ? unmet(rows)
                : rows.stream().filter(r -> want.contains(r.indicatorId()) && "corp".equals(r.rule())).toList();
        if (!want.isEmpty() && selected.size() != want.size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "고른 항목 중 기업 입력 항목이 아닌 것이 있습니다");
        }
        var allowed = forKind(selected, head.kind(), framework);
        if (!want.isEmpty() && allowed.size() != selected.size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MATERIAL_EVIDENCE_NOT_ALLOWED",
                    "사후환경영향조사는 등록 사업장의 사업장별 항목에만, 배출량이 아닌 항목에만 근거로 저장할 수 있습니다");
        }
        return allowed.stream().map(r -> new AnalysisTarget(r.indicatorId(), r.code(), r.name(), r.disclosureName(), r.inputType(), r.siteScoped())).toList();
    }

    /** 기본 대상: 이 사업장 기준 미충족 · 기업 입력 항목 */
    static List<IndicatorRow> unmet(List<IndicatorRow> rows) {
        return rows.stream().filter(r -> "corp".equals(r.rule()) && "OPEN".equals(r.status())).toList();
    }

    /**
     * 사후환경영향조사에서 찾은 후보를 근거로 저장할 수 없는 이유. 없으면 null.
     * 저장 규칙(MaterialAccessService.checkEvidenceLink, docs/site-material-surveys.md)과 같은 기준이다:
     * 등록 사업장과 일치하는 사업장별 항목이어야 하고, 주변 환경 조사값을 배출량 항목 근거로 쓰지 않는다.
     */
    static String postEiaSaveBlock(String framework, String code, String name, String requirements, boolean siteScoped) {
        if (!siteScoped) return "사후환경영향조사는 등록한 사업장의 사업장별 항목에만 근거로 저장할 수 있습니다";
        if (MaterialEvidencePolicy.EMISSION_CODES.contains(code) || CompanyReviewRules.requiresEmissionQuantity(framework, code, name, requirements))
            return "주변 환경 조사값은 오염물질 배출량 항목의 근거로 저장하지 않습니다";
        return null;
    }

    /** 이 자료로 찾을 항목. 사후환경영향조사는 근거로 저장할 수 있는 항목만 남겨, 고를 수 있는데 저장은 막히는 일이 없게 한다 */
    List<IndicatorRow> forKind(List<IndicatorRow> rows, String kind, String framework) {
        if (!MaterialKinds.POST_EIA.equals(kind)) return rows;
        Map<Long, String[]> texts = repo.indicatorTexts(rows.stream().map(IndicatorRow::indicatorId).toList());
        return rows.stream().filter(r -> {
            String[] t = texts.getOrDefault(r.indicatorId(), new String[]{framework, null, null});
            return postEiaSaveBlock(t[0] == null ? framework : t[0], r.code(), r.name(), requirements(t), r.siteScoped()) == null;
        }).toList();
    }

    private static String requirements(String[] t) {
        return (t[1] == null ? "" : t[1]) + '\n' + (t[2] == null ? "" : t[2]);
    }

    public record Target(long id, String code, String name, String inputType) {
    }

    /** 요청 전 안내: 이 문서로 찾을 항목(미충족 기업 입력 항목) */
    public List<Target> targets(Actor actor, long materialId, String framework) {
        var head = requestable(actor, materialId);
        if (framework == null || framework.isBlank()) throw new ApiException(HttpStatus.BAD_REQUEST, "공시 기준을 골라 주세요");
        return analysisTargets(actor, head, framework.trim(), null).stream()
                .map(r -> new Target(r.id(), r.code(), r.name(), r.inputType())).toList();
    }

    public DocAnalysisViews.Detail detail(Actor actor, long id) {
        Run run = readable(actor, id);
        JsonNode imageBlocks = null;
        if ("OCR".equals(run.framework())) {
            imageBlocks = "SUCCEEDED".equals(run.status())
                    ? repo.ocrBlocks(id, 1).map(json::readTree).orElseGet(json::createArrayNode)
                    : json.createArrayNode();
        }
        DocAnalysisViews.Detail detail = DocAnalysisViews.detail(run, repo.pages(id), repo.units(id), repo.candidates(id),
                repo.pendingOcr(id), imageBlocks, json);
        detail = DocAnalysisDisplayRegions.project(detail, page -> repo.ocrBlocks(id, page), screening::ocrDisplayRegions, json);
        // 예전에 맡긴 사후조사 분석에는 지금 저장할 수 없는 항목(기업 공통 · 배출량)이 남아 있을 수 있다.
        // 결과는 바꾸지 않고, 화면이 근거 채우기를 막고 이유를 보이도록 항목에 표시만 붙인다
        if (MaterialKinds.POST_EIA.equals(run.materialKind())) markSaveBlocks(detail.indicators(), run.framework());
        if (actor.isConsultant()) readable(actor, id);
        return detail;
    }

    static void markSaveBlocks(JsonNode indicators, String framework) {
        if (indicators == null || !indicators.isArray()) return;
        for (JsonNode def : indicators) {
            if (!(def instanceof tools.jackson.databind.node.ObjectNode o)) continue;
            String fw = o.hasNonNull("framework") ? o.get("framework").asString() : framework;
            String block = postEiaSaveBlock(fw, str(o, "code"), str(o, "name"), str(o, "requirements"),
                    o.hasNonNull("siteScoped") && o.get("siteScoped").asBoolean());
            if (block != null) o.put("saveBlocked", block);
        }
    }

    private static String str(JsonNode o, String field) {
        return o.hasNonNull(field) ? o.get(field).asString() : "";
    }

    public List<DocAnalysisViews.Brief> active(Actor actor) {
        if (!actor.isCorp() || actor.orgId() == null) return List.of();
        return briefs(repo.active(actor.orgId()));
    }

    /** 완료 알림을 정리해도 문서별 분석 이력과 근거는 유지한다. 기업 범위는 로그인한 계정에서만 얻는다. */
    public int clearNotifications(Actor actor) {
        MaterialAccess.requireCorp(actor);
        if (actor.orgId() == null) throw missingDocument();
        return repo.clearFinishedNotifications(actor.orgId());
    }

    public List<DocAnalysisViews.Brief> ofMaterial(Actor actor, long materialId) {
        var head = material(actor, materialId, true);
        var runs = repo.ofMaterial(head.id());
        if (actor.isConsultant()) {
            Long projectId = materials.consultantProject(head.currentRevisionId());
            runs = runs.stream().filter(r -> ownConsultantRun(actor, r) && r.revisionId() == head.currentRevisionId()
                    && Objects.equals(r.consultantProjectId(), projectId)).toList();
        }
        return briefs(runs);
    }

    /** 실행 목록 → 요약(개수는 한 번에 센다) */
    private List<DocAnalysisViews.Brief> briefs(List<Run> runs) {
        Map<Long, DocAnalysisRepository.Counts> counts = repo.counts(runs.stream().map(Run::id).toList());
        DocAnalysisRepository.Counts none = new DocAnalysisRepository.Counts(0, 0, 0, 0, 0, 0);
        return runs.stream().map(r -> DocAnalysisViews.brief(r, counts.getOrDefault(r.id(), none))).toList();
    }

    @Transactional
    public DocAnalysisViews.Detail retry(Actor actor, long id) {
        enabled();
        Run run = writable(actor, id);
        if (Set.of("QUEUED", "RUNNING").contains(run.status())) return detail(actor, id);
        if (!Set.of("PARTIAL", "FAILED").contains(run.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "다시 분석할 실패한 부분이 없습니다");
        }
        if ("OCR".equals(run.framework())) {
            lockImageMaterial(run.materialId());
            repo.retryImageOcr(id);
        } else {
            repo.retry(id);
            if (UploadRules.isOcrImage(repo.sourceMime(id))) repo.retryFailedImageOcr(id);
        }
        return detail(actor, id);
    }

    @Transactional
    public void dismiss(Actor actor, long id, int ordinal, boolean dismissed) {
        writable(actor, id);
        if (repo.dismiss(id, ordinal, dismissed ? actor.userId() : null) == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "후보를 찾을 수 없습니다");
        }
    }

    @Transactional
    public void approve(Actor actor, long id, int ordinal) {
        if (!actor.isConsultant()) throw new ApiException(HttpStatus.FORBIDDEN, "담당 컨설턴트만 이 경로에서 승인할 수 있습니다");
        Run requested = readable(actor, id);
        var file = materialService.consultantEvidenceFile(actor, requested.fileId(), requested.consultantProjectId(),
                requested.revisionId(), requested.fileSha256());
        Run run = repo.lockRun(id).orElseThrow(DocAnalysisService::missingDocument);
        var candidate = repo.lockCandidate(id, ordinal)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "후보를 찾을 수 없습니다"));
        if (candidate.approvedAt() != null) return;
        if (!Set.of("SUCCEEDED", "PARTIAL").contains(run.status()) || candidate.dismissedAt() != null
                || candidate.page() < 1 || run.pageCount() == null || candidate.page() > run.pageCount()
                || repo.pages(id).stream().noneMatch(p -> p.page() == candidate.page() && "DONE".equals(p.aiState()))
                || !Set.of("TEXT_MATCHED", "OCR_MATCHED").contains(candidate.checkState())
                || !"DOCUMENTED".equals(candidate.statementKind()) || candidate.quote().isBlank()
                || candidate.quote().length() > 5000) {
            throw approvalBlocked("원문 대조가 끝난 실적 후보만 승인할 수 있습니다");
        }
        // 현재 의미를 잠근 뒤 대조한다. 정의 갱신이 먼저 끝났으면 거절하고, 승인이 먼저면 저장이 끝난 뒤 갱신된다.
        var definition = indicators.lockActiveApprovalDefinition(candidate.indicatorId())
                .filter(d -> d.siteScoped() && "corp".equals(d.evidenceRule()) && run.framework().equals(d.frameworkCode()))
                .orElseThrow(() -> approvalBlocked("이 후보의 공시 항목은 승인할 수 없습니다"));
        boolean matchesRun = json.readTree(run.indicatorDefs()).valueStream().anyMatch(d -> matchesDefinition(d, definition));
        if (!matchesRun) throw approvalBlocked("분석한 뒤 공시 항목의 정의가 바뀌었습니다. 문서를 다시 분석해 주세요");
        if (selections.frameworks(actor.toNative(), file.orgId()).stream().noneMatch(f -> f.code().equals(run.framework()))) {
            throw approvalBlocked("현재 기업 공시 기준이나 항목과 일치하지 않습니다");
        }
        CorpEvidence evidence = approvalEvidence(candidate, definition.inputType(), file.uploadId());
        evidenceInput.insertApprovedCandidate(actor, definition.id(), evidence, file, candidate.page());
        repo.markApproved(id, ordinal, actor.userId());
    }

    private static boolean matchesDefinition(JsonNode frozen, IndicatorInputService.ApprovalDefinition current) {
        return frozen.path("id").asLong() == current.id()
                && Objects.equals(text(frozen.get("framework")), current.frameworkCode())
                && Objects.equals(text(frozen.get("code")), current.code())
                && Objects.equals(text(frozen.get("name")), current.name())
                && Objects.equals(text(frozen.get("requirements")), current.requirements())
                && Objects.equals(text(frozen.get("disclosure")), current.disclosureName())
                && Objects.equals(text(frozen.get("inputType")), current.inputType())
                && frozen.hasNonNull("siteScoped") && frozen.get("siteScoped").asBoolean() == current.siteScoped();
    }

    private CorpEvidence approvalEvidence(DocAnalysisRepository.Candidate candidate, String type, long uploadId) {
        if (!"number".equals(type)) {
            return CorpEvidence.of(type, candidate.quote(), null, null, uploadId, false, null);
        }
        var measurements = json.readTree(candidate.measurements());
        JsonNode m = measurements.path(0);
        String value = m.path("value").asString("").trim();
        String unit = text(m.get("unit"));
        if (measurements.size() != 1 || !json.readTree(candidate.ranges()).isEmpty()
                || !"ACTUAL".equals(m.path("kind").asString()) || (unit != null && unit.length() > 30)
                || !value.matches("[-+]?(?:\\d+|\\d{1,3}(?:,\\d{3})+)(?:\\.\\d{1,4})?")
                || !value.replace(",", "").matches("[-+]?\\d{1,14}(?:\\.\\d{1,4})?")) {
            throw approvalBlocked("숫자 항목은 원문에서 확인된 단일 실측값만 승인할 수 있습니다");
        }
        return CorpEvidence.of(type, null, new BigDecimal(value.replace(",", "")), unit, uploadId, false, null);
    }

    private static ApiException approvalBlocked(String message) {
        return new ApiException(HttpStatus.CONFLICT, "CANDIDATE_APPROVAL_BLOCKED", message);
    }

    /** 문서 고르기 목록(보고서 항목의 '문서에서 근거 찾기' · 사업장 문서) */
    public record SourceView(long materialId, long siteId, String siteName, String kind, Integer reportYear, long fileId,
                             String fileName, long sizeBytes, String createdAt, Long lastAnalysisId, String lastStatus, String title, String mime) {
    }

    public List<SourceView> sources(Actor actor, Long siteId) {
        return sources(actor, siteId, false);
    }

    public List<SourceView> sources(Actor actor, Long siteId, boolean includeImages) {
        List<DocAnalysisRepository.Source> sources;
        if (actor.isConsultant()) {
            if (siteId == null) return List.of();
            var allowed = materials.consultantDocumentsAtSite(actor.userId(), siteId);
            if (allowed.isEmpty()) return List.of();
            var revisions = allowed.stream().collect(Collectors.toMap(MaterialRepository.MaterialHead::id, MaterialRepository.MaterialHead::currentRevisionId));
            sources = repo.sources(allowed.get(0).orgId(), siteId, actor.userId(), includeImages).stream()
                    .filter(s -> Objects.equals(revisions.get(s.materialId()), s.revisionId())).toList();
        } else {
            if (!actor.isCorp() || actor.orgId() == null) return List.of();
            sources = repo.sources(actor.orgId(), siteId, includeImages);
        }
        return sources.stream().map(s -> new SourceView(s.materialId(), s.siteId(), s.siteName(), s.kind(),
                s.reportYear(), s.fileId(), s.fileName(), s.sizeBytes(), s.createdAt(), s.lastAnalysisId(), s.lastStatus(),
                s.title() == null || s.title().isBlank() ? s.fileName() : s.title(), s.mime())).toList();
    }

    /** 요청 전 안내용 쪽 정보(쪽 수 · 스캔 쪽 수). 같은 파일은 다시 읽지 않는다 */
    public record PagesInfo(int pageCount, int textPages, int scanPages, String errorCode) {
    }

    private final java.util.Map<String, PagesInfo> pagesCache = java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, PagesInfo> e) {
            return size() > 200;
        }
    });

    /** 요청 전 안내용 쪽 정보. 파일이 여러 개인 자료(사후조사 여러 권)는 고른 파일 기준이다 */
    public PagesInfo pagesInfo(Actor actor, long materialId, Long fileId) {
        var head = requestable(actor, materialId);
        Long consultantId = actor.isConsultant() ? actor.userId() : null;
        DocAnalysisRepository.Source s = repo.sources(head.orgId(), head.siteId(), consultantId, true).stream()
                .filter(x -> x.materialId() == materialId && Objects.equals(head.currentRevisionId(), x.revisionId())
                        && (fileId == null || x.fileId() == fileId)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "문서를 찾을 수 없습니다"));
        PagesInfo cached = pagesCache.get(s.sha256());
        if (cached != null) return cached;
        PagesInfo info;
        try {
            JsonNode r = UploadRules.isOcrImage(s.mime())
                    ? screening.inspect(screening.relative(s.storagePath()), s.sha256(), s.mime())
                    : screening.inspect(screening.relative(s.storagePath()), s.sha256());
            int scan = 0, text = 0;
            for (JsonNode p : r.path("pages")) {
                if ("SCAN".equals(p.path("kind").asString())) scan++; else text++;
            }
            info = new PagesInfo(r.path("pageCount").asInt(), text, scan, null);
        } catch (DocScreeningClient.ScreeningFailure f) {
            info = new PagesInfo(0, 0, 0, f.code);
        }
        if (info.errorCode() == null || DocAnalysisWorker.FILE_ERRORS.contains(info.errorCode())) pagesCache.put(s.sha256(), info);
        return info;
    }

    public void seen(Actor actor, long id) {
        readable(actor, id);
        if (actor.isConsultant()) return; // 기업의 완료 알림을 대신 읽음 처리하지 않는다.
        repo.seen(id);
    }

    /** 분석 당시 원본과 지문이 같은 쪽 그림. 원본이 바뀌었으면 분석 서비스가 거절한다 */
    public byte[] page(Actor actor, long id, int page) {
        Run run = readable(actor, id);
        if (run.pageCount() != null && (page < 1 || page > run.pageCount())) throw new ApiException(HttpStatus.NOT_FOUND, "없는 쪽입니다");
        try {
            String rel = screening.relative(run.storagePath());
            byte[] image;
            String mime = materials.storedFile(run.fileId()).map(StoredFile::mime)
                    .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "원본 파일이 없습니다"));
            if (UploadRules.isOcrImage(mime)) {
                image = screening.render(rel, run.fileSha256(), page, 1600, mime);
            } else {
                image = screening.render(rel, run.fileSha256(), page, 1600);
            }
            if (actor.isConsultant() && !repo.stillAuthorized(run)) throw missingDocument();
            return image;
        } catch (DocScreeningClient.ScreeningFailure f) {
            if ("SOURCE_CHANGED".equals(f.code)) throw new ApiException(HttpStatus.NOT_FOUND, "SOURCE_CHANGED", "분석한 뒤 원본이 바뀌었거나 없어졌습니다");
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "쪽 그림을 만들지 못했습니다");
        }
    }

    private Run readable(Actor actor, long id) {
        Run run = repo.run(id).filter(r -> actor.isConsultant()
                ? ownConsultantRun(actor, r) && repo.stillAuthorized(r)
                : MaterialAccess.canRead(actor, r.orgId(), r.materialKind()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "분석을 찾을 수 없습니다"));
        if (run.archived()) throw new ApiException(HttpStatus.NOT_FOUND, "MATERIAL_HIDDEN", "숨긴 문서의 분석이라 볼 수 없습니다");
        return run;
    }

    private static boolean ownConsultantRun(Actor actor, Run run) {
        return run.consultantRequested() && run.consultantProjectId() != null && Objects.equals(run.requestedBy(), actor.userId());
    }

    private MaterialRepository.MaterialHead lockImageMaterial(long materialId) {
        return materials.lockHead(materialId).filter(h -> !h.archived())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "문서를 찾을 수 없습니다"));
    }

    private Run writable(Actor actor, long id) {
        MaterialAccess.rejectConsultant(actor);
        MaterialAccess.requireCorp(actor);
        return readable(actor, id);
    }

    static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 단위 결과의 후보 중 이미 저장한 것(같은 항목 · 쪽 · 인용)은 뺀다. 다시 분석해도 같은 후보가 두 번 생기지 않게 */
    static List<JsonNode> fresh(List<DocAnalysisRepository.Candidate> existing, JsonNode candidates) {
        Set<String> seen = existing.stream().map(c -> c.indicatorId() + "|" + c.page() + "|" + c.quote()).collect(Collectors.toSet());
        List<JsonNode> out = new ArrayList<>();
        for (JsonNode c : candidates) {
            String key = c.path("indicatorId").asLong() + "|" + c.path("page").asInt() + "|" + c.path("quote").asString();
            if (seen.add(key)) out.add(c);
        }
        return out;
    }

    static String text(JsonNode n) {
        return n == null || n.isNull() || n.isMissingNode() ? null : Objects.toString(n.asString(), null);
    }
}
