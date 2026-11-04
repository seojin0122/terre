package kr.terre.domain.evidence.infrastructure.repository;

import kr.terre.domain.evidence.model.EvidenceAssessmentRepository;
import kr.terre.domain.evidence.model.GeneratedAssessmentEvidence;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * 진단 자동 근거 저장소 포트의 SQL 구현(어댑터).
 * (기업, 지표, 사업장, 출처 키 'assessment') 유일 인덱스에 맞춰 INSERT … ON CONFLICT 한 문장으로 넣거나 바꾼다.
 * EvidenceInputRepositoryAdapter.upsertManual 과 같은 자리, 같은 스타일이다.
 */
@Repository
@RequiredArgsConstructor
class EvidenceAssessmentRepositoryAdapter implements EvidenceAssessmentRepository {

	// 진단 자동 근거의 출처 키(기업 입력 manual 과 따로 한 줄)
	private static final String ASSESSMENT = "assessment";

	private final JdbcTemplate jdbc;

	@Override
	public void upsertAssessmentEvidence(long orgId, long siteId, long assessmentId,
			GeneratedAssessmentEvidence evidence) {
		// 재진단 때 과거 문장·출처·신뢰도를 남기지 않고 모든 자동 근거 칸을 새 사실로 바꾼다.
		jdbc.update("""
				insert into evidence (org_id, site_id, indicator_id, value_text, source_kind, source_label, confidence,
				                      verification, class, origin_key, assessment_id, updated_at)
				values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now())
				on conflict (org_id, indicator_id, coalesce(site_id, 0), origin_key) do update set
				  value_text = excluded.value_text, source_kind = excluded.source_kind,
				  source_label = excluded.source_label, confidence = excluded.confidence,
				  verification = excluded.verification, class = excluded.class,
				  assessment_id = excluded.assessment_id, updated_at = now()""",
				orgId, siteId, evidence.indicatorId(), evidence.valueText(), evidence.sourceKind(),
				evidence.sourceLabel(), evidence.confidence(), evidence.verification(), evidence.evidenceClass(),
				ASSESSMENT, assessmentId);
	}

	@Override
	public void deleteAssessmentEvidence(long orgId, long siteId, long indicatorId) {
		jdbc.update("delete from evidence where org_id = ? and site_id = ? and indicator_id = ? and origin_key = ?",
				orgId, siteId, indicatorId, ASSESSMENT);
	}
}
