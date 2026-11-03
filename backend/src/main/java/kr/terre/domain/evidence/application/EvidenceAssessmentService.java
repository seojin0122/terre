package kr.terre.domain.evidence.application;

import kr.terre.domain.disclosure.application.IndicatorInputService;
import kr.terre.domain.evidence.model.EvidenceAssessmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 진단을 저장할 때, 진단(diag)으로 채우는 근거항목 전체에 자동 근거를 남기는 유스케이스.
 * 보고서 충족 판정(EvidenceReportRow.qualifies/isCurrent)이 이 진단을 "현재 근거"로 보게 하기 위해서다.
 */
@Service
@RequiredArgsConstructor
public class EvidenceAssessmentService {

	// 자동 근거를 넣어도 CORP_INPUT(기업 입력)으로 보이면 안 되므로, 지표 정의에 근거 분류가 비어 있을 때 대신 쓰는 값.
	// evidence.class 칸은 NOT NULL 이라 null 을 그대로 넣을 수 없고, CORP_INPUT 이 아니기만 하면 보고서 쪽은 충족으로 본다.
	private static final String DEFAULT_EVIDENCE_CLASS = "OBTAINABLE";

	// 지금 쓰는 지표를 채우는 방법(evidence_rule)별로 읽는 공시 도메인 공개 서비스
	private final IndicatorInputService indicatorInputService;
	// 진단 자동 근거 저장소 포트
	private final EvidenceAssessmentRepository repository;

	/**
	 * 진단으로 생긴 자동 근거를 evidence 테이블에 남긴다. diag 규칙 지표 전체를 돌며, 지표마다 한 줄씩 upsert 한다.
	 *
	 * @param orgId        근거가 속할 기업 번호(사업장이 실제로 속한 기업)
	 * @param siteId       진단을 저장한 사업장 번호
	 * @param assessmentId 방금 저장된 진단 번호
	 */
	@Transactional
	public void recordFromAssessment(long orgId, long siteId, long assessmentId) {
		// 1) 지금 쓰는 diag 규칙 지표 전체(번호, evidence_class)를 읽는다.
		var indicators = indicatorInputService.listActiveByRule("diag");
		// 2) 지표마다 한 줄씩 upsert 한다. evidenceClass 가 null 이면 기본값으로 대신한다.
		for (var indicator : indicators) {
			String evidenceClass = indicator.evidenceClass() == null ? DEFAULT_EVIDENCE_CLASS
					: indicator.evidenceClass();
			repository.upsertAssessmentEvidence(orgId, siteId, indicator.id(), assessmentId, evidenceClass);
		}
	}
}
