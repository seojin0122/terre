package kr.terre.domain.assessment.application;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import kr.terre.domain.assessment.model.AssessmentRepository;
import kr.terre.domain.assessment.model.ActionRecommendationRepository;
import kr.terre.domain.assessment.model.ActionRecommendations;
import kr.terre.domain.assessment.model.HexMapRepository;
import kr.terre.domain.assessment.model.HexMapRules;
import kr.terre.domain.assessment.model.HexSettings;
import kr.terre.domain.assessment.model.IssuePriorityRules;
import kr.terre.domain.assessment.model.PressureAssessmentRules;
import kr.terre.domain.assessment.model.PressureAssessmentRules.PressureResult;
import kr.terre.domain.evidence.application.EvidenceAssessmentService;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.reference.application.CurrentReferenceVersions;
import kr.terre.domain.reference.application.ActivityRecommendationCatalog;
import kr.terre.domain.reference.application.IndustryClassificationView;
import kr.terre.domain.reference.application.IndustryQueryService;
import kr.terre.domain.reference.application.PressureTypeQueryService;
import kr.terre.domain.setting.application.Settings;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.domain.species.application.NearbySpeciesService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.permission.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/** 사업장 하나의 압력 13개 수준·이슈별 확인 우선 그룹을 계산하고, 진단으로 저장하는 유스케이스. */
@Service
@RequiredArgsConstructor
public class AssessmentService {

    // 진단을 계산할 수 있는 업종 분류 체계. 이 체계가 아니면(미선택·LEGACY 등) 계산 전에 거절한다.
    private static final String KSIC11_SCHEME = "KSIC11";
    // 발전원을 고르지 않았거나 그 발전원의 대조표 자료가 없어 업종 맵을 그대로 쓴 경우의 압력 출처 표시.
    private static final String INDUSTRY_SOURCE = "INDUSTRY";

    private final SiteAccess siteAccess;
    private final AssessmentRepository repository;
    // 핵사곤 지도와 공유하는 설정값(hex.*, priority.*)을 읽는 포트. 확인 우선 그룹 임계값(priority.*)에 재사용한다.
    private final HexMapRepository hexMap;
    // 업종명·ISIC5 연결 현황(후보·버전·출처) 조회. reference 도메인 공개 서비스.
    private final IndustryQueryService industries;
    // 지금 활성인 대조표 버전 전체 조회. reference 도메인 공개 서비스.
    private final CurrentReferenceVersions tableVersions;
    // 압력 종류의 자연 변화 동인(driver) 조회. 결과 스냅샷에 그때 값으로 고정한다. reference 도메인 공개 서비스.
    private final PressureTypeQueryService pressureTypes;
    // 진단 전용 분석 반경(analysis.*) 설정값을 읽는 포트. setting 도메인 공개 서비스.
    private final Settings appSettings;
    // 사업장 주변 보호종 양성 기록 집계. species 도메인 공개 서비스.
    private final NearbySpeciesService speciesService;
    // 진단 저장 때 map·diag·site 규칙 지표의 자동 근거를 남기는 근거(evidence) 도메인 공개 서비스.
    private final EvidenceAssessmentService evidenceAssessmentService;
    // 반경 안 보호종을 근거로 남기고, 검토에서 승인된 종에 Verified 를 매긴다(F-30).
    private final AssessmentSpeciesEvidenceService speciesEvidence;
    private final ActivityRecommendationCatalog activityCatalog;
    private final ActionRecommendationRepository actionRecommendations;
    // 스냅샷 줄(record)을 저장·응답이 함께 쓰는 Map 모양으로 바꾼다. rows(...) 한곳에서만 쓴다.
    private final ObjectMapper json;

    /**
     * 사업장의 업종(KSIC)으로 압력 13개의 수준을 계산한다. 발전원을 골랐고(energySource != null) 그
     * 발전원의 대조표 행이 하나라도 있으면 발전원 맵 전체로 13개를 계산하고, 그 외(발전원을 안 골랐거나
     * 골랐어도 자료가 아예 없으면)에는 업종 맵 전체로 계산한다 — 둘을 섞지 않는다. 고른 맵에 없는 압력
     * 코드는 데이터없음(ND, 점수 null)으로 채운다. 업종 조회와 발전원 조회 사이에 대조표 활성 버전이
     * 바뀌어 값이 섞이지 않도록 한 트랜잭션으로 묶는다.
     *
     * @param actor  지금 요청한 사람(역할·소속 기업). 사업장 소유권 확인에 쓰인다.
     * @param siteId 압력을 계산할 사업장 번호. 다른 기업 사업장이면 404.
     * @return 압력 기준 코드 전체(보통 13개)의 계산 결과. 자료가 전혀 없어도 빈 리스트가 아니라 전부 ND로 채워진다.
     */
    @RequireRole({MemberRole.CORP, MemberRole.CONSULTANT, MemberRole.ADMIN})
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<PressureResult> pressures(Actor actor, long siteId) {
        // 사업장의 소유권을 확인하면서 업종코드(KSIC)·발전원을 읽어 와(다른 기업 사업장이면 여기서 404) 계산한다.
        // 발전원은 SiteAccess 가 업종의 처리방식(auto/select/none)까지 반영해 이미 계산해 돌려준 값이다.
        return pressuresOf(siteAccess.industryProfile(actor, siteId)).results();
    }

    /**
     * 사업장의 압력 13개 계산 결과와 위치 민감도로, 이슈 종류 전체의 확인 우선 그룹을 계산한다. 압력 계산과
     * 같은 트랜잭션에서 읽어, 중간에 대조표 활성 버전이 바뀌어 압력·이슈 판정이 섞이지 않게 한다.
     *
     * @param actor  지금 요청한 사람(역할·소속 기업). 사업장 소유권 확인에 쓰인다.
     * @param siteId 이슈를 계산할 사업장 번호. 다른 기업 사업장이면 404.
     * @return 이슈별 확인 우선 그룹 판정 결과(이슈 종류의 정렬 순서대로)
     */
    @RequireRole({MemberRole.CORP, MemberRole.CONSULTANT, MemberRole.ADMIN})
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<IssuePriorityRules.IssueResult> issuePriorities(Actor actor, long siteId) {
        // 1) 사업장의 압력 13개 계산 결과를 구한다(같은 트랜잭션이라 중간에 대조표 버전이 안 바뀐다).
        List<PressureResult> pressureResults = pressures(actor, siteId);
        // 2) 사업장의 위치 민감도(HIGH/MID/ND)를 판정한다.
        LocationContext ctx = locationContext(actor, siteId);
        // 3) 이슈 종류 전체를 압력 결과·위치 민감도·확인 우선 그룹 임계값에 맞춰 한 번에 판정한다.
        return classify(repository.issueDefinitionsInOrder(), pressureResults, repository.pressureLevelScores(),
                ctx, hexSettings());
    }

