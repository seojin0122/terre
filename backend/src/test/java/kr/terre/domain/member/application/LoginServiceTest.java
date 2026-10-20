package kr.terre.domain.member.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

import java.util.Optional;
import kr.terre.domain.member.model.CredentialsAuthenticator;
import kr.terre.domain.member.model.Member;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.domain.member.model.MemberStatus;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class LoginServiceTest {

	private static final String EMAIL = "user@example.com";
	private static final String PASSWORD = "fake-pass-1234";

	// 비밀번호 비교는 포트(CredentialsAuthenticator) 몫이라 가짜로 대체한다.
	@Mock
	CredentialsAuthenticator credentialsAuthenticator;

	// 인증이 성공해 주어진 상태의 회원이 돌아오는 상황을 만든다.
	private LoginService serviceAuthenticatedAs(MemberStatus status) {
		Member member = new Member(1L, 10L, EMAIL, "hash", "테스트", MemberRole.CORP, status, true);
		given(credentialsAuthenticator.authenticate(EMAIL, PASSWORD)).willReturn(Optional.of(member));
		return new LoginService(credentialsAuthenticator);
	}

	@Test
	void ACTIVE_계정이_인증에_성공하면_회원을_돌려준다() {
		Member result = serviceAuthenticatedAs(MemberStatus.ACTIVE).login(EMAIL, PASSWORD);
		assertThat(result.email()).isEqualTo(EMAIL);
	}

	// 인증 실패(없는 이메일·틀린 비밀번호)는 같은 예외 · 같은 메시지여야 계정 존재 여부가 새지 않는다.
	@Test
	void 인증에_실패하면_InvalidCredentials() {
		given(credentialsAuthenticator.authenticate(EMAIL, "wrong")).willReturn(Optional.empty());
		LoginService service = new LoginService(credentialsAuthenticator);

		assertThatThrownBy(() -> service.login(EMAIL, "wrong"))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_CREDENTIALS)
				// 검증(Then): 화면에 그대로 보이는 문구이므로 "~합니다" 체여야 한다
				.hasMessage("이메일 또는 비밀번호가 맞지 않습니다.");
	}

	@Test
	void PENDING_계정이_인증에_성공하면_AccountPending() {
		assertThatThrownBy(() -> serviceAuthenticatedAs(MemberStatus.PENDING).login(EMAIL, PASSWORD))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.ACCOUNT_PENDING);
	}

	@Test
	void DISABLED_계정이_인증에_성공하면_AccountDisabled() {
		assertThatThrownBy(() -> serviceAuthenticatedAs(MemberStatus.DISABLED).login(EMAIL, PASSWORD))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.ACCOUNT_DISABLED);
	}
}
