package kr.terre.domain.reference.application;

/**
 * 업종 검색 결과 한 줄. 연결된 국제 업종(ISIC)이 여러 개면 코드와 이름을 ", " 로 이어 한 문자열로 담는다.
 *
 * @param isicCodes 국제 업종 코드들. 연결된 것이 없으면 null
 * @param isicNames 국제 업종 이름들(코드와 같은 순서). 연결된 것이 없으면 null
 * @param multiIsic 국제 업종이 2개 이상이면 true
 * @param encoreRows 기준 활동 수. 없으면 null
 * @param energyMode 발전원 처리 방식(auto · select · none). 없으면 null
 */
public record IndustryHit(String code, String name, String isicCodes, String isicNames, boolean multiIsic,
		Integer encoreRows, String energyMode) {
}
