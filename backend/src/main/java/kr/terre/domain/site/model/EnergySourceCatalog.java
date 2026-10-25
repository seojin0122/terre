package kr.terre.domain.site.model;

/** 발전원 표(energy_source)를 읽는 포트. 구현은 infrastructure 에서 발전원 기준표를 조회해 만든다. */
public interface EnergySourceCatalog {

	/** 발전원 코드가 발전원 표에 있는지 확인한다. 예: "SOLAR" 가 표에 있으면 true, "ZZZ" 처럼 없으면 false. */
	boolean exists(String code);
}
