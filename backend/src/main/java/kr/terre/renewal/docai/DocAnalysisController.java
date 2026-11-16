package kr.terre.renewal.docai;

import kr.terre.renewal.security.CurrentUser;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/** AI 문서 분석 API. 결과에는 원문 인용이 있어 저장하지 않게(no-store) 돌려준다 */
@RestController("renewalDocAnalysisController")
public class DocAnalysisController {

    private final CurrentUser current;
    private final DocAnalysisService service;
    private final DocOcrService ocr;

    public DocAnalysisController(CurrentUser current, DocAnalysisService service, DocOcrService ocr) {
        this.current = current;
        this.service = service;
        this.ocr = ocr;
    }

    private static <T> ResponseEntity<T> noStore(HttpStatus status, T body) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(body);
    }

    /** 분석 맡기기: 202(처리 중) · 200(같은 조건으로 끝난 실행) */
    @PostMapping("/api/v1/renewal/materials/{materialId}/analyses")
    public ResponseEntity<DocAnalysisViews.Detail> request(@PathVariable long materialId, @RequestBody(required = false) DocAnalysisService.RequestBody body) {
        DocAnalysisViews.Detail d = service.request(current.actor(), materialId, body == null ? new DocAnalysisService.RequestBody(null, null, null) : body);
        boolean working = List.of("QUEUED", "RUNNING").contains(d.brief().status());
        return noStore(working ? HttpStatus.ACCEPTED : HttpStatus.OK, d);
    }

    @GetMapping("/api/v1/renewal/materials/{materialId}/analyses")
    public ResponseEntity<List<DocAnalysisViews.Brief>> ofMaterial(@PathVariable long materialId) {
        return noStore(HttpStatus.OK, service.ofMaterial(current.actor(), materialId));
    }

    @GetMapping("/api/v1/renewal/doc-sources")
    public ResponseEntity<List<DocAnalysisService.SourceView>> sources(@org.springframework.web.bind.annotation.RequestParam(required = false) Long siteId,
            @org.springframework.web.bind.annotation.RequestParam(defaultValue = "false") boolean includeImages) {
        return noStore(HttpStatus.OK, service.sources(current.actor(), siteId, includeImages));
    }

    @GetMapping("/api/v1/renewal/materials/{materialId}/pages-info")
    public ResponseEntity<DocAnalysisService.PagesInfo> pagesInfo(@PathVariable long materialId,
                                                                 @org.springframework.web.bind.annotation.RequestParam(required = false) Long fileId) {
        return noStore(HttpStatus.OK, service.pagesInfo(current.actor(), materialId, fileId));
    }

    @GetMapping("/api/v1/renewal/materials/{materialId}/analysis-targets")
    public ResponseEntity<List<DocAnalysisService.Target>> targets(@PathVariable long materialId,
                                                                   @org.springframework.web.bind.annotation.RequestParam String framework) {
        return noStore(HttpStatus.OK, service.targets(current.actor(), materialId, framework));
    }

    @GetMapping("/api/v1/renewal/materials/{materialId}/analysis-frameworks")
    public ResponseEntity<List<kr.terre.domain.disclosure.application.OrgFrameworkSelection>> frameworks(@PathVariable long materialId) {
        return noStore(HttpStatus.OK, service.frameworks(current.actor(), materialId));
    }

    @GetMapping("/api/v1/renewal/analyses/active")
    public ResponseEntity<List<DocAnalysisViews.Brief>> active() {
        return noStore(HttpStatus.OK, service.active(current.actor()));
    }

    @PostMapping("/api/v1/renewal/analyses/notifications/clear")
    public ResponseEntity<Map<String, Integer>> clearNotifications() {
        return noStore(HttpStatus.OK, Map.of("cleared", service.clearNotifications(current.actor())));
    }

    @GetMapping("/api/v1/renewal/analyses/{id}")
    public ResponseEntity<DocAnalysisViews.Detail> detail(@PathVariable long id) {
        return noStore(HttpStatus.OK, service.detail(current.actor(), id));
    }

    @PostMapping("/api/v1/renewal/analyses/{id}/retry")
    public ResponseEntity<DocAnalysisViews.Detail> retry(@PathVariable long id) {
        return noStore(HttpStatus.ACCEPTED, service.retry(current.actor(), id));
    }

    @PostMapping("/api/v1/renewal/analyses/{id}/seen")
    public ResponseEntity<Void> seen(@PathVariable long id) {
        service.seen(current.actor(), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/v1/renewal/analyses/{id}/candidates/{ordinal}/dismiss")
    public ResponseEntity<Void> dismiss(@PathVariable long id, @PathVariable int ordinal) {
        service.dismiss(current.actor(), id, ordinal, true);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/v1/renewal/analyses/{id}/candidates/{ordinal}/restore")
    public ResponseEntity<Void> restore(@PathVariable long id, @PathVariable int ordinal) {
        service.dismiss(current.actor(), id, ordinal, false);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/v1/renewal/analyses/{id}/candidates/{ordinal}/approve")
    public ResponseEntity<Void> approve(@PathVariable long id, @PathVariable int ordinal) {
        service.approve(current.actor(), id, ordinal);
        return ResponseEntity.noContent().build();
    }

    @GetMapping(value = "/api/v1/renewal/analyses/{id}/pages/{page}", produces = MediaType.IMAGE_JPEG_VALUE)
    public ResponseEntity<byte[]> page(@PathVariable long id, @PathVariable int page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.IMAGE_JPEG).body(service.page(current.actor(), id, page));
    }

    // ── OCR 작업자(로그인 대신 작업자 토큰) ─────────────────────

    @PostMapping("/api/v1/renewal/internal/ocr/claim")
    public ResponseEntity<DocOcrService.Claimed> claim(@RequestHeader(value = "X-OCR-Worker-Token", required = false) String token,
            @RequestHeader(value = "X-OCR-Images", defaultValue = "false") boolean imagesSupported) {
        ocr.checkWorker(token);
        return ocr.claim(imagesSupported).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    @PutMapping("/api/v1/renewal/internal/ocr/{jobId}")
    public ResponseEntity<Map<String, Boolean>> complete(@RequestHeader(value = "X-OCR-Worker-Token", required = false) String token,
                                                         @PathVariable long jobId, @RequestBody DocOcrService.Result result) {
        ocr.checkWorker(token);
        ocr.complete(jobId, result);
        return ResponseEntity.ok(Map.of("ok", true));
    }

    @GetMapping("/api/v1/renewal/internal/ocr/{jobId}/source")
    public ResponseEntity<org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody> ocrSource(
            @RequestHeader(value="X-OCR-Worker-Token",required=false) String token,
            @RequestHeader("X-OCR-Lease") String lease,@PathVariable long jobId){
        ocr.checkWorker(token);
        var source = ocr.sourceRef(jobId, lease);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(ocr.sourceType(source))
                .body(out -> {
                    try (var local = ocr.source(source); var in = java.nio.file.Files.newInputStream(local.path())) {
                        ocr.sourceRef(jobId, lease);
                        in.transferTo(out);
                    }
                });
    }
}