    /**
     * 사업장의 압력·이슈 계산 결과와 그때 입력·대조표 버전을 묶어 진단으로 저장한다. 나중에 기준이 바뀌거나
     * 사업장 입력이 바뀌어도, 저장된 결과(result_snapshot)는 그대로 보여 줄 수 있다.
     *
     * <p>사전조건 확인 뒤 네 단계로 진행한다. 계산에 쓸 값은 1단계에서 한 번씩만 읽고, 2단계는 그 값으로
     * 저장할 모양만 만든다. 3단계의 저장 순서에는 이유가 있으니 바꾸지 않는다.
     *
     * @param actor  지금 요청한 사람(역할·소속 기업). 사업장 소유권 확인에 쓰인다.
     * @param siteId 진단을 저장할 사업장 번호. 다른 기업 사업장이면 404.
     * @return 새로 저장된 진단(지금 막 저장했으므로 stale=false)
     */
    @RequireRole({MemberRole.CORP, MemberRole.CONSULTANT, MemberRole.ADMIN})
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public AssessmentView saveAssessment(Actor actor, long siteId) {
        // 0) 업종을 선택했는지, KSIC11 분류인지 미리 확인한다. industryCodeOf 는 industryProfile 과 달리
        // 발전원 처리 방식(energyModeOf)을 조회하지 않아서, 업종이 null 이어도 예외 없이 그대로 돌려준다 —
        // 그래서 이 사전조건을 다른 어떤 조회보다도 먼저 안전하게 검사할 수 있다.

        // 0-1) 사업장의 업종 코드를 읽는다. 이 호출이 사업장 소유권도 같이 본다 — 남의 기업 사업장이면 여기서 404.
        String industryCode = siteAccess.industryCodeOf(actor, siteId);
        // 0-2) 업종을 아직 고르지 않았으면(빈 문자열 포함) 읽어 올 대조표 행 자체가 없으므로 여기서 멈춘다.
        if (industryCode == null || industryCode.isBlank()) {
            throw new CustomException(ErrorCode.INVALID_REQUEST, "업종을 먼저 선택해 주세요.");
        }
        // 0-3) 그 업종이 어느 분류 체계인지 읽는다. 기준표에 없는 코드면 빈 Optional 이라 null 이 된다.
        String scheme = industries.schemeOf(industryCode).orElse(null);
        // 0-4) 압력 대조표는 KSIC11 기준으로만 있다. 옛 분류(LEGACY)·기본값(BASIC)·없는 코드(null)는 모두 거절한다.
        if (!KSIC11_SCHEME.equals(scheme)) {
            throw new CustomException(ErrorCode.INVALID_REQUEST, "KSIC11 분류가 아닌 업종은 진단할 수 없습니다.");
        }

        // ── 1. 계산 ── 필요한 값을 한 번씩만 읽는다(같은 트랜잭션이라 대조표 버전·설정이 중간에 안 바뀐다).
        // 1-1) 업종·발전원·입력 변경 번호와, 사업장이 입력한 사업 활동 정보를 읽는다.
        SiteAccess.IndustryProfile profile = siteAccess.industryProfile(actor, siteId);
        SiteAccess.SiteInputSnapshot siteInput = siteAccess.inputSnapshot(actor, siteId);
        // 1-2) 압력 13개와, 그 값이 어느 맵(업종 또는 고른 발전원)에서 나왔는지를 함께 구한다.
        Pressures pressures = pressuresOf(profile);
        // 1-3) 위치 민감도와 이슈별 확인 우선 그룹을 판정한다. 판정 · 근거 · 설정 스냅샷이 같은 값을 쓰도록
        //      위치 · 이슈 정의 · 점수 · 임계값을 여기서 한 번만 읽는다.
        LocationContext ctx = locationContext(actor, siteId);
        HexSettings thresholds = hexSettings();
        List<IssuePriorityRules.IssueDefinition> issueDefinitions = repository.issueDefinitionsInOrder();
        Map<String, Integer> pressureLevelScores = repository.pressureLevelScores();
        // 1-4) 확인 우선 그룹(FIRST→CHECK→REFERENCE→INCALCULABLE→NOT_RELEVANT) 순서로 안정 정렬한다.
        //      같은 그룹 안에서는 이슈 종류의 대조표 순서(issue_type.sort)를 그대로 둔다.
        List<IssuePriorityRules.IssueResult> sortedIssues = classify(issueDefinitions, pressures.results(),
                pressureLevelScores, ctx, thresholds).stream()
                .sorted(Comparator.comparingInt(r -> r.priority().group().ordinal()))
                .toList();
        // 1-5) 그룹별로 한 번 묶어 둔다. 요약 건수 · 우선 이슈 코드 · 자동 근거의 이슈 이름 · 사업장 캐시가 함께 쓴다.
        Map<HexMapRules.Group, List<IssuePriorityRules.IssueResult>> issuesByGroup = byGroup(sortedIssues);
        // 1-6) 이슈별 판정 근거를 한 번 만든다. 결과 스냅샷과 issue_result 행이 같은 값을 쓴다.
        Map<String, String> pressureNames = repository.pressureNames();
        Map<String, String> levelLabels = repository.pressureLevelLabels();
        Map<String, List<String>> evidenceByIssue = evidenceByIssue(sortedIssues, issueDefinitions,
                pressures.results(), pressureNames, levelLabels, pressureLevelScores, ctx);
        // 1-7) 지금 활성인 대조표 버전(종류별 id)과 화면에 보여 줄 표시값을 같은 시점에 고정한다 — 나중에 관리자가
        //      다른 버전을 활성화해도 이 진단은 그때 쓴 버전을 보여 줘야 한다. (table_versions 칼럼은 다른 곳이
        //      종류→id 모양으로 읽어서 바꾸지 않는다.)
        Map<String, Object> tableVersionsSnapshot = new HashMap<>(tableVersions.active());
        List<TableVersionRow> versionRows = tableVersions.allActive().stream()
                .map(v -> new TableVersionRow(v.kind(), v.id(), v.label(), v.dataVersion(),
                        v.refDate() == null ? null : v.refDate().toString()))
                .toList();
        // 1-8) 활동 추천을 이 진단에서 쓴 이슈-활동 대조표 버전으로 한 번 계산한다.
        List<ActionRecommendations.Recommendation> rankedActions =
                rankedActions(tableVersionsSnapshot.get("ISSUE_ACTIVITY"), sortedIssues);
        // 1-9) 분석 반경들(analysis.radii_km, m 단위). m 로 바꾼 뒤 한 번만 정렬·중복 제거한다. 종 근거
        //      (SpeciesEvidence.Input)와 사업장 주변 조회(SiteNearbyRadii)가 같은 설정을 이렇게 다듬어 쓰고, 종 근거
        //      저장은 진단 행의 radius_m 과 배열이 같은지 비교한다. 적힌 순서 그대로 두면 설정이 10,5,1 이나
        //      1,5,5,10 일 때 저장이 거절된다. 진단 행 · 설정 스냅샷 · 종 근거 준비가 모두 이 목록 하나를 쓴다.
        List<Integer> radiusM = Arrays.stream(appSettings.get("analysis.radii_km").split(","))
                .map(String::trim).filter(s -> !s.isBlank()).map(AssessmentService::kmToM)
                .distinct().sorted().toList();

        // ── 2. 스냅샷 조립 ── 1단계 값으로 저장할 모양만 만든다.
        String industryName = industries.nameOf(profile.industryCode()).orElse(null);
        IndustryClassificationView classification = industries.classificationOf(profile.industryCode()).orElse(null);
        Map<String, Object> industryMapping = classification != null && classification.industryMapping() != null
                ? industryMappingSnapshot(classification.industryMapping()) : null;
        Map<String, Object> resultSnapshot = resultSnapshot(pressures, sortedIssues, evidenceByIssue, pressureNames,
                levelLabels, versionRows, rankedActions);
        Map<String, Object> input = inputSnapshot(profile, siteInput, industryMapping);
        Map<String, Object> summary = summary(profile, industryName, classification, industryMapping,
                pressures.source(), issuesByGroup, ctx);
        Map<String, Object> spatial = spatialSnapshot(ctx);
        Map<String, Object> settingsSnapshot = map(new SettingsSnapshot(ctx.coreRadiusM(), radiusM,
                thresholds.firstMin(), thresholds.checkMin(),
                thresholds.noLocationFirstMin(), thresholds.noLocationCheckMin()));

        // ── 3. 저장 ── 순서를 바꾸지 않는다.
        // 3-1) 진단 행을 먼저 만든다. 결과 스냅샷은 아직 붙이지 않는다 — 종 근거를 쓰는 쪽이
        //      "아직 스냅샷이 없는, 이 트랜잭션에서 만든 행" 만 건드리도록 막혀 있기 때문이다.
        long assessmentId = repository.saveAssessment(new AssessmentRepository.NewAssessment(siteId,
                actor.memberId(), tableVersionsSnapshot, radiusM, summary, input, spatial, settingsSnapshot,
                profile.inputRevision(), null));
        // 3-2) 반경 안 보호종을 근거로 남긴다. 검토에서 후보유지된 종은 여기서 Verified 가 된다(F-30).
        //      이 호출이 없으면 아무리 승인해도 신뢰도가 올라올 자리가 생기지 않는다.
        //
        //      단, 기준 반경이 최소 공개 반경보다 좁으면 남기지 않는다. 종 근거는 요약에 승인 보호종 수
        //      (endangeredVerified)와 종 묶음(speciesEvidence)을 함께 적는데, 그건 관측 위치를 역추적할 수
        //      있는 넓이에서 내보내면 안 되는 값이다(F-09). endangeredWithinCore 한 칸만 가리고 이쪽을 두면
        //      화면·보고서가 다른 칸에서 같은 숫자를 그대로 보여 준다.
        //
        //      맞바꾼 것: 이 반경에서는 승인된 종이 Verified 로 올라오지 못한다. 가리면서 기록만 남기려면
        //      종 근거 쪽(JdbcSpeciesEvidenceRepository, S15P31C107-61)이 반경을 알아야 하는데 그건 다른
        //      담당이라, 여기서는 아예 부르지 않는 쪽을 골랐다.
        if (ctx.coreRadiusM() >= speciesMinDisplayRadiusM()) {
            speciesEvidence.save(assessmentId,
                    speciesEvidence.prepare(ctx.point().lat(), ctx.point().lng(), radiusM, ctx.coreRadiusM()));
        }
        // 3-3) 종 근거가 자리를 잡은 뒤에 결과 스냅샷을 붙이고, 저장이 끝난 요약을 받는다. 종 근거가 raw SQL 로
        //      더해 둔 speciesEvidence · endangeredVerified 와 승인 종 문장이 여기 들어 있다.
        Map<String, Object> savedSummary = repository.attachResultSnapshot(assessmentId, resultSnapshot);
        // 3-4) 방금 계산한 불변 사실을 넘겨 자동 근거를 만든다. 결과 행은 아직 저장 전이라 다시 읽지 않는다.
        SiteAccess.SiteHeader siteHeader = siteAccess.headerOf(actor, siteId);
        evidenceAssessmentService.recordFromAssessment(siteAccess.orgIdOf(actor, siteId), siteId, assessmentId,
                evidenceFacts(siteHeader, industryName, ctx, siteInput, pressures.results(), pressureNames,
                        levelLabels, issuesByGroup, versionRows));
        // 3-5) 압력 13개를 pressure_result 에, 이슈 전체를 issue_result 에 행 단위로도 남긴다 — JSON 스냅샷과
        //      달리, 나중에 "확인 우선 그룹이 FIRST인 이슈만" 같은 조회를 표로 바로 할 수 있게 하기 위해서다.
        repository.savePressureResults(assessmentId, pressures.results().stream()
                .map(p -> new AssessmentRepository.PressureResultRow(p.pressureCode(), p.score(), p.level(),
                        pressures.source()))
                .toList());
        repository.saveIssueResults(assessmentId, issueRows(sortedIssues, evidenceByIssue, ctx));
        actionRecommendations.save(assessmentId, rankedActions);
        // 3-6) 사업장 목록 정렬·표시용 캐시(위치 민감도, 그룹별 이슈 수)를 갱신한다.
        siteAccess.recordDiagnosisSummary(actor, siteId, ctx.location().name(),
                issuesIn(issuesByGroup, HexMapRules.Group.FIRST).size(),
                issuesIn(issuesByGroup, HexMapRules.Group.CHECK).size(),
                issuesIn(issuesByGroup, HexMapRules.Group.REFERENCE).size());

        // ── 4. 응답 ── 방금 저장한 그대로 돌려준다(막 저장했으므로 stale=false). created_at 은 DB 시계 대신
        // 지금 시각으로 근사한다 — 같은 요청 안이라 차이가 없고, 저장을 위해 다시 읽는 조회를 하나 줄인다.
        //
        // 요약은 메모리에 만들어 둔 것이 아니라 저장이 끝난 값(savedSummary)을 쓴다. 종 근거가 raw SQL 로
        // 더해 둔 칸은 메모리 쪽에 없어서, 그대로 돌려주면 다시 연 화면과 답이 달라진다.
        return new AssessmentView(assessmentId, OffsetDateTime.now(), false, null,
                siteHeader, input, savedSummary, spatial, resultSnapshot);
    }

