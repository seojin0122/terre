package kr.terre.domain.reference.model;

import java.util.List;

/**
 * 업종 검색에 걸린 업종 하나와, 그 업종에 연결된 국제 업종(ISIC)들.
 * 국제 업종이 없으면 isics 는 빈 목록이다.
 *
 * @param encoreRows 기준 활동 수. 기준표에 값이 없으면 null
 * @param energyMode 발전원 처리 방식(auto · select · none). 지정되지 않았으면 null
 */
public record IndustryMatch(String code, String name, List<Isic> isics, Integer encoreRows, String energyMode) {

	/** 업종에 연결된 국제 업종 하나. */
	public record Isic(String code, String name) {
	}
}
