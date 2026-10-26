package kr.terre.domain.reference.presentation;

import java.util.List;
import java.util.stream.Collectors;
import kr.terre.domain.reference.model.IndustryMatch;
import kr.terre.domain.reference.model.IndustryMatch.Isic;

/**
 * 업종 검색 결과 한 줄 응답. frontend/src/lib/api.ts 의 IndustryHit 와 JSON 이름이 같다. 없는 값은 null 로 내려간다.
 * 국제 업종(ISIC)이 여러 개면 isicCodes · isicNames 는 ", " 로 이어진 문자열이다.
 *
 * @param isicCodes 국제 업종 코드들. 연결된 것이 없으면 null
 * @param isicNames 국제 업종 이름들(코드와 같은 순서). 연결된 것이 없으면 null
 * @param multiIsic 국제 업종이 2개 이상이면 true
 * @param encoreRows 기준 활동 수. 없으면 null
 * @param energyMode 발전원 처리 방식(auto · select · none). 없으면 null
 */
public record IndustryResponse(String code, String name, String isicCodes, String isicNames, boolean multiIsic,
		Integer encoreRows, String energyMode) {

	/** 검색에 걸린 업종을 응답으로 바꾼다. 국제 업종은 코드끼리 · 이름끼리 같은 순서로 ", " 로 잇고, 없으면 null. */
	public static IndustryResponse from(IndustryMatch match) {
		List<Isic> isics = match.isics();
		String codes = isics.isEmpty() ? null : isics.stream().map(Isic::code).collect(Collectors.joining(", "));
		String names = isics.isEmpty() ? null : isics.stream().map(Isic::name).collect(Collectors.joining(", "));
		return new IndustryResponse(match.code(), match.name(), codes, names, isics.size() >= 2, match.encoreRows(),
				match.energyMode());
	}
}
