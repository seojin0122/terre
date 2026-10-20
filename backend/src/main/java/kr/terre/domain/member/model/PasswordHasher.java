package kr.terre.domain.member.model;

/** 비밀번호 비교 포트. */
public interface PasswordHasher {

	boolean matches(String raw, String hash);

	/** 원문 비밀번호를 해시로 바꾼다. */
	String hash(String raw);
}
