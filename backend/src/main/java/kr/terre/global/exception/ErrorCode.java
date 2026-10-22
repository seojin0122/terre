package kr.terre.global.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/** API 오류 응답의 HTTP 상태·code·기본 메시지를 한곳에서 정한다. */
@Getter
@RequiredArgsConstructor
public enum ErrorCode {

	INVALID_REQUEST(HttpStatus.BAD_REQUEST, "요청 값이 올바르지 않습니다."),
	INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "이메일 또는 비밀번호가 맞지 않습니다."),
	ACCOUNT_PENDING(HttpStatus.FORBIDDEN, "승인 대기 중인 계정입니다."),
	ACCOUNT_DISABLED(HttpStatus.FORBIDDEN, "정지된 계정입니다."),
	INVALID_REFRESH_TOKEN(HttpStatus.UNAUTHORIZED, "다시 로그인해 주세요."),
	MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND, "회원을 찾을 수 없습니다."),
	COMPANY_WORKBOOK_UNREADABLE(HttpStatus.BAD_REQUEST, "대조표 엑셀(.xlsx)을 읽지 못했습니다."),
	COMPANY_WORKBOOK_ACCESS_FAILED(HttpStatus.INTERNAL_SERVER_ERROR, "대조표 파일에 접근하지 못했습니다."),
	// Redis·DB 같은 저장소 장애일 때 쓰는 코드 (뼈대: 아직 어떤 핸들러도 이 코드로 바꾸지 않는다)
	SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "잠시 뒤에 다시 시도해 주세요.");

	private final HttpStatus status;
	private final String message;
}
