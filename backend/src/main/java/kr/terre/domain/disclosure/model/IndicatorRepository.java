package kr.terre.domain.disclosure.model;

import java.util.Optional;

/** 공시 지표(indicator) 읽기 포트. 구현은 infrastructure 가 맡는다. */
public interface IndicatorRepository {

    java.util.List<ScreeningIndicator> findActiveScreening(java.util.List<Long> ids);

	/** 지금 쓰는(active) 지표의 입력 정의. 없는 번호이거나 쓰지 않는 지표면 빈 Optional 이다. */
	Optional<IndicatorInput> findActiveInput(long indicatorId);
}
