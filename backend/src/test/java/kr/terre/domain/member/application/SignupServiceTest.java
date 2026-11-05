package kr.terre.domain.member.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Duration;
import java.util.Optional;
import kr.terre.domain.member.model.DuplicateEmailException;
import kr.terre.domain.member.model.Member;
import kr.terre.domain.member.model.MemberRepository;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.member.model.MemberStatus;
import kr.terre.domain.member.model.PasswordHasher;
import kr.terre.domain.organization.application.OrganizationService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.token.IssuedAccessToken;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SignupServiceTest {

	// 기업 저장은 organization 도메인의 공개 서비스 몫이라 가짜(@Mock)로 대체한다.
	@Mock
	OrganizationService organizationService;

	// 회원 저장소 포트를 가짜로 대체한다.
	@Mock
	MemberRepository memberRepository;

	// 비밀번호 해시 포트를 가짜로 대체한다.
	@Mock
	PasswordHasher passwordHasher;

	// 로그인 세션 시작(토큰 저장)을 가짜로 대체한다.
	@Mock
	LoginSessionService loginSessionService;

	@Test
	void 가입하면_새_기업과_ACTIVE_회원이_만들어지고_저장된_회원을_돌려준다() {
		// 준비(Given): 입력 이메일에는 앞뒤 공백과 대문자가 섞여 있다
		SignupRequest request = new SignupRequest("  User@Example.COM ", "fake-pass-1234", "홍길동", "테르 주식회사", true);
		// 준비(Given): 새 기업을 만들면 기업 번호 7 이 돌아온다고 가정한다
		given(organizationService.createOrganization("테르 주식회사")).willReturn(7L);
		// 준비(Given): 비밀번호 원문을 해시하면 "hashed" 가 돌아온다고 가정한다
		given(passwordHasher.hash("fake-pass-1234")).willReturn("hashed");
		// 준비(Given): 저장하면 DB 가 번호(99)를 매긴 회원이 돌아온다고 가정한다(넘긴 값은 아래에서 captor 로 확인)
		Member stored = new Member(99L, 7L, "user@example.com", "hashed", "홍길동", MemberRole.CORP,
				MemberStatus.ACTIVE, false, null, null);
		given(memberRepository.save(any(Member.class))).willReturn(stored);
		// 준비(Given): 저장된 회원으로 세션을 시작하면 새 세션이 돌아온다고 가정한다
		LoginSession session = new LoginSession(
				new IssuedAccessToken("fake-token", "fake-jti", Duration.ofMinutes(30)), "fake-refresh");
		given(loginSessionService.start(stored)).willReturn(session);
		// 준비(Given): 테스트 대상 서비스를 가짜 포트들로 만든다
		SignupService service = new SignupService(organizationService, memberRepository, passwordHasher, loginSessionService);

		// 실행(When): 가입을 요청한다
		SignupResult result = service.signup(request);

		// 검증(Then): 저장소에 실제로 넘어간 회원을 붙잡는다
		ArgumentCaptor<Member> saved = ArgumentCaptor.forClass(Member.class);
		// 검증(Then): save 가 한 번 호출됐고 그때의 인자를 captor 에 담는다
		verify(memberRepository).save(saved.capture());
		// 검증(Then): 이메일은 공백 제거 + 소문자여야 로그인 때 같은 값으로 찾을 수 있다
		assertThat(saved.getValue().email()).isEqualTo("user@example.com");
		// 검증(Then): 원문이 아니라 해시가 저장돼야 한다(원문 저장 금지)
		assertThat(saved.getValue().passwordHash()).isEqualTo("hashed");
		// 검증(Then): 새로 만든 기업(번호 7)에 소속돼야 한다
		assertThat(saved.getValue().orgId()).isEqualTo(7L);
		// 검증(Then): 가입자는 기업 담당자(CORP)다
		assertThat(saved.getValue().role()).isEqualTo(MemberRole.CORP);
		// 검증(Then): 가입하면 바로 쓸 수 있는 ACTIVE 다(승인 대기 없이 곧바로 로그인된다)
		assertThat(saved.getValue().status()).isEqualTo(MemberStatus.ACTIVE);
		// 검증(Then): 온보딩은 아직 하지 않았다
		assertThat(saved.getValue().onboarded()).isFalse();
		// 검증(Then): 부서와 사용자 유형은 첫 설정에서 채우므로 가입 때는 비어 있다
		assertThat(saved.getValue().department()).isNull();
		assertThat(saved.getValue().userType()).isNull();
		// 검증(Then): 호출한 쪽에는 저장된 회원(id 99)과, 그 회원으로 시작한 세션이 함께 돌아와야 한다
		assertThat(result.member().id()).isEqualTo(99L);
		assertThat(result.session()).isEqualTo(session);
	}

	@Test
	void 이미_가입된_이메일이면_EMAIL_TAKEN_으로_거절하고_아무것도_만들지_않는다() {
		// 준비(Given): 같은 이메일이지만 대소문자·공백이 다른 입력이다
		SignupRequest request = new SignupRequest("  User@Example.COM ", "fake-pass-1234", "홍길동", "테르 주식회사", true);
		// 준비(Given): 정리된 이메일 "user@example.com" 으로 찾으면 이미 있는 회원이 돌아온다고 가정한다
		Member existing = new Member(5L, 1L, "user@example.com", "hashed", "기존", MemberRole.CORP,
				MemberStatus.ACTIVE, true, null, null);
		given(memberRepository.findByEmail("user@example.com")).willReturn(Optional.of(existing));
		// 준비(Given): 테스트 대상 서비스를 가짜 포트들로 만든다
		SignupService service = new SignupService(organizationService, memberRepository, passwordHasher, loginSessionService);

		// 실행(When) + 검증(Then): 가입하면 EMAIL_TAKEN 오류가 던져져야 한다(이메일 중복은 409)
		assertThatThrownBy(() -> service.signup(request))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.EMAIL_TAKEN);
		// 검증(Then): 거절됐으니 비밀번호 해시 · 기업 생성은 호출되면 안 된다
		verifyNoInteractions(passwordHasher, organizationService, loginSessionService);
		// 검증(Then): 회원 저장(save)도 한 번도 호출되지 않아야 한다
		verify(memberRepository, never()).save(any(Member.class));
	}

	@Test
	void 동시_가입으로_저장_때_이메일_중복이_드러나도_EMAIL_TAKEN_으로_거절한다() {
		// 준비(Given): 중복 확인은 통과하는 입력이다(findByEmail 은 따로 정하지 않으면 빈 Optional 을 돌려준다)
		SignupRequest request = new SignupRequest("user@example.com", "fake-pass-1234", "홍길동", "테르 주식회사", true);
		// 준비(Given): 두 요청이 동시에 확인을 통과한 상황이라, 저장할 때 DB 가 중복을 알려 DuplicateEmailException 을 던진다고 가정한다
		given(memberRepository.save(any(Member.class))).willThrow(new DuplicateEmailException());
		// 준비(Given): 테스트 대상 서비스를 가짜 포트들로 만든다
		SignupService service = new SignupService(organizationService, memberRepository, passwordHasher, loginSessionService);

		// 실행(When) + 검증(Then): 도메인 예외가 그대로 새지 않고 EMAIL_TAKEN 오류(409)로 바뀌어 던져져야 한다
		assertThatThrownBy(() -> service.signup(request))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.EMAIL_TAKEN);
	}

	@Test
	void 소문자로_바꾼_이메일이_320자를_넘으면_400으로_거절하고_아무것도_만들지_않는다() {
		// 준비(Given): 요청 검증(320자)은 통과하지만 소문자로 바꾸면 글자 수가 늘어나는 이메일이다
		//             (대문자 İ(U+0130) 315개 + "@a.co" = 320자 → 소문자 변환 후 i + 결합 점(2글자)씩이라 635자)
		String email = "İ".repeat(315) + "@a.co";
		SignupRequest request = new SignupRequest(email, "fake-pass-1234", "홍길동", "테르 주식회사", true);
		// 준비(Given): 테스트 대상 서비스를 가짜 포트들로 만든다
		SignupService service = new SignupService(organizationService, memberRepository, passwordHasher, loginSessionService);

		// 실행(When) + 검증(Then): 저장 한도(320자)를 넘는 입력 오류이므로 INVALID_REQUEST(400)와 안내 문구로 거절돼야 한다
		assertThatThrownBy(() -> service.signup(request))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST)
				.hasMessage("이메일은 320자 이하여야 합니다.");
		// 검증(Then): 거절됐으니 저장소 조회 · 해시 · 기업 생성 · 회원 저장은 아무것도 호출되면 안 된다
		verifyNoInteractions(memberRepository, passwordHasher, organizationService, loginSessionService);
	}
}
