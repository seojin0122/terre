package kr.terre.global.security.actor;

import kr.terre.domain.member.model.MemberRole;

/**
 * 요청한 사람(로그인한 회원).
 *
 * @param memberId 회원 번호
 * @param role     회원 역할
 * @param orgId    소속 기업 번호. 소속 기업이 없으면 null
 */
public record Actor(long memberId, MemberRole role, Long orgId) {
}
