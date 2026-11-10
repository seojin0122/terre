package kr.terre.renewal.project;

import java.io.IOException;
import kr.terre.domain.project.application.ObservationService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController("renewalProjectObservationController")
@RequestMapping("/api/v1/renewal/projects")
@RequiredArgsConstructor
public class ObservationController {
    private final ObservationService observations;
    @GetMapping("/{id}")
    public ObservationResponses.Detail detail(@CurrentActor Actor actor, @PathVariable long id) {
        return ObservationResponses.Detail.from(observations.detail(actor, id));
    }
    @GetMapping("/{id}/observations/points")
    public ObservationResponses.Points points(@CurrentActor Actor actor, @PathVariable long id) {
        return ObservationResponses.Points.from(observations.points(actor, id));
    }
    @PostMapping(value = "/{id}/observations", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ObservationResponses.Upload> upload(@CurrentActor Actor actor, @PathVariable long id,
                                                             @RequestParam("file") MultipartFile file) {
        try (var input = file.getInputStream()) {
            var result = observations.upload(actor, id, file.getOriginalFilename(), file.getSize(), input);
            return ResponseEntity.status(result.saved() ? 201 : 400).body(ObservationResponses.Upload.from(result));
        } catch (IOException e) { throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE); }
    }
}
