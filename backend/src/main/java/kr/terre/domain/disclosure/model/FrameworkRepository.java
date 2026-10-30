package kr.terre.domain.disclosure.model;

import java.util.Collection;
import java.util.List;
import java.util.Set;

/** 공시 기준 기준표(framework) 저장소 포트. 구현은 infrastructure 가 맡는다. */
public interface FrameworkRepository {

	/** 받은 코드 중 framework 표에 실제로 있는 코드들. 하나도 없으면 빈 집합이다. */
	Set<String> findExistingCodes(Collection<String> codes);

	/** 그 코드가 framework 표에 있는지 확인한다. */
	boolean existsByCode(String code);

	/** 모든 공시 기준을 정렬 순서(sort) 순으로 돌려준다. 하나도 없으면 빈 목록이다. */
	List<Framework> findAll();

	/** 공시 기준 한 줄을 저장한다. 코드가 이미 있으면 갱신, 없으면 추가한다. */
	void save(Framework framework);
}
