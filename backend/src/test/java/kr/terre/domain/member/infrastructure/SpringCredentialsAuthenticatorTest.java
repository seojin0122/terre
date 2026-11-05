package kr.terre.domain.member.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import java.util.Optional;
import kr.terre.domain.member.model.Member;
import kr.terre.domain.member.model.MemberRepository;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.member.model.MemberStatus;
import kr.terre.domain.member.infrastructure.MemberUserDetailsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

@ExtendWith(MockitoExtension.class)
class SpringCredentialsAuthenticatorTest {

	private static final String EMAIL = "user@example.com";
	private static final String PASSWORD = "fake-pass-1234";

	// 저장소만 가짜. AuthenticationManager 는 운영과 같은 ProviderManager(DaoAuthenticationProvider)를 직접 연결한다.
	@Mock
	MemberRepository memberRepository;

	private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
	private SpringCredentialsAuthenticator authenticator;

	@BeforeEach
	void setUp() {
		DaoAuthenticationProvider provider =
				new DaoAuthenticationProvider(new MemberUserDetailsService(memberRepository));
		provider.setPasswordEncoder(passwordEncoder);
		authenticator = new SpringCredentialsAuthenticator(new ProviderManager(provider));
	}

	private Member memberWith(MemberStatus status) {
		Member member = new Member(1L, 10L, EMAIL, passwordEncoder.encode(PASSWORD), "테스트",
				MemberRole.CORP, status, true, null, null);
		given(memberRepository.findByEmail(EMAIL)).willReturn(Optional.of(member));
		return member;
	}

	@Test
	void 없는_이메일이면_빈_값을_돌려준다() {
		given(memberRepository.findByEmail(EMAIL)).willReturn(Optional.empty());

		assertThat(authenticator.authenticate(EMAIL, PASSWORD)).isEmpty();
	}

	@Test
	void ACTIVE_계정이_틀린_비밀번호면_빈_값을_돌려준다() {
		memberWith(MemberStatus.ACTIVE);

		assertThat(authenticator.authenticate(EMAIL, "wrong-pass")).isEmpty();
	}

	// 핵심 보안 규칙: 상태(DISABLED) 때문에 먼저 막히거나 다른 예외가 새면 안 되고, 틀린 비밀번호와 같은 결과여야 한다.
	@Test
	void DISABLED_계정이_틀린_비밀번호면_빈_값을_돌려준다() {
		memberWith(MemberStatus.DISABLED);

		assertThat(authenticator.authenticate(EMAIL, "wrong-pass")).isEmpty();
	}

	// 상태 판단은 LoginService 몫이므로, 비밀번호가 맞으면 DISABLED 여도 회원을 돌려준다.
	@Test
	void DISABLED_계정이_맞는_비밀번호면_그_회원을_돌려준다() {
		Member member = memberWith(MemberStatus.DISABLED);

		assertThat(authenticator.authenticate(EMAIL, PASSWORD)).containsSame(member);
	}
}
