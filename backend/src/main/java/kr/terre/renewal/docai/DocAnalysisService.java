package kr.terre.renewal.docai;

import kr.terre.renewal.RenewalProperties;
import kr.terre.renewal.common.ApiException;
import kr.terre.renewal.docai.DocAnalysisRepository.Run;
import kr.terre.renewal.material.MaterialAccess;
import kr.terre.renewal.material.MaterialKinds;
import kr.terre.renewal.material.MaterialEvidencePolicy;
import kr.terre.renewal.material.MaterialRepository;
import kr.terre.renewal.material.MaterialRepository.StoredFile;
import kr.terre.renewal.report.CoverageService;
import kr.terre.renewal.report.dto.IndicatorRow;
import kr.terre.renewal.security.Actor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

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
 * - 기업 담당자는 자기 기업 문서만 맡기고 본다. 관리자는 보기만 한다. 컨설턴트는 사업장 자료 정책대로 막는다.
 * - 분석은 후보만 만든다. 근거 저장 · 대응률 · 진단은 바꾸지 않는다.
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

    public DocAnalysisService(DocAnalysisRepository repo, MaterialRepository materials, CoverageService coverage,
                              DocScreeningClient screening, RenewalProperties props, ObjectMapper json) {
        this.repo = repo;
        this.materials = materials;
        this.coverage = coverage;
        this.screening = screening;
        this.props = props;
        this.json = json;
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
        enabled();
        MaterialAccess.rejectConsultant(actor);
        MaterialAccess.requireCorp(actor);
        MaterialRepository.MaterialHead head = materials.head(materialId)
                .filter(h -> !h.archived() && MaterialAccess.canRead(actor, h.orgId(), h.kind()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "문서를 찾을 수 없습니다"));
        if (MaterialKinds.IBAT.equals(head.kind()) || MaterialKinds.WWF_BRF.equals(head.kind())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "MATERIAL_ANALYSIS_NOT_ALLOWED",
                    "IBAT · WWF BRF 는 유료 자료라 AI 분석으로 보내지 않습니다");
        }
        if (head.currentRevisionId() == null) throw new ApiException(HttpStatus.NOT_FOUND, "문서 파일이 없습니다");
        List<StoredFile> files = materials.storedFiles(head.currentRevisionId()).stream()
                .filter(f -> MaterialKinds.ORIGINAL.equals(f.role()) && f.fileName().toLowerCase().endsWith(".pdf")).toList();
        StoredFile file = req.fileId() == null ? files.stream().findFirst().orElse(null)
                : files.stream().filter(f -> f.id() == req.fileId()).findFirst().orElse(null);
        if (file == null) throw new ApiException(HttpStatus.BAD_REQUEST, "UNSUPPORTED", "PDF 원본만 분석할 수 있습니다");
        String framework = req.framework() == null ? "" : req.framework().trim();
        if (framework.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "공시 기준을 골라 주세요");

        List<IndicatorRow> rows = coverage.indicators(head.orgId(), framework, head.siteId());
        List<IndicatorRow> targets;
        if (req.indicatorIds() == null || req.indicatorIds().isEmpty()) {
            targets = forKind(unmet(rows), head.kind());
        } else {
            Set<Long> want = Set.copyOf(req.indicatorIds());
            targets = rows.stream().filter(r -> want.contains(r.indicatorId()) && "corp".equals(r.rule())).toList();
            if (targets.size() != want.size()) throw new ApiException(HttpStatus.BAD_REQUEST, "고른 항목 중 기업 입력 항목이 아닌 것이 있습니다");
            if (forKind(targets, head.kind()).size() != targets.size()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "MATERIAL_EVIDENCE_NOT_ALLOWED", "사후환경영향조사는 배출량 항목 근거로 쓰지 않습니다");
            }
        }
        if (targets.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "NO_TARGET", "찾을 미충족 항목이 없습니다");
        if (targets.size() > MAX_INDICATORS) targets = targets.subList(0, MAX_INDICATORS);

        Map<Long, String[]> texts = repo.indicatorTexts(targets.stream().map(IndicatorRow::indicatorId).toList());
        List<Map<String, Object>> defs = targets.stream().sorted(Comparator.comparingLong(IndicatorRow::indicatorId)).map(r -> {
            String[] t = texts.getOrDefault(r.indicatorId(), new String[]{framework, null, null});
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("id", r.indicatorId());
            d.put("framework", t[0] == null ? framework : t[0]);
            d.put("code", r.code());
            d.put("name", r.name());
            // 팀 엔진과 같이 요구자료 + 요약(수량 차원 · 매체 판정이 이 글을 읽는다)
            d.put("requirements", (t[1] == null ? "" : t[1]) + '\n' + (t[2] == null ? "" : t[2]));
            d.put("disclosure", r.disclosureName());
            d.put("inputType", r.inputType());
            d.put("siteScoped", r.siteScoped());
            return d;
        }).toList();
        String defsJson = json.writeValueAsString(defs);
        String hash = sha256(framework + "\n" + defsJson);
        long id = repo.sameRun(file.id(), hash, version()).orElseGet(() -> repo.insertRun(head.orgId(), head.siteId(), head.id(),
                file.id(), file.sha256(), framework, defsJson, hash, version(), actor.userId()));
        return detail(actor, id);
    }

    /** 기본 대상: 이 사업장 기준 미충족 · 기업 입력 항목 */
    static List<IndicatorRow> unmet(List<IndicatorRow> rows) {
        return rows.stream().filter(r -> "corp".equals(r.rule()) && "OPEN".equals(r.status())).toList();
    }

    /** 사후환경영향조사는 주변 농도라 배출량 항목을 찾지 않는다(저장도 막는다: EvidenceInputService) */
    static List<IndicatorRow> forKind(List<IndicatorRow> rows, String kind) {
        if (!MaterialKinds.POST_EIA.equals(kind)) return rows;
        return rows.stream().filter(r -> !MaterialEvidencePolicy.EMISSION_CODES.contains(r.code())).toList();
    }

    public record Target(long id, String code, String name, String inputType) {
    }

    /** 요청 전 안내: 이 문서로 찾을 항목(미충족 기업 입력 항목) */
    public List<Target> targets(Actor actor, long materialId, String framework) {
        MaterialAccess.rejectConsultant(actor);
        MaterialAccess.requireCorp(actor);
        MaterialRepository.MaterialHead head = materials.head(materialId)
                .filter(h -> !h.archived() && MaterialAccess.canRead(actor, h.orgId(), h.kind()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "문서를 찾을 수 없습니다"));
        if (framework == null || framework.isBlank()) throw new ApiException(HttpStatus.BAD_REQUEST, "공시 기준을 골라 주세요");
        return forKind(unmet(coverage.indicators(head.orgId(), framework.trim(), head.siteId())), head.kind()).stream()
                .map(r -> new Target(r.indicatorId(), r.code(), r.name(), r.inputType())).toList();
    }

    public DocAnalysisViews.Detail detail(Actor actor, long id) {
        Run run = readable(actor, id);
        return DocAnalysisViews.detail(run, repo.pages(id), repo.units(id), repo.candidates(id), repo.pendingOcr(id), json);
    }

    public List<DocAnalysisViews.Brief> active(Actor actor) {
        MaterialAccess.rejectConsultant(actor);
        if (!actor.isCorp() || actor.orgId() == null) return List.of();
        return briefs(repo.active(actor.orgId()));
    }

    public List<DocAnalysisViews.Brief> ofMaterial(Actor actor, long materialId) {
        MaterialAccess.rejectConsultant(actor);
        MaterialRepository.MaterialHead head = materials.head(materialId)
                .filter(h -> MaterialAccess.canRead(actor, h.orgId(), h.kind()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "문서를 찾을 수 없습니다"));
        return briefs(repo.ofMaterial(head.id()));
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
        repo.retry(id);
        return detail(actor, id);
    }

    @Transactional
    public void dismiss(Actor actor, long id, int ordinal, boolean dismissed) {
        writable(actor, id);
        if (repo.dismiss(id, ordinal, dismissed ? actor.userId() : null) == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "후보를 찾을 수 없습니다");
        }
    }

    /** 문서 고르기 목록(보고서 항목의 '문서에서 근거 찾기' · 사업장 문서) */
    public record SourceView(long materialId, long siteId, String siteName, String kind, Integer reportYear, long fileId,
                             String fileName, long sizeBytes, String createdAt, Long lastAnalysisId, String lastStatus, String title) {
    }

    public List<SourceView> sources(Actor actor, Long siteId) {
        MaterialAccess.rejectConsultant(actor);
        if (!actor.isCorp() || actor.orgId() == null) return List.of();
        return repo.sources(actor.orgId(), siteId).stream().map(s -> new SourceView(s.materialId(), s.siteId(), s.siteName(), s.kind(),
                s.reportYear(), s.fileId(), s.fileName(), s.sizeBytes(), s.createdAt(), s.lastAnalysisId(), s.lastStatus(),
                s.title() == null || s.title().isBlank() ? s.fileName() : s.title())).toList();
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
        MaterialAccess.rejectConsultant(actor);
        MaterialAccess.requireCorp(actor);
        DocAnalysisRepository.Source s = repo.sources(actor.orgId(), null).stream()
                .filter(x -> x.materialId() == materialId && (fileId == null || x.fileId() == fileId)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "문서를 찾을 수 없습니다"));
        PagesInfo cached = pagesCache.get(s.sha256());
        if (cached != null) return cached;
        PagesInfo info;
        try {
            JsonNode r = screening.inspect(screening.relative(s.storagePath()), s.sha256());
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
        repo.seen(id);
    }

    /** 분석 당시 원본과 지문이 같은 쪽 그림. 원본이 바뀌었으면 분석 서비스가 거절한다 */
    public byte[] page(Actor actor, long id, int page) {
        Run run = readable(actor, id);
        if (run.pageCount() != null && (page < 1 || page > run.pageCount())) throw new ApiException(HttpStatus.NOT_FOUND, "없는 쪽입니다");
        try {
            return screening.render(screening.relative(run.storagePath()), run.fileSha256(), page, 1600);
        } catch (DocScreeningClient.ScreeningFailure f) {
            if ("SOURCE_CHANGED".equals(f.code)) throw new ApiException(HttpStatus.NOT_FOUND, "SOURCE_CHANGED", "분석한 뒤 원본이 바뀌었거나 없어졌습니다");
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "쪽 그림을 만들지 못했습니다");
        }
    }

    private Run readable(Actor actor, long id) {
        MaterialAccess.rejectConsultant(actor);
        Run run = repo.run(id).filter(r -> MaterialAccess.canRead(actor, r.orgId(), r.materialKind()))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "분석을 찾을 수 없습니다"));
        if (run.archived()) throw new ApiException(HttpStatus.NOT_FOUND, "MATERIAL_HIDDEN", "숨긴 문서의 분석이라 볼 수 없습니다");
        return run;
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