    /**
     * 업종·발전원으로 압력 13개를 계산하고, 그 값이 어느 맵에서 나왔는지 함께 돌려준다. 출처는 계산과 같은
     * 판정({@link PressureAssessmentRules#usesEnergySource})으로 정한다 — 대조표를 다시 읽지 않는다.
     */
    private Pressures pressuresOf(SiteAccess.IndustryProfile profile) {
        // 1) 압력 기준 코드 전체(보통 13개, 정렬된 순서)를 읽는다. 결과는 이 순서·개수를 그대로 따른다.
        List<String> pressureCodes = repository.pressureCodesInOrder();
        // 2) 업종코드(KSIC)로 업종-압력 대조표 행을 읽어 온다. 대조표는 업종·압력 쌍마다 행이 하나뿐이다.
        List<PressureAssessmentRules.IndustryPressureRow> industryRows =
                repository.industryPressureRows(profile.industryCode());
        // 3) 발전원을 선택했으면(energySource != null) 그 발전원의 압력 대조표 행을 읽어 온다. 안 골랐으면
        //    호출할 필요가 없다(어차피 PressureAssessmentRules.assess 가 쓰지 않는다).
        List<PressureAssessmentRules.EnergySourceRow> energyRows = profile.energySource() == null
                ? List.of() : repository.energySourceRows(profile.energySource());
        // 4) 발전원 맵을 쓰면 발전원 맵 전체로, 아니면 업종 맵 전체로 압력 기준 13개를 계산한다(둘을 섞지 않는다).
        List<PressureResult> results =
                PressureAssessmentRules.assess(pressureCodes, industryRows, profile.energySource(), energyRows);
        String source = PressureAssessmentRules.usesEnergySource(profile.energySource(), energyRows)
                ? profile.energySource() : INDUSTRY_SOURCE;
        return new Pressures(results, source);
    }

