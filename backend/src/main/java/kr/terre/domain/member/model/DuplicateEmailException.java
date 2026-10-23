package kr.terre.domain.member.model;

/** 이미 가입된 이메일로 회원을 저장하려 할 때 던지는 도메인 예외. MemberRepository.save 의 계약이다. */
public class DuplicateEmailException extends RuntimeException {

	// 메시지는 고정 문구라 매개변수 없이 부모(RuntimeException)에 그대로 넘긴다
	public DuplicateEmailException() {
		super("이미 가입된 이메일입니다.");
	}
}
