package kr.terre.domain.assessment.infrastructure.repository;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.terre.domain.assessment.infrastructure.entity.AssessmentEntity;
import kr.terre.domain.assessment.infrastructure.entity.IssueResultEntity;
import kr.terre.domain.assessment.infrastructure.entity.IssueResultId;
import kr.terre.domain.assessment.infrastructure.entity.PressureResultEntity;
import kr.terre.domain.assessment.infrastructure.entity.PressureResultId;
import kr.terre.domain.assessment.model.AssessmentRepository;
import jakarta.persistence.EntityManager;
import kr.terre.domain.assessment.model.AssessmentRepository.IssueResultRow;
import kr.terre.domain.assessment.model.AssessmentRepository.NewAssessment;
import kr.terre.domain.assessment.model.AssessmentRepository.PressureResultRow;
import kr.terre.domain.assessment.model.AssessmentRepository.StoredAssessment;
import kr.terre.domain.assessment.model.IssuePriorityRules;
import kr.terre.domain.assessment.model.PressureAssessmentRules.EnergySourceRow;
import kr.terre.domain.assessment.model.PressureAssessmentRules.IndustryPressureRow;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 업종-압력(industry_pressure)·발전원-압력(energy_source_pressure) 대조표를 읽는 어댑터.
 * 두 표 모두 kind='INDUSTRY_PRESSURE'인 활성 대조표 버전(table_version) 기준으로 읽는다.
 * energy_source_pressure 에는 점수 칼럼이 없어서, pressure_level 에 level 로 조인해 점수를 채운다.
 */
@Repository
@RequiredArgsConstructor
class JdbcAssessmentRepository implements AssessmentRepository {

	// 대조표 버전 종류: 업종-압력·발전원-압력이 같은 종류(대조표 1)로 묶여 있다.
	private static final String INDUSTRY_PRESSURE_KIND = "INDUSTRY_PRESSURE";
	// 압력 계산에 쓰는 압력 기준 분류 체계. pressure_type 에는 다른 체계(BASIC 등)도 섞여 있을 수 있어 걸러야 한다.
	private static final String ENCORE_SCHEME = "ENCORE";
	// 이슈-활동 대조표 버전 종류. 진단은 이 종류의 활성 버전에 실제로 연결된 이슈만 다룬다.
	private static final String ISSUE_ACTIVITY_KIND = "ISSUE_ACTIVITY";

	private final JdbcTemplate jdbc;
	private final EntityManager entityManager;
	private final AssessmentJpaRepository assessmentJpa;
	private final PressureResultJpaRepository pressureResultJpa;
	private final IssueResultJpaRepository issueResultJpa;

	@Override
	public List<String> pressureCodesInOrder() {
		return jdbc.queryForList(
				"SELECT code FROM pressure_type WHERE scheme = ? ORDER BY sort", String.class, ENCORE_SCHEME);
	}

	@Override
	public List<IndustryPressureRow> industryPressureRows(String industryCode) {
		// 1) 지금 활성화된 INDUSTRY_PRESSURE 대조표 버전에서, 이 업종 코드의 행만 읽는다.
		// 2) pressure_type 의 정렬 순서(sort)대로 내려서, 같은 입력이면 항상 같은 순서(대조표 순서)로 결과가 나오게 한다.
		return jdbc.query("""
				SELECT ip.industry_code, ip.pressure_code, ip.level, ip.score
				FROM industry_pressure ip
				JOIN pressure_type pt ON pt.code = ip.pressure_code
				WHERE ip.industry_code = ?
				  AND ip.version_id = (SELECT id FROM table_version
				                       WHERE kind = ? AND active
				                       ORDER BY uploaded_at DESC, id DESC LIMIT 1)
				ORDER BY pt.sort, pt.code
				""", (rs, rowNum) -> new IndustryPressureRow(
						rs.getString("pressure_code"), rs.getString("level"), rs.getBigDecimal("score")),
				industryCode, INDUSTRY_PRESSURE_KIND);
	}

