package kr.terre.renewal.review;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import kr.terre.domain.species.application.CandidateService;
import kr.terre.domain.species.model.CandidateHistory;
import kr.terre.domain.species.model.CandidateStatus;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController("renewalReviewCandidateController")
@RequiredArgsConstructor
@RequestMapping("/api/v1/renewal/candidates")
public class CandidateController {
    private final CandidateService candidates;
    private final org.springframework.jdbc.core.JdbcTemplate db;

    @GetMapping
    public ResponseEntity<List<CandidateResponse>> list(@CurrentActor Actor actor,
            @RequestParam(required = false) String status, @RequestParam(required = false) Long projectId,
            @RequestParam(required = false) String sourceKind) {
        return noStore(candidates.list(actor, status, projectId, sourceKind).stream().map(CandidateResponse::from).toList());
    }

    @GetMapping("/counts")
    public ResponseEntity<Map<CandidateStatus, Long>> counts(@CurrentActor Actor actor,
            @RequestParam(required=false) Long projectId) {
        var result = new java.util.EnumMap<CandidateStatus,Long>(CandidateStatus.class);
        result.putAll(candidates.counts(actor)); // native role gate is authoritative, including the filtered case
        if(projectId!=null) {
            if(projectId<=0) throw new kr.terre.global.exception.CustomException(kr.terre.global.exception.ErrorCode.INVALID_REQUEST);
            result.replaceAll((key,value)->0L);
            db.query("SELECT status,count(*) FROM species_candidate WHERE project_id=? GROUP BY status",rs->{
                result.put(CandidateStatus.valueOf(rs.getString(1)),rs.getLong(2));
            },projectId);
        }
        return noStore(result);
    }

    @GetMapping("/{id}/history")
    public ResponseEntity<List<History>> history(@CurrentActor Actor actor, @PathVariable long id) {
        return noStore(candidates.history(actor, id).stream().map(History::from).toList());
    }

    @PutMapping("/{id}/review")
    public ResponseEntity<CandidateResponse> review(@CurrentActor Actor actor, @PathVariable long id,
            @RequestBody ReviewRequest request) {
        return noStore(CandidateResponse.from(candidates.review(actor, List.of(id), request.status(), request.comment()).get(0)));
    }

    @PostMapping("/review")
    public ResponseEntity<List<CandidateResponse>> reviewMany(@CurrentActor Actor actor, @RequestBody ReviewRequest request) {
        return noStore(candidates.review(actor, request.ids(), request.status(), request.comment()).stream()
                .map(CandidateResponse::from).toList());
    }

    @GetMapping("/{id}/file")
    public ResponseEntity<byte[]> file(@CurrentActor Actor actor, @PathVariable long id) {
        var document = candidates.document(actor, id);
        MediaType type = document.extension().equals("pdf") ? MediaType.APPLICATION_PDF
                : MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(type)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"candidate-" + id + "." + document.extension() + "\"")
                .header("X-Content-Type-Options", "nosniff").body(document.content());
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    public record ReviewRequest(List<Long> ids, String status, String comment) {}
    public record History(String fromStatus, String toStatus, String comment, String reviewedBy, OffsetDateTime reviewedAt) {
        static History from(CandidateHistory h) {
            return new History(h.fromStatus().name(), h.toStatus().name(), h.comment(), h.reviewedBy(), h.reviewedAt());
        }
    }
}
