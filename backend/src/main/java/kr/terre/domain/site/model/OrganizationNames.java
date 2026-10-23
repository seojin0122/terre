package kr.terre.domain.site.model;

import java.util.Optional;

/** 기업 이름을 읽는 포트. 사업장 도메인은 기업 도메인을 직접 읽지 않으므로, 구현은 기업 도메인의 공개 서비스로 만든다. */
public interface OrganizationNames {

	/** 기업 번호로 기업 이름을 찾는다. 그 번호의 기업이 없으면 빈 Optional. */
	Optional<String> nameOf(long orgId);
}
