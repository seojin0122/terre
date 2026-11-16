package kr.terre.renewal.docai;

import kr.terre.renewal.RenewalProperties;
import kr.terre.renewal.common.ApiException;
import kr.terre.renewal.material.UploadRules;
import org.springframework.http.MediaType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 스캔 쪽 글자 인식(OCR) 작업과 대조. 분석을 막지 않는 '뒤따르는 확인'이다.
 * OCR 작업자는 서버로 먼저 연결해 작업을 가져가고(작업자 토큰), 결과를 돌려주면 그 쪽의 그림 후보를 다시 대조한다.
 * 같으면 OCR_MATCHED + 위치 박스, 기호 · 단위만 다르고 숫자가 같은 순서로 모두 있으면 OCR_NUMBERS + 위치 박스,
 * 숫자가 빠지면 OCR_MISMATCH 와 두 읽기(찾지 못한 숫자 안내), 실패하면 OCR_FAILED 로 둔다.
 */
@Service("renewalDocOcrService")
public class DocOcrService {

    private static final Logger log = LoggerFactory.getLogger(DocOcrService.class);
    static final int LEASE_SECONDS = 600;

    private final DocAnalysisRepository repo;
    private final DocScreeningClient screening;
    private final RenewalProperties props;
    private final ObjectMapper json;
    private final kr.terre.global.storage.AttachmentStore files;

    public DocOcrService(DocAnalysisRepository repo, DocScreeningClient screening, RenewalProperties props, ObjectMapper json,
                         kr.terre.global.storage.AttachmentStore files) {
        this.repo = repo;
        this.screening = screening;
        this.props = props;
        this.json = json;
        this.files = files;
    }

    public record Claimed(long id, String lease, String path, String sha256, int page, String mime) {
    }

    public record Result(String lease, boolean ok, JsonNode blocks, String errorCode, Integer ms) {
    }

