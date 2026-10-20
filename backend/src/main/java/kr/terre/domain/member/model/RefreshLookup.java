package kr.terre.domain.member.model;

/**
 * 리프레시 토큰을 한 번 쓰려 했을 때의 조회 결과.
 *
 * @param outcome  결과 종류
 * @param memberId 토큰 주인의 회원 번호. UNKNOWN 이면 알 수 없어 null
 * @param accessJti 이 리프레시와 함께 발급된 액세스 jti. UNKNOWN 이면 null
 */
public record RefreshLookup(Outcome outcome, Long memberId, String accessJti) {

	/** 조회 결과 종류. */
	public enum Outcome {

		/** 처음 쓰는 정상 토큰 */
		VALID,

		/** 이미 한 번 쓴 토큰이 다시 온 경우(탈취 의심) */
		REUSED,

		/** 저장소에 없는 토큰(만료·위조 포함) */
		UNKNOWN
	}

	/** 정상 토큰 결과를 만든다. accessJti 는 이 리프레시와 함께 발급된 액세스 jti 다. */
	public static RefreshLookup valid(long memberId, String accessJti) {
		return new RefreshLookup(Outcome.VALID, memberId, accessJti);
	}

	/** 재사용된 토큰 결과를 만든다. accessJti 는 이 리프레시와 함께 발급된 액세스 jti 다. */
	public static RefreshLookup reused(long memberId, String accessJti) {
		return new RefreshLookup(Outcome.REUSED, memberId, accessJti);
	}

	/** 모르는 토큰 결과를 만든다. 회원 번호와 액세스 jti 는 모두 null 이다. */
	public static RefreshLookup unknown() {
		return new RefreshLookup(Outcome.UNKNOWN, null, null);
	}
}
