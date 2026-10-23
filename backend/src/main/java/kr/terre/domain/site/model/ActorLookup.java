package kr.terre.domain.site.model;

import java.util.Optional;

/** 회원 정보를 얻는 포트. 구현은 member 도메인의 application 공개 서비스를 불러 만든다. */
public interface ActorLookup {

	/** 회원 번호로 찾는다. 없으면 빈 Optional. */
	Optional<SiteActor> find(long memberId);
}
