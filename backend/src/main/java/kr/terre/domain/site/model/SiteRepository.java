package kr.terre.domain.site.model;

/** 사업장 저장소 포트. 구현은 infrastructure 에 둔다. */
public interface SiteRepository {

	/** 사업장을 저장하고, 번호(id)가 붙은 저장 결과를 돌려준다. */
	Site save(Site site);
}
