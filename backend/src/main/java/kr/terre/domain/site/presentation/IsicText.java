package kr.terre.domain.site.presentation;

import java.util.List;
import kr.terre.domain.site.model.IndustryIsic;

/** 사업장 응답에 담을 국제 업종(ISIC) 표시 값. 업종 검색 응답(IndustryDetails)과 같은 형식이다. */
final class IsicText {

	private IsicText() {
	}

	/** 국제 업종 코드들을 ", " 로 이은 문자열. 없으면 null. */
	static String codes(List<IndustryIsic> isics) {
		// 뼈대: 아직 구현하지 않았다 (GREEN 단계에서 코드를 ", " 로 잇는다)
		throw new UnsupportedOperationException();
	}

	/** 국제 업종 이름들을 코드와 같은 순서로 ", " 로 이은 문자열. 없으면 null. */
	static String names(List<IndustryIsic> isics) {
		// 뼈대: 아직 구현하지 않았다 (GREEN 단계에서 이름을 ", " 로 잇는다)
		throw new UnsupportedOperationException();
	}

	/** 국제 업종이 2개 이상이면 true. */
	static boolean multi(List<IndustryIsic> isics) {
		// 뼈대: 아직 구현하지 않았다 (GREEN 단계에서 2개 이상인지 본다)
		throw new UnsupportedOperationException();
	}
}
