package kr.terre.domain.member.infrastructure;

import java.util.List;
import kr.terre.domain.member.model.Member;
import kr.terre.domain.member.model.MemberRepository;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.ActorAuthenticationToken;
import lombok.RequiredArgsConstructor;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/** 검증된 JWT 를 DB 의 현재 역할·상태로 확인해 인증 객체로 바꾸는 변환기. */
@Component
@RequiredArgsConstructor
class MemberJwtAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

	private final MemberRepository memberRepository;

	@Override
	public AbstractAuthenticationToken convert(Jwt jwt) {
		// 1) 토큰의 subject(회원 번호 글자열, 예: "1")를 숫자로 바꾼다. 숫자가 아니면(예: "abc") 서버 오류 대신 인증 예외로 바꾼다.
		long memberId;
		try {
			memberId = Long.parseLong(jwt.getSubject());
		} catch (NumberFormatException e) {
			throw new BadCredentialsException("유효하지 않은 토큰입니다.");
		}
		// 2) DB 에서 회원을 찾는다. 없으면 빈 Optional 이라 null 이 된다.
		Member member = memberRepository.findById(memberId).orElse(null);
		// 3) 회원이 없거나 로그인할 수 없는 상태(정지 등)면 인증 예외로 거절한다. 어느 경우든 같은 메시지라 계정 상태가 새지 않는다(401).
		if (member == null || !member.canLogin()) {
			throw new BadCredentialsException("유효하지 않은 토큰입니다.");
		}
		// 4) 권한은 토큰의 role 이 아니라 DB 의 현재 역할로 만든다. 예: CORP -> "ROLE_CORP" (토큰을 믿으면 강등된 역할로 권한 상승이 된다)
		var authorities = List.of(new SimpleGrantedAuthority("ROLE_" + member.role().name()));
		// 5) 원래 JWT 와 권한에, 요청한 사람(Actor: 회원 번호·역할·기업 번호)을 함께 담아 돌려준다.
		// 예: 회원 7, CORP, 기업 3 -> Actor(7, CORP, 3). ActorAuthenticationToken 이 JwtAuthenticationToken 을 상속하므로 @AuthenticationPrincipal Jwt 도 그대로 동작한다.
		return new ActorAuthenticationToken(jwt, authorities, new Actor(member.id(), member.role(), member.orgId()));
	}
}
