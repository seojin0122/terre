package kr.terre.domain.assessment.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.terre.domain.assessment.model.AssessmentRepository;
import kr.terre.domain.assessment.model.ActionRecommendationRepository;
import kr.terre.domain.assessment.model.HexMapRepository;
import kr.terre.domain.assessment.model.HexMapRules;
import kr.terre.domain.assessment.model.IssuePriorityRules;
import kr.terre.domain.assessment.model.PressureAssessmentRules.EnergySourceRow;
import kr.terre.domain.assessment.model.PressureAssessmentRules.IndustryPressureRow;
import kr.terre.domain.assessment.model.PressureAssessmentRules.PressureResult;
import kr.terre.domain.evidence.application.EvidenceAssessmentService;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.reference.application.CurrentReferenceVersions;
import kr.terre.domain.reference.application.ActivityRecommendationCatalog;
import kr.terre.domain.reference.application.IndustryQueryService;
import kr.terre.domain.reference.application.PressureTypeQueryService;
import kr.terre.domain.reference.model.ActiveTableVersion;
import kr.terre.domain.reference.model.IndustryMatch;
import kr.terre.domain.reference.model.PressureType;
import kr.terre.domain.setting.application.Settings;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.domain.species.application.NearbySpeciesService;
import kr.terre.domain.species.model.NearbySpeciesSummary;
import kr.terre.global.exception.CustomException;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class AssessmentServiceTest {

    // 사업장 소유권 확인 · 업종코드/발전원/위치 민감도 조회 포트를 가짜로 대체한다.
    @Mock
    SiteAccess siteAccess;

    // 업종-압력, 발전원-압력 대조표를 읽는 포트를 가짜로 대체한다.
    @Mock
    AssessmentRepository repository;

    @Mock
    ActivityRecommendationCatalog activityCatalog;

    @Mock
    ActionRecommendationRepository actionRecommendations;

    // 핵사곤 지도의 설정값(hex.*, priority.*)을 읽는 포트를 가짜로 대체한다(확인 우선 그룹 임계값에 재사용).
    @Mock
    HexMapRepository hexMap;

    // 업종명·ISIC5 연결 현황 조회를 가짜로 대체한다.
    @Mock
    IndustryQueryService industries;

    // 지금 활성인 대조표 버전 전체 조회를 가짜로 대체한다.
    @Mock
    CurrentReferenceVersions tableVersions;

    // 압력 종류 기준정보(이름·동인) 조회를 가짜로 대체한다.
    @Mock
    PressureTypeQueryService pressureTypes;

    // 진단 전용 분석 반경(analysis.*) 설정값을 읽는 포트를 가짜로 대체한다.
    @Mock
    Settings appSettings;

    // 사업장 주변 보호종 양성 기록 집계를 가짜로 대체한다.
    @Mock
    NearbySpeciesService speciesService;

    // 진단 저장 때 diag 규칙 지표의 자동 근거를 남기는 근거 도메인 공개 서비스를 가짜로 대체한다.
    @Mock
    EvidenceAssessmentService evidenceAssessmentService;

    // 반경 안 보호종을 근거로 남기는 서비스. 여기서는 호출된다는 것만 보고 내용은 통합 테스트에서 본다.
    @Mock
    AssessmentSpeciesEvidenceService speciesEvidence;

    // 스냅샷 줄(record)을 Map 으로 바꾸는 데만 쓴다. 가짜로 바꾸면 변환이 실제로 되는지 볼 수 없어
    // 진짜를 넣는다(운영에서도 Spring 이 넣어 주는 것과 같은 기본 설정이다).
    @Spy
    ObjectMapper json = new ObjectMapper();

    // 위 가짜들을 넣어 테스트 대상 서비스를 만든다.
    @InjectMocks
    AssessmentService service;

    /**
     * 가짜 저장소가 "저장한 요약"을 그대로 돌려주게 한다.
     *
     * <p>실제 어댑터는 스냅샷을 붙인 뒤 DB 에서 다시 읽은 요약을 돌려준다. 거기에는 종 근거가 raw SQL 로
     * 더해 둔 칸까지 들어 있다. 단위 테스트에는 DB 도 종 근거도 없으므로, 적어도 "저장을 요청한 요약"은
     * 돌아오게 해 둔다. 아무것도 안 돌려주면 응답의 요약이 통째로 비어 검증이 엉뚱하게 깨진다.
     */
    @BeforeEach
    void 저장한_요약을_돌려주는_가짜_저장소() {
        org.mockito.Mockito.lenient()
                .when(repository.attachResultSnapshot(org.mockito.ArgumentMatchers.anyLong(),
                        org.mockito.ArgumentMatchers.any()))
                .thenAnswer(invocation -> org.mockito.Mockito.mockingDetails(repository).getInvocations().stream()
                        .filter(call -> call.getMethod().getName().equals("saveAssessment"))
                        .map(call -> ((AssessmentRepository.NewAssessment) call.getArgument(0)).summary())
                        .reduce((first, last) -> last)
                        .orElse(Map.of()));
    }

    /**
     * 진단 저장이 나중에 붙인 결과 스냅샷을 꺼낸다.
     *
     * <p>종 근거를 먼저 써야 해서 진단 행은 스냅샷 없이 만들고, 스냅샷은 {@code attachResultSnapshot}
     * 으로 따로 붙인다. 그래서 {@code NewAssessment.resultSnapshot()} 이 아니라 여기서 본다.
     */
    /** 진단 저장이 pressure_result 표에 넘긴 행을 꺼낸다. */
    @SuppressWarnings("unchecked")
    private List<AssessmentRepository.PressureResultRow> savedPressureRows(long assessmentId) {
        var captor = ArgumentCaptor.forClass(List.class);
        verify(repository).savePressureResults(org.mockito.ArgumentMatchers.eq(assessmentId), captor.capture());
        return captor.getValue();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> attachedResultSnapshot(long assessmentId) {
        var captor = ArgumentCaptor.forClass(Map.class);
        verify(repository).attachResultSnapshot(org.mockito.ArgumentMatchers.eq(assessmentId), captor.capture());
        return captor.getValue();
    }

    static Map<String, String> settingsMap() {
        return Map.of(
                "hex.resolution", "9", "hex.species_grid_km", "6", "hex.near_km", "1", "hex.radius_km", "5",
                "hex.distance_bands_km", "1,3,5", "priority.first_min", "10", "priority.check_min", "5",
                "priority.no_location.first_min", "4", "priority.no_location.check_min", "3");
    }

    /**
     * 진단 저장(saveAssessment)이 끝까지 도는 데 필요한 최소 스텁을 한 번에 깐다.
     *
     * @param level 이슈에 걸린 압력 CLIMATE 의 대조표 수준("H4" 면 확인 우선, "ND" 면 산정 불가)
     * @param score 그 수준의 점수. 데이터없음(ND)이면 null 이다.
     */
    private void givenSavableSite(Actor actor, String level, BigDecimal score) {
        given(siteAccess.industryCodeOf(actor, 9L)).willReturn("35112");
        given(industries.schemeOf("35112")).willReturn(Optional.of("KSIC11"));
        given(siteAccess.industryProfile(actor, 9L))
                .willReturn(new SiteAccess.IndustryProfile(9L, "35112", null, 5L));
        given(siteAccess.orgIdOf(actor, 9L)).willReturn(6L);
        given(siteAccess.headerOf(actor, 9L)).willReturn(new SiteAccess.SiteHeader(9L, 3L, "테스트 사업장"));
        given(siteAccess.inputSnapshot(actor, 9L)).willReturn(new SiteAccess.SiteInputSnapshot(
                new BigDecimal("2.50"), "공정", "규모", "원료", "활동 설명", "11000"));
        given(siteAccess.readPoint(actor, 9L)).willReturn(new SiteAccess.Point(9L, 37.0, 127.0));
        given(repository.pressureCodesInOrder()).willReturn(List.of("CLIMATE"));
        given(repository.industryPressureRows("35112"))
                .willReturn(List.of(new IndustryPressureRow("CLIMATE", level, score)));
        given(repository.issueDefinitionsInOrder()).willReturn(
                List.of(new IssuePriorityRules.IssueDefinition("ISSUE1", "이슈1", List.of("CLIMATE"))));
        given(repository.pressureLevelScores()).willReturn(Map.of("H4", 4));
        given(repository.locationLevelScores()).willReturn(Map.of("HIGH", 3));
        given(repository.priorityMatrix()).willReturn(Map.of());
        given(repository.pressureNames()).willReturn(Map.of("CLIMATE", "기후"));
        given(repository.pressureLevelLabels()).willReturn(Map.of("H4", "높음"));
        given(repository.saveAssessment(any())).willReturn(100L);
        given(hexMap.settings()).willReturn(settingsMap());
        given(industries.nameOf("35112")).willReturn(Optional.of("섬유제품 제조업"));
        given(industries.classificationOf("35112")).willReturn(Optional.empty());
        given(tableVersions.active()).willReturn(Map.of("INDUSTRY_PRESSURE", 10L));
        given(appSettings.get("analysis.radii_km")).willReturn("1,3,5");
        // 기준 반경·최소 공개 반경은 테스트마다 다를 수 있어 lenient 로 둔다(따로 지정하면 그 값이 이긴다).
        org.mockito.Mockito.lenient().when(appSettings.get("analysis.core_radius_km")).thenReturn("5");
        org.mockito.Mockito.lenient().when(appSettings.get("species.min_display_radius_km")).thenReturn("5");
        org.mockito.Mockito.lenient().when(siteAccess.locationFacts(actor, 9L, 5000))
                .thenReturn(new SiteAccess.LocationFacts(0d, true));
        org.mockito.Mockito.lenient().when(speciesService.summarize(37.0, 127.0, List.of(5000)))
                .thenReturn(new NearbySpeciesSummary(true, List.of(new NearbySpeciesSummary.Count(5000, 3, 1, 2))));
    }

    /** 위치 민감도 계산(locationContext)에 필요한 analysis.core_radius_km·대표점·보호종 조회를 준비한다. */
    private void givenLocationContext(Actor actor, long siteId, double nearestM, boolean protectedLayer) {
        given(appSettings.get("analysis.core_radius_km")).willReturn("5");
        // 보호종 수를 내보낼 수 있는 최소 반경. 기준 반경과 같게 둬서 가리지 않는 상태로 본다.
        // 관측 자료가 아예 없으면 단축 평가로 이 설정을 읽지 않으므로 lenient 로 둔다.
        org.mockito.Mockito.lenient().when(appSettings.get("species.min_display_radius_km")).thenReturn("5");
        given(siteAccess.locationFacts(actor, siteId, 5000))
                .willReturn(new SiteAccess.LocationFacts(nearestM, protectedLayer));
        given(siteAccess.readPoint(actor, siteId)).willReturn(new SiteAccess.Point(siteId, 37.0, 127.0));
        given(speciesService.summarize(37.0, 127.0, List.of(5000)))
                .willReturn(new NearbySpeciesSummary(false, List.of()));
    }

    @Test
    void 사업장의_업종과_발전원으로_압력_13개의_수준을_계산한다() {
        // 준비(Given): 7번 회원은 기업 3 소속 기업 담당자(CORP)
        Actor actor = new Actor(7L, MemberRole.CORP, 3L);
        // 준비(Given): 9번 사업장은 업종코드 "35112", 발전원 "COAL" 을 가진다(SiteAccess 가 이미 처리방식까지 반영해 돌려준 값)
        given(siteAccess.industryProfile(actor, 9L))
                .willReturn(new SiteAccess.IndustryProfile(9L, "35112", "COAL", 1L));
        // 준비(Given): 압력 기준은 CLIMATE·WATER 두 개뿐이다(순서 고정)
        given(repository.pressureCodesInOrder()).willReturn(List.of("CLIMATE", "WATER"));
        // 준비(Given): 업종-압력 대조표에는 "35112" 가 CLIMATE(L1,0.200) 와 WATER(L2,0.300) 두 압력에 대한 행이 있다
        given(repository.industryPressureRows("35112")).willReturn(List.of(
                new IndustryPressureRow("CLIMATE", "L1", new BigDecimal("0.200")),
                new IndustryPressureRow("WATER", "L2", new BigDecimal("0.300"))));
        // 준비(Given): 발전원 "COAL" 의 대조표에는 CLIMATE 압력 행만 있다(H4,0.800)
        given(repository.energySourceRows("COAL")).willReturn(List.of(
                new EnergySourceRow("COAL", "CLIMATE", "H4", new BigDecimal("0.800"))));

        // 실행(When): 9번 사업장의 압력 13개의 수준을 계산한다
        List<PressureResult> results = service.pressures(actor, 9L);

        // 검증(Then): 발전원을 골랐으므로 발전원 맵 전체로 바뀌어야 한다. CLIMATE 는 발전원 값(H4,0.800)이고,
        // 발전원 맵에 없는 WATER 는 업종 값으로 보충되지 않고 데이터없음(ND)이어야 한다.
        assertThat(results).containsExactly(
                new PressureResult("CLIMATE", "H4", new BigDecimal("0.800")),
                new PressureResult("WATER", "ND", null));
    }

    @Test
    void 업종_압력_대조표에_자료가_없어도_압력_기준_개수만큼_데이터없음으로_채운다() {
        // 준비(Given): 5번 회원은 기업 2 소속 기업 담당자(CORP)
        Actor actor = new Actor(5L, MemberRole.CORP, 2L);
        // 준비(Given): 4번 사업장은 업종코드 "99999"(대조표에 없는 업종), 발전원 없음
        given(siteAccess.industryProfile(actor, 4L))
                .willReturn(new SiteAccess.IndustryProfile(4L, "99999", null, 1L));
        // 준비(Given): 압력 기준은 CLIMATE 하나뿐이다
        given(repository.pressureCodesInOrder()).willReturn(List.of("CLIMATE"));
        // 준비(Given): 업종-압력 대조표에 "99999" 행이 하나도 없다
        given(repository.industryPressureRows("99999")).willReturn(List.of());

        // 실행(When): 4번 사업장의 압력 13개의 수준을 계산한다
        List<PressureResult> results = service.pressures(actor, 4L);

        // 검증(Then): 대조표에 자료가 없어도 압력 기준 자체는 사라지지 않고 데이터없음(ND)으로 채워져야 한다
        assertThat(results).containsExactly(new PressureResult("CLIMATE", "ND", null));
    }

    @Test
    void 사업장의_압력결과와_위치민감도로_이슈별_확인우선그룹을_계산한다() {
        // 준비(Given): 7번 회원은 기업 3 소속 기업 담당자(CORP), 9번 사업장
        Actor actor = new Actor(7L, MemberRole.CORP, 3L);
        given(siteAccess.industryProfile(actor, 9L))
                .willReturn(new SiteAccess.IndustryProfile(9L, "35112", null, 1L));
        // 준비(Given): 압력 기준은 CLIMATE 하나뿐이고, 업종 대조표엔 CLIMATE 가 H4 수준으로 있다.
        given(repository.pressureCodesInOrder()).willReturn(List.of("CLIMATE"));
        given(repository.industryPressureRows("35112")).willReturn(
                List.of(new IndustryPressureRow("CLIMATE", "H4", new BigDecimal("0.800"))));
        // 준비(Given): 이슈는 ISSUE1 하나, CLIMATE 압력에 걸려 있다.
        given(repository.issueDefinitionsInOrder()).willReturn(
                List.of(new IssuePriorityRules.IssueDefinition("ISSUE1", "이슈1", List.of("CLIMATE"))));
        // 준비(Given): 압력 수준 H4 의 점수는 4, 위치 수준 HIGH 의 점수는 3이다. 대조표(priority_matrix)는 비어 있어 임계값으로 판정한다.
        given(repository.pressureLevelScores()).willReturn(Map.of("H4", 4));
        given(repository.locationLevelScores()).willReturn(Map.of("HIGH", 3));
        given(repository.priorityMatrix()).willReturn(Map.of());
        // 준비(Given): 핵사곤 지도와 공유하는 확인 우선 그룹 임계값(priority.*)
        given(hexMap.settings()).willReturn(settingsMap());
        // 준비(Given): 사업장 대표점이 "연관있음" 보호지역 안에 있다(거리 0, 보호지역 자료 있음) -> 위치 민감도 HIGH
        // analysis.core_radius_km(5km=5000m) 를 보호지역·보호종 조회 반경으로 쓴다.
        givenLocationContext(actor, 9L, 0d, true);

        // 실행(When): 9번 사업장의 이슈별 확인 우선 그룹을 계산한다.
        var results = service.issuePriorities(actor, 9L);

        // 검증(Then): CLIMATE(H4,점수4) * 위치점수(3) = 12 >= firstMin(10) 이므로 ISSUE1 은 FIRST 여야 한다.
        assertThat(results).hasSize(1);
        assertThat(results.get(0).issueCode()).isEqualTo("ISSUE1");
        assertThat(results.get(0).priority().group()).isEqualTo(HexMapRules.Group.FIRST);
        assertThat(results.get(0).priority().pressureLevel()).isEqualTo("H4");
    }

    @Test
    void 보호지역이_없어도_보호종_양성기록이_있으면_위치민감도는_HIGH다() {
        // 준비(Given): 7번 회원, 9번 사업장. 보호지역 레이어 자체가 없다(protectedLayer=false).
        Actor actor = new Actor(7L, MemberRole.CORP, 3L);
        given(siteAccess.industryProfile(actor, 9L))
                .willReturn(new SiteAccess.IndustryProfile(9L, "35112", null, 1L));
        given(repository.pressureCodesInOrder()).willReturn(List.of("CLIMATE"));
        given(repository.industryPressureRows("35112")).willReturn(
                List.of(new IndustryPressureRow("CLIMATE", "H4", new BigDecimal("0.800"))));
        given(repository.issueDefinitionsInOrder()).willReturn(
                List.of(new IssuePriorityRules.IssueDefinition("ISSUE1", "이슈1", List.of("CLIMATE"))));
        given(repository.pressureLevelScores()).willReturn(Map.of("H4", 4));
        given(repository.locationLevelScores()).willReturn(Map.of("HIGH", 3));
        given(repository.priorityMatrix()).willReturn(Map.of());
        given(hexMap.settings()).willReturn(settingsMap());
        given(appSettings.get("analysis.core_radius_km")).willReturn("5");
        // 기준 반경과 최소 공개 반경이 같으므로 보호종 수를 가리지 않는다.
        given(appSettings.get("species.min_display_radius_km")).willReturn("5");
        given(siteAccess.locationFacts(actor, 9L, 5000)).willReturn(new SiteAccess.LocationFacts(null, false));
        given(siteAccess.readPoint(actor, 9L)).willReturn(new SiteAccess.Point(9L, 37.0, 127.0));
        // 준비(Given): 반경 안에 멸종위기 등급 보호종 1종의 실제 양성 관측이 있다(total=1).
        given(speciesService.summarize(37.0, 127.0, List.of(5000)))
                .willReturn(new NearbySpeciesSummary(true, List.of(new NearbySpeciesSummary.Count(5000, 1, 1, 0))));

        // 실행(When): 9번 사업장의 이슈별 확인 우선 그룹을 계산한다.
        var results = service.issuePriorities(actor, 9L);

        // 검증(Then): 보호지역이 없어도 양성 보호종 기록만으로 위치 민감도가 HIGH 가 돼서 확인 우선 그룹에 반영돼야 한다.
        assertThat(results.get(0).priority().group()).isEqualTo(HexMapRules.Group.FIRST);
    }

    @Test
    void 진단을_저장하면_압력_이슈_결과와_입력_대조표버전_스냅샷을_함께_남긴다() {
        // 준비(Given): 7번 회원은 소속 기업 없는 컨설턴트(CONSULTANT), 9번 사업장(지금 입력 변경 번호 5)은 실제로 6번 기업 것이다.
        // actor.orgId() 는 null 인데도 자동 근거는 orgIdOf 가 돌려준 6(사업장이 속한 기업)으로 남아야 한다 —
        // actor.orgId() 를 그대로 쓰도록 잘못 고쳐도 이 테스트가 바로 잡아낸다(둘이 다른 값이라 섞어 쓰면 검증이 깨진다).
        Actor actor = new Actor(7L, MemberRole.CONSULTANT, null);
        given(siteAccess.industryCodeOf(actor, 9L)).willReturn("35112");
        given(siteAccess.industryProfile(actor, 9L))
                .willReturn(new SiteAccess.IndustryProfile(9L, "35112", null, 5L));
        given(siteAccess.orgIdOf(actor, 9L)).willReturn(6L);
        given(industries.schemeOf("35112")).willReturn(Optional.of("KSIC11"));
        given(repository.pressureCodesInOrder()).willReturn(List.of("CLIMATE"));
        given(repository.industryPressureRows("35112")).willReturn(
                List.of(new IndustryPressureRow("CLIMATE", "H4", new BigDecimal("0.800"))));
        given(repository.issueDefinitionsInOrder()).willReturn(
                List.of(new IssuePriorityRules.IssueDefinition("ISSUE1", "이슈1", List.of("CLIMATE"))));
        given(repository.pressureLevelScores()).willReturn(Map.of("H4", 4));
        given(repository.locationLevelScores()).willReturn(Map.of("HIGH", 3));
        given(repository.priorityMatrix()).willReturn(Map.of());
        given(hexMap.settings()).willReturn(settingsMap());
        givenLocationContext(actor, 9L, 0d, true);
        given(siteAccess.locationFacts(actor, 9L, 5000)).willReturn(new SiteAccess.LocationFacts(0d, true,
                true, 2, List.of(new SiteAccess.NearbySensitiveArea("NATURE_RESERVE", "자연보전지역", "보전지역A", 0d, true))));
        given(speciesService.summarize(37.0, 127.0, List.of(5000)))
                .willReturn(new NearbySpeciesSummary(true, List.of(new NearbySpeciesSummary.Count(5000, 3, 1, 2))));
        given(appSettings.get("analysis.radii_km")).willReturn("1,3,5");
        // 준비(Given): 사업장이 입력한 사업 활동 정보(면적·공정·규모·원료 등)
        given(siteAccess.inputSnapshot(actor, 9L)).willReturn(
                new SiteAccess.SiteInputSnapshot(new BigDecimal("2.50"), "old process", "old scale", "old material",
                        "활동 설명", "11000"));
        // 준비(Given): 결과 스냅샷에 담을 압력 이름·수준표시, 업종명, 지금 활성인 대조표 버전
        given(repository.pressureNames()).willReturn(Map.of("CLIMATE", "기후"));
        given(repository.pressureLevelLabels()).willReturn(Map.of("H4", "높음"));
        given(industries.nameOf("35112")).willReturn(Optional.of("섬유제품 제조업"));
        given(industries.classificationOf("35112")).willReturn(Optional.empty());
        given(tableVersions.active()).willReturn(Map.of("INDUSTRY_PRESSURE", 10L));
        given(repository.saveAssessment(any())).willReturn(100L);
        // 준비(Given): 응답에 보여줄 사업장 헤더(번호·소속 기업·이름).
        given(siteAccess.headerOf(actor, 9L)).willReturn(new SiteAccess.SiteHeader(9L, 3L, "테스트 사업장"));

        // 실행(When): 9번 사업장의 진단을 저장한다.
        var view = service.saveAssessment(actor, 9L);

        // 검증(Then): 저장소가 돌려준 번호를 그대로 돌려줘야 하고, 막 저장했으므로 최신 결과(stale=false)다.
        assertThat(view.id()).isEqualTo(100L);
        assertThat(view.stale()).isFalse();
        assertThat(view.staleReason()).isNull();
        assertThat(view.site()).isEqualTo(new SiteAccess.SiteHeader(9L, 3L, "테스트 사업장"));

        // 검증(Then): 저장소에 넘긴 스냅샷이 사업장·만든사람·입력변경번호·대조표버전·압력·이슈 결과를 모두 담아야 한다.
        var captor = ArgumentCaptor.forClass(AssessmentRepository.NewAssessment.class);
        verify(repository).saveAssessment(captor.capture());
        var saved = captor.getValue();
        assertThat(saved.siteId()).isEqualTo(9L);
        assertThat(saved.createdBy()).isEqualTo(7L);
        assertThat(saved.siteInputRevision()).isEqualTo(5L);
        assertThat(saved.tableVersions()).containsEntry("INDUSTRY_PRESSURE", 10L);
        // analysis.radii_km = "1,3,5" -> 1000m·3000m·5000m
        assertThat(saved.radiusM()).containsExactly(1000, 3000, 5000);
        // 입력 스냅샷에는 업종코드뿐 아니라 그때 입력한 사업 활동 정보(면적·공정·규모·원료)도 담겨야 한다.
        assertThat(saved.input()).containsEntry("industryCode", "35112");
        assertThat(saved.input()).containsEntry("areaHa", new BigDecimal("2.50"));
        assertThat(saved.input()).containsEntry("processText", "old process");
        assertThat(saved.input()).containsEntry("scaleText", "old scale");
        assertThat(saved.input()).containsEntry("materialText", "old material");
        assertThat(saved.settings()).isNotNull();
        assertThat(saved.settings()).containsEntry("coreRadiusM", 5000);
        assertThat(saved.spatial()).containsEntry("insideSensitive", true)
                .containsEntry("protectedWithinCore", 2).containsEntry("endangeredWithinCore", 3L);
        assertThat((List<?>) saved.spatial().get("nearest")).hasSize(1);
        assertThat((List<?>) saved.spatial().get("locationReasons")).isNotEmpty();
        // 요약에도 같은 위치 근거가 담겨야 한다. 종 근거를 저장하는 SQL 이 승인 종 문장을 summary.locationReasons
        // 에 이어 붙이는데, 요약에 위치 문장이 없으면 거기엔 빈 배열만 생긴다. 그러면 조회(GET) 응답이
        // summary 를 먼저 보기 때문에(AssessmentResponse.firstStrings) 위치 문장이 통째로 안 보인다.
        assertThat((List<?>) saved.summary().get("locationReasons"))
                .as("요약에도 담겨야 할 위치 근거")
                .isEqualTo(saved.spatial().get("locationReasons"));
        // 전체 관측종과 승인 수는 이 집계에 없으므로 0 또는 보호종 수로 만들어 넣지 않는다.
        assertThat(saved.spatial()).doesNotContainKeys("speciesWithinCore", "endangeredVerified");
        // 결과 스냅샷은 행을 만든 뒤 따로 붙인다(종 근거를 먼저 써야 해서). 붙일 때 넘긴 값을 본다.
        var resultSnapshot = attachedResultSnapshot(100L);
        assertThat((List<?>) resultSnapshot.get("pressures")).hasSize(1);
        assertThat((List<?>) resultSnapshot.get("issues")).hasSize(1);
        // 열람 제한 없는 조회에서도 근거를 보여줄 수 있도록, 결과 스냅샷의 이슈 행에도 근거가 담겨야 한다.
        // 근거에는 연결 압력의 이름·수준과, 위치 판정 근거(이 사례는 보호지역 안=거리0)가 담겨야 한다.
        @SuppressWarnings("unchecked")
        var issueSnapshotRow = (Map<String, Object>) ((List<?>) resultSnapshot.get("issues")).get(0);
        @SuppressWarnings("unchecked")
        List<String> snapshotEvidence = (List<String>) issueSnapshotRow.get("evidence");
        assertThat(snapshotEvidence).isNotEmpty();
        assertThat(snapshotEvidence).anySatisfy(line -> assertThat(line).contains("기후").contains("H4"));
        assertThat(snapshotEvidence).anySatisfy(line -> assertThat(line).contains("보호지역 안"));

        // 검증(Then): pressure_result·issue_result 표에도 저장된 진단 번호로 행이 남아야 한다.
        var pressureRowsCaptor = ArgumentCaptor.forClass(List.class);
        verify(repository).savePressureResults(org.mockito.ArgumentMatchers.eq(100L), pressureRowsCaptor.capture());
        @SuppressWarnings("unchecked")
        List<AssessmentRepository.PressureResultRow> pressureRows = pressureRowsCaptor.getValue();
        assertThat(pressureRows).hasSize(1);
        assertThat(pressureRows.get(0).pressureCode()).isEqualTo("CLIMATE");
        assertThat(pressureRows.get(0).level()).isEqualTo("H4");
        // 발전원을 고르지 않았으므로(energySource=null) 업종 맵을 썼다는 표시가 남아야 한다.
        assertThat(pressureRows.get(0).source()).isEqualTo("INDUSTRY");

        var issueRowsCaptor = ArgumentCaptor.forClass(List.class);
        verify(repository).saveIssueResults(org.mockito.ArgumentMatchers.eq(100L), issueRowsCaptor.capture());
        @SuppressWarnings("unchecked")
        List<AssessmentRepository.IssueResultRow> issueRows = issueRowsCaptor.getValue();
        assertThat(issueRows).hasSize(1);
        assertThat(issueRows.get(0).issueCode()).isEqualTo("ISSUE1");
        assertThat(issueRows.get(0).rank()).isEqualTo(1);
        assertThat(issueRows.get(0).priorityGroup()).isEqualTo("FIRST");
        assertThat(issueRows.get(0).pressureLevel()).isEqualTo("H4");
        assertThat(issueRows.get(0).evidence()).isNotEmpty();

        // 검증(Then): 사업장 목록 정렬용 캐시도 갱신해야 한다 — 위치민감도 HIGH, ISSUE1 하나가 FIRST 이므로 first=1·check=0·ref=0.
        verify(siteAccess).recordDiagnosisSummary(actor, 9L, "HIGH", 1, 0, 0);

        // 검증(Then): 사업장이 속한 기업(6)과 방금 계산한 사실을 자동 근거에 넘긴다.
        var evidenceFactsCaptor = ArgumentCaptor.forClass(EvidenceAssessmentService.AssessmentFacts.class);
        verify(evidenceAssessmentService).recordFromAssessment(org.mockito.ArgumentMatchers.eq(6L),
                org.mockito.ArgumentMatchers.eq(9L), org.mockito.ArgumentMatchers.eq(100L), evidenceFactsCaptor.capture());
        assertThat(evidenceFactsCaptor.getValue().siteName()).isEqualTo("테스트 사업장");
        assertThat(evidenceFactsCaptor.getValue().areaHa()).isEqualByComparingTo("2.50");
        assertThat(evidenceFactsCaptor.getValue().firstIssues()).containsExactly("이슈1");
    }

    @Test
    void 요약의_그룹_건수에_산정_불가도_센다() {
        // 준비(Given): 대조표에 수준이 "데이터없음(ND)" 인 압력만 걸린 이슈 하나. 산정 불가(INCALCULABLE) 가 된다.
        Actor actor = new Actor(7L, MemberRole.CONSULTANT, null);
        givenSavableSite(actor, "ND", null);

        // 실행(When): 9번 사업장의 진단을 저장한다.
        service.saveAssessment(actor, 9L);

        // 검증(Then): 요약이 네 그룹을 모두 세야 한다(F-14). 산정 불가를 빼면 요약이 설명하는 건수가
        // 실제 이슈 수보다 적어져, 저장된 요약만 읽는 보고서에서 그만큼이 사라진다.
        var captor = ArgumentCaptor.forClass(AssessmentRepository.NewAssessment.class);
        verify(repository).saveAssessment(captor.capture());
        @SuppressWarnings("unchecked")
        var issues = (Map<String, Object>) captor.getValue().summary().get("issues");
        assertThat(issues).as("요약의 산정 불가 건수").containsEntry("incalculable", 1);
        // 네 그룹 건수의 합이 실제 이슈 수(1)와 같아야 한다.
        assertThat(List.of("first", "check", "reference", "incalculable").stream()
                .mapToInt(key -> (int) issues.get(key)).sum()).isEqualTo(1);
    }

    @Test
    void 기준_반경이_최소_공개_반경보다_좁으면_보호종_수를_내보내지_않는다() {
        // 준비(Given): 기준 반경 1km 인데 최소 공개 반경은 5km 다. 관측 위치를 역추적할 수 있는 넓이라
        // 보호종 수를 내보내면 안 된다(F-09).
        Actor actor = new Actor(7L, MemberRole.CONSULTANT, null);
        givenSavableSite(actor, "H4", new BigDecimal("0.800"));
        given(appSettings.get("analysis.core_radius_km")).willReturn("1");
        given(appSettings.get("species.min_display_radius_km")).willReturn("5");
        given(siteAccess.locationFacts(actor, 9L, 1000)).willReturn(new SiteAccess.LocationFacts(0d, true));
        given(speciesService.summarize(37.0, 127.0, List.of(1000)))
                .willReturn(new NearbySpeciesSummary(true, List.of(new NearbySpeciesSummary.Count(1000, 3, 1, 2))));

        // 실행(When): 9번 사업장의 진단을 저장한다.
        service.saveAssessment(actor, 9L);

        // 검증(Then): 공간 분석 값에 보호종 수가 담기면 안 된다. 사업장 주변 조회가 쓰는 바닥을 진단도 같이 쓴다.
        var captor = ArgumentCaptor.forClass(AssessmentRepository.NewAssessment.class);
        verify(repository).saveAssessment(captor.capture());
        assertThat(captor.getValue().spatial().get("endangeredWithinCore"))
                .as("가려야 할 보호종 수").isNull();
    }

    @Test
    void 업종의_ENCORE_활동이_둘_이상이고_발전원_맵을_안_썼으면_복수활동으로_표시한다() {
        // 준비(Given): 9번 사업장은 업종 "35112"(ENCORE 기준 활동 2개, encore_rows=2), 발전원 미선택.
        Actor actor = new Actor(7L, MemberRole.CORP, 3L);
        given(siteAccess.industryCodeOf(actor, 9L)).willReturn("35112");
        given(siteAccess.industryProfile(actor, 9L))
                .willReturn(new SiteAccess.IndustryProfile(9L, "35112", null, 5L));
        given(industries.schemeOf("35112")).willReturn(Optional.of("KSIC11"));
        given(repository.pressureCodesInOrder()).willReturn(List.of("CLIMATE"));
        given(repository.industryPressureRows("35112")).willReturn(
                List.of(new IndustryPressureRow("CLIMATE", "H4", new BigDecimal("0.800"))));
        given(repository.issueDefinitionsInOrder()).willReturn(List.of());
        given(repository.pressureLevelScores()).willReturn(Map.of("H4", 4));
        given(repository.locationLevelScores()).willReturn(Map.of("HIGH", 3));
        given(repository.priorityMatrix()).willReturn(Map.of());
        given(hexMap.settings()).willReturn(settingsMap());
        givenLocationContext(actor, 9L, 0d, true);
        given(appSettings.get("analysis.radii_km")).willReturn("1,3,5");
        given(siteAccess.inputSnapshot(actor, 9L)).willReturn(
                new SiteAccess.SiteInputSnapshot(null, null, null, null, null, null));
        given(siteAccess.headerOf(actor, 9L)).willReturn(new SiteAccess.SiteHeader(9L, 3L, "테스트 사업장"));
        given(repository.pressureNames()).willReturn(Map.of("CLIMATE", "기후"));
        given(repository.pressureLevelLabels()).willReturn(Map.of("H4", "높음"));
        given(industries.nameOf("35112")).willReturn(Optional.of("섬유제품 제조업"));
        given(industries.classificationOf("35112")).willReturn(Optional.empty());
        // 준비(Given): 업종의 ENCORE 기준 활동 수(encoreRows=2).
        given(industries.findByCode("35112"))
                .willReturn(Optional.of(new IndustryMatch("35112", "섬유제품 제조업", List.of(), 2, null)));
        given(tableVersions.active()).willReturn(Map.of());
        given(repository.saveAssessment(any())).willReturn(100L);

        // 실행(When)
        var view = service.saveAssessment(actor, 9L);

        // 검증(Then): 발전원 맵을 안 썼고(업종 맵 사용) encoreRows>=2 이므로 복수 활동으로 표시돼야 한다.
        @SuppressWarnings("unchecked")
        var industrySummary = (Map<String, Object>) view.summary().get("industry");
        assertThat(industrySummary.get("multiActivity")).isEqualTo(true);
    }

    @Test
    void 발전원을_골랐고_그_대조표가_있으면_압력_출처를_발전원으로_남긴다() {
        // 준비(Given): 업종은 ENCORE 활동이 둘(encoreRows=2)이지만, 사업장이 발전원 COAL 을 골랐고 대조표 행도 있다.
        Actor actor = new Actor(7L, MemberRole.CORP, 3L);
        givenSavableSite(actor, "H4", new BigDecimal("0.800"));
        given(siteAccess.industryProfile(actor, 9L))
                .willReturn(new SiteAccess.IndustryProfile(9L, "35112", "COAL", 5L));
        given(repository.energySourceRows("COAL"))
                .willReturn(List.of(new EnergySourceRow("COAL", "CLIMATE", "H3", new BigDecimal("0.600"))));
        given(industries.findByCode("35112"))
                .willReturn(Optional.of(new IndustryMatch("35112", "섬유제품 제조업", List.of(), 2, null)));

        // 실행(When)
        var view = service.saveAssessment(actor, 9L);

        // 검증(Then): 계산에 쓴 발전원 맵이 그대로 출처로 남는다 — 표(pressure_result)와 결과 스냅샷 모두.
        assertThat(savedPressureRows(100L)).extracting(AssessmentRepository.PressureResultRow::source)
                .containsExactly("COAL");
        @SuppressWarnings("unchecked")
        var pressureSnapshot = (List<Map<String, Object>>) view.resultSnapshot().get("pressures");
        assertThat(pressureSnapshot).extracting(row -> row.get("source")).containsExactly("COAL");
        assertThat(pressureSnapshot).extracting(row -> row.get("level")).containsExactly("H3");
        // 발전원 맵을 썼으므로 업종-ENCORE 연결과 무관하다 — 복수 활동으로 표시하지 않는다.
        @SuppressWarnings("unchecked")
        var industrySummary = (Map<String, Object>) view.summary().get("industry");
        assertThat(industrySummary.get("multiActivity")).isEqualTo(false);
    }

    @Test
    void 발전원을_골랐어도_그_대조표가_없으면_압력_출처를_업종으로_남긴다() {
        // 준비(Given): 발전원 COAL 을 골랐지만 그 발전원의 대조표 행이 하나도 없다. 업종은 ENCORE 활동이 둘이다.
        Actor actor = new Actor(7L, MemberRole.CORP, 3L);
        givenSavableSite(actor, "H4", new BigDecimal("0.800"));
        given(siteAccess.industryProfile(actor, 9L))
                .willReturn(new SiteAccess.IndustryProfile(9L, "35112", "COAL", 5L));
        given(repository.energySourceRows("COAL")).willReturn(List.of());
        given(industries.findByCode("35112"))
                .willReturn(Optional.of(new IndustryMatch("35112", "섬유제품 제조업", List.of(), 2, null)));

        // 실행(When)
        var view = service.saveAssessment(actor, 9L);

        // 검증(Then): 계산은 업종 맵으로 돌아갔으므로 출처도 INDUSTRY 다. 발전원 코드를 적으면 안 된다.
        assertThat(savedPressureRows(100L)).extracting(AssessmentRepository.PressureResultRow::source)
                .containsExactly("INDUSTRY");
        @SuppressWarnings("unchecked")
        var pressureSnapshot = (List<Map<String, Object>>) view.resultSnapshot().get("pressures");
        assertThat(pressureSnapshot).extracting(row -> row.get("source")).containsExactly("INDUSTRY");
        assertThat(pressureSnapshot).extracting(row -> row.get("level")).containsExactly("H4");
        // 업종 맵을 썼고 ENCORE 활동이 둘이므로 복수 활동으로 표시한다.
        @SuppressWarnings("unchecked")
        var industrySummary = (Map<String, Object>) view.summary().get("industry");
        assertThat(industrySummary.get("multiActivity")).isEqualTo(true);
    }

    @Test
    void 이슈결과는_확인우선그룹_순서로_안정정렬해_저장한다() {
        // 준비(Given): 이슈가 두 개다 — 대조표 순서(ISSUE_REF 가 먼저, ISSUE_FIRST 가 나중)이지만,
        // 확인 우선 그룹은 ISSUE_FIRST 가 더 심각(FIRST)하고 ISSUE_REF 는 덜 심각(REFERENCE)하다.
        Actor actor = new Actor(7L, MemberRole.CORP, 3L);
        given(siteAccess.industryCodeOf(actor, 9L)).willReturn("35112");
        given(siteAccess.industryProfile(actor, 9L))
                .willReturn(new SiteAccess.IndustryProfile(9L, "35112", null, 5L));
        given(industries.schemeOf("35112")).willReturn(Optional.of("KSIC11"));
        given(repository.pressureCodesInOrder()).willReturn(List.of("CLIMATE", "WATER"));
        given(repository.industryPressureRows("35112")).willReturn(List.of(
                new IndustryPressureRow("CLIMATE", "L1", new BigDecimal("0.100")),
                new IndustryPressureRow("WATER", "H4", new BigDecimal("0.800"))));
        given(repository.issueDefinitionsInOrder()).willReturn(List.of(
                new IssuePriorityRules.IssueDefinition("ISSUE_REF", "참고 이슈", List.of("CLIMATE")),
                new IssuePriorityRules.IssueDefinition("ISSUE_FIRST", "우선 이슈", List.of("WATER"))));
        given(repository.pressureLevelScores()).willReturn(Map.of("L1", 1, "H4", 4));
        given(repository.locationLevelScores()).willReturn(Map.of("HIGH", 3));
        given(repository.priorityMatrix()).willReturn(Map.of());
        given(hexMap.settings()).willReturn(settingsMap());
        givenLocationContext(actor, 9L, 0d, true);
        given(appSettings.get("analysis.radii_km")).willReturn("1,3,5");
        given(siteAccess.inputSnapshot(actor, 9L)).willReturn(
                new SiteAccess.SiteInputSnapshot(null, null, null, null, null, null));
        given(siteAccess.headerOf(actor, 9L)).willReturn(new SiteAccess.SiteHeader(9L, 3L, "테스트 사업장"));
        given(repository.pressureNames()).willReturn(Map.of("CLIMATE", "기후", "WATER", "물"));
        given(repository.pressureLevelLabels()).willReturn(Map.of("L1", "낮음", "H4", "높음"));
        given(industries.nameOf("35112")).willReturn(Optional.of("섬유제품 제조업"));
        given(industries.classificationOf("35112")).willReturn(Optional.empty());
        given(tableVersions.active()).willReturn(Map.of());
        given(repository.saveAssessment(any())).willReturn(200L);

        // 실행(When)
        service.saveAssessment(actor, 9L);

        // 검증(Then): 대조표 순서는 ISSUE_REF, ISSUE_FIRST 였지만, 저장되는 순서·rank 는 확인 우선 그룹
        // 순서(FIRST 가 먼저)로 안정 정렬돼야 한다.
        var issueRowsCaptor = ArgumentCaptor.forClass(List.class);
        verify(repository).saveIssueResults(org.mockito.ArgumentMatchers.eq(200L), issueRowsCaptor.capture());
        @SuppressWarnings("unchecked")
        List<AssessmentRepository.IssueResultRow> issueRows = issueRowsCaptor.getValue();
        assertThat(issueRows).extracting(AssessmentRepository.IssueResultRow::issueCode)
                .containsExactly("ISSUE_FIRST", "ISSUE_REF");
        assertThat(issueRows.get(0).rank()).isEqualTo(1);
        assertThat(issueRows.get(1).rank()).isEqualTo(2);
    }

    @Test
    @SuppressWarnings("unchecked")
    void 진단을_저장하면_그때의_압력_동인과_대조표_버전_표시값을_결과_스냅샷에_고정한다() {
        // 준비(Given): 7번 회원, 9번 사업장(업종 35112, 발전원 없음). 압력은 CLIMATE 하나, 이슈는 ISSUE1 하나.
        Actor actor = new Actor(7L, MemberRole.CORP, 3L);
        given(siteAccess.industryCodeOf(actor, 9L)).willReturn("35112");
        given(siteAccess.industryProfile(actor, 9L))
                .willReturn(new SiteAccess.IndustryProfile(9L, "35112", null, 5L));
        given(industries.schemeOf("35112")).willReturn(Optional.of("KSIC11"));
        given(repository.pressureCodesInOrder()).willReturn(List.of("CLIMATE"));
        given(repository.industryPressureRows("35112")).willReturn(
                List.of(new IndustryPressureRow("CLIMATE", "H4", new BigDecimal("0.800"))));
        given(repository.issueDefinitionsInOrder()).willReturn(
                List.of(new IssuePriorityRules.IssueDefinition("ISSUE1", "이슈1", List.of("CLIMATE"))));
        given(repository.pressureLevelScores()).willReturn(Map.of("H4", 4));
        given(repository.locationLevelScores()).willReturn(Map.of("HIGH", 3));
        given(repository.priorityMatrix()).willReturn(Map.of());
        given(hexMap.settings()).willReturn(settingsMap());
        givenLocationContext(actor, 9L, 0d, true);
        given(appSettings.get("analysis.radii_km")).willReturn("1,3,5");
        given(siteAccess.inputSnapshot(actor, 9L)).willReturn(
                new SiteAccess.SiteInputSnapshot(null, null, null, null, null, null));
        given(siteAccess.headerOf(actor, 9L)).willReturn(new SiteAccess.SiteHeader(9L, 3L, "테스트 사업장"));
        given(repository.pressureNames()).willReturn(Map.of("CLIMATE", "기후"));
        given(repository.pressureLevelLabels()).willReturn(Map.of("H4", "높음"));
        given(industries.nameOf("35112")).willReturn(Optional.of("섬유제품 제조업"));
        given(industries.classificationOf("35112")).willReturn(Optional.empty());
        given(tableVersions.active()).willReturn(Map.of("INDUSTRY_PRESSURE", 10L));
        // 준비(Given): 압력 종류 기준정보 — CLIMATE 의 동인은 "기후 변화", 이번 진단과 무관한 WATER 는 동인이
        // 비어 있다(driver=NULL 행). 이 빈 행 하나 때문에 저장이 실패하면 안 된다.
        given(pressureTypes.all()).willReturn(List.of(
                new PressureType("CLIMATE", "기후", "기후 변화"), new PressureType("WATER", "물", null)));
        // 준비(Given): 지금(=저장 시점) 활성인 대조표 버전의 표시 메타데이터(라벨 등)
        given(tableVersions.allActive()).willReturn(List.of(new ActiveTableVersion(10L, "INDUSTRY_PRESSURE",
                "업종-압력 v1", Instant.parse("2026-11-01T00:00:00Z"), "2026.1", LocalDate.parse("2026-10-31"))));
        given(repository.saveAssessment(any())).willReturn(100L);

        // 실행(When): 9번 사업장의 진단을 저장한다.
        service.saveAssessment(actor, 9L);

        // 검증(Then): 결과 스냅샷의 압력 행에 그때 동인(driver)이 고정돼야 한다 — 나중에 기준정보가 바뀌어도
        // 조회 응답은 이 값을 그대로 쓴다.
        // 결과 스냅샷은 행을 만든 뒤 따로 붙이므로 붙일 때 넘긴 값을 본다.
        var snapshot = attachedResultSnapshot(100L);
        var pressureRows = (List<Map<String, Object>>) snapshot.get("pressures");
        assertThat(pressureRows.get(0)).containsEntry("driver", "기후 변화");
        // 점수는 자릿수까지 그대로여야 한다. BigDecimal 이 double 로 바뀌면 0.800 이 0.8 로 저장돼
        // 보고서 PDF·엑셀의 출력 문자열이 달라진다.
        assertThat(pressureRows.get(0))
                .as("자릿수까지 보존돼야 할 압력 점수")
                .containsEntry("score", new BigDecimal("0.800"));
        // 검증(Then): 그때 활성이던 대조표 버전의 종류·번호·라벨도 결과 스냅샷에 고정돼야 한다.
        var versionRows = (List<Map<String, Object>>) snapshot.get("tableVersions");
        assertThat(versionRows).hasSize(1);
        assertThat(versionRows.get(0)).containsEntry("kind", "INDUSTRY_PRESSURE")
                .containsEntry("id", 10L).containsEntry("label", "업종-압력 v1");
    }

    @Test
    void 저장때_입력번호와_지금_입력번호가_같으면_최신_결과다() {
        // 준비(Given): 7번 회원, 9번 사업장. 지금 사업장 입력 변경 번호는 5다.
        Actor actor = new Actor(7L, MemberRole.CORP, 3L);
        given(siteAccess.inputRevisionOf(actor, 9L)).willReturn(5L);
        // 준비(Given): 저장된 진단도 그때 입력 변경 번호가 5였다(같음).
        given(repository.latestAssessment(9L)).willReturn(Optional.of(
                new AssessmentRepository.StoredAssessment(100L, OffsetDateTime.now(), 5L,
                        Map.of("industryCode", "35112"), Map.of(), Map.of(), Map.of("pressures", List.of()))));
        // 준비(Given): 응답에 보여줄 사업장 헤더는 "지금" 값을 다시 읽는다(과거 진단 스냅샷과 별개).
        given(siteAccess.headerOf(actor, 9L)).willReturn(new SiteAccess.SiteHeader(9L, 3L, "테스트 사업장"));

        // 실행(When): 9번 사업장의 가장 최근 진단을 읽는다.
        var view = service.latest(actor, 9L);

        // 검증(Then): 입력 변경 번호가 같으므로 최신 결과(stale=false)여야 하고, 사업장 헤더도 담겨야 한다.
        assertThat(view).isPresent();
        assertThat(view.get().id()).isEqualTo(100L);
        assertThat(view.get().stale()).isFalse();
        assertThat(view.get().staleReason()).isNull();
        assertThat(view.get().site()).isEqualTo(new SiteAccess.SiteHeader(9L, 3L, "테스트 사업장"));
    }

    @Test
    void 저장때_입력번호가_지금과_다르면_과거_결과로_구분한다() {
        // 준비(Given): 지금 사업장 입력 변경 번호는 6인데, 저장된 진단은 5일 때 했다(그 사이 사업장 입력이 바뀜).
        Actor actor = new Actor(7L, MemberRole.CORP, 3L);
        given(siteAccess.inputRevisionOf(actor, 9L)).willReturn(6L);
        given(repository.latestAssessment(9L)).willReturn(Optional.of(
                new AssessmentRepository.StoredAssessment(100L, OffsetDateTime.now(), 5L,
                        Map.of(), Map.of(), Map.of(), Map.of())));

        // 실행(When): 9번 사업장의 가장 최근 진단을 읽는다.
        var view = service.latest(actor, 9L);

        // 검증(Then): 입력 변경 번호가 다르므로 과거 결과(stale=true)여야 하고, 결과 자체는 지우지 않고 그대로 돌려줘야 한다.
        assertThat(view).isPresent();
        assertThat(view.get().stale()).isTrue();
        assertThat(view.get().staleReason()).isNotBlank();
    }

    @Test
    void 저장때_입력번호가_없으면_확인할_수_없어_과거_결과로_구분한다() {
        // 준비(Given): 저장된 진단에 site_input_revision 이 없다(예전 자료).
        Actor actor = new Actor(7L, MemberRole.CORP, 3L);
        given(siteAccess.inputRevisionOf(actor, 9L)).willReturn(5L);
        given(repository.latestAssessment(9L)).willReturn(Optional.of(
                new AssessmentRepository.StoredAssessment(100L, OffsetDateTime.now(), null,
                        Map.of(), Map.of(), Map.of(), Map.of())));

        // 실행(When): 9번 사업장의 가장 최근 진단을 읽는다.
        var view = service.latest(actor, 9L);

        // 검증(Then): 비교할 입력 변경 번호가 없으므로 과거 결과(stale=true)로 봐야 한다.
        assertThat(view).isPresent();
        assertThat(view.get().stale()).isTrue();
    }

    @Test
    void 진단을_한번도_안했으면_빈_결과다() {
        // 준비(Given): 9번 사업장에 저장된 진단이 없다.
        Actor actor = new Actor(7L, MemberRole.CORP, 3L);
        given(repository.latestAssessment(9L)).willReturn(Optional.empty());

        // 실행(When): 9번 사업장의 가장 최근 진단을 읽는다.
        var view = service.latest(actor, 9L);

        // 검증(Then): 빈 결과여야 한다(자동으로 진단을 만들지 않는다).
        assertThat(view).isEmpty();
    }

    @Test
    void 업종을_제거한_뒤에도_과거_진단_결과는_그대로_읽을_수_있다() {
        // 준비(Given): 사업장의 업종이 지워져도(industryCodeOf/energyModeOf 가 거절할 수 있는 상태라도)
        // latest 는 industryProfile 을 쓰지 않으므로(inputRevisionOf 만 좁게 읽는다) 영향받지 않는다.
        Actor actor = new Actor(7L, MemberRole.CORP, 3L);
        given(siteAccess.inputRevisionOf(actor, 9L)).willReturn(0L);
        given(repository.latestAssessment(9L)).willReturn(Optional.of(
                new AssessmentRepository.StoredAssessment(100L, OffsetDateTime.now(), 5L,
                        Map.of(), Map.of(), Map.of(), Map.of())));

        // 실행(When)+검증(Then): industryProfile 을 전혀 부르지 않고도 과거 결과(stale=true)를 읽어야 한다.
        var view = service.latest(actor, 9L);
        assertThat(view).isPresent();
        assertThat(view.get().stale()).isTrue();
        verify(siteAccess, never()).industryProfile(any(), anyLong());
    }

    @Test
    void 업종을_선택하지_않았으면_진단_저장을_거절한다() {
        // 준비(Given): 7번 회원, 9번 사업장인데 업종코드가 없다(업종 미선택). industryCodeOf 는 energyModeOf 를
        // 조회하지 않으므로, 업종이 null 이어도 예외 없이 그대로 돌려준다.
        Actor actor = new Actor(7L, MemberRole.CORP, 3L);
        given(siteAccess.industryCodeOf(actor, 9L)).willReturn(null);

        // 실행(When)+검증(Then): 저장을 시도하면 거절돼야 하고, 계산은 아예 시작되면 안 된다.
        assertThatThrownBy(() -> service.saveAssessment(actor, 9L)).isInstanceOf(CustomException.class);
        verify(repository, never()).pressureCodesInOrder();
        verify(repository, never()).saveAssessment(any());
        verify(siteAccess, never()).industryProfile(any(), anyLong());
    }

    @Test
    void KSIC11이_아닌_분류의_업종이면_진단_저장을_거절한다() {
        // 준비(Given): 9번 사업장의 업종코드는 있지만, 그 업종의 분류 체계가 KSIC11이 아니다(LEGACY).
        Actor actor = new Actor(7L, MemberRole.CORP, 3L);
        given(siteAccess.industryCodeOf(actor, 9L)).willReturn("OLD001");
        given(industries.schemeOf("OLD001")).willReturn(Optional.of("LEGACY"));

        // 실행(When)+검증(Then): 저장을 시도하면 거절돼야 하고, 계산은 아예 시작되면 안 된다.
        assertThatThrownBy(() -> service.saveAssessment(actor, 9L)).isInstanceOf(CustomException.class);
        verify(repository, never()).pressureCodesInOrder();
        verify(repository, never()).saveAssessment(any());
    }
}
