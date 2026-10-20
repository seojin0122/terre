package kr.terre.global.exception;

/** 오류 응답 본문 {message, code}. */
public record ErrorResponse(String message, String code) {

	public static ErrorResponse of(ErrorCode errorCode, String message) {
		return new ErrorResponse(message, errorCode.name());
	}
}
