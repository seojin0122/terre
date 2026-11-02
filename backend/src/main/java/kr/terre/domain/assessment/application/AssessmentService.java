package kr.terre.domain.assessment.application;

import java.util.List;
import kr.terre.domain.assessment.model.AssessmentRepository;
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

/** 사업장 하나의 압력 13개 수준을 계산하는 유스케이스. */
@Service
@RequiredArgsConstructor
public class AssessmentService {

    private final SiteAccess siteAccess;
    private final AssessmentRepository repository;

    /**
     * 사업장의 업종(KSIC)으로 압력 13개의 수준을 계산한다. 업종-압력 대조표 값으로 기본 압력을 구하고,
     * 사업장이 발전원을 골랐으면 그 발전원의 대조표 값으로 해당 압력만 덮어쓴다.
     * 업종 조회와 발전원 조회 사이에 대조표 활성 버전이 바뀌어 값이 섞이지 않도록 한 트랜잭션으로 묶는다.
     *
     * @param actor  지금 요청한 사람(역할·소속 기업). 사업장 소유권 확인에 쓰인다.
     * @param siteId 압력을 계산할 사업장 번호. 다른 기업 사업장이면 404.
     * @return 압력 코드별 계산 결과 목록. 대조표에 그 업종 자료가 없으면 빈 리스트.
     */
    @RequireRole({MemberRole.CORP, MemberRole.CONSULTANT, MemberRole.ADMIN})
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<PressureResult> pressures(Actor actor, long siteId) {
        // 1) 사업장의 소유권을 확인하면서 업종코드(KSIC)·발전원을 읽어 온다(다른 기업 사업장이면 여기서 404 로 막힌다).
        SiteAccess.IndustryProfile profile = siteAccess.industryProfile(actor, siteId);

        // 2) 업종코드(KSIC)로 업종-압력 대조표 행을 읽어 온다. 대조표는 업종·압력 쌍마다 행이 하나뿐이다.
        List<PressureAssessmentRules.IndustryPressureRow> matrixRows =
                repository.industryPressureRows(profile.industryCode());

        // 3) 대조표 행을 압력 수준 계산값으로 바꾼다(합치거나 비교할 것 없이 그대로 옮긴다).
        List<PressureResult> baseResults = PressureAssessmentRules.assess(matrixRows);

        // 4) 발전원을 선택하지 않았으면(energySource == null) 업종 계산값을 그대로 돌려준다.
        if (profile.energySource() == null) {
            return baseResults;
        }

        // 5) 발전원을 선택했으면 그 발전원의 압력 대조표 행을 읽어 온다.
        List<PressureAssessmentRules.EnergySourceRow> energyRows =
                repository.energySourceRows(profile.energySource());

        // 6) 업종 계산값에 발전원 대조표 값을 덮어씌운 결과를 돌려준다.
        return PressureAssessmentRules.applyEnergySourceOverride(baseResults, profile.energySource(), energyRows);
    }
}
