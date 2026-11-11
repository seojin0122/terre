package kr.terre.domain.report.application;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import kr.terre.domain.assessment.application.AssessmentService;
import kr.terre.domain.assessment.application.AssessmentSpeciesEvidenceService;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.organization.application.OrganizationService;
import kr.terre.domain.reference.application.CurrentReferenceVersions;
import kr.terre.domain.reference.application.DataSourceQueryService;
import kr.terre.domain.reference.application.IndustryClassificationView;
import kr.terre.domain.reference.application.IndustryQueryService;
import kr.terre.domain.region.application.RegionReference;
import kr.terre.domain.region.application.RegionReferenceService;
import kr.terre.domain.report.model.IndicatorFulfillment.Status;
import kr.terre.domain.report.model.ReportConflictNotice;
import kr.terre.domain.report.model.ReportLeapSummary;
import kr.terre.domain.report.model.ReportSnapshotSource;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 59·84의 공통 판정과 저장된 유효 진단을 같은 읽기 시점으로 모은다. 현재 값으로 과거 결과를 복원하지 않는다. */
@Service
@RequiredArgsConstructor
public class ReportSnapshotCaptureService implements ReportSnapshotSource {
    private final ReportItemQueryService reports;
    private final OrganizationService organizations;
    private final SiteAccess sites;
    private final AssessmentService assessments;
    private final AssessmentSpeciesEvidenceService species;
    private final IndustryQueryService industries;
    private final CurrentReferenceVersions references;
    private final RegionReferenceService regions;
    private final DataSourceQueryService dataSources;

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> capture(long orgId, String framework, Long siteId, Viewer viewer) {
        return captureScoped(orgId,framework,siteId,viewer,null);
    }

    /** Explicit report scope is independent of the optional site used for a map attachment. */
    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String,Object> captureScoped(long orgId,String framework,Long siteId,Viewer viewer,Long scopeSiteId) {
        Actor actor = actor(viewer, orgId);
        if (siteId != null && !sites.belongsToOrg(siteId, orgId)) throw new CustomException(ErrorCode.SITE_NOT_FOUND);
        if(scopeSiteId!=null && !sites.belongsToOrg(scopeSiteId,orgId)) throw new CustomException(ErrorCode.SITE_NOT_FOUND);
        String orgName = organizations.nameOf(orgId).orElseThrow(() -> new CustomException(ErrorCode.INVALID_REQUEST));
        var summary = reports.summary(actor, framework, orgId, scopeSiteId);
        var items = reports.items(actor, framework, orgId, scopeSiteId, null);
        // LEAP은 출력 기준이 GRI 등이어도 TNFD의 같은 판정 결과를 사용한다.
        var tnfd = "TNFD".equals(framework) ? items : reports.items(actor, "TNFD", orgId, scopeSiteId, null);
        var profiles = sites.sitesOf(orgId).stream().filter(s->scopeSiteId==null || s.id()==scopeSiteId)
                .map(s -> sites.exportProfile(actor, s.id())).toList();
        var regionCodes = profiles.stream().map(SiteAccess.ExportProfile::regionCode).filter(Objects::nonNull).distinct().toList();
        var hierarchy = regionCodes.isEmpty() ? Map.<String, kr.terre.domain.region.application.RegionReference>of()
                : regions.hierarchies(regionCodes);
        List<Map<String, Object>> siteRows = new ArrayList<>();
        for (var profile : profiles) {
            var region = profile.regionCode() == null ? null : hierarchy.get(profile.regionCode());
            siteRows.add(site(actor, profile, regionName(region, profile.regionCode())));
        }
        var counts = new LinkedHashMap<String, Object>();
        for (String kind : List.of("SECURED", "OBTAINABLE", "CORP_INPUT")) {
            counts.put(kind, summary.evidenceClassCounts().getOrDefault(kind, 0L));
        }
        var versions = references.allActive().stream().map(v -> row("id", v.id(), "kind", v.kind(), "label", v.label(),
                "dataVersion", v.dataVersion(), "refDate", text(v.refDate()), "uploadedAt", text(v.uploadedAt()))).toList();
        var snapshot = row("generatedAt", OffsetDateTime.now().toString(), "org", row("id", orgId, "name", orgName),
                "framework", row("code", summary.frameworkCode(), "name", summary.frameworkName(), "version", summary.frameworkVersion()),
                "coverage", row("total", summary.totalItems(), "fulfilled", summary.met(), "explained", summary.explained(),
                        "counts", counts, "pct", summary.responseRate() == null ? null : summary.responseRate() * 100),
                "indicators", items.stream().map(ReportSnapshotCaptureService::indicator).toList(),
                "sites", siteRows, "tableVersions", versions,
                "leap", ReportLeapSummary.create(tnfd.stream().map(i -> new ReportLeapSummary.Indicator(
                        i.leapStage(), i.disclosureCode(), i.status() == Status.FULFILLED)).toList(),
                        profiles.stream().map(SiteAccess.ExportProfile::areaHa).toList()));
        if (siteId != null) snapshot.put("site", siteRows.stream().filter(s -> Objects.equals(s.get("id"), siteId)).findFirst().orElseThrow());
        snapshot.put("conflictNotice", ReportConflictNotice.snapshot());
        var sources = new LinkedHashSet<String>();
        collectSources(snapshot, sources);
        // 생성 시점의 출처 목록이며 과거 진단에 실제 적용된 판본을 소급해서 주장하지 않는다.
        var catalog = dataSources.all();
        snapshot.put("referenceSourcesAtExport", catalog.stream().map(s -> row("code", s.code(), "name", s.name(),
                "provider", s.provider(), "license", s.license(), "asOf", s.asOf(), "usedFor", s.usedFor(), "url", s.url())).toList());
        sources.add("생성 시점 참고자료 목록입니다. 진단 당시 판본은 각 사업장에 저장된 진단 근거를 따릅니다.");
        if (catalog.isEmpty()) sources.add("등록된 참고자료 출처 정보가 없습니다.");
        for (var s : catalog) sources.add("생성 시점 참고자료 [" + s.code() + "]: " + s.name() + " / 제공: " + s.provider()
                + " / 이용 조건: " + s.license() + (s.asOf() == null ? "" : " / 기준: " + s.asOf())
                + (s.usedFor() == null ? "" : " / 용도: " + s.usedFor()) + (s.url() == null ? "" : " / " + s.url()));
        snapshot.put("sources", List.copyOf(sources));
        return snapshot;
    }

