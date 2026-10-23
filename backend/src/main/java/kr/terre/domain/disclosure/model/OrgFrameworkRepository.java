package kr.terre.domain.disclosure.model;

import java.util.List;

/** 기업이 고른 공시 기준(org_framework) 저장소 포트. 구현은 infrastructure 가 맡는다. */
public interface OrgFrameworkRepository {

	/** 기업의 공시 기준 코드들을 저장한다. */
	void saveAll(long orgId, List<String> frameworkCodes);
}
