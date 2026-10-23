package kr.terre.domain.member.application;

import kr.terre.domain.member.model.Member;

/**
 * 가입 결과. 새로 만든 회원과, 같은 트랜잭션 안에서 시작한 로그인 세션을 함께 담는다.
 *
 * @param member  저장된(번호가 매겨진) 새 회원
 * @param session 가입 직후 로그인 상태로 만들 새 세션(액세스 + 리프레시 원문)
 */
public record SignupResult(Member member, LoginSession session) {
}
