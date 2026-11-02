package kr.terre.domain.site.model;

import java.util.Optional;

/** 업종 표(industry)를 읽는 포트. 구현은 infrastructure 에서 업종 기준표를 조회해 만든다. */
public interface IndustryCatalog {

	/** 업종 코드로 업종 이름을 찾는다. 코드가 표에 없으면 빈 Optional. */
	Optional<String> nameOf(String code);

	/** 업종의 발전원 처리 방식. 기준표에 처리 방식이 없으면 NONE. */
	EnergyMode energyModeOf(String code);

	/** 업종의 기본(자동) 발전원 코드. 처리 방식이 auto인 업종의 압력 계산에 쓴다. 없으면 빈 Optional. */
	Optional<String> energySourceOf(String code);

	/** 기존 ISIC4 압력 근거와 현재 ISIC5 후보·출처를 같은 조회 결과로 돌려준다. */
	Optional<IndustryClassification> classificationOf(String code);
}
