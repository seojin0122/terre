package kr.terre.renewal.review;

import kr.terre.domain.species.application.DocumentCandidateService;
import kr.terre.domain.species.application.DocumentCandidateService.ExtractResult;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController("renewalReviewDocumentCandidateController")
@RequiredArgsConstructor
public class DocumentCandidateController {
    private final DocumentCandidateService documents;

    @PostMapping(value = "/api/v1/renewal/projects/{id}/candidates/document", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ExtractResult> upload(@CurrentActor Actor actor, @PathVariable long id,
                                                @RequestParam("file") MultipartFile file) {
        var result = documents.upload(actor, id, file.getOriginalFilename(), file.getSize(), file);
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(result);
    }
}
