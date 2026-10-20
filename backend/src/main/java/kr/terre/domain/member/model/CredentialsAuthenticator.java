package kr.terre.domain.member.model;

import java.util.Optional;

/**
 * 이메일·비밀번호로 회원을 확인하는 포트.
 * 맞으면 Member, 아니면(이메일 없음 · 비밀번호 틀림 모두) 빈 값을 돌려준다.
 * 계정 상태(PENDING/DISABLED)는 이 포트가 판단하지 않는다. 상태는 비밀번호 확인 뒤 LoginService 가 판단한다.
 */
public interface CredentialsAuthenticator {

	Optional<Member> authenticate(String email, String rawPassword);
}
