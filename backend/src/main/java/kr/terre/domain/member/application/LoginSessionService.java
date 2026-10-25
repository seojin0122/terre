package kr.terre.domain.member.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import kr.terre.TerreProperties;
import kr.terre.domain.member.model.Member;
import kr.terre.domain.member.model.MemberRepository;
import kr.terre.domain.member.model.RefreshLookup;
import kr.terre.domain.member.model.TokenStore;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.token.AccessTokenIssuer;
import kr.terre.global.security.token.IssuedAccessToken;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 로그인 세션 유스케이스. 리프레시 토큰으로 새 세션을 받는다. */
@Service
@RequiredArgsConstructor
public class LoginSessionService {

	// 난수 생성기. 예측할 수 없는 값을 만들 때 쓴다(한 번 만들어 재사용한다).
	private static final SecureRandom RANDOM = new SecureRandom();

	private final TokenStore tokenStore;
	private final MemberRepository memberRepository;
	private final AccessTokenIssuer accessTokenIssuer;
	private final TerreProperties props;

	/** 로그인에 성공한 회원에게 새 세션(액세스 + 리프레시)을 시작한다. */
	public LoginSession start(Member member) {
		// 1) 새 액세스·리프레시를 만들어 저장하고, 묶음을 그대로 돌려준다. (refresh 와 같은 과정이라 공용 메서드를 쓴다)
		return newSession(member);
	}

	public LoginSession refresh(String rawRefreshToken) {
		// 1) 받은 원문을 SHA-256 해시(같은 값이면 늘 같은 글자열이 나오고 거꾸로 원문을 알 수 없는 변환)로 바꾼다.
		//    저장소에는 원문이 아니라 해시만 있으므로 해시로 찾는다. 예: "abc" -> 64자 16진수 글자열
		String oldHash = sha256Hex(rawRefreshToken);
		// 2) 그 해시를 저장소에서 한 번 소비한다. 결과는 VALID(정상) / REUSED(이미 쓴 것) / UNKNOWN(모름) 중 하나다.
		RefreshLookup lookup = tokenStore.consumeRefresh(oldHash);
		// 3) 모르는 토큰이면: 누구 것인지도 모르니 폐기할 것 없이 바로 거절한다.
		if (lookup.outcome() == RefreshLookup.Outcome.UNKNOWN) {
			throw new CustomException(ErrorCode.INVALID_REFRESH_TOKEN);
		}
		// 4) 주인 회원 번호를 꺼낸다. UNKNOWN 이 아니면 항상 값이 있다.
		long memberId = lookup.memberId();
		// 5) 이미 바꾼 옛 리프레시가 다시 온 경우(재사용 = 탈취 의심)이면: 그 회원의 토큰을 전부 지우고 거절한다.
		if (lookup.outcome() == RefreshLookup.Outcome.REUSED) {
			tokenStore.revokeAll(memberId);
			throw new CustomException(ErrorCode.INVALID_REFRESH_TOKEN);
		}
		// 6) 정상 토큰이면 회원을 조회한다. 없으면 빈 Optional 이라 null 이 된다.
		Member member = memberRepository.findById(memberId).orElse(null);
		// 7) 회원이 사라졌으면: 남은 토큰을 모두 지우고 "유효하지 않은 리프레시"로 거절한다.
		if (member == null) {
			tokenStore.revokeAll(memberId);
			throw new CustomException(ErrorCode.INVALID_REFRESH_TOKEN);
		}
		// 8) 회원이 로그인할 수 없는 상태(정지 등)이면: 토큰을 모두 지우고 정지 예외로 거절한다.
		if (!member.canLogin()) {
			tokenStore.revokeAll(memberId);
			throw new CustomException(ErrorCode.ACCOUNT_DISABLED);
		}
		// 9) 이 리프레시와 함께 발급됐던 이전 액세스 jti 가 있으면 허용 목록에서 지운다. 이 줄 뒤부터 이전 액세스는 남은 유효시간이 있어도 거절된다.
		//    null 이면(이 기능 이전에 저장된 리프레시 등) 지울 대상을 모르니 건너뛴다.
		//    새 액세스는 아직 만들기 전이라 이 폐기에 휩쓸리지 않는다(순서 중요).
		if (lookup.accessJti() != null) {
			tokenStore.revokeAccess(lookup.accessJti());
		}
		// 10) 새 액세스·리프레시를 만들어 저장하고 묶어서 돌려준다.
		return newSession(member);
	}

