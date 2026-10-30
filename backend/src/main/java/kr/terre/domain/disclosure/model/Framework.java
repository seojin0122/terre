package kr.terre.domain.disclosure.model;

import java.util.Locale;
import java.util.regex.Pattern;

/** 공시 기준(예: TNFD, GRI 101). 기준표(framework)의 한 줄이다. */
public record Framework(String code, String name, String version, int sort) {

	// 코드를 비교할 때 지우는 구분자(공백 · 밑줄 · 가운뎃점). 호출마다 새로 컴파일하지 않도록 미리 만들어 둔다.
	private static final Pattern SEPARATORS = Pattern.compile("[\\s_·]");

	/**
	 * 코드 비교용 키. 공백 · 밑줄(_) · 가운뎃점(·)을 지우고 대문자로 바꾼다.
	 * 지표 엑셀 검사와 등록 검사가 같은 규칙을 써야 하므로 이 한 곳에만 둔다.
	 * 예: "ESRS_E4", "esrs e4", "ESRS·E4" → "ESRSE4", "___" → "" (빈 키).
	 */
	public static String normalizeCode(String code) {
		// 1) 구분자를 모두 지우고 2) 언어 설정과 무관하게 대문자로 바꾼다
		return SEPARATORS.matcher(code).replaceAll("").toUpperCase(Locale.ROOT);
	}
}
