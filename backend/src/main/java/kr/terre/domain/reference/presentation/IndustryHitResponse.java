package kr.terre.domain.reference.presentation;

import kr.terre.domain.reference.application.IndustryHit;

/**
 * 업종 검색 결과 한 줄 응답. frontend/src/lib/api.ts 의 IndustryHit 와 JSON 이름이 같다. 없는 값은 null 로 내려간다.
 * isicCodes · isicNames 는 국제 업종이 여러 개면 ", " 로 이어진 문자열이다.
 */
public record IndustryHitResponse(String code, String name, String isicCodes, String isicNames, boolean multiIsic,
		Integer encoreRows, String energyMode) {

	/** 서비스 결과를 응답으로 바꾼다. */
	public static IndustryHitResponse from(IndustryHit hit) {
		return new IndustryHitResponse(hit.code(), hit.name(), hit.isicCodes(), hit.isicNames(), hit.multiIsic(),
				hit.encoreRows(), hit.energyMode());
	}
}