    /** 압력 계산 결과와 그 출처(고른 발전원 코드, 또는 업종 맵이면 INDUSTRY). */
    private record Pressures(List<PressureResult> results, String source) {}

    /**
     * 이슈 종류 전체의 확인 우선 그룹을 판정한다. 조회(issuePriorities)와 저장(saveAssessment)이 같은 판정을
     * 쓰도록 한곳에 둔다. 위치 임계값(hex.near_km)은 쓰지 않는다 — 진단의 위치 판정은 analysis.core_radius_km
     * 기준이다(locationContext).
     *
     * <p>압력 수준×위치 민감도 대조표(priorityMatrix)는 판정에만 쓰여서 인자로 받지 않고 여기서 읽는다.
     * 한 번의 진단에서 이 메서드는 한 번만 불리므로 대조표도 한 번만 읽힌다.
     */
    private List<IssuePriorityRules.IssueResult> classify(List<IssuePriorityRules.IssueDefinition> definitions,
            List<PressureResult> pressureResults, Map<String, Integer> pressureLevelScores, LocationContext ctx,
            HexSettings thresholds) {
        return IssuePriorityRules.classifyAll(definitions, pressureResults, pressureLevelScores, ctx.location(),
                ctx.locationScore(), repository.priorityMatrix(), thresholds);
    }

    /** 정렬된 이슈를 확인 우선 그룹별로 묶는다. 그룹 안의 순서는 정렬된 순서 그대로다. */
    private static Map<HexMapRules.Group, List<IssuePriorityRules.IssueResult>> byGroup(
            List<IssuePriorityRules.IssueResult> sortedIssues) {
        return sortedIssues.stream().collect(Collectors.groupingBy(r -> r.priority().group(),
                () -> new EnumMap<>(HexMapRules.Group.class), Collectors.toList()));
    }

    /** 그 그룹의 이슈(없으면 빈 목록). */
    private static List<IssuePriorityRules.IssueResult> issuesIn(
            Map<HexMapRules.Group, List<IssuePriorityRules.IssueResult>> issuesByGroup, HexMapRules.Group group) {
        return issuesByGroup.getOrDefault(group, List.of());
    }

    /** 이슈별 판정 근거(화면에 보여 줄 문장 목록). 결과 스냅샷과 issue_result 행이 같은 값을 쓴다. */
    private static Map<String, List<String>> evidenceByIssue(List<IssuePriorityRules.IssueResult> sortedIssues,
            List<IssuePriorityRules.IssueDefinition> definitions, List<PressureResult> pressureResults,
            Map<String, String> pressureNames, Map<String, String> levelLabels,
            Map<String, Integer> pressureLevelScores, LocationContext ctx) {
        Map<String, PressureResult> pressureByCode = pressureResults.stream()
                .collect(Collectors.toMap(PressureResult::pressureCode, p -> p));
        Map<String, IssuePriorityRules.IssueDefinition> definitionByCode = definitions.stream()
                .collect(Collectors.toMap(IssuePriorityRules.IssueDefinition::issueCode, d -> d));
        return sortedIssues.stream().collect(Collectors.toMap(
                IssuePriorityRules.IssueResult::issueCode,
                r -> evidenceOf(definitionByCode.get(r.issueCode()), r.priority(), pressureByCode,
                        pressureNames, levelLabels, pressureLevelScores, ctx)));
    }

