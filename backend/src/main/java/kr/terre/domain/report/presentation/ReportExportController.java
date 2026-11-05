package kr.terre.domain.report.presentation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import kr.terre.domain.report.application.ReportExportService;
import kr.terre.domain.report.model.ExportJob;
import kr.terre.domain.report.model.ReportFormat;
import kr.terre.domain.report.model.ReportStatus;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 66번 화면의 생성·상태 조회·파일 내려받기 계약. 저장 경로와 스냅샷 원문은 응답하지 않는다. */
@RestController
@RequestMapping("/api/v1/report/exports")
@RequiredArgsConstructor
public class ReportExportController {
    private final ReportExportService service;
    public record CreateRequest(@NotNull ReportFormat format, @NotBlank String framework, Long siteId) { }
    public record ExportResponse(long id, ReportFormat format, String framework, Long siteId, ReportStatus status,
            String message, OffsetDateTime createdAt, OffsetDateTime finishedAt, String downloadUrl, String fileName) {
        static ExportResponse from(ExportJob job) {
            boolean done = job.status() == ReportStatus.DONE;
            return new ExportResponse(job.id(), job.format(), job.framework(), job.siteId(), job.status(), job.message(),
                    job.createdAt(), job.finishedAt(), done ? "/api/v1/report/exports/" + job.id() + "/file" : null,
                    done ? ReportExportService.fileName(job) : null);
        }
    }

    @PostMapping
    public ResponseEntity<ExportResponse> create(@CurrentActor Actor actor,
            @RequestParam(name = "org", required = false) Long org, @Valid @RequestBody CreateRequest request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(ExportResponse.from(
                service.create(actor, org, request.format(), request.framework(), request.siteId())));
    }

    @GetMapping
    public List<ExportResponse> list(@CurrentActor Actor actor, @RequestParam(name = "org", required = false) Long org) {
        return service.list(actor, org).stream().map(ExportResponse::from).toList();
    }

    @GetMapping("/{id}")
    public ExportResponse get(@CurrentActor Actor actor, @PathVariable("id") long id) {
        return ExportResponse.from(service.get(actor, id));
    }

    @GetMapping("/{id}/file")
    public ResponseEntity<byte[]> file(@CurrentActor Actor actor, @PathVariable("id") long id) {
        var file = service.download(actor, id);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(file.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(file.fileName(), StandardCharsets.UTF_8).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "private, no-store")
                .body(file.content());
    }
}
