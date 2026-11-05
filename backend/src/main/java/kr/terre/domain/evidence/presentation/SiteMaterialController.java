package kr.terre.domain.evidence.presentation;

import java.time.LocalDate;
import java.math.BigDecimal;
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
    public record MetadataRequest(SiteMaterial.Type type,BigDecimal reportYear,String surveyYearLabel,
            LocalDate referenceDate,String reportScope) {
        SiteMaterial.Metadata model() { return new SiteMaterial.Metadata(type,reportYear==null?null:exactInt(reportYear),surveyYearLabel,referenceDate,reportScope); }
    }
    public record RowRequest(String item,String period,BigDecimal baselineYear,String baselineValue,String currentValue,
            String unit,String compliance,String measures,String method,BigDecimal sourcePage) {
        SurveySummary model() { return new SurveySummary(item,period,baselineYear==null?null:exactInt(baselineYear),baselineValue,currentValue,unit,
                compliance,measures,method,sourcePage==null?0:exactInt(sourcePage)); }
    }
    public record SummaryRequest(BigDecimal revision,List<RowRequest> rows) {}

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
                    materials.replaceSummary(actor,id,exactLong(body.revision()),body.rows().stream().map(RowRequest::model).toList())));
        } catch(IllegalArgumentException e) { throw new CustomException(ErrorCode.INVALID_REQUEST,e.getMessage()); }
    }

    // HTTP 정수 변환에서 소수부가 버려지기 전에 원래 수치를 정확하게 검사한다.
    private static int exactInt(BigDecimal value) {
        try { return value.intValueExact(); }
        catch(ArithmeticException invalid) { throw new CustomException(ErrorCode.INVALID_REQUEST,"연도와 원문 쪽은 정수 범위로 보내 주세요."); }
    }

    private static long exactLong(BigDecimal value) {
        try { return value.longValueExact(); }
        catch(ArithmeticException invalid) { throw new CustomException(ErrorCode.INVALID_REQUEST,"수정 번호는 정수 범위로 보내 주세요."); }
    }
}
