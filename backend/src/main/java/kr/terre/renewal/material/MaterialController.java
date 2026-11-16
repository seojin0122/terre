package kr.terre.renewal.material;

import jakarta.servlet.http.HttpServletRequest;
import kr.terre.renewal.material.MaterialRepository.StoredFile;
import kr.terre.renewal.material.MaterialUploadService.UploadDone;
import kr.terre.renewal.material.MaterialUploadService.UploadProgress;
import kr.terre.renewal.material.MaterialUploadService.UploadStart;
import kr.terre.renewal.material.MaterialViews.MaterialDetail;
import kr.terre.renewal.material.MaterialViews.MaterialRequest;
import kr.terre.renewal.material.MaterialViews.MaterialSummary;
import kr.terre.renewal.material.MaterialViews.ReferenceRequest;
import kr.terre.renewal.material.MaterialViews.RegisterResult;
import kr.terre.renewal.material.MaterialViews.SectionConfirmRequest;
import kr.terre.renewal.material.MaterialViews.SurveyRow;
import kr.terre.renewal.material.MaterialViews.SurveyRowRequest;
import kr.terre.renewal.material.MaterialViews.ValueReviewRequest;
import kr.terre.renewal.material.MaterialViews.ValueSource;
import kr.terre.renewal.security.CurrentUser;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Paths;
import java.util.List;
import java.util.UUID;

/** 사업장 자료(사후환경영향조사 · IBAT · WWF BRF) */
@RestController("renewalMaterialController")
@RequestMapping("/api/v1/renewal")
public class MaterialController {

    public record UploadRequest(String fileName, long sizeBytes) {
    }

    private final CurrentUser current;
    private final MaterialService materials;
    private final MaterialUploadService uploads;

    public MaterialController(CurrentUser current, MaterialService materials, MaterialUploadService uploads) {
        this.current = current;
        this.materials = materials;
        this.uploads = uploads;
    }

    @GetMapping("/sites/{siteId}/materials")
    public List<MaterialSummary> list(@PathVariable long siteId) {
        return materials.listSite(current.actor(), siteId);
    }

    @GetMapping("/projects/{projectId}/analysis-documents")
    public ResponseEntity<List<MaterialSummary>> consultantDocuments(@PathVariable long projectId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(materials.consultantDocuments(current.actor(), projectId));
    }

    @GetMapping("/site-materials/{id}/consultant-share")
    public ResponseEntity<MaterialViews.ConsultantShare> consultantShare(@PathVariable long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(materials.consultantShare(current.actor(), id));
    }

    @PutMapping("/site-materials/{id}/consultant-share")
    public MaterialViews.ConsultantShare shareWithConsultant(@PathVariable long id, @RequestBody MaterialViews.ConsultantShareRequest request) {
        return materials.shareWithConsultant(current.actor(), id, request);
    }

    @PostMapping("/sites/{siteId}/materials")
    public ResponseEntity<RegisterResult> create(@PathVariable long siteId, @RequestBody MaterialRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(materials.create(current.actor(), siteId, req));
    }

    @GetMapping("/site-materials")
    public List<MaterialSummary> listOrg() {
        return materials.listOrg(current.actor());
    }

    /** revision 을 주면 그 판을 읽기 전용으로 본다 */
    @GetMapping("/site-materials/{id}")
    public MaterialDetail detail(@PathVariable long id, @RequestParam(required = false) Integer revision) {
        return materials.detail(current.actor(), id, revision);
    }

    @PostMapping("/site-materials/{id}/revisions")
    public RegisterResult reupload(@PathVariable long id, @RequestBody MaterialRequest req) {
        return materials.reupload(current.actor(), id, req);
    }

    @PutMapping("/site-materials/{id}/reference")
    public MaterialDetail reference(@PathVariable long id, @RequestBody ReferenceRequest req) {
        return materials.updateReference(current.actor(), id, req);
    }

    @DeleteMapping("/site-materials/{id}")
    public ResponseEntity<Void> archive(@PathVariable long id) {
        materials.archive(current.actor(), id);
        return ResponseEntity.noContent().build();
    }