    private Map<String, Object> site(Actor actor, SiteAccess.ExportProfile p, String regionName) {
        var out = row("id", p.id(), "name", p.name(), "orgId", p.orgId(), "region", regionName, "regionCode", p.regionCode(),
                "area_ha", p.areaHa(), "industryCode", p.industryCode(), "energySource", p.energySource(),
                "processText", p.processText(), "scaleText", p.scaleText(), "materialText", p.materialText(), "activityNote", p.activityNote(),
                "lat", p.lat(), "lng", p.lng(), "boundary", p.boundary() == null ? null : row("type", "MultiPolygon", "coordinates", p.boundary()));
        out.put("industry", p.industryCode() == null ? null : industries.nameOf(p.industryCode()).orElse(p.industryCode()));
        out.put("industryMappingAtExport", industries.classificationOf(p.industryCode())
                .map(IndustryClassificationView::industryMapping).map(ReportSnapshotCaptureService::mapping).orElse(null));
        var latest = assessments.latest(actor, p.id());
        if (latest.isEmpty() || latest.get().stale()) {
            out.put("pressures", null);
            out.put("diagnosisNotice", latest.isEmpty() ? "아직 진단하지 않은 사업장입니다. 기본 정보만 포함했습니다."
                    : "입력이 변경된 과거 진단은 제외했습니다. 다시 진단하면 결과를 포함할 수 있습니다.");
            return out;
        }
        var a = latest.get();
        var result = map(a.resultSnapshot());
        var spatial = map(a.spatial());
        var summary = map(a.summary());
        var issueSummary = map(summary.get("issues"));
        var mappingAtAssessment = map(summary.get("industry")).get("industryMapping");
        if (mappingAtAssessment == null) mappingAtAssessment = map(a.input()).get("industryMapping");
        out.putAll(row("assessmentId", a.id(), "assessedAt", a.createdAt().toString(), "assessmentInput", a.input(),
                "summary", a.summary(), "spatial", a.spatial(), "industryMappingAtAssessment", mappingAtAssessment,
                "assessmentTableVersions", result.get("tableVersions"), "location_level", spatial.get("locationLevel"),
                "priority_first", issueSummary.get("first"), "priority_check", issueSummary.get("check"),
                "protectedLayer", firstValue(summary, spatial, "protectedLayerAvailable", Boolean.class),
                "protectedWithinCore", firstValue(summary, spatial, "protectedWithinCore", Number.class),
                "nearestSensitiveAreaM", spatial.get("nearestSensitiveAreaM"), "protectedAreas", null));
        // 압력·이슈를 새로 계산하지 않고, 보존되지 않은 당시 결과는 null로 남긴다.
        out.put("pressures", result.get("pressures"));
        if (!(result.get("pressures") instanceof List<?>)) out.put("diagnosisNotice", "이 진단에는 당시 상세 결과가 저장되지 않았습니다.");
        var issues = new ArrayList<Map<String, Object>>();
        int rank = 0;
        for (var issue : maps(result.get("issues"))) {
            rank++;
            if (!"NOT_RELEVANT".equals(issue.get("group"))) {
                var copy = new LinkedHashMap<>(issue);
                copy.put("rank", rank);
                issues.add(copy);
            }
        }
        out.put("issues", result.get("issues") instanceof List<?> ? issues : null);
        out.put("actions", result.get("recommendations") instanceof List<?> ? maps(result.get("recommendations")).stream()
                .map(r -> row("code", r.get("activityCode"), "name", r.get("name"), "group_name", r.get("groupName"),
                        "mitigation_step", r.get("mitigationStep"), "difficulty", r.get("difficulty"),
                        "expected_effect", r.get("effect"), "source", r.get("source"))).toList() : null);
        Integer coreM = spatial.get("coreRadiusM") instanceof Number n ? n.intValue() : null;
        out.put("coreKm", coreM == null ? null : BigDecimal.valueOf(coreM).movePointLeft(3));
        var frozenSpecies = species.exportView(actor, a.id(), coreM);
        out.put("speciesSnapshotStatus", frozenSpecies.snapshotStatus());
        out.put("species", frozenSpecies.species() == null ? null : frozenSpecies.species().stream().map(s -> row(
                "ktsn", s.ktsn(), "name", s.name(), "scientificName", s.scientificName(), "taxonGroup", s.taxonGroup(),
                "grade", s.grade(), "source", s.source(), "confidence", s.confidence(), "verification", s.verification())).toList());
        return out;
    }

