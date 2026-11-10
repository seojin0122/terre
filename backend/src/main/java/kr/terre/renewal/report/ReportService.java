package kr.terre.renewal.report;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import kr.terre.domain.disclosure.application.FrameworkService;
import kr.terre.domain.report.application.ReportItemQueryService;
import kr.terre.domain.report.application.ReportSnapshotCaptureService;
import kr.terre.domain.report.model.ReportLeapSummary;
import kr.terre.domain.report.model.ReportSnapshotSource;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.renewal.report.dto.Coverage;
import kr.terre.renewal.report.dto.Leap;
import kr.terre.renewal.report.dto.ReportSummary;
import kr.terre.renewal.security.Actor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service("renewalReportReportService")
public class ReportService {
    private final CoverageService coverage;
    private final FrameworkService frameworks;
    private final SiteAccess sites;
    private final ReportItemQueryService nativeReports;
    private final ReportSnapshotCaptureService nativeSnapshot;
    private final ObjectMapper json;

    public ReportService(CoverageService coverage, FrameworkService frameworks, SiteAccess sites,
                         ReportItemQueryService nativeReports, ReportSnapshotCaptureService nativeSnapshot, ObjectMapper json) {
        this.coverage = coverage; this.frameworks = frameworks; this.sites = sites;
        this.nativeReports = nativeReports; this.nativeSnapshot = nativeSnapshot; this.json = json;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ReportSummary summary(Actor actor, String framework, Long orgId, Long scopeSiteId) {
        long target = coverage.targetOrg(actor, orgId);
        var fw = frameworks.find(framework).orElseThrow(() -> new CustomException(ErrorCode.FRAMEWORK_NOT_FOUND));
        var scope = coverage.scope(target, scopeSiteId);
        var c = coverage.coverage(actor, target, framework, scopeSiteId);
        var rows = coverage.indicators(actor, target, framework, scopeSiteId);
        var tnfd = "TNFD".equals(framework) ? rows : coverage.indicators(actor, target, "TNFD", scopeSiteId);
        var areas = sites.sitesOf(target).stream().filter(s -> scopeSiteId == null || s.id() == scopeSiteId)
                .map(s -> sites.exportProfile(actor.toNative(), s.id()).areaHa()).toList();
        var leap = json.convertValue(ReportLeapSummary.create(tnfd.stream().map(i ->
                new ReportLeapSummary.Indicator(i.leapStage(), i.disclosureCode(), i.fulfilled())).toList(), areas), Leap.class);
        return new ReportSummary(c, fw.version(), rows, leap, "대응률 = 충족된 근거항목 ÷ 전체 근거항목 (공시 통과 확률이 아니라 근거 준비 수준입니다. 설명 완료는 따로 세요)", scope);
    }

    public List<Coverage> coverageByFramework(Actor actor, Long orgId, Long siteId) {
        return coverage.coverageByFramework(actor,orgId,siteId);
    }

    /** Reuse existing frozen diagnosis/source capture, then replace only the explicitly requested report scope. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    @SuppressWarnings("unchecked")
    public Map<String, Object> snapshot(Actor actor, String framework, Long orgId, Long scopeSiteId, Long mapSiteId) {
        long target = coverage.targetOrg(actor, orgId);
        ReportSummary view = summary(actor, framework, target, scopeSiteId);
        var baseline = nativeSnapshot.captureScoped(target, framework, mapSiteId,
                new ReportSnapshotSource.Viewer(actor.userId(), actor.role(), actor.orgId()),scopeSiteId);
        var snapshot = new LinkedHashMap<>(baseline);
        snapshot.put("scope", json.convertValue(view.scope(), Map.class));
        snapshot.put("coverage", json.convertValue(view.coverage(), Map.class));
        snapshot.put("indicators", view.indicators().stream().map(i -> json.convertValue(i, Map.class)).toList());
        snapshot.put("leap", json.convertValue(view.leap(), Map.class));
        if (scopeSiteId != null) {
            var all = (List<Map<String, Object>>) snapshot.get("sites");
            snapshot.put("sites", all.stream().filter(s -> s.get("id") instanceof Number n && n.longValue() == scopeSiteId).toList());
        }
        // Do not retain attribution collected from evidence or sites outside the selected report scope.
        var sources=new java.util.LinkedHashSet<String>();
        // captureScoped already limited the native source collection to this scope and formatted the source catalog
        // (provider, license, reference date, purpose, URL). Keep those frozen attribution strings intact.
        if(baseline.get("sources") instanceof List<?> nativeSources) nativeSources.stream().filter(String.class::isInstance)
                .map(String.class::cast).forEach(sources::add);
        collectSources(snapshot.get("indicators"),sources);collectSources(snapshot.get("sites"),sources);
        snapshot.put("sources",List.copyOf(sources));
        return snapshot;
    }
    private static void collectSources(Object value,java.util.Set<String> out){
        if(value instanceof Map<?,?> map) map.forEach((key,item)->{
            if(("source".equals(key) || "sourceLabel".equals(key) || "label".equals(key)) && item instanceof String text && !text.isBlank()) out.add(text);
            collectSources(item,out);
        }); else if(value instanceof List<?> list) list.forEach(item->collectSources(item,out));
    }
}
