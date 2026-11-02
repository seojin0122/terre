package kr.terre.domain.assessment.application;

import java.util.List;
import java.util.Optional;
import kr.terre.domain.assessment.model.AssessmentRepository;
import kr.terre.domain.assessment.model.PressureAssessmentRules;
import kr.terre.domain.assessment.model.PressureAssessmentRules.PressureResult;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.domain.reference.application.IndustryQueryService;
import kr.terre.domain.reference.model.IndustryMatch;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.permission.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 사업장 하나의 압력 13단계를 계산하는 유스케이스. */
@Service
@RequiredArgsConstructor
public class AssessmentService {

    private final SiteAccess siteAccess;
    private final IndustryQueryService industries;
    private final AssessmentRepository repository;

    /**
     * 사업장의 업종(KSIC)으로 압력 13단계를 계산한다. 업종에 연결된 국제 업종(ISIC4)의 대조표 값으로
     * 기본 압력을 구하고, 사업장이 발전원을 골랐으면 그 발전원의 대조표 값으로 해당 압력만 덮어쓴다.
     *
     * @param actor  지금 요청한 사람(역할·소속 기업). 사업장 소유권 확인에 쓰인다.
     * @param siteId 압력을 계산할 사업장 번호. 다른 기업 사업장이면 404.
     * @return 압력 코드별 계산 결과 목록. 업종을 못 찾으면 빈 리스트.
     */
    @RequireRole({MemberRole.CORP, MemberRole.CONSULTANT, MemberRole.ADMIN})
    public List<PressureResult> pressures(Actor actor, long siteId) {
        // 1) 사업장의 소유권을 확인하면서 업종코드·발전원을 읽어 온다(다른 기업 사업장이면 여기서 404 로 막힌다).
        SiteAccess.IndustryProfile profile = siteAccess.industryProfile(actor, siteId);

        // 2) 업종코드로 업종 조회 서비스를 불러 업종에 연결된 국제 업종(ISIC4) 정보를 찾는다.
        // 업종코드가 비어 있거나 찾지 못하면 빈 Optional 이 돌아온다.
        Optional<IndustryMatch> match = industries.findByCode(profile.industryCode());

        // 3) 업종을 찾지 못했으면 계산할 근거가 없으므로 빈 리스트를 돌려준다.
        if (match.isEmpty()) {
            return List.of();
        }

        // 4) 업종에 연결된 국제 업종(ISIC4) 코드만 문자열 리스트로 뽑는다. 예: ["3510"]
        List<String> isic4Codes = match.get().isics().stream().map(IndustryMatch.Isic::code).toList();

        // 5) 그 국제 업종 코드들에 해당하는 업종-압력 대조표 행을 모두 읽어 온다.
        List<PressureAssessmentRules.IsicPressureRow> matrixRows = repository.industryPressureRows(isic4Codes);

        // 6) 업종-압력 대조표 행으로 업종의 압력 13단계 계산값을 만든다.
        List<PressureResult> baseResults = PressureAssessmentRules.assess(isic4Codes, matrixRows);

        // 7) 발전원을 선택하지 않았으면(energySource == null) 업종 계산값을 그대로 돌려준다.
        if (profile.energySource() == null) {
            return baseResults;
        }

        // 8) 발전원을 선택했으면 그 발전원의 압력 대조표 행을 읽어 온다.
        List<PressureAssessmentRules.EnergySourceRow> energyRows =
                repository.energySourceRows(profile.energySource());

        // 9) 업종 계산값에 발전원 대조표 값을 덮어씌운 결과를 돌려준다.
        return PressureAssessmentRules.applyEnergySourceOverride(baseResults, profile.energySource(), energyRows);
    }
}