    private static Map<String, Object> indicator(ReportItemQueryService.Item i) {
        List<Map<String, Object>> evidence = new ArrayList<>();
        if (i.evidence() != null) evidence.add(evidence(i.evidence(), null, null));
        var siteRows = i.sites().stream().map(s -> {
            if (s.evidence() != null) evidence.add(evidence(s.evidence(), s.siteId(), s.siteName()));
            return row("siteId", s.siteId(), "siteName", s.siteName(), "status", s.status().name(),
                    "fulfilled", s.status() == Status.FULFILLED, "explanation", explanation(s.explanation()));
        }).toList();
        return row("indicatorId", i.indicatorId(), "code", i.code(), "name", i.name(), "pillar", i.pillar(),
                "state", i.evidenceClass(), "status", i.status().name(), "fulfilled", i.status() == Status.FULFILLED,
                "guide", i.guide(), "hint", i.guide(), "disclosureCode", i.disclosureCode(), "disclosureName", i.disclosureName(),
                "leapStage", i.leapStage(), "inputType", i.inputType(), "siteScoped", i.siteScoped(),
                "evidence", evidence, "explanation", explanation(i.explanation()), "sites", siteRows);
    }

    private static Map<String, Object> evidence(ReportItemQueryService.EvidenceView e, Long siteId, String siteName) {
        return row("siteId", siteId, "siteName", siteName, "valueText", e.valueText(), "valueNum", e.valueNum(),
                "unit", e.unit(), "sourceKind", e.sourceKind(), "sourceLabel", e.sourceLabel(), "verification", e.verification(),
                "uploadId", e.uploadId(), "fileName", e.fileName(), "updatedAt", text(e.updatedAt()));
    }

