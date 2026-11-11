package kr.terre.domain.report.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import kr.terre.domain.assessment.application.AssessmentService;
import kr.terre.domain.assessment.application.AssessmentService.AssessmentView;
import kr.terre.domain.assessment.application.AssessmentSpeciesEvidenceService;
import kr.terre.domain.assessment.application.AssessmentSpeciesEvidenceService.ExportView;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.organization.application.OrganizationService;
import kr.terre.domain.reference.application.CurrentReferenceVersions;
import kr.terre.domain.reference.application.DataSourceQueryService;
import kr.terre.domain.reference.application.IndustryClassificationView;
import kr.terre.domain.reference.application.IndustryQueryService;
import kr.terre.domain.region.application.RegionReference;
import kr.terre.domain.region.application.RegionReferenceService;
import kr.terre.domain.report.model.IndicatorFulfillment.Status;
import kr.terre.domain.report.model.ReportSnapshotSource.Viewer;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.domain.site.application.SiteAccess.ExportProfile;
import kr.terre.domain.site.application.SiteAccess.SiteRef;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** DB 판정 자체보다 수집기가 실제 요청자·전체 모집단·저장 당시 결과를 사용하는 경계를 검사한다. */
@ExtendWith(MockitoExtension.class)
class ReportSnapshotCaptureServiceTest {
    private static final long ORG = 10L;
    private static final Actor CORP = new Actor(1L, MemberRole.CORP, ORG);
    private static final OffsetDateTime TIME = OffsetDateTime.parse("2026-11-04T12:34:56+09:00");
    @Mock ReportItemQueryService reports;
    @Mock OrganizationService organizations;
    @Mock SiteAccess sites;
    @Mock AssessmentService assessments;
    @Mock AssessmentSpeciesEvidenceService species;
    @Mock IndustryQueryService industries;
    @Mock CurrentReferenceVersions references;
    @Mock RegionReferenceService regions;
    @Mock DataSourceQueryService dataSources;
    private ReportSnapshotCaptureService service;

    @BeforeEach
    void setUp() {
        service = new ReportSnapshotCaptureService(reports, organizations, sites, assessments, species,
                industries, references, regions, dataSources);
    }

