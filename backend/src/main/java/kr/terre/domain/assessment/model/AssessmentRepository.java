package kr.terre.domain.assessment.model;

import java.util.List;
import java.util.Map;

/**
 * 압력 계산에 필요한 대조표(업종-압력, 발전원-압력)를 읽는 포트다. 실제 DB 조회는 infrastructure 의
 * 어댑터가 구현한다. 이 인터페이스는 순수 Java 라 Spring · JPA 를 모른다.
 */
public interface AssessmentRepository {

    /**
     * 압력 기준 코드 전체를 정렬된 순서로 읽는다(보통 13개). 압력 계산 결과가 이 개수·순서를 그대로 따른다.
     *
     * @return 압력 기준 코드 전체(정렬 순서대로)
     */
    List<String> pressureCodesInOrder();

    /**
     * 주어진 업종(KSIC) 코드의 업종-압력 대조표 행을 모두 읽는다(활성 대조표 버전 기준).
     *
     * @param industryCode 조회할 업종 코드(KSIC)
     * @return 그 업종에 해당하는 업종-압력 대조표 행(압력 코드별로 최대 1개씩)
     */
    List<PressureAssessmentRules.IndustryPressureRow> industryPressureRows(String industryCode);

    /**
     * 주어진 발전원 코드의 발전원-압력 대조표 행을 모두 읽는다. energySourceCode 가 null 이면 호출하지 않아도 된다.
     *
     * @param energySourceCode 조회할 발전원 코드
     * @return 그 발전원에 해당하는 발전원-압력 대조표 행
     */
    List<PressureAssessmentRules.EnergySourceRow> energySourceRows(String energySourceCode);

    /**
     * 이슈 종류 전체를 정렬 순서(issue_type.sort)대로 읽는다. 이슈 하나가 걸려 있는 압력 코드 목록
     * (issue_type.pressure_codes)까지 같이 돌려줘서, 호출하는 쪽이 압력별 판정 결과를 모아
     * {@link IssuePriorityRules#classify}에 넘길 수 있게 한다.
     *
     * @return 이슈 종류 전체(정렬 순서대로)
     */
    List<IssuePriorityRules.IssueDefinition> issueDefinitionsInOrder();

    /** 압력 수준(코드)별 점수(pressure_level.score). IssuePriorityRules.classify 가 받는 압력 점수의 출처다. */
    Map<String, Integer> pressureLevelScores();

    /** 위치 민감도(코드)별 점수(location_level.score). IssuePriorityRules.classify 의 locationScore 출처다. */
    Map<String, Integer> locationLevelScores();

    /** 압력 수준×위치 민감도 → 확인 우선 그룹 대조표(priority_matrix). 비어 있으면 임계값으로 판정한다. */
    Map<String, Map<String, String>> priorityMatrix();
}
