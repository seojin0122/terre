package kr.terre.domain.evidence.presentation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import kr.terre.domain.evidence.application.PdfAnalysisService;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class PdfAnalysisController {
    private final PdfAnalysisService analyses;
    public record Request(@NotEmpty @Size(max = 100) List<@NotNull @Positive Long> indicatorIds) {}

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
        var result = PdfAnalysisResponse.from(analyses.analyze(actor, id, request.indicatorIds()));
        return ResponseEntity.status("PROCESSING".equals(result.status()) ? 202 : 200)
                .cacheControl(CacheControl.noStore()).body(result);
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
