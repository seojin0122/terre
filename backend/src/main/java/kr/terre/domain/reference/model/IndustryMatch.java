package kr.terre.domain.reference.model;

import java.util.List;
import java.util.TreeMap;

/**
 * 업종 검색에 걸린 업종 하나와, 그 업종에 연결된 국제 업종(ISIC)들.
 * 국제 업종이 없으면 isics 는 빈 목록이다.
 *
 * @param encoreRows 기준 활동 수. 기준표에 값이 없으면 null
 * @param energyMode 발전원 처리 방식(auto · select · none). 지정되지 않았으면 null
 */
public record IndustryMatch(String code, String name, List<Isic> isics, Integer encoreRows, String energyMode) {

	public IndustryMatch {
		// 연계 경로의 반복은 후보 수를 늘리지 않는다. 정렬은 표시 순서이며 최종 코드 선택이 아니다.
		var candidates = new TreeMap<String, Isic>();
		for (Isic isic : isics) {
			Isic previous = candidates.putIfAbsent(isic.code(), isic);
			if (previous != null && !previous.equals(isic)) {
				throw new IllegalArgumentException("같은 국제 업종 코드의 후보 정보가 다릅니다");
			}
		}
		isics = List.copyOf(candidates.values());
	}

	/** 후보가 여러 개이면 실제 사업활동을 확인하기 전까지 확정하지 않는다. */
	public IndustryMappingStatus mappingStatus() {
		return isics.isEmpty() ? IndustryMappingStatus.UNMAPPED
				: isics.size() == 1 ? IndustryMappingStatus.AUTO_MAPPED : IndustryMappingStatus.REQUIRES_ACTIVITY_DETAIL;
	}

	public String mappedCode() {
		return mappingStatus() == IndustryMappingStatus.AUTO_MAPPED ? isics.get(0).code() : null;
	}

	public boolean requiresActivityDetail() {
		return mappingStatus() == IndustryMappingStatus.REQUIRES_ACTIVITY_DETAIL;
	}

	/** 연결 자료가 없거나 서로 다른 개정 차수가 섞여 있으면 단일 차수로 표시하지 않는다. */
	public Integer isicRevision() {
		var revisions = isics.stream().map(Isic::revision).distinct().toList();
		return revisions.size() == 1 ? revisions.get(0) : null;
	}

	/** 업종에 연결된 국제 업종 하나. */
	public record Isic(String code, String name, int revision) {
		public Isic(String code, String name) {
			this(code, name, 4);
		}
	}
}