    /**
     * 이 진단에서 쓴 이슈-활동 대조표 버전으로 활동 추천 순위를 매긴다. 버전이 없으면 후보 없이 순위를 매긴다 —
     * 빈 목록도 저장해 '정상 추천 0개'와 추천을 보존하지 않던 과거 진단을 구분한다.
     */
    private List<ActionRecommendations.Recommendation> rankedActions(Object activityVersion,
            List<IssuePriorityRules.IssueResult> sortedIssues) {
        List<ActionRecommendations.Candidate> candidates = activityVersion instanceof Number version
                ? activityCatalog.links(version.longValue()).stream().map(row -> new ActionRecommendations.Candidate(
                        row.activityCode(), row.issueCode(), row.name(), row.groupName(), row.mitigationStep(),
                        row.difficulty(), row.effect(), row.ecosystem(), row.description(), row.execAvailable(),
                        row.fitScore())).toList()
                : List.of();
        Map<String, String> groupNames = activityCatalog.groupNames();
        List<ActionRecommendations.Issue> issues = sortedIssues.stream().map(row -> new ActionRecommendations.Issue(
                row.issueCode(), row.name(), row.priority().group().name(),
                groupNames.get(row.priority().group().name()))).toList();
        return ActionRecommendations.rank(issues, candidates);
    }

    /** 결과 스냅샷(압력·이슈·대조표 버전·추천). 핵사곤 지도가 읽는 모양과 같다. */
    private Map<String, Object> resultSnapshot(Pressures pressures, List<IssuePriorityRules.IssueResult> sortedIssues,
            Map<String, List<String>> evidenceByIssue, Map<String, String> pressureNames,
            Map<String, String> levelLabels, List<TableVersionRow> versionRows,
            List<ActionRecommendations.Recommendation> rankedActions) {
        // 압력 종류별 자연 변화 동인(driver)도 지금 값으로 고정한다. driver 가 빈(NULL) 종류가 있어도 실패하지
        // 않도록 Collectors.toMap(값 null 이면 예외) 대신 HashMap 에 그대로 넣는다.
        Map<String, String> driverByCode = new HashMap<>();
        pressureTypes.all().forEach(type -> driverByCode.put(type.code(), type.driver()));
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("pressures", rows(pressures.results().stream()
                .map(p -> new PressureRow(p.pressureCode(), pressureNames.get(p.pressureCode()),
                        driverByCode.get(p.pressureCode()), p.level(), levelLabels.get(p.level()),
                        p.score(), pressures.source()))
                .toList()));
        snapshot.put("issues", rows(sortedIssues.stream()
                .map(r -> new IssueRow(r.issueCode(), r.name(), r.priority().group().name(),
                        r.priority().pressureLevel(), r.priority().noLocation(),
                        evidenceByIssue.get(r.issueCode())))
                .toList()));
        snapshot.put("tableVersions", rows(versionRows));
        snapshot.put("recommendations", rankedActions);
        return snapshot;
    }

    /** 진단 입력 전체(업종코드·발전원·사업 활동 정보, 있으면 ISIC5 연결). */
    private Map<String, Object> inputSnapshot(SiteAccess.IndustryProfile profile,
            SiteAccess.SiteInputSnapshot siteInput, Map<String, Object> industryMapping) {
        Map<String, Object> input = map(new InputSnapshot(profile.industryCode(), profile.energySource(),
                siteInput.areaHa(), siteInput.processText(), siteInput.scaleText(), siteInput.materialText(),
                siteInput.activityNote(), siteInput.regionCode()));
        if (industryMapping != null) {
            input.put("industryMapping", industryMapping);
        }
        return input;
    }

    /** 요약(업종 — ISIC4/ENCORE 근거·ISIC5 연결, 그룹별 이슈 수·우선 이슈, 위치 근거). */
    private Map<String, Object> summary(SiteAccess.IndustryProfile profile, String industryName,
            IndustryClassificationView classification, Map<String, Object> industryMapping, String pressureSource,
            Map<HexMapRules.Group, List<IssuePriorityRules.IssueResult>> issuesByGroup, LocationContext ctx) {
        String isicCodes = classification == null || classification.pressureIsics().isEmpty() ? null
                : classification.pressureIsics().stream()
                        .map(IndustryClassificationView.Isic::code).collect(Collectors.joining(","));
        // ENCORE 기준 활동이 여러 개 걸려 대조표 적용 때 최댓값으로 합쳤는지(industry.encore_rows>=2) 표시한다.
        // 발전원 맵을 실제로 썼으면 이 업종-ENCORE 연결과 무관하므로 false 로 둔다.
        Integer encoreRows = industries.findByCode(profile.industryCode()).map(m -> m.encoreRows()).orElse(null);
        boolean multiActivity = INDUSTRY_SOURCE.equals(pressureSource) && encoreRows != null && encoreRows >= 2;
        Map<String, Object> industrySummary = map(new IndustrySummary(profile.industryCode(), industryName,
                isicCodes, classification != null && classification.pressureIsics().size() > 1,
                multiActivity, profile.energySource()));
        if (industryMapping != null) {
            industrySummary.put("industryMapping", industryMapping);
        }
        // 네 그룹을 모두 센다(F-14). 해당 없음(NOT_RELEVANT)만 건수에서 빠진다. 산정 불가를 빼면 요약이
        // 설명하는 건수가 실제 이슈 수보다 적어져, 보고서에서 그만큼이 사라진다.
        List<IssuePriorityRules.IssueResult> first = issuesIn(issuesByGroup, HexMapRules.Group.FIRST);
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("industry", industrySummary);
        summary.put("issues", map(new IssuesSummary(first.size(),
                issuesIn(issuesByGroup, HexMapRules.Group.CHECK).size(),
                issuesIn(issuesByGroup, HexMapRules.Group.REFERENCE).size(),
                issuesIn(issuesByGroup, HexMapRules.Group.INCALCULABLE).size(),
                first.stream().map(IssuePriorityRules.IssueResult::issueCode).toList())));
        // 위치 근거는 공간 분석 값(spatial)과 요약(summary) 두 곳에 같은 값으로 둔다. 종 근거를 쓰는 SQL 이
        // 승인 종 문장을 summary.locationReasons 에 "이어 붙이기" 때문이다 — 요약에 바탕 문장이 없으면
        // 거기엔 빈 배열만 생기고, 조회(GET) 응답은 요약을 먼저 보므로(AssessmentResponse.firstStrings)
        // 그 빈 배열이 위치 문장을 통째로 가려 버린다.
        summary.put("locationReasons", List.of(locationReasonOf(ctx)));
        return summary;
    }

