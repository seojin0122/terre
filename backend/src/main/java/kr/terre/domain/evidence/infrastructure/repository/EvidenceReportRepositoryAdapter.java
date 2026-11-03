package kr.terre.domain.evidence.infrastructure.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import kr.terre.domain.evidence.model.EvidenceReportRepository;
import kr.terre.domain.evidence.model.EvidenceReportRow;
import kr.terre.domain.evidence.model.ExplanationKind;
import kr.terre.domain.evidence.model.SavedExplanation;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 보고서가 읽는 근거 · 설명 완료 저장소 포트의 SQL 구현(어댑터).
 * "지금 사업장 정보와 일치하는 자동 근거인지"(현재인지) 판단은 여기서 하지 않고, 필요한 값(진단 때 사업장 입력 번호 ·
 * 지금 사업장 입력 번호)만 평평하게 읽어서 EvidenceReportRow 에 넘긴다. 판단은 그 레코드의 isCurrent() 가 한다.
 */
@Repository
@RequiredArgsConstructor
class EvidenceReportRepositoryAdapter implements EvidenceReportRepository {

	private final JdbcTemplate jdbc;

	@Override
	public List<EvidenceReportRow> findByOrgAndFramework(long orgId, String frameworkCode) {
		return jdbc.query("""
				select e.indicator_id, e.site_id, e.source_kind, e.source_label, e.class as evidence_class, e.verification,
				       e.value_text, e.value_num, e.unit, e.upload_id, u.file_name, e.origin_key, e.updated_at,
				       a.site_input_revision as assessment_site_input_revision, s.input_revision as site_current_input_revision
				from evidence e
				join indicator i on i.id = e.indicator_id
				left join upload u on u.id = e.upload_id
				left join assessment a on a.id = e.assessment_id
				left join site s on s.id = e.site_id
				where e.org_id = ? and i.framework_code = ? and i.active
				order by e.updated_at desc""",
				(rs, i) -> new EvidenceReportRow(rs.getLong("indicator_id"), rs.getObject("site_id", Long.class),
						rs.getString("source_kind"), rs.getString("source_label"), rs.getString("evidence_class"),
						rs.getString("verification"), rs.getString("value_text"), rs.getBigDecimal("value_num"),
						rs.getString("unit"), rs.getObject("upload_id", Long.class), rs.getString("file_name"),
						rs.getString("origin_key"), time(rs, "updated_at"),
						rs.getObject("assessment_site_input_revision", Long.class),
						rs.getObject("site_current_input_revision", Long.class)),
				orgId, frameworkCode);
	}

	@Override
	public Map<Long, Map<Long, SavedExplanation>> explanationsByOrgAndFramework(long orgId, String frameworkCode) {
		// 근거항목 번호 → (사업장 번호(기업 공통은 0L) → 설명 완료) 로 누적할 그릇
		Map<Long, Map<Long, SavedExplanation>> result = new HashMap<>();
		jdbc.query("""
				select x.indicator_id, coalesce(x.site_id, 0) as site, x.kind, x.reason, x.plan, x.estimate_value,
				       x.method, x.assumption, x.updated_at
				from indicator_explanation x join indicator i on i.id = x.indicator_id
				where x.org_id = ? and i.framework_code = ? and i.active""",
				(rs) -> {
					long indicatorId = rs.getLong("indicator_id");
					long site = rs.getLong("site");
					SavedExplanation explanation = new SavedExplanation(ExplanationKind.valueOf(rs.getString("kind")),
							rs.getString("reason"), rs.getString("plan"), rs.getString("estimate_value"),
							rs.getString("method"), rs.getString("assumption"), time(rs, "updated_at"));
					result.computeIfAbsent(indicatorId, k -> new HashMap<>()).put(site, explanation);
				}, orgId, frameworkCode);
		return result;
	}

	private static OffsetDateTime time(ResultSet rs, String column) throws SQLException {
		return rs.getObject(column, OffsetDateTime.class);
	}
}