    /** 작업자 토큰 확인(같은 길이 비교로 시간 차이를 줄인다) */
    public void checkWorker(String token) {
        String want = props.ocrWorkerToken();
        if (want == null || want.isBlank() || token == null
                || !MessageDigest.isEqual(want.getBytes(StandardCharsets.UTF_8), token.getBytes(StandardCharsets.UTF_8))) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "작업자 인증이 필요합니다");
        }
    }

    /** Default worker uses the shared screening service and the same storage port. External GPU workers remain supported. */
    public void runNext() {
        // 외부 작업자가 멈췄어도 서버의 정기 실행이 마지막 만료 임대를 정리한다.
        repo.expireOcrLeases();
        // A configured pull worker owns OCR; do not consume its queue on a CPU-only screening container.
        if(props.ocrWorkerToken()!=null && !props.ocrWorkerToken().isBlank()) return;
        var job = repo.claimOcr(UUID.randomUUID(), LEASE_SECONDS, true);
        if (job.isEmpty()) return;
        var j = job.get();
        try {
            JsonNode result = UploadRules.isOcrImage(j.mime()) ? screening.ocr(j.storagePath(), j.sha256(), j.page(), j.mime())
                    : screening.ocr(j.storagePath(), j.sha256(), j.page());
            JsonNode blocks = result.path("blocks");
            if (!validBlocks(blocks)) throw new DocScreeningClient.ScreeningFailure(502, "OCR_FAILED");
            var saved = repo.completeOcr(j.id(), j.lease(), true, json.writeValueAsString(blocks), null, null);
            saved.ifPresent(x -> apply(x[0], (int)x[1]));
        } catch (DocScreeningClient.ScreeningFailure e) {
            var saved = repo.completeOcr(j.id(), j.lease(), false, null, e.code, null);
            saved.ifPresent(x -> apply(x[0], (int)x[1]));
        }
    }

    public Optional<Claimed> claim(boolean imagesSupported) {
        repo.expireOcrLeases();
        return repo.claimOcr(UUID.randomUUID(), LEASE_SECONDS, imagesSupported)
                .map(j -> new Claimed(j.id(), j.lease().toString(), screening.relative(j.storagePath()), j.sha256(), j.page(), sourceMime(j.mime())));
    }

    private static String sourceMime(String mime) {
        return UploadRules.isOcrImage(mime) ? mime : MediaType.APPLICATION_PDF_VALUE;
    }

    public DocAnalysisRepository.OcrSource sourceRef(long jobId, String leaseText) {
        UUID lease;
        try { lease=UUID.fromString(leaseText); }
        catch(RuntimeException e){throw new ApiException(HttpStatus.BAD_REQUEST,"임대 값이 올바르지 않습니다");}
        return repo.ocrSource(jobId,lease).orElseThrow(()->new ApiException(HttpStatus.CONFLICT,"임대가 끝났거나 중단한 작업입니다"));
    }

    public MediaType sourceType(DocAnalysisRepository.OcrSource source) {
        return MediaType.parseMediaType(sourceMime(source.mime()));
    }

    public kr.terre.global.storage.AttachmentStore.LocalCopy source(DocAnalysisRepository.OcrSource source) {
        return files.open(source.storagePath()).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "원본 파일이 없습니다"));
    }

    public void complete(long jobId, Result r) {
        UUID lease;
        try {
            lease = UUID.fromString(r.lease());
        } catch (RuntimeException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "임대 값이 올바르지 않습니다");
        }
        if (r.ok() && !validBlocks(r.blocks())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "글자 인식 결과 형식이 올바르지 않습니다");
        }
        String blocks = r.ok() ? json.writeValueAsString(r.blocks()) : null;
        Optional<long[]> saved = repo.completeOcr(jobId, lease, r.ok(), blocks, r.ok() ? null : DocScreeningClient.errorCode(r.errorCode(), "OCR_FAILED"), r.ms());
        if (saved.isEmpty()) throw new ApiException(HttpStatus.CONFLICT, "임대가 끝났거나 이미 처리한 작업입니다");
        apply(saved.get()[0], (int) saved.get()[1]);
    }

    private static boolean validBlocks(JsonNode blocks) {
        if (blocks == null || !blocks.isArray() || blocks.size() > 5000) return false;
        for (JsonNode block : blocks) {
            JsonNode text = block.path("text");
            JsonNode region = block.path("region");
            JsonNode confidence = block.path("confidence");
            if (!text.isString() || text.asString().isBlank() || !region.isArray() || region.size() != 4) return false;
            for (JsonNode coordinate : region) if (!unitFraction(coordinate)) return false;
            if (region.get(0).asDouble() > region.get(2).asDouble() || region.get(1).asDouble() > region.get(3).asDouble()) return false;
            if (!confidence.isNull() && !confidence.isMissingNode() && !unitFraction(confidence)) return false;
        }
        return true;
    }

    private static boolean unitFraction(JsonNode value) {
        return value.isNumber() && value.asDouble() >= 0 && value.asDouble() <= 1;
    }

    /** 단위가 그림 후보를 만든 뒤: 그 쪽의 OCR 이 이미 끝났으면 바로 대조하고, 아니면 작업을 줄에 세운다 */
    void afterImageCandidates(long analysisId, int page) {
        if (repo.ocrBlocks(analysisId, page).isPresent()) apply(analysisId, page);
        else repo.enqueueOcr(analysisId, page);
    }

    /** 그 쪽의 그림 후보를 OCR 결과와 대조한다 */
    void apply(long analysisId, int page) {
        var run = repo.run(analysisId).orElse(null);
        if (run == null) return;
        List<DocAnalysisRepository.Candidate> cands = repo.candidates(analysisId).stream()
                .filter(c -> c.page() == page && "IMAGE".equals(c.source()) && "IMAGE_ONLY".equals(c.checkState())
                        && c.approvedAt() == null && c.dismissedAt() == null).toList();
        if (cands.isEmpty()) return;
        if (run.consultantRequested() && !repo.stillAuthorized(run)) {
            repo.failPendingOcrChecks(analysisId, page);
            return;
        }
        var result = repo.ocrResult(analysisId, page);
        if (result.isEmpty()) {
            repo.failTerminalOcrChecks(analysisId, page);
            return;
        }
        List<Map<String, Object>> items = new ArrayList<>();
        for (DocAnalysisRepository.Candidate c : cands) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ordinal", c.ordinal());
            m.put("indicatorId", c.indicatorId());
            m.put("statementKind", c.statementKind());
            m.put("period", c.period());
            m.put("scope", c.scope());
            m.put("quote", c.quote());
            m.put("valueText", c.valueText());
            m.put("measurements", json.readTree(c.measurements()));
            m.put("ranges", json.readTree(c.ranges()));
            m.put("reviewNotes", json.readTree(c.reviewNotes()));
            items.add(m);
        }
        try {
            JsonNode r = screening.ocrCheck(Map.of("page", page, "candidates", items, "blocks", json.readTree(result.get().blocks()),
                    "indicators", json.readTree(run.indicatorDefs()), "framework", run.framework()));
            repo.saveOcrChecks(run, page, result.get(), () -> {
                for (JsonNode x : r.path("results")) {
                    int ordinal = x.path("ordinal").asInt();
                    if (cands.stream().noneMatch(c -> c.ordinal() == ordinal)) continue;
                    int saved = repo.updateCheck(analysisId, ordinal, x.path("checkState").asString(),
                            x.path("regions").isArray() ? json.writeValueAsString(x.path("regions")) : null,
                            DocAnalysisService.text(x.get("ocrReading")),
                            x.path("reviewNotes").isArray() ? json.writeValueAsString(x.path("reviewNotes")) : null);
                    if (saved > 0 && "OCR_MATCHED".equals(x.path("checkState").asString()) && x.has("quote")) {
                        repo.updateVerified(analysisId, ordinal, DocAnalysisService.text(x.get("quote")),
                                x.path("measurements").isArray() ? json.writeValueAsString(x.path("measurements")) : null,
                                x.path("ranges").isArray() ? json.writeValueAsString(x.path("ranges")) : null,
                                DocAnalysisService.text(x.get("period")), DocAnalysisService.text(x.get("scope")),
                                DocAnalysisService.text(x.get("statementKind")));
                    }
                }
            });
        } catch (DocScreeningClient.ScreeningFailure f) {
            log.warn("글자 대조 실패 실행={} 쪽={} 코드={}", analysisId, page, f.code);
        }
    }
}