    /** 공간 분석 값. 이 진단을 계산할 때 이미 읽은 공간 사실만 고정한다 — 과거 조회에서 다시 계산하지 않는다. */
    private Map<String, Object> spatialSnapshot(LocationContext ctx) {
        return map(new SpatialSnapshot(ctx.location().name(),
                ctx.facts().nearestSensitiveAreaM(), ctx.facts().protectedLayerAvailable(), ctx.speciesPresent(),
                ctx.coreRadiusM(), ctx.facts().insideSensitive(), ctx.facts().protectedWithinCore(),
                ctx.facts().nearest().stream()
                        .map(area -> new NearAreaRow(area.kind(), area.kindName(), area.name(),
                                area.distanceM(), area.inside()))
                        .toList(),
                ctx.endangeredWithinCore(), List.of(locationReasonOf(ctx))));
    }

    /** 자동 근거에 넘길 진단 사실(사업장·업종·위치·압력·이슈 이름·대조표 라벨). */
    private static EvidenceAssessmentService.AssessmentFacts evidenceFacts(SiteAccess.SiteHeader siteHeader,
            String industryName, LocationContext ctx, SiteAccess.SiteInputSnapshot siteInput,
            List<PressureResult> pressureResults, Map<String, String> pressureNames, Map<String, String> levelLabels,
            Map<HexMapRules.Group, List<IssuePriorityRules.IssueResult>> issuesByGroup,
            List<TableVersionRow> versionRows) {
        List<String> namedPressures = pressureResults.stream()
                .filter(p -> p.level() != null && !"ND".equals(p.level()) && !"NA".equals(p.level()))
                .map(p -> pressureNames.getOrDefault(p.pressureCode(), p.pressureCode()) + " "
                        + levelLabels.getOrDefault(p.level(), p.level()) + "(" + p.level() + ")")
                .toList();
        String tableLabel = versionRows.stream().map(TableVersionRow::label)
                .filter(label -> label != null && !label.isBlank()).collect(Collectors.joining(", "));
        return new EvidenceAssessmentService.AssessmentFacts(siteHeader.name(), industryName,
                ctx.location().name(), ctx.facts().nearestSensitiveAreaM(), ctx.facts().protectedLayerAvailable(),
                ctx.speciesPresent(), siteInput.areaHa(), siteInput.regionCode(), ctx.point().lat(), ctx.point().lng(),
                ctx.coreRadiusM(), namedPressures, names(issuesIn(issuesByGroup, HexMapRules.Group.FIRST)),
                names(issuesIn(issuesByGroup, HexMapRules.Group.CHECK)),
                tableLabel.isBlank() ? "현재 적용 버전" : tableLabel);
    }

    /** 이슈 이름 목록(정렬된 순서 그대로). */
    private static List<String> names(List<IssuePriorityRules.IssueResult> issues) {
        return issues.stream().map(IssuePriorityRules.IssueResult::name).toList();
    }

    /** issue_result 행. rank 는 정렬된 순서(sortedIssues) 그대로 1부터 매긴다. */
    private static List<AssessmentRepository.IssueResultRow> issueRows(
            List<IssuePriorityRules.IssueResult> sortedIssues, Map<String, List<String>> evidenceByIssue,
            LocationContext ctx) {
        List<AssessmentRepository.IssueResultRow> rows = new ArrayList<>();
        for (int i = 0; i < sortedIssues.size(); i++) {
            IssuePriorityRules.IssueResult r = sortedIssues.get(i);
            IssuePriorityRules.IssuePriority priority = r.priority();
            rows.add(new AssessmentRepository.IssueResultRow(r.issueCode(), i + 1, evidenceByIssue.get(r.issueCode()),
                    priority.pressureLevel(), ctx.location().name(), priority.group().name(), priority.noLocation()));
        }
        return rows;
    }

    /**
     * 대표 압력의 선택과 별개로 연결 압력 전체, 실제 사용 점수, 이슈별 위치 참고를 당시 값으로 남긴다.
     * NA·ND도 연결 목록과 참고 문구를 생략하지 않는다.
     */
    private static List<String> evidenceOf(IssuePriorityRules.IssueDefinition definition,
            IssuePriorityRules.IssuePriority priority, Map<String, PressureResult> pressureByCode,
            Map<String, String> pressureNames, Map<String, String> levelLabels,
            Map<String, Integer> pressureLevelScores, LocationContext ctx) {
        List<String> lines = new ArrayList<>();
        List<String> linked = definition.pressureCodes().stream().map(code -> {
            PressureResult pressure = pressureByCode.get(code);
            String level = pressure == null || pressure.level() == null ? "ND" : pressure.level();
            return pressureNames.getOrDefault(code, code) + " " + levelLabels.getOrDefault(level, level)
                    + "(" + level + ")";
        }).toList();
        lines.add(linked.isEmpty() ? "연결된 압력이 없습니다." : "연결된 압력: " + String.join(" · ", linked));
        switch (priority.group()) {
            case NOT_RELEVANT -> lines.add(linked.isEmpty()
                    ? "연결된 압력이 없어 이 이슈는 해당하지 않습니다."
                    : "연결된 압력이 모두 '연관 없음'이라 이 업종에는 해당하지 않습니다.");
            case INCALCULABLE -> lines.add("연결된 압력이 '데이터 없음'이라 그룹을 정할 수 없습니다.");
            default -> {
                if (priority.noLocation()) {
                    lines.add("위치 민감도를 판정할 수 없어 압력 수준만으로 정했습니다(위치 미반영).");
                } else {
                    int pressureScore = pressureLevelScores.getOrDefault(priority.pressureLevel(), 0);
                    lines.add("압력 점수 " + pressureScore + " × 위치 점수 " + ctx.locationScore()
                            + " = " + priority.product());
                    lines.add("위치 민감도: " + locationLabel(ctx.location()));
                }
                lines.add("위치: " + locationReasonOf(ctx));
            }
        }
        if (definition.locationNote() != null) lines.add("특히 확인할 위치: " + definition.locationNote());
        return List.copyOf(lines);
    }

