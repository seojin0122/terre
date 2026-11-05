package kr.terre.domain.evidence.presentation;

import java.time.LocalDate;
import java.util.List;
import kr.terre.domain.evidence.application.SiteMaterialService;
import kr.terre.domain.evidence.model.SiteMaterial;
import kr.terre.domain.evidence.model.SurveySummary;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequiredArgsConstructor
public class SiteMaterialController {
    private final SiteMaterialService materials;
    public record MetadataRequest(SiteMaterial.Type type,Integer reportYear,String surveyYearLabel,
            LocalDate referenceDate,String reportScope) {
        SiteMaterial.Metadata model() { return new SiteMaterial.Metadata(type,reportYear,surveyYearLabel,referenceDate,reportScope); }
    }
    public record RowRequest(String item,String period,Integer baselineYear,String baselineValue,String currentValue,
            String unit,String compliance,String measures,String method,Integer sourcePage) {
        SurveySummary model() { return new SurveySummary(item,period,baselineYear,baselineValue,currentValue,unit,
                compliance,measures,method,sourcePage==null?0:sourcePage); }
    }
    public record SummaryRequest(Long revision,List<RowRequest> rows) {}

    @PostMapping(value="/api/v1/sites/{siteId}/materials",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<SiteMaterialResponse> register(@CurrentActor Actor actor,@PathVariable long siteId,
            @RequestPart(value="metadata",required=false) MetadataRequest metadata,
            @RequestPart(value="file",required=false) MultipartFile file) {
        if(metadata==null || file==null) throw new CustomException(ErrorCode.INVALID_REQUEST,"자료 정보와 원본 파일을 함께 보내 주세요.");
        try {
            return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(SiteMaterialResponse.from(
                    materials.register(actor,siteId,metadata.model(),file.getOriginalFilename(),file.getSize(),file)));
        } catch(IllegalArgumentException e) { throw new CustomException(ErrorCode.INVALID_REQUEST,e.getMessage()); }
    }
    @GetMapping("/api/v1/sites/{siteId}/materials")
    public ResponseEntity<List<SiteMaterialResponse>> list(@CurrentActor Actor actor,@PathVariable long siteId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(materials.list(actor,siteId).stream()
                .map(SiteMaterialResponse::from).toList());
    }
    @GetMapping("/api/v1/materials/{id}")
    public ResponseEntity<SiteMaterialResponse> read(@CurrentActor Actor actor,@PathVariable long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(SiteMaterialResponse.from(materials.read(actor,id)));
    }
    @PutMapping("/api/v1/materials/{id}/summary")
    public ResponseEntity<SiteMaterialResponse> replace(@CurrentActor Actor actor,@PathVariable long id,@RequestBody SummaryRequest body) {
        if(body==null || body.revision()==null || body.rows()==null || body.rows().stream().anyMatch(java.util.Objects::isNull))
            throw new CustomException(ErrorCode.INVALID_REQUEST,"현재 수정 번호와 요약표 행을 보내 주세요.");
        try {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(SiteMaterialResponse.from(
                    materials.replaceSummary(actor,id,body.revision(),body.rows().stream().map(RowRequest::model).toList())));
        } catch(IllegalArgumentException e) { throw new CustomException(ErrorCode.INVALID_REQUEST,e.getMessage()); }
    }
}
