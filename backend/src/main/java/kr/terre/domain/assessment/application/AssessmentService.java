package kr.terre.domain.assessment.application;

import java.util.List;
import kr.terre.domain.assessment.model.AssessmentRepository;
import kr.terre.domain.assessment.model.HexMapRepository;
import kr.terre.domain.assessment.model.HexMapRules;
import kr.terre.domain.assessment.model.HexSettings;
import kr.terre.domain.assessment.model.IssuePriorityRules;
import kr.terre.domain.assessment.model.PressureAssessmentRules;
import kr.terre.domain.assessment.model.PressureAssessmentRules.PressureResult;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.permission.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 사업장 하나의 압력 13개 수준과 이슈별 확인 우선 그룹을 계산하는 유스케이스. */
@Service
@RequiredArgsConstructor
public class AssessmentService {

    private final SiteAccess siteAccess;
    private final AssessmentRepository repository;
    // 핵사곤 지도와 공유하는 설정값(hex.*, priority.*)을 읽는 포트. 위치 민감도 임계값에 재사용한다.
    private final HexMapRepository hexMap;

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
}