	/** 로그아웃: 액세스 토큰(jti)과 리프레시 토큰을 저장소에서 폐기한다. 값이 없으면(null) 그 부분은 건너뛴다. */
	public void logout(String accessJti, String rawRefreshToken) {
		// 1) 액세스 jti 가 있으면(예: "jti-1") 허용 목록에서 지운다. 이 줄 뒤부터는 남은 유효시간이 있어도 그 토큰이 거절된다.
		if (accessJti != null) {
			tokenStore.revokeAccess(accessJti);
		}
		// 2) 리프레시 원문이 있으면(null 도 "" 도 아님) 해시로 바꿔 저장소에서 소비한다. 소비하면 저장소에서 지워져 다시 쓸 수 없다.
		if (rawRefreshToken != null && !rawRefreshToken.isEmpty()) {
			RefreshLookup lookup = tokenStore.consumeRefresh(sha256Hex(rawRefreshToken));
			// 3) 이 리프레시와 함께 발급된 액세스 jti 가 있으면 그것도 허용 목록에서 지운다. 회원이 정지돼 액세스 jti 를 못 받은 로그아웃이어도
			//    다시 활성화된 뒤 만료 전에 옛 액세스를 쓸 수 없게 한다. (결과가 UNKNOWN 이면 jti 가 null 이라 건너뛴다)
			if (lookup.accessJti() != null) {
				tokenStore.revokeAccess(lookup.accessJti());
			}
		}
		// 4) 둘 다 없으면 위 두 분기를 모두 건너뛰므로 저장소는 한 번도 불리지 않는다.
	}

	/** 회원에게 줄 새 액세스 토큰과 새 리프레시를 만들어 저장소에 기록하고 묶어 돌려준다. */
	private LoginSession newSession(Member member) {
		// 1) 새 액세스 토큰을 발급한다. 예: (1, "CORP") -> 토큰 문자열 + jti(토큰 번호) + 유효시간
		IssuedAccessToken access = accessTokenIssuer.issue(member.id(), member.role().name());
		// 2) 새 액세스의 jti 를 허용 목록에 유효시간만큼 저장한다. 이 줄 뒤부터 이 토큰이 통과된다.
		tokenStore.saveAccess(access.jti(), member.id(), access.ttl());
		// 3) 난수 32바이트를 담을 배열을 만든다.
		byte[] bytes = new byte[32];
		// 4) 배열을 예측 불가능한 난수로 채운다.
		RANDOM.nextBytes(bytes);
		// 5) 바이트를 URL 에 쓸 수 있는 글자(Base64 URL-safe, 끝의 = 패딩 없음)로 바꾼다. 이것이 새 리프레시 원문이다(43자).
		String newRaw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		// 6) 새 원문의 해시만 설정된 일수(예: 14일) 동안 저장소에 저장한다. 원문은 저장하지 않는다.
		tokenStore.saveRefresh(sha256Hex(newRaw), member.id(), access.jti(), Duration.ofDays(props.refreshTtlDays()));
		// 7) 새 액세스 토큰과 새 리프레시 원문을 묶어 돌려준다.
		return new LoginSession(access, newRaw);
	}

	/** 글자열을 SHA-256 해시로 바꿔 소문자 16진수 64자로 돌려준다. */
	private static String sha256Hex(String raw) {
		try {
			// 1) SHA-256 계산기를 얻는다. 자바가 항상 제공하는 알고리즘이다.
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			// 2) 원문을 UTF-8 바이트로 바꿔 해시하고, 바이트를 소문자 16진수 글자로 바꿔 돌려준다.
			return HexFormat.of().formatHex(digest.digest(raw.getBytes(StandardCharsets.UTF_8)));
		} catch (NoSuchAlgorithmException e) {
			// 3) SHA-256 이 없는 자바는 없으므로 도달하지 않는다. 검사 예외를 런타임 예외로 감싼다.
			throw new IllegalStateException(e);
		}
	}
}
