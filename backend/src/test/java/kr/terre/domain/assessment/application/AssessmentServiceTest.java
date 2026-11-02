package kr.terre.domain.assessment.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import kr.terre.domain.assessment.model.AssessmentRepository;
import kr.terre.domain.assessment.model.PressureAssessmentRules.EnergySourceRow;
import kr.terre.domain.assessment.model.PressureAssessmentRules.IsicPressureRow;
import kr.terre.domain.assessment.model.PressureAssessmentRules.PressureResult;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.domain.reference.application.IndustryQueryService;
import kr.terre.domain.reference.model.IndustryMatch;
import kr.terre.domain.reference.model.IndustryMatch.Isic;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AssessmentServiceTest {

    // 사업장 소유권 확인 · 업종코드/발전원 조회 포트를 가짜로 대체한다.
    @Mock
    SiteAccess siteAccess;

    // 업종 조회 서비스를 가짜로 대체한다.
    @Mock
    IndustryQueryService industries;

    // 업종-압력, 발전원-압력 대조표를 읽는 포트를 가짜로 대체한다.
    @Mock
    AssessmentRepository repository;

    // 위 가짜들을 넣어 테스트 대상 서비스를 만든다.
    @InjectMocks
    AssessmentService service;

    @Test
    void 사업장의_업종과_발전원으로_압력_13단계를_계산한다() {
        // 준비(Given): 7번 회원은 기업 3 소속 기업 담당자(CORP)
        Actor actor = new Actor(7L, MemberRole.CORP, 3L);
        // 준비(Given): 9번 사업장은 업종코드 "35112", 발전원 "COAL" 을 가진다
        given(siteAccess.industryProfile(actor, 9L))
                .willReturn(new SiteAccess.IndustryProfile(9L, "35112", "COAL"));
        // 준비(Given): 업종 "35112" 에는 국제 업종(ISIC4) "3510" 하나가 연결돼 있다
        IndustryMatch match = new IndustryMatch("35112", "기타 발전업",
                List.of(new Isic("3510", "전기 발전·송전·배전")), null, null);
        given(industries.findByCode("35112")).willReturn(Optional.of(match));
        // 준비(Given): 업종-압력 대조표에는 "3510" 이 CLIMATE(L1,0.200) 와 WATER(L2,0.300) 두 압력에 대한 행이 있다
        given(repository.industryPressureRows(List.of("3510"))).willReturn(List.of(
                new IsicPressureRow("3510", "CLIMATE", "L1", new BigDecimal("0.200")),
                new IsicPressureRow("3510", "WATER", "L2", new BigDecimal("0.300"))));
        // 준비(Given): 발전원 "COAL" 의 대조표에는 CLIMATE 압력을 H4(0.800) 로 덮어쓰는 행만 있다
        given(repository.energySourceRows("COAL")).willReturn(List.of(
                new EnergySourceRow("COAL", "CLIMATE", "H4", new BigDecimal("0.800"))));

        // 실행(When): 9번 사업장의 압력 13단계를 계산한다
        List<PressureResult> results = service.pressures(actor, 9L);

        // 검증(Then): 발전원이 CLIMATE 를 덮어쓰므로 CLIMATE 는 업종 값(L1,0.200) 이 아니라 발전원 값(H4,0.800) 이어야 한다
        assertThat(results).contains(new PressureResult("CLIMATE", "H4", new BigDecimal("0.800")));
        // 검증(Then): WATER 는 발전원 대조표에 없는 압력이므로 업종 계산값(L2,0.300) 그대로 남아야 한다
        assertThat(results).contains(new PressureResult("WATER", "L2", new BigDecimal("0.300")));
        // 검증(Then): 두 압력 코드만 결과에 있어야 한다(대조표에 없던 압력이 끼어들면 안 된다)
        assertThat(results).hasSize(2);
    }
}
