package kr.terre.renewal.report;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import kr.terre.domain.assessment.application.AssessmentService;
import kr.terre.domain.disclosure.application.FrameworkService;
import kr.terre.domain.evidence.application.EvidenceReportQueryService;
import kr.terre.domain.evidence.application.MaterialAccessService;
import kr.terre.domain.organization.application.OrganizationService;
import kr.terre.domain.report.application.ReportItemQueryService;
import kr.terre.domain.report.model.IndicatorFulfillment.Status;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.renewal.report.dto.Coverage;
import kr.terre.renewal.report.dto.EvidenceItem;
import kr.terre.renewal.report.dto.IndicatorRow;
import kr.terre.renewal.report.dto.ReportScope;
import kr.terre.renewal.security.Actor;
import kr.terre.renewal.security.CurrentUser;
import kr.terre.renewal.material.MaterialEvidenceService;
import kr.terre.renewal.material.MaterialEvidenceService.Source;
import kr.terre.renewal.material.MaterialEvidenceService.SourceKey;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Canonical renewal response shapes over the team's existing fulfillment engine and stored evidence. */
@Service("renewalReportCoverageService")
public class CoverageService {
    private final CurrentUser current;
    private final ReportItemQueryService reports;
    private final EvidenceReportQueryService evidence;
    private final FrameworkService frameworks;
    private final SiteAccess sites;
    private final OrganizationService organizations;
    private final MaterialAccessService materialAccess;
    private final AssessmentService assessments;
    private final kr.terre.domain.disclosure.application.OrgFrameworkSelectionService selections;
    private final MaterialEvidenceService materialEvidence;

    public CoverageService(CurrentUser current, ReportItemQueryService reports, EvidenceReportQueryService evidence,
                           FrameworkService frameworks, SiteAccess sites, OrganizationService organizations,
                           MaterialAccessService materialAccess, AssessmentService assessments,
                           kr.terre.domain.disclosure.application.OrgFrameworkSelectionService selections,
                           MaterialEvidenceService materialEvidence) {
        this.current = current; this.reports = reports; this.evidence = evidence; this.frameworks = frameworks;
        this.sites = sites; this.organizations = organizations; this.materialAccess = materialAccess;
        this.assessments = assessments;
        this.selections=selections;
        this.materialEvidence=materialEvidence;
    }

    public long targetOrg(Actor actor, Long orgId) {
        if(actor==null || (actor.isCorp() && actor.orgId()==null)) throw new CustomException(ErrorCode.FORBIDDEN);
        Long target = "CORP".equals(actor.role()) ? actor.orgId() : orgId;
        if (target == null || organizations.nameOf(target).isEmpty())
            throw new CustomException(ErrorCode.INVALID_REQUEST, "기업을 먼저 골라 주세요.");
        return target;
    }

    public List<IndicatorRow> indicators(long orgId, String framework) { return indicators(orgId, framework, null); }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<IndicatorRow> indicators(long orgId, String framework, Long siteId) {
        return indicators(current.actor(), orgId, framework, siteId);
    }

    public List<IndicatorRow> indicators(Actor actor, long orgId, String framework, Long siteId) {
        long target = targetOrg(actor, orgId);
        var teamActor = actor.toNative();
        var items = reports.items(teamActor, framework, target, siteId, null);
        var stored = evidence.evidenceOf(target, framework).stream()
                .filter(e -> e.current() && (siteId == null || e.siteId() == null || siteId.equals(e.siteId())))
                .filter(e -> e.uploadId() == null
                        || materialAccess.canReadReportEvidence(teamActor, target, e.siteId(), e.indicatorId(), e.uploadId(), e.updatedAt())).toList();
        var names = sites.sitesOf(target).stream().collect(java.util.stream.Collectors.toMap(SiteAccess.SiteRef::id, SiteAccess.SiteRef::name));
        var sources = materialEvidence.sources(actor, target, framework, stored).stream()
                .collect(java.util.stream.Collectors.toMap(Source::key, s -> s));
        return items.stream().map(item -> row(item, stored, names, sources)).toList();
    }

    public Coverage coverage(long orgId, String framework) { return coverage(current.actor(), orgId, framework, null); }

    public Coverage coverage(Actor actor, long orgId, String framework, Long siteId) {
        var s = reports.summary(actor.toNative(), framework, targetOrg(actor, orgId), siteId);
        return new Coverage(s.frameworkCode(), Math.toIntExact(s.totalItems()), s.evidenceClassCounts(),
                s.totalItems() == 0 ? 0 : Math.round(s.met() * 100.0 / s.totalItems()), s.met(), s.explained(), s.frameworkName());
    }

    public List<Coverage> coverageByFramework(long orgId, Long siteId) {
        Actor actor = current.actor();
        return coverageByFramework(actor,orgId,siteId);
    }

