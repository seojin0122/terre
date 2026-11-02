package kr.terre.global.exception;

import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;

/** 컨트롤러에서 던져진 예외를 HTTP 오류 본문 {message, code} 로 바꾼다. */
@Slf4j // log 변수(서버 로그 기록기)를 자동으로 만들어 준다
@RestControllerAdvice
public class GlobalExceptionHandler {

	@ExceptionHandler(CustomException.class)
	public ResponseEntity<ErrorResponse> handleCustom(CustomException e) {
		ErrorCode errorCode = e.getErrorCode();
		return ResponseEntity.status(errorCode.getStatus())
				.body(ErrorResponse.of(errorCode, e.getMessage()));
	}

	@ExceptionHandler(MethodArgumentNotValidException.class)
	public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException e) {
		ErrorCode errorCode = ErrorCode.INVALID_REQUEST;
		String message = e.getBindingResult().getFieldErrors().stream()
				.findFirst()
				.map(error -> error.getDefaultMessage())
				.orElse(errorCode.getMessage());
		return ResponseEntity.status(errorCode.getStatus())
				.body(ErrorResponse.of(errorCode, message));
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	public ResponseEntity<ErrorResponse> handleNotReadable(HttpMessageNotReadableException e) {
		ErrorCode errorCode = ErrorCode.INVALID_REQUEST;
		return ResponseEntity.status(errorCode.getStatus())
				.body(ErrorResponse.of(errorCode, errorCode.getMessage()));
	}

	/** 올린 파일이 서버의 multipart 상한(30 MB)을 넘으면 컨트롤러에 닿기 전에 막히므로, 같은 {message, code} 로 413 을 준다. */
	@ExceptionHandler(MaxUploadSizeExceededException.class)
	public ResponseEntity<ErrorResponse> handleMaxUploadSize(MaxUploadSizeExceededException e) {
		ErrorCode errorCode = ErrorCode.UPLOAD_TOO_LARGE;
		return ResponseEntity.status(errorCode.getStatus())
				.body(ErrorResponse.of(errorCode, errorCode.getMessage()));
	}

	/**
	 * multipart 요청을 읽지 못하면(boundary 없음 · 본문 깨짐 등) 컨트롤러에 닿기 전에 막히므로, 500 대신 400 과 {message, code} 를 준다.
	 * 크기 초과(MaxUploadSizeExceededException)는 더 구체적인 위 처리기가 맡아 413 그대로다.
	 */
	@ExceptionHandler(MultipartException.class)
	public ResponseEntity<ErrorResponse> handleMultipart(MultipartException e) {
		ErrorCode errorCode = ErrorCode.INVALID_REQUEST;
		return ResponseEntity.status(errorCode.getStatus())
				.body(ErrorResponse.of(errorCode, "업로드 요청을 읽지 못했습니다. 파일을 다시 골라 올려 주세요."));
	}

	/** 저장소(DB·Redis 등) 접근이 실패하면 503 으로 답한다. 원인은 로그에만 남기고 응답에는 싣지 않는다. */
	@ExceptionHandler(DataAccessException.class)
	public ResponseEntity<ErrorResponse> handleDataAccess(DataAccessException e) {
		// 1) 장애 원인을 서버 로그에 경고로 남긴다(예외 객체를 넘기면 스택 트레이스까지 기록된다). 응답에는 영향 없다.
		log.warn("저장소 접근 실패", e);
		// 2) 503 코드를 꺼낸다. 상태값(503)과 고정 안내 문구가 들어 있다.
		ErrorCode errorCode = ErrorCode.SERVICE_UNAVAILABLE;
		// 3) 예외 내용 대신 고정 문구만 본문에 담아 503 으로 돌려준다(내부 정보 노출 방지).
		return ResponseEntity.status(errorCode.getStatus())
				.body(ErrorResponse.of(errorCode, errorCode.getMessage()));
	}
}
