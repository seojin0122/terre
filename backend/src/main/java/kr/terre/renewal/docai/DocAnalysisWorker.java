package kr.terre.renewal.docai;

import kr.terre.renewal.RenewalProperties;
import kr.terre.renewal.docai.DocAnalysisRepository.Run;
import kr.terre.renewal.docai.DocAnalysisRepository.Unit;
import kr.terre.renewal.material.UploadRules;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 분석 작업자. 실행 하나를 임대해 한 걸음(파일 검사 또는 단위 하나)만 처리하고 저장한 뒤 임대를 놓는다.
 * 서버가 꺼져도 다음 작업자가 임대가 끝난 실행을 이어 받고, 끝난 단위는 다시 하지 않는다.
 * 임대를 잃은 뒤 늦게 끝난 결과는 저장하지 않는다.
 */
@Component("renewalDocAnalysisWorker")
public class DocAnalysisWorker {

    private static final Logger log = LoggerFactory.getLogger(DocAnalysisWorker.class);
    static final int LEASE_SECONDS = 900;
    /** 쪽 묶음 크기: 진행이 자주 보이도록 작게, 호출 수가 너무 늘지 않게 */
    static final int UNIT_PAGES = 6;
    /** 파일 전체 문제: 다시 해도 같으므로 실행을 끝낸다 */
    static final Set<String> FILE_ERRORS = Set.of("FILE_UNAVAILABLE", "EMPTY_FILE", "UNSUPPORTED_FILE", "INVALID_PDF", "ENCRYPTED_PDF",
            "DOCUMENT_LIMIT", "VISUAL_DOCUMENT_LIMIT", "VISUAL_PAGE_COUNT_MISMATCH", "VISUAL_RENDER_FAILED", "UNAPPLIED_REDACTION",
            "SOURCE_CHANGED", "PAGE_NOT_FOUND", "INVALID_FILE", "ENCRYPTED", "TOO_LARGE", "TOO_MANY_PAGES", "NOT_FOUND", "IMAGE_LIMIT", "INVALID_IMAGE");
    /** 설정 · 권한 문제: 단위마다 실패시키지 않고 실행을 멈춘다 */
    static final Set<String> RUN_ERRORS = Set.of("ANALYZER_NOT_CONFIGURED", "UPSTREAM_REJECTED");

    private final DocAnalysisRepository repo;
    private final DocScreeningClient screening;
    private final DocOcrService ocr;
    private final RenewalProperties props;
    private final ObjectMapper json;

    public DocAnalysisWorker(DocAnalysisRepository repo, DocScreeningClient screening, DocOcrService ocr, RenewalProperties props, ObjectMapper json) {
        this.repo = repo;
        this.screening = screening;
        this.ocr = ocr;
        this.props = props;
        this.json = json;
    }

    @Scheduled(fixedDelay = 1500, initialDelay = 5000)
    public void tick() {
        if (!props.docAnalysisEnabled()) return;
        UUID token = UUID.randomUUID();
        Long id = repo.claim(token, LEASE_SECONDS).orElse(null);
        if (id != null) {
            try {
                step(id, token);
            } catch (RuntimeException e) {
                log.warn("문서 분석 작업 오류 실행={} 오류={}", id, e.getClass().getSimpleName());
                repo.deferFailure(id, token, "WORKER_ERROR");
            }
        }
        // 분석이 계속 들어와도 내부 OCR/후검사에 한 차례를 준다. 각 결과는 자기 임대로만 저장한다.
        try { ocr.runNext(); }
        catch (RuntimeException e) { log.warn("글자 인식 작업 오류 오류={}", e.getClass().getSimpleName()); }
        healOcr();
    }

    private long lastHeal;

    /** 글자 인식 결과는 왔는데 대조하지 못한 쪽을 다시 대조한다(30초에 한 쪽, 분석 서비스가 꺼져 있으면 다음에 다시) */
    void healOcr() {
        long now = System.currentTimeMillis();
        if (now - lastHeal < 30_000) return;
        lastHeal = now;
        try {
            repo.staleOcrPage().ifPresent(x -> {
                log.info("글자 대조 다시 실행={} 쪽={}", x[0], x[1]);
                ocr.apply(x[0], (int) x[1]);
            });
        } catch (RuntimeException e) {
            log.warn("글자 대조 다시 하기 실패 오류={}", e.getClass().getSimpleName());
        }
    }

