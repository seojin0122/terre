package kr.terre.domain.reference.model;

/** 발전원 저장소 포트. 구현은 infrastructure 에 둔다. */
public interface EnergySourceRepository {

	/** 발전원 코드가 발전원 표에 있는지 확인한다. 예: "SOLAR" 가 표에 있으면 true, 없으면 false. */
	boolean existsByCode(String code);
}
