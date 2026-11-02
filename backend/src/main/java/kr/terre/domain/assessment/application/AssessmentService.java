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
}
