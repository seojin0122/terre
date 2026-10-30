package kr.terre.domain.disclosure.model;

/** 이미 있는 코드로 공시 기준을 새로 추가하려 할 때 던지는 도메인 예외. FrameworkRepository.insert 의 계약이다. */
public class FrameworkAlreadyExistsException extends RuntimeException {

	// 메시지는 고정 문구라 매개변수 없이 부모(RuntimeException)에 그대로 넘긴다
	public FrameworkAlreadyExistsException() {
		super("이미 등록된 공시 기준 코드입니다.");
	}
}
