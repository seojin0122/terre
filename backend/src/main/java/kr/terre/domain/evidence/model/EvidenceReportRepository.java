package kr.terre.domain.evidence.model;

import java.util.List;
import java.util.Map;

/**
 * 기업의 한 공시 기준(framework)에 속한 근거 전부와, 근거항목별 설명 완료 사유를 읽는 저장소 포트.
 * report 도메인이 보고서 항목(충족 · 설명 완료 · 미충족)을 판정할 때 이 포트로 근거 · 설명을 읽어 간다.
 * 구현(JPA · JdbcTemplate 어댑터)은 infrastructure 가 맡는다.
 */
public interface EvidenceReportRepository {

	/** 그 기업의, 그 공시 기준에 속한 근거항목들의 근거 전부(사업장별 · 기업 공통 모두 포함). */
	List<EvidenceReportRow> findByOrgAndFramework(long orgId, String frameworkCode);

	/** 근거항목 → (사업장 번호(기업 공통 사유는 0L) → 설명 완료) */
	Map<Long, Map<Long, SavedExplanation>> explanationsByOrgAndFramework(long orgId, String frameworkCode);
}
