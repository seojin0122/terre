package kr.terre.domain.assessment.infrastructure.repository;

import java.util.List;
import kr.terre.domain.assessment.model.AssessmentRepository;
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

	private final JdbcTemplate jdbc;

	@Override
	public List<IndustryPressureRow> industryPressureRows(String industryCode) {
		// 1) 지금 활성화된 INDUSTRY_PRESSURE 대조표 버전에서, 이 업종 코드의 행만 읽는다.
		return jdbc.query("""
				SELECT industry_code, pressure_code, level, score
				FROM industry_pressure
				WHERE industry_code = ?
				  AND version_id = (SELECT id FROM table_version
				                    WHERE kind = ? AND active
				                    ORDER BY uploaded_at DESC, id DESC LIMIT 1)
				""", (rs, rowNum) -> new IndustryPressureRow(
						rs.getString("industry_code"), rs.getString("pressure_code"),
						rs.getString("level"), rs.getBigDecimal("score")),
				industryCode, INDUSTRY_PRESSURE_KIND);
	}

	@Override
	public List<EnergySourceRow> energySourceRows(String energySourceCode) {
		// 1) 지금 활성화된 INDUSTRY_PRESSURE 대조표 버전에서, 이 발전원 코드의 행만 읽는다.
		// 2) energy_source_pressure 에는 점수가 없어서 pressure_level 에 level 로 조인해 점수를 가져온다.
		return jdbc.query("""
				SELECT esp.source_code, esp.pressure_code, esp.level, pl.score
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
}