    /** 일반 문서 완전 삭제(파일 · AI 분석까지). 근거로 쓰는 항목이 있으면 409 */
    @DeleteMapping("/site-materials/{id}/permanent")
    public ResponseEntity<Void> delete(@PathVariable long id) {
        materials.removeStoredFiles(materials.deleteDocument(current.actor(), id));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/site-materials/{id}/survey-rows")
    public ResponseEntity<SurveyRow> addRow(@PathVariable long id, @RequestBody SurveyRowRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(materials.addSurveyRow(current.actor(), id, req));
    }

    @PutMapping("/site-materials/{id}/survey-rows/{rowId}")
    public SurveyRow updateRow(@PathVariable long id, @PathVariable long rowId, @RequestBody SurveyRowRequest req) {
        return materials.updateSurveyRow(current.actor(), id, rowId, req);
    }

    @DeleteMapping("/site-materials/{id}/survey-rows/{rowId}")
    public ResponseEntity<Void> deleteRow(@PathVariable long id, @PathVariable long rowId) {
        materials.deleteSurveyRow(current.actor(), id, rowId);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/site-materials/{id}/values/{valueId}")
    public MaterialDetail review(@PathVariable long id, @PathVariable long valueId, @RequestBody ValueReviewRequest req) {
        return materials.reviewValue(current.actor(), id, valueId, req);
    }

    @PostMapping("/site-materials/{id}/values/confirm-section")
    public MaterialDetail confirmSection(@PathVariable long id, @RequestBody SectionConfirmRequest req) {
        return materials.confirmSection(current.actor(), id, req.section());
    }

    @GetMapping("/site-materials/values/{valueId}/source")
    public ValueSource source(@PathVariable long valueId) {
        return materials.valueSource(current.actor(), valueId);
    }

    /** 원본 열기. PDF 는 브라우저에서 열어 쪽으로 바로 갈 수 있게 하고(#page=), download=true 면 내려받는다 */
    @GetMapping("/site-materials/files/{fileId}/content")
    public ResponseEntity<org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody> content(@PathVariable long fileId, @RequestParam(defaultValue = "false") boolean download) {
        var actor = current.actor();
        StoredFile f = materials.file(actor, fileId);
        boolean inline = !download && (MediaType.APPLICATION_PDF_VALUE.equals(f.mime()) || UploadRules.isOcrImage(f.mime()));
        ContentDisposition.Builder disposition = inline ? ContentDisposition.inline() : ContentDisposition.attachment();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.filename(f.fileName(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(f.mime()))
                .body(output -> {
                    StoredFile source = actor.isConsultant() ? materials.file(actor, fileId) : f;
                    try (var local = materials.openStored(source.storagePath());
                         var input = java.nio.file.Files.newInputStream(local.path())) {
                        if (actor.isConsultant()) materials.file(actor, fileId);
                        input.transferTo(output);
                    }
                });
    }

    @PostMapping("/site-materials/uploads")
    public ResponseEntity<UploadStart> startUpload(@RequestBody UploadRequest req) throws IOException {
        return ResponseEntity.status(HttpStatus.CREATED).body(uploads.start(current.actor(), req.fileName(), req.sizeBytes()));
    }

    /** 이어 올리기: 어디까지 받았는지 */
    @GetMapping("/site-materials/uploads/{token}")
    public MaterialUploadService.UploadStatus uploadStatus(@PathVariable UUID token) {
        return uploads.status(current.actor(), token);
    }

    @PutMapping(value = "/site-materials/uploads/{token}/chunks/{index}", consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public UploadProgress chunk(@PathVariable UUID token, @PathVariable int index, HttpServletRequest request) throws IOException {
        return uploads.chunk(current.actor(), token, index, request.getInputStream());
    }

    @PostMapping("/site-materials/uploads/{token}/complete")
    public UploadDone complete(@PathVariable UUID token) throws IOException {
        return uploads.complete(current.actor(), token);
    }

    @DeleteMapping("/site-materials/uploads/{token}")
    public ResponseEntity<Void> cancel(@PathVariable UUID token) throws IOException {
        uploads.cancel(current.actor(), token);
        return ResponseEntity.noContent().build();
    }
}
