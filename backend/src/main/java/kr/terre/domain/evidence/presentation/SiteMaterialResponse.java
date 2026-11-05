package kr.terre.domain.evidence.presentation;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import kr.terre.domain.evidence.application.SiteMaterialService;
import kr.terre.domain.evidence.model.SurveySummary;

public record SiteMaterialResponse(long id,long orgId,long siteId,long uploadId,String type,Integer reportYear,
        String surveyYearLabel,LocalDate referenceDate,String reportScope,Integer pageCount,long revision,
        OffsetDateTime createdAt,OffsetDateTime updatedAt,List<Row> rows) {
    public record Row(String item,String period,Integer baselineYear,String baselineValue,String currentValue,
            String unit,String compliance,String measures,String method,int sourcePage) {
        static Row from(SurveySummary r) { return new Row(r.item(),r.period(),r.baselineYear(),r.baselineValue(),
                r.currentValue(),r.unit(),r.compliance(),r.measures(),r.method(),r.sourcePage()); }
    }
    public static SiteMaterialResponse from(SiteMaterialService.View view) {
        var m=view.material();
        return new SiteMaterialResponse(m.id(),m.orgId(),m.siteId(),m.uploadId(),m.type().name(),m.reportYear(),
                m.surveyYearLabel(),m.referenceDate(),m.reportScope(),m.pageCount(),m.revision(),m.createdAt(),m.updatedAt(),
                view.rows().stream().map(Row::from).toList());
    }
}
