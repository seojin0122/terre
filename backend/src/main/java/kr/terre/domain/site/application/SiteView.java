package kr.terre.domain.site.application;

import kr.terre.domain.site.model.Site;

/** 사업장과 화면에 필요한 이름들(기업 이름, 업종 이름). */
public record SiteView(Site site, String orgName, String industryName) {
}
