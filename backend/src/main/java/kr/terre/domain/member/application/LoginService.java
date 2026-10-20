package kr.terre.domain.member.application;

import kr.terre.domain.member.model.CredentialsAuthenticator;
import kr.terre.domain.member.model.Member;
import kr.terre.domain.member.model.MemberStatus;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 로그인 유스케이스. 성공하면 Member 를 돌려준다(토큰·쿠키는 presentation 쪽 몫). */
@Service
@RequiredArgsConstructor
public class LoginService {

	private final CredentialsAuthenticator credentialsAuthenticator;

	public Member login(String email, String rawPassword) {
		// 계정 존재 여부가 새지 않도록 인증 실패는 한 가지 예외로 통일하고, 상태는 인증 성공 뒤에만 본다.
		Member member = credentialsAuthenticator.authenticate(email, rawPassword)
				.orElseThrow(() -> new CustomException(ErrorCode.INVALID_CREDENTIALS));
		if (!member.canLogin()) {
			throw new CustomException(member.status() == MemberStatus.PENDING
					? ErrorCode.ACCOUNT_PENDING
					: ErrorCode.ACCOUNT_DISABLED);
		}
		return member;
	}
}