	@Override
	public List<EnergySourceRow> energySourceRows(String energySourceCode) {
		// 1) 지금 활성화된 INDUSTRY_PRESSURE 대조표 버전에서, 이 발전원 코드의 행만 읽는다.
		// 2) energy_source_pressure 에는 점수가 없어서 pressure_level 에 level 로 조인해 점수를 가져온다.
		// 3) "데이터없음"(ND)은 업종 쪽과 똑같이 점수를 null 로 둔다. pressure_level.score 를 그대로 읽으면
		//    ND 에도 숫자(지금은 0)가 들어가서, 데이터없음이 "가장 낮은 값"처럼 비교될 위험이 있다.
		return jdbc.query("""
				SELECT esp.source_code, esp.pressure_code, esp.level,
				       CASE WHEN esp.level = 'ND' THEN NULL ELSE pl.score END AS score
				FROM energy_source_pressure esp
				JOIN pressure_level pl ON pl.code = esp.level
				WHERE esp.source_code = ?
				  AND esp.version_id = (SELECT id FROM table_version
				                        WHERE kind = ? AND active
				                        ORDER BY uploaded_at DESC, id DESC LIMIT 1)
				""", (rs, rowNum) -> new EnergySourceRow(
						rs.getString("source_code"), rs.getString("pressure_code"),
						rs.getString("level"), rs.getBigDecimal("score")),
				energySourceCode, INDUSTRY_PRESSURE_KIND);
	}

	@Override
	public List<IssuePriorityRules.IssueDefinition> issueDefinitionsInOrder() {
		// 1) issue_type 표 전체가 아니라, 지금 활성화된 ISSUE_ACTIVITY 대조표 버전에 실제로 연결(issue_activity)된
		// 이슈만 읽는다. 활성 버전이 없거나 연결된 행이 없으면(비어 있으면) issue_type 전체로 대체하지 않고 빈 목록을 돌려준다.
		// pressure_codes 는 varchar(40)[] 배열 칼럼이라 JDBC 로는 평범한 String 으로 못 받고 rs.getArray(...) 로 받아야 한다.
		return jdbc.query("""
				SELECT it.code, it.name, it.pressure_codes, it.location_note
				FROM issue_type it
				WHERE EXISTS (
				    SELECT 1 FROM issue_activity ia
				    WHERE ia.issue_code = it.code
				      AND ia.version_id = (SELECT id FROM table_version
				                           WHERE kind = ? AND active
				                           ORDER BY uploaded_at DESC, id DESC LIMIT 1)
				)
				ORDER BY it.sort, it.code
				""", (rs, rowNum) -> {
					// 2) java.sql.Array 를 String[] 로 꺼낸 뒤 List<String> 으로 바꾼다.
					// 예: pressure_codes 가 {"CLIMATE","WATER"} 면 List.of("CLIMATE","WATER") 가 된다.
					String[] pressureCodes = (String[]) rs.getArray("pressure_codes").getArray();
					return new IssuePriorityRules.IssueDefinition(
							rs.getString("code"), rs.getString("name"), List.of(pressureCodes), rs.getString("location_note"));
				}, ISSUE_ACTIVITY_KIND);
	}

	@Override
	public Map<String, Integer> pressureLevelScores() {
		Map<String, Integer> scores = new HashMap<>();
		jdbc.query("SELECT code, score FROM pressure_level", rs -> { scores.put(rs.getString(1), rs.getInt(2)); });
		return scores;
	}

	@Override
	public Map<String, Integer> locationLevelScores() {
		Map<String, Integer> scores = new HashMap<>();
		jdbc.query("SELECT code, score FROM location_level", rs -> { scores.put(rs.getString(1), rs.getInt(2)); });
		return scores;
	}

	@Override
	public Map<String, Map<String, String>> priorityMatrix() {
		Map<String, Map<String, String>> matrix = new HashMap<>();
		jdbc.query("SELECT pressure_level, location_level, group_code FROM priority_matrix", rs -> {
			matrix.computeIfAbsent(rs.getString(1), k -> new HashMap<>()).put(rs.getString(2), rs.getString(3));
		});
		return matrix;
	}

