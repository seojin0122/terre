package kr.terre.domain.evidence.infrastructure.repository;

import kr.terre.domain.evidence.model.EvidenceAssessmentRepository;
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
	public void upsertAssessmentEvidence(long orgId, long siteId, long indicatorId, long assessmentId,
			String evidenceClass) {
		// 이미 그 (기업, 지표, 사업장) 자동 근거 줄이 있으면 분류(class)·진단 번호·갱신 시각만 새 값으로 바꾸고,
		// 없으면 새 줄을 넣는다. 신뢰도는 PREDICTED(검증 전)로 고정한다 — 진단은 사람이 직접 확인한 근거가 아니다.
		jdbc.update("""
				insert into evidence (org_id, site_id, indicator_id, source_kind, source_label, confidence,
				                      verification, class, origin_key, assessment_id, updated_at)
				values (?, ?, ?, 'DIAG', '진단 결과', 'MEDIUM', 'PREDICTED', ?, ?, ?, now())
				on conflict (org_id, indicator_id, coalesce(site_id, 0), origin_key) do update set
				  class = excluded.class, assessment_id = excluded.assessment_id, updated_at = now()""",
				orgId, siteId, indicatorId, evidenceClass, ASSESSMENT, assessmentId);
	}
}