    /** 위치 민감도 코드를 화면에 보여줄 짧은 설명으로 바꾼다. */
    private static String locationLabel(HexMapRules.Location location) {
        return switch (location) {
            case HIGH -> "민감(HIGH)";
            case MID -> "근접(MID)";
            case ND -> "데이터없음(ND)";
        };
    }

    /** 위치 민감도를 그렇게 판정한 근거(보호지역 내부·보호종 양성·거리·레이어 없음)를 한 문장으로 만든다. */
    private static String locationReasonOf(LocationContext ctx) {
        Double nearestM = ctx.facts().nearestSensitiveAreaM();
        if (nearestM != null && nearestM == 0) {
            return "사업장 대표점이 보호지역 안(또는 부지 경계가 보호지역과 겹침)입니다.";
        }
        if (ctx.speciesPresent()) {
            return "반경 안에 멸종위기 등급 보호종의 실제 양성 관측이 있습니다.";
        }
        if (nearestM != null) {
            return "가장 가까운 보호지역까지 거리: 약 " + Math.round(nearestM) + "m 입니다.";
        }
        return ctx.facts().protectedLayerAvailable()
                ? "반경 안에 연관 있는 보호지역이 없습니다."
                : "보호지역 자료가 없어(레이어 없음) 위치 정보를 판정에 반영하지 못했습니다.";
    }

    /**
     * 사업장의 가장 최근 진단을 읽는다. 저장 당시 사업장 입력 번호(site_input_revision)가 지금 사업장의
     * 입력 변경 번호와 다르거나 확인할 수 없으면(null, 예전 자료) 과거 결과로 구분한다(stale=true) —
     * 지우거나 자동으로 다시 진단하지 않고, 저장된 결과를 그대로 돌려준다.
     *
     * <p>지금 사업장의 업종이 지워졌거나 유효하지 않아도(예: 저장 뒤 업종을 뺀 경우) 과거 결과는 그대로
     * 읽을 수 있어야 해서, industryProfile 대신 inputRevisionOf 만 좁게 읽는다(업종 유효성을 전제조건으로
     * 두지 않는다).
     *
     * @param actor  지금 요청한 사람(역할·소속 기업). 사업장 소유권 확인에 쓰인다.
     * @param siteId 조회할 사업장 번호. 다른 기업 사업장이면 404.
     * @return 가장 최근 진단. 한 번도 진단한 적 없으면 빈 Optional.
     */
    @RequireRole({MemberRole.CORP, MemberRole.CONSULTANT, MemberRole.ADMIN})
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Optional<AssessmentView> latest(Actor actor, long siteId) {
        long inputRevision = siteAccess.inputRevisionOf(actor, siteId);
        return repository.latestAssessment(siteId).map(stored -> {
            boolean stale = stored.siteInputRevision() == null || !stored.siteInputRevision().equals(inputRevision);
            String staleReason = stale ? "사업장 입력이 바뀌어 지금 결과가 아닙니다." : null;
            return new AssessmentView(stored.id(), stored.createdAt(), stale, staleReason,
                    siteAccess.headerOf(actor, siteId), stored.input(), stored.summary(), stored.spatial(),
                    stored.resultSnapshot());
        });
    }

    /**
     * 사업장의 가장 최근 진단 조회 결과. stale=true 면 지금 사업장 정보와 다른(또는 확인 불가한) 과거 결과다.
     * site 는 지금 사업장의 식별 정보(번호·소속 기업·이름)다 — 진단 당시가 아니라 "지금" 값이다(사업장
     * 이름이 바뀌어도 과거 진단의 압력·이슈 결과와는 별개로 최신 이름을 보여준다, latest() 의 stale 판정과
     * 같은 원칙).
     */
    public record AssessmentView(long id, OffsetDateTime createdAt, boolean stale, String staleReason,
            SiteAccess.SiteHeader site, Map<String, Object> input, Map<String, Object> summary,
            Map<String, Object> spatial, Map<String, Object> resultSnapshot) {}