	@Override
	public Map<String, String> pressureNames() {
		Map<String, String> names = new HashMap<>();
		jdbc.query("SELECT code, name FROM pressure_type WHERE scheme = ?",
				rs -> { names.put(rs.getString(1), rs.getString(2)); }, ENCORE_SCHEME);
		return names;
	}

	@Override
	public Map<String, String> pressureLevelLabels() {
		Map<String, String> labels = new HashMap<>();
		jdbc.query("SELECT code, label FROM pressure_level", rs -> { labels.put(rs.getString(1), rs.getString(2)); });
		return labels;
	}

	@Override
	public long saveAssessment(NewAssessment data) {
		var entity = AssessmentEntity.builder()
				.siteId(data.siteId())
				.createdBy(data.createdBy())
				.tableVersions(data.tableVersions())
				.radiusM(data.radiusM().toArray(new Integer[0]))
				.summary(data.summary())
				.input(data.input())
				.spatial(data.spatial())
				.settings(data.settings())
				.siteInputRevision(data.siteInputRevision())
				.resultSnapshot(data.resultSnapshot())
				.build();
		return assessmentJpa.save(entity).getId();
	}

	@Override
	public Map<String, Object> attachResultSnapshot(long assessmentId, Map<String, Object> resultSnapshot) {
		// 바로 앞에서 종 근거가 raw SQL 로 summary 를 고쳤다. JPA 는 그 사실을 모르고 예전 summary 를
		// 들고 있으므로, 그대로 저장하면 종 근거가 적어 둔 내용이 통째로 지워진다.
		// 그래서 DB 에서 다시 읽어(refresh) 바뀐 summary 를 받은 뒤에 스냅샷 칸을 채운다.
		// flush 를 먼저 부르면 안 된다. JSONB 로 변환해 저장하는 summary 는 Hibernate 가 바뀐 것으로 보고
		// 들고 있던 옛 값을 먼저 써 버린다. 바로 refresh 해서 DB 쪽 값을 가져온다.
		var entity = assessmentJpa.findById(assessmentId)
				.orElseThrow(() -> new IllegalStateException("진단을 찾을 수 없습니다: " + assessmentId));
		entityManager.refresh(entity);
		entity.attachResultSnapshot(resultSnapshot);
		assessmentJpa.save(entity);
		// refresh 로 막 읽어 온 요약을 돌려준다. 부르는 쪽이 저장 전에 만든 요약을 그대로 응답에 쓰면
		// 종 근거가 더해 둔 값이 빠져, 방금 저장한 화면과 다시 연 화면의 답이 달라진다.
		return entity.getSummary();
	}

	@Override
	public void savePressureResults(long assessmentId, List<PressureResultRow> rows) {
		var entities = rows.stream()
				.map(row -> PressureResultEntity.builder()
						.id(new PressureResultId(assessmentId, row.pressureCode()))
						.score(row.score())
						.level(row.level())
						.source(row.source())
						.build())
				.toList();
		pressureResultJpa.saveAll(entities);
	}

	@Override
	public void saveIssueResults(long assessmentId, List<IssueResultRow> rows) {
		var entities = rows.stream()
				.map(row -> IssueResultEntity.builder()
						.id(new IssueResultId(assessmentId, row.issueCode()))
						.rank(row.rank())
						.evidence(List.copyOf(row.evidence()))
						.locked(false)
						.pressureLevel(row.pressureLevel())
						.locationLevel(row.locationLevel())
						.priorityGroup(row.priorityGroup())
						.noLocation(row.noLocation())
						.build())
				.toList();
		issueResultJpa.saveAll(entities);
	}

	@Override
	public Optional<StoredAssessment> latestAssessment(long siteId) {
		return assessmentJpa.findFirstBySiteIdOrderByIdDesc(siteId).map(entity -> new StoredAssessment(
				entity.getId(), entity.getCreatedAt(), entity.getSiteInputRevision(), entity.getInput(),
				entity.getSummary(), entity.getSpatial(), entity.getResultSnapshot()));
	}
}
