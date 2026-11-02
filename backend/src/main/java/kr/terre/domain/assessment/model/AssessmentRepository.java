package kr.terre.domain.assessment.model;

import java.util.List;

/**
 * 압력 계산에 필요한 대조표(업종-압력, 발전원-압력)를 읽는 포트다. 실제 DB 조회는 infrastructure 의
 * 어댑터가 구현한다. 이 인터페이스는 순수 Java 라 Spring · JPA 를 모른다.
 */
public interface AssessmentRepository {

    /**
     * 주어진 국제 업종(ISIC4) 코드들과 관련된 업종-압력 대조표 행을 모두 읽는다.
     *
     * @param isic4Codes 조회할 국제 업종(ISIC4) 코드 목록
     * @return 그 코드들에 해당하는 업종-압력 대조표 행(여러 압력·여러 코드가 섞여 있을 수 있음)
     */
    List<PressureAssessmentRules.IsicPressureRow> industryPressureRows(List<String> isic4Codes);

    /**
     * 주어진 발전원 코드의 발전원-압력 대조표 행을 모두 읽는다. energySourceCode 가 null 이면 호출하지 않아도 된다.
     *
     * @param energySourceCode 조회할 발전원 코드
     * @return 그 발전원에 해당하는 발전원-압력 대조표 행
     */
    List<PressureAssessmentRules.EnergySourceRow> energySourceRows(String energySourceCode);
}