    /** 업종의 ISIC5 연결 현황(후보 전체·상태·버전·출처)을 JSONB 에 담을 수 있는 모양으로 바꾼다. */
    private static Map<String, Object> industryMappingSnapshot(IndustryClassificationView.IndustryMappingView mapping) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("edition", mapping.edition());
        result.put("status", mapping.status());
        result.put("mappedCode", mapping.mappedCode());
        result.put("requiresActivityDetail", mapping.requiresActivityDetail());
        result.put("candidates", mapping.candidates().stream()
                .map(c -> Map.of("code", c.code(), "title", c.title())).toList());
        var provenance = mapping.provenance();
        result.put("provenance", Map.of("versionId", provenance.versionId(), "label", provenance.label(),
                "fileSha256", provenance.fileSha256(), "sources", provenance.sources()));
        return result;
    }

    /**
     * 사업장의 위치 민감도(HIGH/MID/ND) 판정에 필요한 값들을 한 번에 구한다. 진단은 핵사곤 지도의
     * hex.near_km 대신 analysis.core_radius_km 를 "가까움" 임계값·보호지역/보호종 조회 반경으로 쓴다.
     */
    private LocationContext locationContext(Actor actor, long siteId) {
        int coreRadiusM = coreRadiusM();
        SiteAccess.LocationFacts facts = siteAccess.locationFacts(actor, siteId, coreRadiusM);
        SiteAccess.Point point = siteAccess.readPoint(actor, siteId);
        var speciesSummary = speciesService.summarize(point.lat(), point.lng(), List.of(coreRadiusM));
        var coreSpecies = speciesSummary.counts().stream().filter(count -> count.radiusM() == coreRadiusM).findFirst();
        boolean species = coreSpecies.map(count -> count.total() > 0).orElse(false);
        HexMapRules.Location location = HexMapRules.location(
                facts.nearestSensitiveAreaM(), species, facts.protectedLayerAvailable(), coreRadiusM);
        int locationScore = repository.locationLevelScores().getOrDefault(location.name(), 0);
        // 보호종 수는 관측 위치를 역추적할 수 없는 넓이에서만 내보낸다(F-09). 사업장 주변 조회가 쓰는
        // species.min_display_radius_km 를 진단도 같은 바닥으로 쓴다 — 경로마다 다르면 한쪽으로 새 나간다.
        // 위치 민감도 판정은 그대로 둔다. 가리는 것은 내보내는 수이지 판단 근거가 아니다.
        Long endangered = speciesSummary.datasetPresent() && coreRadiusM >= speciesMinDisplayRadiusM()
                ? coreSpecies.map(count -> count.total()).orElse(null) : null;
        return new LocationContext(location, locationScore, facts, point, species, coreRadiusM, endangered);
    }

    /** 보호종 수를 내보낼 수 있는 최소 반경(species.min_display_radius_km, m 단위). */
    private int speciesMinDisplayRadiusM() {
        return kmToM(appSettings.get("species.min_display_radius_km"));
    }

    /** 위치 민감도 판정에 쓰는 모든 값을 한곳에 묶은 값. 사업장 좌표(point)도 담아, 진단 저장이 다시 읽지 않게 한다. */
    private record LocationContext(HexMapRules.Location location, int locationScore,
            SiteAccess.LocationFacts facts, SiteAccess.Point point, boolean speciesPresent, int coreRadiusM,
            Long endangeredWithinCore) {}

    /**
     * 스냅샷에 넣을 줄(record)을 Map 목록으로 바꾼다.
     *
     * <p>record 를 그대로 넣으면 안 된다. 방금 저장한 진단은 이 메모리 객체를 그대로 돌려주고(POST),
     * 과거 진단은 DB 를 거쳐 Map 으로 돌아온다(GET). 같은 칸이 경로마다 다른 타입이면 읽는 쪽
     * ({@code AssessmentResponse})이 한쪽에서만 깨진다. 그래서 저장 전에 여기서 한 번 Map 으로 맞춘다.
     */
    private List<Map<String, Object>> rows(List<?> snapshotRows) {
        return json.convertValue(snapshotRows, new TypeReference<List<Map<String, Object>>>() {});
    }

    /**
     * 스냅샷 한 덩어리(record)를 Map 으로 바꾼다. {@link #rows} 와 같은 이유로 record 를 그대로 두지 않는다.
     *
     * <p>고칠 수 있는 Map 을 돌려준다. 있을 때만 넣는 칸(industryMapping)을 뒤에 더 넣어야 하기 때문이다.
     * record 전체에 NON_NULL 을 걸어 처리하지 않는다 — 그러면 지금 늘 있는 칸(energySource 등)까지
     * 값이 null 일 때 사라져, 저장되는 JSON 이 달라진다.
     */
    private Map<String, Object> map(Object snapshot) {
        return json.convertValue(snapshot, new TypeReference<LinkedHashMap<String, Object>>() {});
    }

    /** 진단 입력 스냅샷. ISIC5 연결(industryMapping)은 있을 때만 뒤에 더 넣는다. */
    private record InputSnapshot(String industryCode, String energySource, BigDecimal areaHa, String processText,
            String scaleText, String materialText, String activityNote, String regionCode) {}

    /** 요약의 업종 칸. industryMapping 은 있을 때만 뒤에 더 넣는다. */
    private record IndustrySummary(String code, String name, String isicCodes, boolean multiIsic,
            boolean multiActivity, String energySource) {}

    /** 요약의 이슈 칸. 네 그룹을 모두 센다(F-14) — 해당 없음만 건수에서 빠진다. */
    private record IssuesSummary(int first, int check, int reference, int incalculable,
            List<String> priorityIssueCodes) {}

    /** 공간 분석 값. 진단할 때 이미 읽은 사실만 담는다 — 과거 조회에서 다시 계산하지 않는다. */
    private record SpatialSnapshot(String locationLevel, Double nearestSensitiveAreaM,
            boolean protectedLayerAvailable, boolean speciesPresent, int coreRadiusM, Boolean insideSensitive,
            Integer protectedWithinCore, List<NearAreaRow> nearest, Long endangeredWithinCore,
            List<String> locationReasons) {}

    /** 이번 진단에 쓴 기준 숫자(분석 반경과 확인 우선 그룹 임계값). */
    private record SettingsSnapshot(int coreRadiusM, List<Integer> radiiM, int priorityFirstMin,
            int priorityCheckMin, int priorityNoLocationFirstMin, int priorityNoLocationCheckMin) {}

    /** 결과 스냅샷의 압력 한 줄. 칸을 적은 순서가 곧 저장되는 JSON 의 순서다. */
    private record PressureRow(String code, String name, String driver, String level, String levelLabel,
            BigDecimal score, String source) {}

    /**
     * 결과 스냅샷의 이슈 한 줄. evidence 는 DB(issue_result.evidence)에 남기는 것과 같은 값이다
     * (둘이 따로 어긋나지 않게 한곳(evidenceOf)에서만 만든다).
     */
    private record IssueRow(String code, String name, String group, String pressureLevel, boolean noLocation,
            List<String> evidence) {}

    /** 결과 스냅샷의 대조표 버전 한 줄(조회 화면에 보여 줄 표시값). refDate 는 날짜 그대로가 아니라 문자열로 넣는다. */
    private record TableVersionRow(String kind, long id, String label, String dataVersion, String refDate) {}

    /** 공간 분석의 주변 보호지역 한 줄. 관측종 위치는 담지 않는다. */
    private record NearAreaRow(String kind, String kindName, String name, double distanceM, boolean inside) {}

    /** 핵사곤 지도와 공유하는 확인 우선 그룹 임계값(priority.*)을 읽는다. */
    private HexSettings hexSettings() {
        return HexSettings.from(hexMap.settings());
    }

    /** 진단의 위치 판정·보호지역/보호종 조회 반경(analysis.core_radius_km, m 단위)을 읽는다. */
    private int coreRadiusM() {
        return kmToM(appSettings.get("analysis.core_radius_km"));
    }

    /** km 문자열을 반올림한 m 정수로 바꾼다. */
    private static int kmToM(String km) {
        return (int) Math.round(Double.parseDouble(km.trim()) * 1000);
    }
}
