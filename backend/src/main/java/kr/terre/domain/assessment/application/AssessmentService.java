package kr.terre.domain.assessment.application;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.terre.domain.assessment.model.AssessmentRepository;
import kr.terre.domain.assessment.model.HexMapRepository;
import kr.terre.domain.assessment.model.HexMapRules;
import kr.terre.domain.assessment.model.HexSettings;
import kr.terre.domain.assessment.model.IssuePriorityRules;
import kr.terre.domain.assessment.model.PressureAssessmentRules;
import kr.terre.domain.assessment.model.PressureAssessmentRules.PressureResult;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.domain.reference.application.CurrentReferenceVersions;
import kr.terre.domain.reference.application.IndustryClassificationView;
import kr.terre.domain.reference.application.IndustryQueryService;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.permission.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 사업장 하나의 압력 13개 수준·이슈별 확인 우선 그룹을 계산하고, 진단으로 저장하는 유스케이스. */
@Service
@RequiredArgsConstructor
public class AssessmentService {

    // 진단을 계산할 수 있는 업종 분류 체계. 완성본은 이 체계가 아니면(미선택·LEGACY 등) 계산 전에 거절한다.
    private static final String KSIC11_SCHEME = "KSIC11";

    private final SiteAccess siteAccess;
    private final AssessmentRepository repository;
    // 핵사곤 지도와 공유하는 설정값(hex.*, priority.*)을 읽는 포트. 위치 민감도 임계값에 재사용한다.
    private final HexMapRepository hexMap;
    // 업종명·ISIC5 연결 현황(후보·버전·출처) 조회. reference 도메인 공개 서비스.
    private final IndustryQueryService industries;
    // 지금 활성인 대조표 버전 전체 조회. reference 도메인 공개 서비스.
    private final CurrentReferenceVersions tableVersions;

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
        // 1) 사업장의 소유권을 확인하면서 업종코드(KSIC)·발전원을 읽어 온다(다른 기업 사업장이면 여기서 404 로 막힌다).
        //    발전원은 SiteAccess 가 업종의 처리방식(auto/select/none)까지 반영해 이미 계산해 돌려준 값이다.
        SiteAccess.IndustryProfile profile = siteAccess.industryProfile(actor, siteId);

        // 2) 압력 기준 코드 전체(보통 13개, 정렬된 순서)를 읽는다. 결과는 이 순서·개수를 그대로 따른다.
        List<String> pressureCodes = repository.pressureCodesInOrder();

        // 3) 업종코드(KSIC)로 업종-압력 대조표 행을 읽어 온다. 대조표는 업종·압력 쌍마다 행이 하나뿐이다.
        List<PressureAssessmentRules.IndustryPressureRow> industryRows =
                repository.industryPressureRows(profile.industryCode());

        // 4) 발전원을 선택했으면(energySource != null) 그 발전원의 압력 대조표 행을 읽어 온다. 안 골랐으면
        // 호출할 필요가 없다(어차피 PressureAssessmentRules.assess 가 쓰지 않는다).
        List<PressureAssessmentRules.EnergySourceRow> energyRows = profile.energySource() == null
                ? List.of() : repository.energySourceRows(profile.energySource());

        // 5) 발전원을 골랐으면 발전원 맵 전체로, 안 골랐으면 업종 맵 전체로 압력 기준 13개를 계산한다.
        return PressureAssessmentRules.assess(pressureCodes, industryRows, profile.energySource(), energyRows);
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
        // 1) 사업장의 압력 13개 계산 결과를 구한다(같은 트랜잭션이라 self-invocation 이지만, 그래서
        // 오히려 바깥 트랜잭션을 그대로 타 중간에 대조표 버전이 안 바뀐다).
        List<PressureResult> pressureResults = pressures(actor, siteId);

        // 2) 핵사곤 지도와 같은 설정값(hex.near_km 등)을 읽어, 위치 민감도를 찾을 반경을 정한다.
        HexSettings settings = HexSettings.from(hexMap.settings());
        int reachM = (int) (settings.radiusKm() * 1000);

        // 3) 사업장의 위치 민감도(HIGH/MID/ND)를 판정한다.
        SiteAccess.LocationFacts facts = siteAccess.locationFacts(actor, siteId, reachM);
        HexMapRules.Location location = HexMapRules.location(
                facts.nearestSensitiveAreaM(), false, facts.protectedLayerAvailable(), settings);
        int locationScore = repository.locationLevelScores().getOrDefault(location.name(), 0);

