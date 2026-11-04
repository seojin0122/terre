package kr.terre.domain.evidence.presentation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import kr.terre.domain.evidence.application.PdfAnalysisService;
import kr.terre.domain.evidence.model.PdfAnalysis;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class PdfAnalysisController {
    private final PdfAnalysisService analyses;
    public record Request(@NotEmpty @Size(max = 100) List<@NotNull @Positive Long> indicatorIds, Boolean retry) {}

    @GetMapping(value="/api/v1/uploads/{id}/pages/{page}",produces="image/jpeg")
    public ResponseEntity<byte[]> page(@CurrentActor Actor actor,@PathVariable long id,@PathVariable int page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(analyses.page(actor,id,page));
    }

    @GetMapping(value="/api/v1/screenings/{id}/pages/{page}",produces="image/jpeg")
    public ResponseEntity<byte[]> analysisPage(@CurrentActor Actor actor,@PathVariable long id,@PathVariable int page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(analyses.analysisPage(actor,id,page));
    }

    @PostMapping("/api/v1/uploads/{id}/screenings")
    public ResponseEntity<PdfAnalysisResponse> analyze(@CurrentActor Actor actor, @PathVariable long id,
            @Valid @RequestBody Request request) {
        var result = PdfAnalysisResponse.from(analyses.analyze(actor, id, request.indicatorIds(), Boolean.TRUE.equals(request.retry())));
        return ResponseEntity.status("PROCESSING".equals(result.status()) ? 202 : 200)
                .cacheControl(CacheControl.noStore()).body(result);
    }

    public record RangeRequest(@Positive Long siteId,
            @NotEmpty @Size(max = 50) List<@NotNull @PositiveOrZero Integer> rangeOrdinals) {}

    @PostMapping("/api/v1/screenings/{id}/candidates/{ordinal}/range-evidence")
    public ResponseEntity<PdfAnalysis.RangeEvidence> registerRanges(@CurrentActor Actor actor, @PathVariable long id,
            @PathVariable int ordinal, @Valid @RequestBody RangeRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(analyses.registerRanges(actor, id, ordinal, request.siteId(), request.rangeOrdinals()));
    }

    @GetMapping("/api/v1/screenings/{id}/candidates/{ordinal}/range-evidence")
    public ResponseEntity<PdfAnalysis.RangeEvidence> readRanges(@CurrentActor Actor actor, @PathVariable long id,
            @PathVariable int ordinal, @RequestParam(required = false) Long siteId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(analyses.readRangeEvidence(actor, id, ordinal, siteId));
    }

    @GetMapping("/api/v1/uploads/{id}/screenings")
    public ResponseEntity<List<PdfAnalysisResponse>> list(@CurrentActor Actor actor, @PathVariable long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(analyses.list(actor, id).stream().map(PdfAnalysisResponse::from).toList());
    }

    @GetMapping("/api/v1/screenings/{id}")
    public ResponseEntity<PdfAnalysisResponse> read(@CurrentActor Actor actor, @PathVariable long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(PdfAnalysisResponse.from(analyses.read(actor, id)));
    }
}
