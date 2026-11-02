package kr.terre.domain.site.model;

import java.util.List;
import java.util.Optional;

/** 사업장 저장소 포트. 구현은 infrastructure 에 둔다. */
public interface SiteRepository {

	/** 사업장을 저장하고, 번호(id)가 붙은 저장 결과를 돌려준다. */
	Site save(Site site);

	/** 번호(id)로 사업장을 찾는다. 없으면 빈 Optional 이 돌아온다. */
	Optional<Site> findById(long id);

	/** 번호(id)로 사업장을 삭제한다. */
	void deleteById(long id);

	/**
	 * 한 기업(orgId)이 가진 사업장을 모두 찾는다. 없으면 빈 목록이 돌아온다.
	 * 지운 사업장은 포함하지 않는다(소프트 삭제된 줄은 JPA 가 알아서 걸러 준다).
	 */
	List<Site> findAllByOrgId(long orgId);

	/**
	 * 사업장의 지금 입력 변경 번호(input_revision)를 읽는다. 진단에 쓰는 정보(업종·발전원·위치 등)가
	 * 바뀔 때마다 DB 트리거가 1씩 올리는 값이라, 진단 저장 시점에 같이 남겨 두면 나중에 "지금 사업장
	 * 정보로 한 진단인지" 비교할 수 있다. 사업장이 없으면 빈 Optional.
	 */
	Optional<Long> inputRevisionOf(long siteId);
}