        // 4) 이슈 종류 전체를, 압력 계산 결과·위치 민감도에 맞춰 한 번에 판정한다.
        List<IssuePriorityRules.IssueDefinition> issues = repository.issueDefinitionsInOrder();
        return IssuePriorityRules.classifyAll(issues, pressureResults, repository.pressureLevelScores(),
                location, locationScore, repository.priorityMatrix(), settings);
    }

    /**
     * 사업장의 압력·이슈 계산 결과와 그때 입력·대조표 버전을 묶어 진단으로 저장한다. 나중에 기준이 바뀌거나
     * 사업장 입력이 바뀌어도, 저장된 결과(result_snapshot)는 그대로 보여 줄 수 있다.
     *
     * @param actor  지금 요청한 사람(역할·소속 기업). 사업장 소유권 확인에 쓰인다.
     * @param siteId 진단을 저장할 사업장 번호. 다른 기업 사업장이면 404.
     * @return 새로 저장된 진단 번호
     */
    @RequireRole({MemberRole.CORP, MemberRole.CONSULTANT, MemberRole.ADMIN})
    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public long saveAssessment(Actor actor, long siteId) {
        // 0) 업종을 선택했는지, KSIC11 분류인지 미리 확인한다(완성본은 이 두 경우를 계산 전에 거절한다).
        // 81이 46(압력 계산)을 부르기 전에 보장하는 사전조건이다.
        requireDiagnosableIndustry(siteAccess.industryProfile(actor, siteId).industryCode());

        // 1) 압력 13개와 이슈별 확인 우선 그룹을 계산한다(같은 트랜잭션, 대조표 버전이 중간에 안 바뀐다).
        List<PressureResult> pressureResults = pressures(actor, siteId);
        List<IssuePriorityRules.IssueResult> issueResults = issuePriorities(actor, siteId);

        // 2) 입력 스냅샷에 쓸 업종코드·발전원·지금 입력 변경 번호를 다시 읽는다(같은 트랜잭션이라 값이 안 바뀐다).
        SiteAccess.IndustryProfile profile = siteAccess.industryProfile(actor, siteId);
        String industryName = industries.nameOf(profile.industryCode()).orElse(null);
        var classification = industries.classificationOf(profile.industryCode()).orElse(null);

        // 3) 지금 활성인 대조표 버전 전체(종류별 id)를 읽는다.
        Map<String, Object> tableVersionsSnapshot = new HashMap<>(tableVersions.active());

        // 4) 위치 민감도(공간 요약에 담을 값)를 다시 구한다.
        HexSettings settings = HexSettings.from(hexMap.settings());
        int reachM = (int) (settings.radiusKm() * 1000);
        SiteAccess.LocationFacts facts = siteAccess.locationFacts(actor, siteId, reachM);
        HexMapRules.Location location = HexMapRules.location(
                facts.nearestSensitiveAreaM(), false, facts.protectedLayerAvailable(), settings);

        // 5) 압력 결과를 이름·수준표시(levelLabel)까지 채워 결과 스냅샷을 만든다(핵사곤 지도가 읽는 모양과 같다).
        Map<String, String> pressureNames = repository.pressureNames();
        Map<String, String> levelLabels = repository.pressureLevelLabels();
        List<Map<String, Object>> pressureSnapshot = pressureResults.stream().map(p -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("code", p.pressureCode());
            row.put("name", pressureNames.get(p.pressureCode()));
            row.put("level", p.level());
            row.put("levelLabel", levelLabels.get(p.level()));
            row.put("score", p.score());
            return row;
        }).toList();
        List<Map<String, Object>> issueSnapshot = issueResults.stream().map(r -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("code", r.issueCode());
            row.put("name", r.name());
            row.put("group", r.priority() == null ? null : r.priority().group().name());
            row.put("pressureLevel", r.priority() == null ? null : r.priority().pressureLevel());
            row.put("noLocation", r.priority() != null && r.priority().noLocation());
            return row;
        }).toList();
        Map<String, Object> resultSnapshot = new LinkedHashMap<>();
        resultSnapshot.put("pressures", pressureSnapshot);
        resultSnapshot.put("issues", issueSnapshot);

        // 6) 진단 입력 전체(업종코드·발전원·ISIC5 연결)를 만든다.
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("industryCode", profile.industryCode());
        input.put("energySource", profile.energySource());
        if (classification != null && classification.industryMapping() != null) {
            input.put("industryMapping", industryMappingSnapshot(classification.industryMapping()));
        }

        // 7) 요약(업종)과 공간 분석 값(위치 민감도)을 만든다.
        Map<String, Object> industrySummary = new LinkedHashMap<>();
        industrySummary.put("code", profile.industryCode());
        industrySummary.put("name", industryName);
        industrySummary.put("energySource", profile.energySource());
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("industry", industrySummary);

        Map<String, Object> spatial = new LinkedHashMap<>();
        spatial.put("locationLevel", location.name());
        spatial.put("nearestSensitiveAreaM", facts.nearestSensitiveAreaM());

        // 8) 분석 반경들(hex.distance_bands_km, m 단위)을 만든다.
        List<Integer> radiusM = settings.bandsKm().stream().map(km -> (int) Math.round(km * 1000)).toList();

        // 9) 스냅샷 전체를 저장한다.
        var newAssessment = new AssessmentRepository.NewAssessment(siteId, actor.memberId(), tableVersionsSnapshot,
                radiusM, summary, input, spatial, null, profile.inputRevision(), resultSnapshot);
        long assessmentId = repository.saveAssessment(newAssessment);

        // 10) 압력 13개를 pressure_result 에, 이슈 전체를 issue_result 에 행 단위로도 남긴다 — JSON 스냅샷과
        // 달리, 나중에 "확인 우선 그룹이 FIRST인 이슈만" 같은 조회를 표로 바로 할 수 있게 하기 위해서다.
        List<AssessmentRepository.PressureResultRow> pressureRows = pressureResults.stream()
                .map(p -> new AssessmentRepository.PressureResultRow(p.pressureCode(), p.score(), p.level(), null))
                .toList();
        repository.savePressureResults(assessmentId, pressureRows);

        List<AssessmentRepository.IssueResultRow> issueRows = new ArrayList<>();
        for (int i = 0; i < issueResults.size(); i++) {
            IssuePriorityRules.IssueResult r = issueResults.get(i);
            IssuePriorityRules.IssuePriority priority = r.priority();
            issueRows.add(new AssessmentRepository.IssueResultRow(r.issueCode(), i + 1, evidenceOf(priority),
                    priority == null ? null : priority.pressureLevel(), location.name(),
                    priority == null ? null : priority.group().name(),
                    priority != null && priority.noLocation()));
        }
        repository.saveIssueResults(assessmentId, issueRows);

        // 11) 사업장 목록 정렬·표시용 캐시(위치 민감도, 그룹별 이슈 수)를 갱신한다.
        int first = 0, check = 0, ref = 0;
        for (IssuePriorityRules.IssueResult r : issueResults) {
            if (r.priority() == null) continue;
            switch (r.priority().group()) {
                case FIRST -> first++;
                case CHECK -> check++;
                case REFERENCE -> ref++;
                default -> { }
            }
        }
        siteAccess.recordDiagnosisSummary(actor, siteId, location.name(), first, check, ref);

        return assessmentId;
    }

    /**
     * 이슈 판정 결과를 화면에 보여줄 근거 문자열로 바꾼다. 아직 회사가 정한 문구가 없어 임시로 압력 수준·위치
     * 정보 유무만 담는다(최종 표시 문구는 화면 쪽에서 다시 다듬을 수 있다).
     */
    private static List<String> evidenceOf(IssuePriorityRules.IssuePriority priority) {
        if (priority == null) {
            return List.of("이 이슈에 해당하는 압력 계산 결과가 없습니다");
        }
        return priority.noLocation()
                ? List.of(priority.pressureLevel() + " 수준 압력(위치 정보 없음)")
                : List.of(priority.pressureLevel() + " 수준 압력");
    }

    /**
     * 사업장의 가장 최근 진단을 읽는다. 저장 당시 사업장 입력 번호(site_input_revision)가 지금 사업장의
     * 입력 변경 번호와 다르거나 확인할 수 없으면(null, 예전 자료) 과거 결과로 구분한다(stale=true) —
     * 지우거나 자동으로 다시 진단하지 않고, 저장된 결과를 그대로 돌려준다.
     *
     * @param actor  지금 요청한 사람(역할·소속 기업). 사업장 소유권 확인에 쓰인다.
     * @param siteId 조회할 사업장 번호. 다른 기업 사업장이면 404.
     * @return 가장 최근 진단. 한 번도 진단한 적 없으면 빈 Optional.
     */
    @RequireRole({MemberRole.CORP, MemberRole.CONSULTANT, MemberRole.ADMIN})
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Optional<AssessmentView> latest(Actor actor, long siteId) {
        SiteAccess.IndustryProfile profile = siteAccess.industryProfile(actor, siteId);
        return repository.latestAssessment(siteId).map(stored -> {
            boolean stale = stored.siteInputRevision() == null
                    || !stored.siteInputRevision().equals(profile.inputRevision());
            return new AssessmentView(stored.id(), stale, stored.input(), stored.summary(),
                    stored.spatial(), stored.resultSnapshot());
        });
    }

    /** 사업장의 가장 최근 진단 조회 결과. stale=true 면 지금 사업장 정보와 다른(또는 확인 불가한) 과거 결과다. */
    public record AssessmentView(long id, boolean stale, Map<String, Object> input, Map<String, Object> summary,
            Map<String, Object> spatial, Map<String, Object> resultSnapshot) {}

    /**
     * 업종을 선택했는지, 그 업종이 KSIC11 분류인지 확인한다. 업종 미선택이거나 KSIC11이 아닌 분류(LEGACY 등)면
     * 압력·이슈 계산을 시작하기 전에 거절한다(완성본과 같은 사전조건).
     */
    private void requireDiagnosableIndustry(String industryCode) {
        if (industryCode == null || industryCode.isBlank()) {
            throw new CustomException(ErrorCode.INVALID_REQUEST, "업종을 먼저 선택해 주세요.");
        }
        String scheme = industries.schemeOf(industryCode).orElse(null);
        if (!KSIC11_SCHEME.equals(scheme)) {
            throw new CustomException(ErrorCode.INVALID_REQUEST, "KSIC11 분류가 아닌 업종은 진단할 수 없습니다.");
        }
    }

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
}
