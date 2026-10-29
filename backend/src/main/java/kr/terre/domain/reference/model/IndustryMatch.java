package kr.terre.domain.reference.model;

import java.util.List;
import java.util.TreeMap;

/**
 * 업종과 현재 압력 버전의 ISIC4 근거, 현재 ISIC5 연계 자료.
 * 압력 근거가 없으면 isics 는 빈 목록이며 ISIC5로 대신 채우지 않는다.
 *
 * @param encoreRows 기준 활동 수. 기준표에 값이 없으면 null
 * @param energyMode 발전원 처리 방식(auto · select · none). 지정되지 않았으면 null
 */
public record IndustryMatch(String code, String name, List<Isic> isics, Integer encoreRows, String energyMode,
        IndustryMapping industryMapping) {

    /** 전환 전 조회와 기존 호출자는 압력 근거만 전달한다. */
    public IndustryMatch(String code, String name, List<Isic> isics, Integer encoreRows, String energyMode) {
        this(code, name, isics, encoreRows, energyMode, null);
    }

	public IndustryMatch {
		// 압력 근거를 코드순으로 묶고 현재 분류 후보와 섞지 않는다.
		var candidates = new TreeMap<String, Isic>();
		for (Isic isic : isics) {
			if (isic.revision() != 4) throw new IllegalArgumentException("압력 근거에는 ISIC4 자료가 필요합니다");
			Isic previous = candidates.putIfAbsent(isic.code(), isic);
			if (previous != null && !previous.equals(isic)) {
				throw new IllegalArgumentException("같은 국제 업종 코드의 후보 정보가 다릅니다");
			}
		}
		isics = List.copyOf(candidates.values());
	}

	/** 호환 조회 메서드도 ISIC5 후보만 판정하며 ISIC4 근거로 대신 채우지 않는다. */
	public IndustryMappingStatus mappingStatus() {
		return industryMapping == null ? IndustryMappingStatus.UNMAPPED : industryMapping.status();
	}

	public String mappedCode() {
		return industryMapping == null ? null : industryMapping.mappedCode();
	}

	public boolean requiresActivityDetail() {
		return industryMapping != null && industryMapping.requiresActivityDetail();
	}

	/** 호환 필드의 개정 차수는 현재 ISIC5 연계 자료에만 해당한다. */
	public Integer isicRevision() {
		return industryMapping == null ? null : 5;
	}

	/** 업종에 연결된 국제 업종 하나. */
	public record Isic(String code, String name, int revision) {
		public Isic(String code, String name) {
			this(code, name, 4);
		}
	}
}
