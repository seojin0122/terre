package kr.terre.global.exception;

import lombok.Getter;

/** 도메인 예외의 부모. ErrorCode 하나로 HTTP 상태·code·메시지가 정해진다. */
@Getter
public class CustomException extends RuntimeException {

	private final ErrorCode errorCode;

	public CustomException(ErrorCode errorCode) {
		super(errorCode.getMessage());
		this.errorCode = errorCode;
	}

	public CustomException(ErrorCode errorCode, String message) {
		super(message);
		this.errorCode = errorCode;
	}
}
