package kr.terre.domain.evidence.infrastructure.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Optional;
import kr.terre.domain.evidence.model.CorpEvidence;
import kr.terre.domain.evidence.model.EvidenceInputRepository;
import kr.terre.domain.evidence.model.Explanation;
import kr.terre.domain.evidence.model.ExplanationKind;
import kr.terre.domain.evidence.model.ManualEvidence;
import kr.terre.domain.evidence.model.SavedExplanation;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 기업 입력 근거 · 못 채운 이유 저장소 포트의 SQL 구현(어댑터).
 * (기업, 지표, 사업장[, 출처 키]) 유일 인덱스(V9)에 맞춰 INSERT … ON CONFLICT 한 문장으로 넣거나 바꾼다.
 * 그래서 같은 근거항목을 동시에 저장해도 줄이 겹치지 않고, 저장이 실패하면 전에 저장한 줄이 그대로 남는다.
 */
@Repository
@RequiredArgsConstructor
class EvidenceInputRepositoryAdapter implements EvidenceInputRepository {

	// 기업 입력 근거의 출처 키(진단 근거 assessment 와 따로 한 줄)
	private static final String MANUAL = "manual";

	private final JdbcTemplate jdbc;

	@Override
	public Optional<Long> currentUploadId(long orgId, Long siteId, long indicatorId) {
		return jdbc.query("""
				select upload_id from evidence
				where org_id = ? and indicator_id = ? and coalesce(site_id, 0) = coalesce(?::bigint, 0) and origin_key = ?""",
				(rs, i) -> rs.getObject("upload_id", Long.class), orgId, indicatorId, siteId, MANUAL)
				.stream().filter(Objects::nonNull).findFirst();
	}

	@Override
	public void upsertManual(long orgId, Long siteId, long indicatorId, CorpEvidence evidence, String sourceLabel) {
		writeManual(orgId, siteId, indicatorId, evidence, sourceLabel, true);
	}

	@Override
	public boolean insertManualIfAbsent(long orgId, long siteId, long indicatorId, CorpEvidence evidence, String sourceLabel) {
		return writeManual(orgId, siteId, indicatorId, evidence, sourceLabel, false);
	}

	private boolean writeManual(long orgId, Long siteId, long indicatorId, CorpEvidence evidence, String sourceLabel, boolean replace) {
		// 새 파일이 있으면 바꾸고, 없으면 removeFile 일 때만 떼고, 아니면 전에 붙인 파일을 그대로 둔다.
		// 신뢰도는 새 줄을 넣을 때만 PREDICTED(Potential)로 정한다. 이미 있는 줄을 고칠 때는 신뢰도 칸을 건드리지 않는다.
		return jdbc.update("""
				insert into evidence (org_id, site_id, indicator_id, value_text, value_num, unit, source_kind, source_label,
				                      upload_id, confidence, verification, class, origin_key, updated_at)
				values (?, ?, ?, ?, ?, ?, 'MANUAL', ?, ?, 'MEDIUM', ?, ?, ?, now())
				on conflict (org_id, indicator_id, coalesce(site_id, 0), origin_key) do update set
				  value_text = excluded.value_text, value_num = excluded.value_num, unit = excluded.unit,
				  upload_id = case when excluded.upload_id is not null then excluded.upload_id
				                   when ?::boolean then null else evidence.upload_id end,
				  source_label = excluded.source_label, class = excluded.class, updated_at = now()
				where ?::boolean""",
				orgId, siteId, indicatorId, evidence.valueText(), evidence.valueNum(), evidence.unit(), sourceLabel,
				evidence.uploadId(), CorpEvidence.INITIAL_VERIFICATION, evidence.evidenceClass(), MANUAL,
				evidence.removeFile(), replace) > 0;
	}

	@Override
	public Optional<ManualEvidence> findManual(long orgId, Long siteId, long indicatorId) {
		return jdbc.query("""
				select e.value_text, e.value_num, e.unit, e.source_label, e.verification, e.class, e.upload_id,
				       u.file_name, e.updated_at
				from evidence e left join upload u on u.id = e.upload_id
				where e.org_id = ? and e.indicator_id = ? and coalesce(e.site_id, 0) = coalesce(?::bigint, 0)
				  and e.origin_key = ?""",
				(rs, i) -> new ManualEvidence(rs.getString("value_text"), rs.getBigDecimal("value_num"),
						rs.getString("unit"), rs.getString("source_label"), rs.getString("verification"),
						rs.getString("class"), rs.getObject("upload_id", Long.class), rs.getString("file_name"),
						time(rs, "updated_at")),
				orgId, indicatorId, siteId, MANUAL).stream().findFirst();
	}

	@Override
	public void upsertExplanation(long orgId, Long siteId, long indicatorId, Explanation explanation, long updatedBy) {
		jdbc.update("""
				insert into indicator_explanation (org_id, site_id, indicator_id, kind, reason, plan, estimate_value,
				                                   method, assumption, updated_by, updated_at)
				values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now())
				on conflict (org_id, indicator_id, coalesce(site_id, 0)) do update set
				  kind = excluded.kind, reason = excluded.reason, plan = excluded.plan,
				  estimate_value = excluded.estimate_value, method = excluded.method, assumption = excluded.assumption,
				  updated_by = excluded.updated_by, updated_at = now()""",
				orgId, siteId, indicatorId, explanation.kind().name(), explanation.reason(), explanation.plan(),
				explanation.estimateValue(), explanation.method(), explanation.assumption(), updatedBy);
	}

	@Override
	public Optional<SavedExplanation> findExplanation(long orgId, Long siteId, long indicatorId) {
		return jdbc.query("""
				select kind, reason, plan, estimate_value, method, assumption, updated_at
				from indicator_explanation
				where org_id = ? and indicator_id = ? and coalesce(site_id, 0) = coalesce(?::bigint, 0)""",
				(rs, i) -> new SavedExplanation(ExplanationKind.valueOf(rs.getString("kind")), rs.getString("reason"),
						rs.getString("plan"), rs.getString("estimate_value"), rs.getString("method"),
						rs.getString("assumption"), time(rs, "updated_at")),
				orgId, indicatorId, siteId).stream().findFirst();
	}

	private static OffsetDateTime time(ResultSet rs, String column) throws SQLException {
		return rs.getObject(column, OffsetDateTime.class);
	}
}
