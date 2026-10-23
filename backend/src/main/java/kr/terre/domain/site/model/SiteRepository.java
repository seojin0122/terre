package kr.terre.domain.site.model;

import java.util.Optional;

/** 사업장 저장소 포트. 구현은 infrastructure 에 둔다. */
public interface SiteRepository {

	/** 사업장을 저장하고, 번호(id)가 붙은 저장 결과를 돌려준다. */
	Site save(Site site);

	/** 번호(id)로 사업장을 찾는다. 없으면 빈 Optional 이 돌아온다. */
	Optional<Site> findById(long id);

	/** 번호(id)로 사업장을 삭제한다. */
	void deleteById(long id);
}