    public List<Coverage> coverageByFramework(Actor actor,Long orgId,Long siteId) {
        long target=siteId==null?targetOrg(actor,orgId):sites.headerOf(actor.toNative(),siteId).orgId();
        var chosen=selections.frameworks(actor.toNative(),target);
        List<String> codes=chosen.isEmpty()?frameworks.findAll().stream().map(f->f.code()).toList():chosen.stream().map(f->f.code()).toList();
        return codes.stream().map(code->coverage(actor,target,code,siteId)).toList();
    }

    public ReportScope scope(long orgId, Long siteId) {
        Actor actor = current.actor();
        long target = targetOrg(actor, orgId);
        if (siteId == null) return ReportScope.organization(sites.sitesOf(target).size());
        var s = sites.headerOf(actor.toNative(), siteId);
        if (s.orgId() != target) throw new CustomException(ErrorCode.SITE_NOT_FOUND);
        return ReportScope.site(siteId, s.name(), assessments.latest(actor.toNative(), siteId).filter(a -> !a.stale()).isPresent());
    }

    static IndicatorRow row(ReportItemQueryService.Item item, List<EvidenceReportQueryService.EvidenceItem> all,
                            Map<Long, String> siteNames) {
        return row(item, all, siteNames, Map.of());
    }

    static IndicatorRow row(ReportItemQueryService.Item item, List<EvidenceReportQueryService.EvidenceItem> all,
                            Map<Long, String> siteNames, Map<SourceKey, Source> sources) {
        var rows = new ArrayList<EvidenceItem>();
        for (var e : all) {
            if (e.indicatorId() != item.indicatorId()) continue;
            String valueText=e.valueText(),sourceLabel=e.sourceLabel();
            if("assessment".equals(e.originKey())) {
                // Native Item/SiteView is the public, plan-filtered projection. Never reintroduce raw locked issue names.
                var visible=e.siteId()==null?item.evidence():item.sites().stream().filter(s->e.siteId().equals(s.siteId()))
                        .map(ReportItemQueryService.SiteView::evidence).filter(Objects::nonNull).findFirst().orElse(null);
                if(visible==null) continue;
                valueText=visible.valueText();sourceLabel=visible.sourceLabel();
            }
            long key = Integer.toUnsignedLong(Objects.hash(item.indicatorId(), e.siteId(), e.originKey(), e.uploadId()));
            Source source = "manual".equals(e.originKey()) && e.uploadId() != null
                    ? sources.get(new SourceKey(e.indicatorId(), e.siteId(), e.uploadId())) : null;
            rows.add(new EvidenceItem(key, e.siteId(), siteNames.get(e.siteId()), valueText, e.sourceKind(),
                    sourceLabel, null, e.verification(), e.fileName(), e.uploadId(), e.originKey(),
                    e.updatedAt() == null ? null : e.updatedAt().toString(), e.valueNum(), e.unit(),
                    source == null ? null : source.materialId(), source == null ? null : source.materialFileId(),
                    source == null ? null : source.materialRevisionNo(), source == null ? null : source.pageRef()));
        }
        return new IndicatorRow(item.indicatorId(), item.code(), item.name(), item.pillar(), item.rule(), item.evidenceClass(),
                hint(item), item.guide(), List.copyOf(rows), item.disclosureCode(), item.disclosureName(), null,
                item.leapStage(), item.inputType(), item.supplyChannel(), item.mvpScope(), item.status() == Status.FULFILLED,
                item.status().name(), explanation(item.explanation()), item.siteScoped(), item.sites().stream()
                        .map(s -> new IndicatorRow.SiteState(s.siteId(), s.siteName(), s.status() == Status.FULFILLED,
                                s.status().name(), explanation(s.explanation()))).toList());
    }

    private static String hint(ReportItemQueryService.Item item) {
        if(item.status()==Status.EXPLAINED)return "사유를 적어 설명 완료";
        boolean done=item.status()==Status.FULFILLED;
        return switch(Objects.toString(item.rule(),"corp")) {
            case "map" -> done?"위치 분석으로 자동 작성":"필요한 위치 자료를 확보하고 현재 사업장 정보로 진단하면 채워집니다";
            case "diag" -> done?"진단 결과로 자동 작성":"사업장을 진단하면 채워집니다";
            case "site" -> done?"사업장 등록 값으로 작성":"사업장 위치 · 면적을 등록하고 진단하면 채워집니다";
            case "monitor" -> done?"모니터링 측정값으로 작성":"실행 프로젝트 · 모니터링으로 채웁니다";
            default -> done?"입력 완료":switch(Objects.toString(item.inputType(),"text")) {
                case "number"->"기업이 숫자로 입력합니다";case "file"->"기업이 근거 파일을 첨부합니다";default->"기업이 직접 입력합니다";
            };
        };
    }

    static IndicatorRow.Explanation explanation(ReportItemQueryService.ExplanationView e) {
        return e == null ? null : new IndicatorRow.Explanation(e.kind(), e.reason(), e.plan(), e.estimateValue(),
                e.updatedAt() == null ? null : e.updatedAt().toString(), e.method(), e.assumption());
    }
}
