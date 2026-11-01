package kr.terre.domain.disclosure.model;

import java.util.List;

/** 기업이 고른 공시 기준(org_framework) 저장소 포트. 구현은 infrastructure 가 맡는다. */
public interface OrgFrameworkRepository {

	/** 기업의 공시 기준 코드들을 저장한다. */
	void saveAll(long orgId, List<String> frameworkCodes);

	/**
	 * 같은 기업의 공시 기준 바꾸기끼리 줄을 세운다. 이미 열린 트랜잭션 안에서만 부를 수 있고, 그 트랜잭션이 끝나면 풀린다.
	 * 바꾸기는 "지우기 → 넣기"를 이 잠금 안에서 해야, 동시에 들어온 두 요청의 목록이 섞이지 않는다.
	 */
	void lockOrg(long orgId);

	/**
	 * 기업의 공시 기준을 받은 코드들과 똑같이 맞춘다. 받은 목록에 없는 기존 코드는 지우고, 없던 코드는 넣는다.
	 * 예: 기존 [TNFD, GRI101] 에 [TNFD, ESRS_E4] 를 받으면 GRI101 을 지우고 ESRS_E4 를 넣는다.
	 */
	void replaceAll(long orgId, List<String> frameworkCodes);

	/** 기업이 고른 공시 기준을 정렬 순서(sort) 순으로 돌려준다. 고른 것이 없으면 빈 목록이다. */
	List<Framework> findByOrgId(long orgId);
}
