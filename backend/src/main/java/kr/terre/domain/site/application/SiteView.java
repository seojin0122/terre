package kr.terre.domain.site.application;

import kr.terre.domain.site.model.EnergyMode;
import kr.terre.domain.site.model.Site;

/** 사업장과 화면에 필요한 기업·업종 이름 및 발전원 처리 방식. */
public record SiteView(Site site, String orgName, String industryName, EnergyMode energyMode) {
}
