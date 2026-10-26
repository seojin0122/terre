package kr.terre.domain.region.presentation;

import java.util.List;
import kr.terre.domain.region.application.RegionService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/regions")
@RequiredArgsConstructor
public class RegionController {
    private final RegionService service;

    @GetMapping public ResponseEntity<List<RegionHitResponse>> search(@RequestParam(name="q",required=false) String query) {
        return fresh(service.search(query).stream().map(RegionHitResponse::from).toList());
    }
    @GetMapping("/list") public ResponseEntity<List<RegionHitResponse>> children(@RequestParam(name="parent",required=false) String parent) {
        return fresh(service.children(parent).stream().map(RegionHitResponse::from).toList());
    }
    @GetMapping("/summary") public ResponseEntity<RegionDetailResponse> summary(@CurrentActor Actor actor,@RequestParam(name="codes",required=false) String codes) {
        return fresh(RegionDetailResponse.from(service.summary(actor,codes)));
    }
    @GetMapping("/{code}") public ResponseEntity<RegionDetailResponse> detail(@CurrentActor Actor actor,@PathVariable("code") String code) {
        if(code.contains(",")) throw new CustomException(ErrorCode.INVALID_REQUEST);
        return fresh(RegionDetailResponse.from(service.summary(actor,code)));
    }
    @GetMapping("/species") public ResponseEntity<List<SpeciesCardResponse>> species(@CurrentActor Actor actor,@RequestParam(name="codes",required=false) String codes) {
        var result=service.species(actor,codes);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header("X-Terre-Observation-Status",result.summary().status())
                .header("X-Terre-Photo-Status",result.photoStatus()).header("X-Terre-Settings-Status",result.settingsStatus())
                .body(result.cards().stream().map(SpeciesCardResponse::new).toList());
    }
    private <T> ResponseEntity<T> fresh(T body) { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body); }
}
