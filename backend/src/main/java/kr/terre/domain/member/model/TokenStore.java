package kr.terre.domain.member.model;

import java.time.Duration;

/** 로그인 토큰 저장소 포트. 구현(Redis 등)은 infrastructure 가 맡는다. */
public interface TokenStore {

	/** 액세스 토큰 번호(jti)를 회원 번호와 함께 ttl 동안 허용 목록에 넣는다. */
	void saveAccess(String jti, long memberId, Duration ttl);

	/** 이 jti 가 허용 목록에 아직 있는지(만료·폐기되지 않았는지) 알려 준다. */
	boolean isAccessActive(String jti);

	/** 이 jti 를 허용 목록에서 지운다(로그아웃). */
	void revokeAccess(String jti);

	/**
	 * 리프레시 토큰의 해시(원문 아님)를 회원 번호와 함께 ttl 동안 저장한다.
	 * accessJti 는 이 리프레시와 함께 발급된 액세스 jti 로, 재발급 때 그 액세스를 폐기하는 데 쓴다.
	 */
	void saveRefresh(String tokenHash, long memberId, String accessJti, Duration ttl);

	/**
	 * 리프레시 해시를 원자적으로 한 번 소비한다.
	 * 있으면 지우고 "사용됨"으로 표시한 뒤 VALID(회원 번호), 이미 사용됨 표시가 있으면 REUSED(회원 번호), 아무것도 없으면 UNKNOWN 을 돌려준다.
	 */
	RefreshLookup consumeRefresh(String tokenHash);

	/** 그 회원의 액세스·리프레시 토큰을 모두 지운다. */
	void revokeAll(long memberId);
}
