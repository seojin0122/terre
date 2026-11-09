package kr.terre.domain.assessment.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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

    /** 압력 코드별 이름(pressure_type.name). 결과 스냅샷(result_snapshot)에 담을 표시용 이름의 출처다. */
    Map<String, String> pressureNames();

    /** 압력 수준(코드)별 짧은 표시(pressure_level.label). 결과 스냅샷에 담을 levelLabel 의 출처다. */
    Map<String, String> pressureLevelLabels();

    /**
     * 진단 하나를 저장한다(스냅샷 전체 고정). 같은 사업장에 여러 번 저장할 수 있다(재진단마다 새 행).
     *
     * @param data 저장할 진단의 스냅샷(사업장·대조표버전·입력·공간·결과 등)
     * @return 새로 저장된 진단 번호
     */
    long saveAssessment(NewAssessment data);

    /**
     * 이미 저장한 진단에 결과 스냅샷을 붙인다.
     *
     * <p>종 근거를 저장하는 쪽이 "아직 스냅샷이 붙지 않은, 이 트랜잭션에서 만든 행" 만 건드리도록 막혀
     * 있다(과거 진단 소급 적용 차단). 그래서 진단 저장은 스냅샷 없이 행을 먼저 만들고, 종 근거를 쓴 뒤,
     * 마지막에 이 메서드로 스냅샷을 붙인다. 모두 같은 트랜잭션 안이라 밖에서는 한 번에 저장된 것으로 보인다.
     *
     * @return 저장이 끝난 뒤의 요약. 종 근거가 raw SQL 로 더해 둔 값까지 담겨 있다. 부르는 쪽은 저장 전에
     *         만든 요약 대신 이것을 돌려줘야 한다 — 그러지 않으면 방금 저장한 화면과 다시 연 화면의 답이
     *         달라진다.
     */
    Map<String, Object> attachResultSnapshot(long assessmentId, Map<String, Object> resultSnapshot);

    /**
     * 저장할 진단 스냅샷. assessment 표의 칼럼과 1:1로 대응한다.
     *
     * @param siteId           사업장 번호
     * @param createdBy        만든 사람(회원 번호)
     * @param tableVersions    그때 쓴 대조표 버전(종류별 id)
     * @param radiusM          분석 반경들(m)
     * @param summary          요약(업종 등)
     * @param input            진단 입력 전체(업종코드·발전원·ISIC5 연결 등)
     * @param spatial          공간 분석 값(위치 민감도 등)
     * @param settings         그때 기준 숫자(없으면 null)
     * @param siteInputRevision 진단 때 사업장 입력 번호(지금 사업장 정보로 한 진단인지 비교할 값)
     * @param resultSnapshot   고정한 결과(압력·이슈)
     */
    record NewAssessment(long siteId, Long createdBy, Map<String, Object> tableVersions, List<Integer> radiusM,
            Map<String, Object> summary, Map<String, Object> input, Map<String, Object> spatial,
            Map<String, Object> settings, Long siteInputRevision, Map<String, Object> resultSnapshot) {}

    /**
     * 저장한 진단의 압력 결과를 행 단위로 남긴다(pressure_result). 이미 있는 assessment_id 의 행은
     * 다시 부르지 않는다(진단 하나는 한 번만 저장한다).
     *
     * @param assessmentId 방금 저장한 진단 번호
     * @param rows         압력 코드별 결과(압력 기준 개수만큼, 보통 13개)
     */
    void savePressureResults(long assessmentId, List<PressureResultRow> rows);

    /** 저장할 압력 결과 한 행. pressure_result 표 칼럼과 1:1 대응한다(verification 은 기본값 PREDICTED). */
    record PressureResultRow(String pressureCode, BigDecimal score, String level, String source) {}

    /**
     * 저장한 진단의 이슈 결과를 행 단위로 남긴다(issue_result).
     *
     * @param assessmentId 방금 저장한 진단 번호
     * @param rows         이슈 코드별 결과(이슈 종류 개수만큼)
     */
    void saveIssueResults(long assessmentId, List<IssueResultRow> rows);

    /**
     * 저장할 이슈 결과 한 행. issue_result 표 칼럼과 1:1 대응한다(locked 는 항상 false — 화면에서 정한다,
     * score 는 신뢰도 공식이 아직 없어 항상 null, verification 은 기본값 PREDICTED).
     *
     * @param issueCode     이슈 코드
     * @param rank          받은 순서(이슈 종류의 정렬 순서). 재정렬하지 않는다.
     * @param evidence      판정 근거(화면에 보여줄 문자열 목록)
     * @param pressureLevel 그룹을 만든 압력의 수준(판정 결과가 없으면 null)
     * @param locationLevel 사업장의 위치 민감도
     * @param priorityGroup 확인 우선 그룹(판정 결과가 없으면 null)
     * @param noLocation    위치 정보 없이 판정했는지
     */
    record IssueResultRow(String issueCode, int rank, List<String> evidence, String pressureLevel,
            String locationLevel, String priorityGroup, boolean noLocation) {}

    /**
     * 사업장의 가장 최근 진단(저장된 스냅샷)을 읽는다. 여러 번 저장됐어도 가장 나중 번호(id)가 최신이다.
     *
     * @param siteId 사업장 번호
     * @return 가장 최근 진단. 한 번도 저장한 적 없으면 빈 Optional.
     */
    Optional<StoredAssessment> latestAssessment(long siteId);

    /**
     * 저장된 진단 하나(조회용). assessment 표의 칼럼 중 "지금 진단을 보여주는 데" 필요한 것만 담는다.
     *
     * @param id                진단 번호
     * @param createdAt         저장된 시각
     * @param siteInputRevision 진단 때 사업장 입력 번호. null 이면(예전 자료) 지금 정보와 비교할 수 없다.
     * @param input             진단 입력 전체(업종코드·발전원·ISIC5 연결 등)
     * @param summary           요약(업종 등)
     * @param spatial           공간 분석 값(위치 민감도 등)
     * @param resultSnapshot    고정한 결과(압력·이슈)
     */
    record StoredAssessment(long id, OffsetDateTime createdAt, Long siteInputRevision, Map<String, Object> input,
            Map<String, Object> summary, Map<String, Object> spatial, Map<String, Object> resultSnapshot) {}
}
