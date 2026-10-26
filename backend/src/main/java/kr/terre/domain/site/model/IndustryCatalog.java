package kr.terre.domain.site.model;

import java.util.List;
import java.util.Optional;

/** 업종 표(industry)를 읽는 포트. 구현은 infrastructure 에서 업종 기준표를 조회해 만든다. */
public interface IndustryCatalog {

	/** 업종 코드로 업종 이름을 찾는다. 코드가 표에 없으면 빈 Optional. */
	Optional<String> nameOf(String code);

	/** 업종의 발전원 처리 방식. 기준표에 처리 방식이 없으면 NONE. */
	EnergyMode energyModeOf(String code);

	/** 업종에 연결된 국제 업종(ISIC)을 국제 업종 코드순으로 돌려준다. 연결이 없거나 표에 없는 코드면 빈 목록. */
	List<IndustryIsic> isicsOf(String code);
}
