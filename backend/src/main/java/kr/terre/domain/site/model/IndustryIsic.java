package kr.terre.domain.site.model;

/** 업종(KSIC)에 연결된 국제 업종(ISIC) 하나. 사업장 응답에서 참고용으로 보여 준다. */
public record IndustryIsic(String code, String name) {
}