    private static Map<String, Object> explanation(ReportItemQueryService.ExplanationView e) {
        return e == null ? null : row("kind", e.kind(), "reason", e.reason(), "plan", e.plan(), "estimateValue", e.estimateValue(),
                "method", e.method(), "assumption", e.assumption(), "updatedAt", text(e.updatedAt()));
    }

    private static Map<String, Object> mapping(IndustryClassificationView.IndustryMappingView m) {
        return row("edition", m.edition(), "status", m.status(), "mappedCode", m.mappedCode(),
                "requiresActivityDetail", m.requiresActivityDetail(), "candidates", m.candidates().stream()
                        .map(c -> row("code", c.code(), "title", c.title())).toList(),
                "provenance", row("versionId", m.provenance().versionId(), "label", m.provenance().label(),
                        "fileSha256", m.provenance().fileSha256(), "sources", m.provenance().sources()));
    }

    private static Actor actor(Viewer viewer, long orgId) {
        if (viewer == null || viewer.role() == null) throw new CustomException(ErrorCode.FORBIDDEN);
        final MemberRole role;
        try { role = MemberRole.valueOf(viewer.role()); } catch (IllegalArgumentException invalid) { throw new CustomException(ErrorCode.FORBIDDEN); }
        if (role == MemberRole.CORP && !Objects.equals(viewer.orgId(), orgId)) throw new CustomException(ErrorCode.REPORT_EXPORT_NOT_FOUND);
        return new Actor(viewer.memberId(), role, viewer.orgId());
    }

    private static String text(Object value) { return value == null ? null : value.toString(); }

    /** full_name과 짧은 동 이름을 모두 받아, 상위 주소와 겹치는 접두 부분은 한 번만 보존한다. */
    private static String regionName(RegionReference region, String fallback) {
        if (region == null) return fallback;
        List<String> parts = new ArrayList<>();
        for (String name : new String[]{region.sidoName(), region.sggName(), region.regionName()}) {
            if (name == null || name.isBlank()) continue;
            List<String> next = List.of(name.strip().split("\\s+"));
            int shared = Math.min(parts.size(), next.size());
            while (shared > 0 && !parts.subList(parts.size() - shared, parts.size()).equals(next.subList(0, shared))) shared--;
            parts.addAll(next.subList(shared, next.size()));
        }
        return parts.isEmpty() ? fallback : String.join(" ", parts);
    }

    /** 프런트 진단 응답과 같이 요약을 우선하고, 이전 저장 형식의 공간 값도 그대로 읽는다. */
    private static <T> T firstValue(Map<String, Object> summary, Map<String, Object> spatial, String key, Class<T> type) {
        Object value = summary.get(key);
        if (!type.isInstance(value)) value = spatial.get(key);
        return type.isInstance(value) ? type.cast(value) : null;
    }
    private static Map<String, Object> row(Object... values) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < values.length; i += 2) result.put((String) values[i], values[i + 1]);
        return result;
    }
    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) { return value instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of(); }
    private static List<Map<String, Object>> maps(Object value) {
        return value instanceof List<?> list ? list.stream().filter(Map.class::isInstance).map(ReportSnapshotCaptureService::map).toList() : List.of();
    }
    private static void collectSources(Object value, LinkedHashSet<String> out) {
        if (value instanceof Map<?, ?> map) {
            map.forEach((key, item) -> {
                if (("source".equals(key) || "sourceLabel".equals(key) || "label".equals(key)) && item instanceof String s && !s.isBlank()) out.add(s);
                if ("sources".equals(key) && item instanceof Map<?, ?> sources) sources.forEach((k, v) -> { if (v != null) out.add(k + ": " + v); });
                collectSources(item, out);
            });
        } else if (value instanceof List<?> list) list.forEach(item -> collectSources(item, out));
    }
}
