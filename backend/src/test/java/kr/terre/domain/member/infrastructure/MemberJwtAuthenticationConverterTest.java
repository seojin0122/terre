package kr.terre.domain.member.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

import java.time.Instant;
import java.util.Optional;
import kr.terre.domain.member.model.Member;
import kr.terre.domain.member.model.MemberRepository;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.member.model.MemberStatus;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.jwt.Jwt;

@ExtendWith(MockitoExtension.class)
class MemberJwtAuthenticationConverterTest {

	// 회원 조회 포트 가짜(DB 자리)
	@Mock
	MemberRepository memberRepository;

	// 변환기에 가짜 저장소를 넣어 만든다
	@InjectMocks
	MemberJwtAuthenticationConverter converter;

	// subject 와 role 클레임을 가진 JWT 를 만든다
	private static Jwt jwt(String subject, String roleClaim) {
		return Jwt.withTokenValue("t").header("alg", "HS256").subject(subject).claim("role", roleClaim)
				.issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
	}

	private static Member member(MemberRole role, MemberStatus status) {
		return new Member(1L, 10L, "user@example.com", "hash", "테스트", role, status, true, null, null);
	}

	@Test
	void 활성_회원이면_토큰의_role_이_아니라_DB_의_현재_역할로_권한을_만든다() {
		// 준비(Given): 토큰에는 ADMIN 이라 적혀 있지만 DB 의 현재 역할은 CORP 이다(역할이 강등된 상황)
		given(memberRepository.findById(1L)).willReturn(Optional.of(member(MemberRole.CORP, MemberStatus.ACTIVE)));

		// 실행(When): 토큰을 인증 객체로 바꾼다
		AbstractAuthenticationToken auth = converter.convert(jwt("1", "ADMIN"));

		// 검증(Then): 권한은 DB 기준 ROLE_CORP 하나뿐이어야 한다(토큰 값을 믿으면 권한 상승이 된다)
		assertThat(auth.getAuthorities()).extracting("authority").containsExactly("ROLE_CORP");
	}

	@Test
	void 로그인할_수_있는_회원이면_회원_번호_역할_기업_번호를_담은_ActorAuthenticationToken_을_돌려준다() {
		// 준비(Given): 7번 CORP 회원이고 소속 기업 번호는 3 이다
		Member corp = new Member(7L, 3L, "corp@example.com", "hash", "기업", MemberRole.CORP, MemberStatus.ACTIVE, true,
				null, null);
		// 준비(Given): 7번으로 조회하면 위 회원이 나오게 가짜 저장소를 맞춘다
		given(memberRepository.findById(7L)).willReturn(Optional.of(corp));

		// 실행(When): subject "7" 인 토큰을 인증 객체로 바꾼다
		AbstractAuthenticationToken auth = converter.convert(jwt("7", "CORP"));

		// 검증(Then): 컨트롤러 인자 변환기가 Actor 를 꺼내 쓰려면 결과가 ActorAuthenticationToken 이어야 한다
		assertThat(auth).isInstanceOf(ActorAuthenticationToken.class);
		// 검증(Then): actor() 에 회원 번호 7, 역할 CORP, 기업 번호 3 이 그대로 담겨 있어야 한다
		assertThat(((ActorAuthenticationToken) auth).actor()).isEqualTo(new Actor(7L, MemberRole.CORP, 3L));
	}

	@Test
	void 정지된_회원이면_인증_예외를_던진다() {
		// 준비(Given): 회원은 DISABLED(정지) 상태다
		given(memberRepository.findById(1L)).willReturn(Optional.of(member(MemberRole.CORP, MemberStatus.DISABLED)));

		// 실행(When) + 검증(Then): 아직 만료되지 않은 토큰이어도 인증 예외가 나와야 한다
		assertThatThrownBy(() -> converter.convert(jwt("1", "CORP"))).isInstanceOf(AuthenticationException.class);
	}

	@Test
	void 회원이_없으면_인증_예외를_던진다() {
		// 준비(Given): 1번 회원이 DB 에 없다(삭제됨)
		given(memberRepository.findById(1L)).willReturn(Optional.empty());

		// 실행(When) + 검증(Then): 인증 예외가 나와야 한다
		assertThatThrownBy(() -> converter.convert(jwt("1", "CORP"))).isInstanceOf(AuthenticationException.class);
	}

	@Test
	void subject_가_숫자가_아니면_NumberFormatException_대신_인증_예외를_던진다() {
		// 실행(When) + 검증(Then): "abc" 는 회원 번호가 될 수 없으니 인증 예외여야 한다(서버 오류 500 이 아니라 401)
		assertThatThrownBy(() -> converter.convert(jwt("abc", "CORP"))).isInstanceOf(AuthenticationException.class);
	}
}
