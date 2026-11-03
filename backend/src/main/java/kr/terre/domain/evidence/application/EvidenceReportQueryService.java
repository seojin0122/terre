package kr.terre.domain.evidence.application;

import java.util.List;
import java.util.Map;
import kr.terre.domain.evidence.model.EvidenceReportRepository;
import kr.terre.domain.evidence.model.EvidenceReportRow;
import kr.terre.domain.evidence.model.SavedExplanation;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * report 도메인(보고서)이 쓰는 근거 조회 창구. 기업의 한 공시 기준에 속한 근거 전부와, 근거항목별 설명 완료 사유를 그대로 읽어 돌려준다.
 * 판정(충족 · 설명 완료 · 미충족)은 하지 않는다 — 그 일은 report 도메인이 맡는다.
 */
@Service
@RequiredArgsConstructor
public class EvidenceReportQueryService {

	// 근거 · 설명 완료 저장소 포트
	private final EvidenceReportRepository repository;

	/** 그 기업의, 그 공시 기준에 속한 근거 전부. */
	public List<EvidenceReportRow> evidenceOf(long orgId, String frameworkCode) {
		return repository.findByOrgAndFramework(orgId, frameworkCode);
	}

	/** 근거항목 → (사업장 번호(기업 공통은 0L) → 설명 완료). */
	public Map<Long, Map<Long, SavedExplanation>> explanationsOf(long orgId, String frameworkCode) {
		return repository.explanationsByOrgAndFramework(orgId, frameworkCode);
	}
}
