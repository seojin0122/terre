package kr.terre.domain.disclosure.model;

import java.util.List;
import java.util.Optional;

/** 공시 지표(indicator) 읽기 포트. 구현은 infrastructure 가 맡는다. */
public interface IndicatorRepository {

    java.util.List<ScreeningIndicator> findActiveScreening(java.util.List<Long> ids);

    /** 승인할 현재 항목의 의미 정의. 같은 트랜잭션의 저장이 끝날 때까지 갱신·삭제를 막는다. */
    Optional<IndicatorApprovalDefinition> lockActiveApprovalDefinition(long indicatorId);

	/** 지금 쓰는(active) 지표의 입력 정의. 없는 번호이거나 쓰지 않는 지표면 빈 Optional 이다. */
	Optional<IndicatorInput> findActiveInput(long indicatorId);

	/** 공시 기준 하나에 속한, 지금 쓰는(active) 지표 전체(대조표 순서). report 도메인의 보고서 화면이 쓴다. */
	List<IndicatorSummary> findAllActiveByFramework(String frameworkCode);

	/** 그 채우는 방법(evidence_rule)에 속한, 지금 쓰는(active) 지표 전체(번호 순). 예: "diag" → 진단으로 채우는 지표. */
	List<IndicatorRuleRow> findAllActiveByRule(String evidenceRule);
}
