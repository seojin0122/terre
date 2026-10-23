package kr.terre.domain.site.application;

import kr.terre.domain.site.model.Site;

/** 사업장과 화면에 필요한 이름들(업종 이름). */
public record SiteView(Site site, String industryName) {
}