    @Test
    void corpCannotCaptureAnotherCompanyEvenWhenASiteIsSpecified() {
        assertThatThrownBy(() -> service.capture(20L, "TNFD", 200L, viewer(CORP)))
                .isInstanceOfSatisfying(CustomException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.REPORT_EXPORT_NOT_FOUND));
        verifyNoInteractions(reports, organizations, sites, assessments, species, industries, references, regions, dataSources);
    }

    @ParameterizedTest
    @EnumSource(value = MemberRole.class, names = {"CONSULTANT", "ADMIN"})
    void staffActorIsPreservedThroughEveryPublicQuery(MemberRole role) {
        Actor staff = new Actor(99L, role, null);
        prepare(staff, "TNFD", List.of());
        withSite(staff, profile(100L, null));
        when(assessments.latest(staff, 100L)).thenReturn(Optional.of(assessment(100L, Map.of(), Map.of())));
        when(species.exportView(staff, 1100L, 5000)).thenReturn(new ExportView("RECORDED", List.of()));

        Map<String, Object> snapshot = service.capture(ORG, "TNFD", null, viewer(staff));

        assertThat(rows(snapshot.get("sites"))).hasSize(1);
        verify(reports).summary(staff, "TNFD", ORG, null);
        verify(reports).items(staff, "TNFD", ORG, null, null);
        verify(sites).exportProfile(staff, 100L);
        verify(assessments).latest(staff, 100L);
        verify(species).exportView(staff, 1100L, 5000);
        verifyNoInteractions(regions);
    }

    @Test
    void griExportKeepsGriItemsButBuildsLeapFromTnfd() {
        prepare(CORP, "GRI", List.of(item("GRI-only", "P", Status.FULFILLED)));
        when(sites.sitesOf(ORG)).thenReturn(List.of());
        when(reports.items(CORP, "TNFD", ORG, null, null)).thenReturn(List.of(
                item("TNFD-L", "L", Status.FULFILLED), item("TNFD-E", "E", Status.OPEN)));

        Map<String, Object> snapshot = service.capture(ORG, "GRI", null, viewer(CORP));

        assertThat(map(snapshot.get("framework")).get("code")).isEqualTo("GRI");
        assertThat(map(snapshot.get("conflictNotice"))).containsEntry("title", "이해상충 고지");
        assertThat(map(snapshot.get("conflictNotice")).get("body").toString())
                .contains("프로젝트도 판매합니다", "기업이 자유롭게 고를 수 있습니다");
        assertThat(rows(snapshot.get("indicators"))).extracting(i -> i.get("code")).containsExactly("GRI-only");
        List<Map<String, Object>> stages = rows(map(snapshot.get("leap")).get("stages"));
        assertThat(stages.get(0)).containsEntry("total", 1).containsEntry("fulfilled", 1)
                .containsEntry("disclosures", List.of("TNFD-L"));
        assertThat(stages.get(1)).containsEntry("total", 1).containsEntry("fulfilled", 0);
        assertThat(stages.get(3)).containsEntry("total", 0).containsEntry("fulfilled", 0);
        verify(reports).items(CORP, "TNFD", ORG, null, null);
    }

    @Test
    void staleAssessmentDoesNotReadHistoricalDetailsOrSpecies() {
        prepare(CORP, "TNFD", List.of());
        withSite(CORP, profile(100L, null));
        AssessmentView stale = mock(AssessmentView.class);
        when(stale.stale()).thenReturn(true);
        when(assessments.latest(CORP, 100L)).thenReturn(Optional.of(stale));

        Map<String, Object> snapshot = service.capture(ORG, "TNFD", null, viewer(CORP));

        Map<String, Object> site = rows(snapshot.get("sites")).get(0);
        assertThat(site).containsEntry("name", "사업장 100").containsEntry("region", null)
                .containsEntry("pressures", null);
        assertThat(site.get("diagnosisNotice")).asString().contains("과거 진단은 제외");
        assertThat(site).doesNotContainKeys("assessmentId", "issues", "actions", "species", "industryMappingAtAssessment");
        verify(stale).stale();
        verifyNoMoreInteractions(stale);
        verifyNoInteractions(species, regions);
    }

    @Test
    void currentAndAssessmentMappingsRemainSeparateAndNullRegionIsSafe() {
        prepare(CORP, "TNFD", List.of());
        when(sites.sitesOf(ORG)).thenReturn(List.of(new SiteRef(100L, "사업장 100"), new SiteRef(200L, "사업장 200")));
        when(sites.exportProfile(CORP, 100L)).thenReturn(profile(100L, null));
        when(sites.exportProfile(CORP, 200L)).thenReturn(profile(200L, "441"));
        when(regions.hierarchies(List.of("441"))).thenReturn(Map.of("441",
                new RegionReference("441", "대상동", null, null, "44", null)));
        when(industries.nameOf("C101")).thenReturn(Optional.of("현재 업종명"));
        when(industries.classificationOf("C101")).thenReturn(Optional.of(new IndustryClassificationView(List.of(),
                new IndustryClassificationView.IndustryMappingView("ISIC Rev.5", "AUTO_MAPPED", "2222", false,
                        List.of(new IndustryClassificationView.Candidate("2222", "현재 후보")),
                        new IndustryClassificationView.Provenance(2L, "현재 분류판", "synthetic-current",
                                Map.of("basis", "현재 공식 연계 근거"))))));
        Map<String, Object> atAssessment = row("edition", "ISIC Rev.5", "mappedCode", "1111", "provenance",
                row("versionId", 1L, "label", "진단 당시 분류판"));
        Map<String, Object> inputFallback = row("edition", "ISIC Rev.5", "mappedCode", "0001");
        when(assessments.latest(CORP, 100L)).thenReturn(Optional.of(assessment(100L,
                row("industryMapping", inputFallback), row("industry", row("industryMapping", atAssessment),
                        "issues", row("first", 2, "check", 0)))));
        when(assessments.latest(CORP, 200L)).thenReturn(Optional.of(assessment(200L,
                row("industryMapping", inputFallback), Map.of())));
        when(species.exportView(CORP, 1100L, 5000)).thenReturn(new ExportView("UNRECORDED", null));
        when(species.exportView(CORP, 1200L, 5000)).thenReturn(new ExportView("UNRECORDED", null));

        List<Map<String, Object>> output = rows(service.capture(ORG, "TNFD", null, viewer(CORP)).get("sites"));

        assertThat(output.get(0)).containsEntry("region", null).containsEntry("industry", "현재 업종명")
                .containsEntry("industryMappingAtAssessment", atAssessment).containsEntry("species", null)
                .containsEntry("priority_first", 2).containsEntry("priority_check", 0)
                .containsEntry("protectedAreas", null).containsEntry("nearestSensitiveAreaM", new BigDecimal("12.345"));
        assertThat(map(output.get(0).get("industryMappingAtExport"))).containsEntry("mappedCode", "2222");
        assertThat(map(map(output.get(0).get("industryMappingAtExport")).get("provenance")))
                .containsEntry("versionId", 2L).containsEntry("fileSha256", "synthetic-current");
        assertThat(output.get(1)).containsEntry("region", "대상동").containsEntry("industryMappingAtAssessment", inputFallback);
        verify(regions).hierarchies(List.of("441"));
    }

    @Test
    void selectedMapSiteDoesNotNarrowCompanyWideSummaryItemsOrSites() {
        prepare(CORP, "TNFD", List.of(item("전체 기업 항목", "L", Status.FULFILLED)));
        when(sites.belongsToOrg(200L, ORG)).thenReturn(true);
        when(sites.sitesOf(ORG)).thenReturn(List.of(new SiteRef(100L, "사업장 100"), new SiteRef(200L, "사업장 200")));
        when(sites.exportProfile(CORP, 100L)).thenReturn(profile(100L, null));
        when(sites.exportProfile(CORP, 200L)).thenReturn(profile(200L, null));
        when(assessments.latest(CORP, 100L)).thenReturn(Optional.empty());
        when(assessments.latest(CORP, 200L)).thenReturn(Optional.empty());

        Map<String, Object> snapshot = service.capture(ORG, "TNFD", 200L, viewer(CORP));

        assertThat(rows(snapshot.get("sites"))).extracting(s -> s.get("id")).containsExactly(100L, 200L);
        assertThat(map(snapshot.get("site"))).containsEntry("id", 200L);
        assertThat(map(snapshot.get("coverage"))).containsEntry("total", 1L).containsEntry("fulfilled", 1L);
        assertThat(rows(map(snapshot.get("leap")).get("stages")).get(0).get("value")).asString().contains("사업장 2곳");
        verify(reports).summary(CORP, "TNFD", ORG, null);
        verify(reports).items(CORP, "TNFD", ORG, null, null);
        verify(reports, never()).summary(CORP, "TNFD", ORG, 200L);
        verify(reports, never()).items(CORP, "TNFD", ORG, 200L, null);
        verifyNoInteractions(species);
    }

    @ParameterizedTest
    @MethodSource("savedProtectedCounts")
    void preservesSavedProtectedCountSeparatelyFromUnrecordedDetails(Map<String, Object> summary,
            Map<String, Object> savedSpatial, Number count, Boolean layerAvailable) {
        prepare(CORP, "TNFD", List.of());
        withSite(CORP, profile(100L, null));
        var spatial = row("coreRadiusM", 5000);
        spatial.putAll(savedSpatial);
        var saved = new AssessmentView(1100L, TIME, false, null, new SiteAccess.SiteHeader(100L, ORG, "사업장 100"),
                Map.of(), summary, spatial, row("pressures", List.of(), "issues", List.of(), "recommendations", List.of()));
        when(assessments.latest(CORP, 100L)).thenReturn(Optional.of(saved));
        when(species.exportView(CORP, 1100L, 5000)).thenReturn(new ExportView("UNRECORDED", null));
        String before = saved.toString();

        Map<String, Object> site = rows(service.capture(ORG, "TNFD", null, viewer(CORP)).get("sites")).get(0);

        assertThat(site).containsEntry("protectedWithinCore", count).containsEntry("protectedLayer", layerAvailable)
                .containsEntry("protectedAreas", null);
        assertThat(saved.toString()).isEqualTo(before);
    }

    private static Stream<Arguments> savedProtectedCounts() {
        return Stream.of(
                Arguments.of(Map.of(), row("protectedWithinCore", 6, "protectedLayerAvailable", true), 6, true),
                Arguments.of(row("protectedWithinCore", 6, "protectedLayerAvailable", true),
                        row("protectedWithinCore", 9, "protectedLayerAvailable", false), 6, true),
                Arguments.of(row("protectedWithinCore", null), row("protectedWithinCore", 0, "protectedLayerAvailable", true), 0, true),
                Arguments.of(Map.of(), row("protectedLayerAvailable", false), null, false),
                Arguments.of(Map.of(), row("nearest", List.of(row("name", "목록만 있는 보호지역")), "protectedLayerAvailable", true), null, true),
                Arguments.of(row("protectedWithinCore", 0), row("protectedWithinCore", 5), 0, null),
                Arguments.of(Map.of(), Map.of(), null, null));
    }

    @ParameterizedTest
    @MethodSource("regionNames")
    void formatsFullShortPartialAndMissingRegionNamesWithoutRepeatingParents(String sido, String sgg, String region, String expected) {
        prepare(CORP, "TNFD", List.of());
        withSite(CORP, profile(100L, "441"));
        when(regions.hierarchies(List.of("441"))).thenReturn(Map.of("441",
                new RegionReference("441", region, "44", sido, "441", sgg)));
        when(assessments.latest(CORP, 100L)).thenReturn(Optional.empty());

        Map<String, Object> site = rows(service.capture(ORG, "TNFD", null, viewer(CORP)).get("sites")).get(0);

        assertThat(site).containsEntry("region", expected);
    }

    private static Stream<Arguments> regionNames() {
        return Stream.of(
                Arguments.of("전남광주통합특별시", "북구", "전남광주통합특별시 북구 석곡동", "전남광주통합특별시 북구 석곡동"),
                Arguments.of("전남광주통합특별시", "북구", "석곡동", "전남광주통합특별시 북구 석곡동"),
                Arguments.of("전남광주통합특별시", "북구", "북구 석곡동", "전남광주통합특별시 북구 석곡동"),
                Arguments.of("경기도", "수원시 영통구", "경기도 수원시 영통구 매탄동", "경기도 수원시 영통구 매탄동"),
                Arguments.of("세종특별자치시", "세종특별자치시", "세종특별자치시 나성동", "세종특별자치시 나성동"),
                Arguments.of(null, null, "전남광주통합특별시 북구 석곡동", "전남광주통합특별시 북구 석곡동"),
                Arguments.of(" 전남광주통합특별시 ", " 북구 ", null, "전남광주통합특별시 북구"),
                Arguments.of(null, " ", null, "441"));
    }

    private void prepare(Actor actor, String framework, List<ReportItemQueryService.Item> items) {
        long fulfilled = items.stream().filter(i -> i.status() == Status.FULFILLED).count();
        when(organizations.nameOf(ORG)).thenReturn(Optional.of("합성 기업"));
        when(reports.summary(actor, framework, ORG, null)).thenReturn(new ReportItemQueryService.Summary(
                framework, framework + " 기준", "고정 판본", items.size(), fulfilled, 0,
                items.size() - fulfilled, items.isEmpty() ? null : (double) fulfilled / items.size(), Map.of(), TIME));
        when(reports.items(actor, framework, ORG, null, null)).thenReturn(items);
        when(references.allActive()).thenReturn(List.of());
    }

    private void withSite(Actor actor, ExportProfile profile) {
        when(sites.sitesOf(ORG)).thenReturn(List.of(new SiteRef(profile.id(), profile.name())));
        when(sites.exportProfile(actor, profile.id())).thenReturn(profile);
    }

    private static ExportProfile profile(long id, String regionCode) {
        return new ExportProfile(id, ORG, "사업장 " + id, "C101", null, BigDecimal.ONE,
                null, null, null, null, regionCode, 35, 127, null);
    }

    private static AssessmentView assessment(long siteId, Map<String, Object> input, Map<String, Object> summary) {
        return new AssessmentView(siteId + 1000L, TIME, false, null, new SiteAccess.SiteHeader(siteId, ORG, "사업장 " + siteId),
                input, summary, row("coreRadiusM", 5000, "protectedLayerAvailable", true,
                        "nearestSensitiveAreaM", new BigDecimal("12.345")),
                row("pressures", List.of(row("name", "저장된 압력", "source", "당시 대조표")), "issues", List.of(), "recommendations", List.of()));
    }

    private static ReportItemQueryService.Item item(String code, String leapStage, Status status) {
        return new ReportItemQueryService.Item(1L, code, code + " 항목", "전략", "CORP_INPUT", "안내", code,
                code + " 공시", leapStage, "text", false, status, null, null, List.of());
    }

    private static Viewer viewer(Actor actor) { return new Viewer(actor.memberId(), actor.role().name(), actor.orgId()); }
    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) { return (Map<String, Object>) value; }
    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rows(Object value) { return (List<Map<String, Object>>) value; }
    private static Map<String, Object> row(Object... values) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < values.length; i += 2) result.put((String) values[i], values[i + 1]);
        return result;
    }
}
