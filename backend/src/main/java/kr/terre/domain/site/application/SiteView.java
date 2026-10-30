package kr.terre.domain.site.application;

import java.util.List;
import kr.terre.domain.region.application.RegionReference;
import kr.terre.domain.site.model.EnergyMode;
import kr.terre.domain.site.model.IndustryIsic;
import kr.terre.domain.site.model.IndustryMapping;
import kr.terre.domain.site.model.Site;

/** 사업장과 화면에 필요한 기업·업종 이름, 발전원 처리 방식, 업종에 연결된 국제 업종(ISIC) 목록. */
public record SiteView(Site site, String orgName, String industryName, EnergyMode energyMode,
		List<IndustryIsic> isics, IndustryMapping industryMapping, RegionReference region) {
	public SiteView(Site site, String orgName, String industryName, EnergyMode energyMode,
			List<IndustryIsic> isics, IndustryMapping industryMapping) {
		this(site, orgName, industryName, energyMode, isics, industryMapping, null);
	}
	public SiteView {
		isics = List.copyOf(isics);
	}
}