    void step(long id, UUID token) {
        Run run = repo.run(id).orElse(null);
        if (run == null) return;
        if (run.consultantRequested() && !repo.stillAuthorized(run)) {
            repo.fail(id, token, "FAILED", "DOCUMENT_ACCESS_REVOKED");
            return;
        }
        String rel = screening.relative(run.storagePath());
        if ("INSPECT".equals(run.phase())) {
            inspect(run, rel, token);
            return;
        }
        Unit unit = repo.nextUnit(id).orElse(null);
        if (unit == null) {
            finish(id, token);
            return;
        }
        process(run, rel, unit, token);
    }

    private void inspect(Run run, String rel, UUID token) {
        JsonNode r;
        try {
            String mime = repo.sourceMime(run.id());
            r = UploadRules.isOcrImage(mime) ? screening.inspect(rel, run.fileSha256(), mime)
                    : screening.inspect(rel, run.fileSha256());
        } catch (DocScreeningClient.ScreeningFailure f) {
            if (FILE_ERRORS.contains(f.code)) {
                repo.fail(run.id(), token, "INVALID_FILE", f.code);
            } else if (RUN_ERRORS.contains(f.code)) {
                repo.fail(run.id(), token, "FAILED", f.code);
            } else {
                repo.deferFailure(run.id(), token, f.code);
            }
            return;
        }
        if (!repo.holds(run.id(), token)) return;
        List<DocAnalysisRepository.Page> pages = new ArrayList<>();
        int text = 0, scan = 0;
        for (JsonNode p : r.path("pages")) {
            String kind = p.path("kind").asString();
            if ("SCAN".equals(kind)) scan++; else text++;
            pages.add(new DocAnalysisRepository.Page(p.path("page").asInt(), kind, p.path("chars").asInt(), p.path("images").asInt(), "WAIT", "NONE", null));
        }
        List<int[]> units = new ArrayList<>();
        int count = r.path("pageCount").asInt();
        for (int first = 1, seq = 0; first <= count; first += UNIT_PAGES, seq++) {
            units.add(new int[]{seq, first, Math.min(count, first + UNIT_PAGES - 1)});
        }
        if (!repo.saveInspection(run.id(), token, count, text, scan, pages, units)) return;   // 임대를 잃었다
        if (UploadRules.isOcrImage(repo.sourceMime(run.id()))) repo.enqueueOcr(run.id(), 1);
        repo.release(run.id(), token);
    }

