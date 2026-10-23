package kr.terre.domain.organization.model;

import java.util.Optional;

/** 기관 저장소 포트. 구현은 infrastructure 가 맡는다. */
public interface OrganizationRepository {

	/** 기관 이름. 없는 기관이면 비어 있다. */
	Optional<String> findNameById(long orgId);

	/** 이름만으로 새 기업을 저장하고 새 기업 번호를 돌려준다. */
	long create(String name);
}
