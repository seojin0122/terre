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

	/**
	 * 공시 기준 등록끼리 줄을 세운다. 이미 열린 트랜잭션 안에서만 부를 수 있고, 그 트랜잭션이 끝나면 풀린다.
	 * 등록은 "기준표 확인 → 추가"를 이 잠금 안에서 해야, 동시에 들어온 요청이 서로의 결과를 놓치지 않는다.
	 */
	void lockForRegistration();

	/**
	 * 새 공시 기준 한 줄을 추가만 한다(기존 값을 갱신하지 않는다). 등록에서 쓴다.
	 *
	 * @throws FrameworkAlreadyExistsException 같은 코드가 이미 있어(DB 기본키 위반) 추가할 수 없을 때
	 */
	void insert(Framework framework);

	/** 공시 기준 한 줄을 저장한다. 코드가 이미 있으면 갱신, 없으면 추가한다. 수정에서 쓴다. */
	void save(Framework framework);
}
