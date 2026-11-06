package kr.terre.domain.member.model;

import kr.terre.global.security.actor.MemberRole;

/** 내 정보(회원 + 소속 기업). org 는 CORP 가 아니면 null. */
public record MyProfile(long id, String email, String name, MemberRole role, OrgRef org, boolean onboarded) {
}
