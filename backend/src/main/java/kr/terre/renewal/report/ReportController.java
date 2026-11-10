package kr.terre.renewal.report;

import java.util.List;
import kr.terre.domain.report.application.ReportCrosswalkService;
import kr.terre.renewal.report.dto.Coverage;
import kr.terre.renewal.report.dto.ReportSummary;
import kr.terre.renewal.security.CurrentUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController("renewalReportReportController")
@RequestMapping("/api/v1/renewal/reports")
public class ReportController {
    private final CurrentUser current;
    private final ReportService reports;
    private final ReportCrosswalkService crosswalk;
    private final CoverageService coverage;
    public ReportController(CurrentUser current, ReportService reports, ReportCrosswalkService crosswalk,CoverageService coverage) {
        this.current = current; this.reports = reports; this.crosswalk = crosswalk;this.coverage=coverage;
    }
    @GetMapping("/summary")
    public ReportSummary summary(@RequestParam String framework, @RequestParam(required=false) Long orgId,
                                 @RequestParam(required=false) Long scopeSiteId) {
        return reports.summary(current.actor(), framework, orgId, scopeSiteId);
    }
    @GetMapping("/coverage")
    public List<Coverage> coverage(@RequestParam(required=false) Long orgId, @RequestParam(required=false) Long siteId) {
        return reports.coverageByFramework(current.actor(), orgId, siteId);
    }
    @GetMapping("/crosswalk")
    public List<kr.terre.renewal.report.dto.CrosswalkRow> crosswalk(@RequestParam(required=false) Long orgId,
                                                    @RequestParam(required=false) Long scopeSiteId) {
        var actor=current.actor();long org=coverage.targetOrg(actor,orgId);coverage.scope(org,scopeSiteId);
        var rows=crosswalk.tableScoped(actor.toNative(),org,scopeSiteId);
        java.util.Map<Long,String> states=new java.util.HashMap<>();
        rows.stream().map(ReportCrosswalkService.Row::framework).distinct().forEach(fw->
                coverage.indicators(actor,org,fw,scopeSiteId).forEach(i->states.put(i.indicatorId(),i.status())));
        return rows.stream().map(r->new kr.terre.renewal.report.dto.CrosswalkRow(r.indicatorId(),r.framework(),r.code(),r.name(),r.disclosureCode(),
                r.rule(),r.inputType(),r.siteScoped(),states.get(r.indicatorId()),r.crosswalk(),r.links().stream().map(l->
                new kr.terre.renewal.report.dto.CrosswalkRow.Link(l.indicatorId(),l.framework(),l.code(),l.name(),l.disclosureCode(),l.rule(),l.inputType(),l.siteScoped(),states.get(l.indicatorId())))
                .toList(),r.unresolved(),r.hasInput())).toList();
    }
}
