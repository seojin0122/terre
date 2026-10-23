package kr.terre.domain.site.model;

import java.util.Locale;

/** 업종의 발전원 처리 방식. 사업장에는 사용자가 고르는 발전원만 저장한다. */
public enum EnergyMode {

	AUTO, SELECT, NONE;

	public String code() {
		return name().toLowerCase(Locale.ROOT);
	}

	public static EnergyMode fromCode(String code) {
		if (code == null) {
			return NONE;
		}
		return switch (code) {
			case "auto" -> AUTO;
			case "select" -> SELECT;
			case "none" -> NONE;
			default -> throw new IllegalArgumentException("알 수 없는 발전원 처리 방식입니다.");
		};
	}

	/** 자동 발전원은 업종 기준표에 두고, 선택형 업종만 요청의 발전원을 저장한다. */
	public String selectedEnergySource(String requested) {
		return this == SELECT ? requested : null;
	}
}