    private void process(Run run, String rel, Unit unit, UUID token) {
        String mime = repo.sourceMime(run.id());
        boolean image = UploadRules.isOcrImage(mime);
        var imageOcr = image ? repo.ocrResult(run.id(), 1) : java.util.Optional.<DocAnalysisRepository.OcrResult>empty();
        if (image && imageOcr.isEmpty()) {
            var failed = repo.pages(run.id()).stream().filter(p -> p.page() == 1 && "FAILED".equals(p.ocrState())).findFirst();
            if (failed.isPresent()) {
                String code = failed.get().errorCode() == null ? "OCR_FAILED" : failed.get().errorCode();
                if (repo.saveUnit(run.id(), token, unit.seq(), "FAILED", code, null, 0, List.of(), 0, 0, 0, "FAILED", code))
                    repo.release(run.id(), token);
            } else {
                repo.enqueueOcr(run.id(), 1);
                repo.waitForOcr(run.id(), token);
            }
            return;
        }
        Map<Integer, DocAnalysisRepository.Page> byPage = new HashMap<>();
        repo.pages(run.id()).forEach(p -> byPage.put(p.page(), p));
        List<Map<String, Object>> pages = new ArrayList<>();
        for (int p = unit.firstPage(); p <= unit.lastPage(); p++) {
            DocAnalysisRepository.Page pg = byPage.get(p);
            pages.add(Map.of("page", p, "kind", pg == null ? "TEXT" : pg.kind(), "images", pg == null ? 0 : pg.images()));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("filePath", rel);
        body.put("expectedSha256", run.fileSha256());
        body.put("pages", pages);
        body.put("indicators", json.readTree(run.indicatorDefs()));
        body.put("siteName", run.siteName());
        body.put("documentKind", run.materialKind());
        body.put("framework", run.framework());
        if (image) {
            body.put("mime", mime);
            body.put("ocrBlocks", json.readTree(imageOcr.orElseThrow().blocks()));
        }
        if (unit.facts() != null) body.put("facts", json.readTree(unit.facts()));
        long t0 = System.currentTimeMillis();
        JsonNode r;
        try {
            r = screening.unit(body);
        } catch (DocScreeningClient.ScreeningFailure f) {
            if (!repo.holds(run.id(), token)) return;
            if (FILE_ERRORS.contains(f.code)) {
                repo.fail(run.id(), token, "INVALID_FILE", f.code);
            } else if (RUN_ERRORS.contains(f.code)) {
                repo.fail(run.id(), token, "FAILED", f.code);
            } else {
                if (repo.saveUnit(run.id(), token, unit.seq(), "FAILED", f.code, null, (int) (System.currentTimeMillis() - t0), List.of(), 0, 0, 0, "FAILED", f.code)) {
                    repo.release(run.id(), token);
                }
            }
            return;
        }
        if (!repo.holds(run.id(), token)) return;   // 임대를 잃었다: 늦은 결과는 버린다
        String status = r.path("status").asString("FAILED");
        List<JsonNode> fresh = DocAnalysisService.fresh(repo.candidates(run.id()), r.path("candidates"));
        List<DocAnalysisRepository.NewCandidate> cands = new ArrayList<>();
        Set<Integer> imagePages = new LinkedHashSet<>();
        for (JsonNode c : fresh) {
            String source = c.path("source").asString("TEXT");
            if ("IMAGE".equals(source)) imagePages.add(c.path("page").asInt());
            cands.add(new DocAnalysisRepository.NewCandidate(c.path("indicatorId").asLong(), c.path("page").asInt(),
                    c.path("quote").asString(), DocAnalysisService.text(c.get("reason")), DocAnalysisService.text(c.get("valueText")),
                    c.path("statementKind").asString("UNCLEAR"), DocAnalysisService.text(c.get("period")), DocAnalysisService.text(c.get("scope")),
                    json.writeValueAsString(c.path("measurements").isArray() ? c.path("measurements") : json.createArrayNode()),
                    json.writeValueAsString(c.path("ranges").isArray() ? c.path("ranges") : json.createArrayNode()),
                    source, c.path("checkState").asString("IMAGE".equals(source) ? "IMAGE_ONLY" : "TEXT_MATCHED"),
                    json.writeValueAsString(c.path("regions").isArray() ? c.path("regions") : json.createArrayNode()),
                    json.writeValueAsString(c.path("reviewNotes").isArray() ? c.path("reviewNotes") : json.createArrayNode())));
        }
        JsonNode usage = r.path("usage");
        String facts = r.has("facts") && !r.get("facts").isNull() ? json.writeValueAsString(r.get("facts")) : null;
        boolean failed = "FAILED".equals(status);
        boolean saved = repo.saveUnit(run.id(), token, unit.seq(), failed ? "FAILED" : (cands.isEmpty() && "NO_EVIDENCE".equals(status) ? "NO_EVIDENCE" : status),
                DocAnalysisService.text(r.get("errorCode")), facts, (int) (System.currentTimeMillis() - t0), cands,
                usage.path("calls").asInt(), usage.path("inputTokens").asLong(), usage.path("outputTokens").asLong(),
                failed ? "FAILED" : "DONE", failed ? DocAnalysisService.text(r.get("errorCode")) : null);
        if (!saved) return;                          // 저장 직전에 임대를 잃었다: 늦은 결과는 버린다
        // 스캔 쪽에서 그림으로 읽은 후보: 글자 인식으로 뒤따라 대조한다(분석은 기다리지 않는다)
        for (int page : imagePages) ocr.afterImageCandidates(run.id(), page);
        repo.release(run.id(), token);
    }

    private void finish(long id, UUID token) {
        int[] c = repo.unitCounts(id);
        int cands = repo.candidateCount(id);
        String status;
        String code = null;
        if (c[2] > 0) {
            status = c[1] > 0 || cands > 0 ? "PARTIAL" : "FAILED";
            code = "UNIT_FAILED";
        } else {
            status = cands > 0 ? "SUCCEEDED" : "NO_EVIDENCE";
        }
        repo.finish(id, token, status, code);
        log.info("문서 분석 끝 실행={} 상태={} 후보={}", id, status, cands);
    }
}
