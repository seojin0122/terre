package kr.terre.renewal.security;

import kr.terre.global.security.actor.MemberRole;

/** 리뉴얼의 화면 계약에 쓰는 사용자. 인증과 세션은 기존 팀 인증이 담당한다. */
public record Actor(long userId, String role, Long orgId, String plan, String email, String name, boolean paywall) {
    public Actor(long userId, String role, Long orgId, String plan, String email, String name) {
        this(userId, role, orgId, plan, email, name, true);
    }
    public boolean isCorp() { return "CORP".equals(role); }
    public boolean isConsultant() { return "CONSULTANT".equals(role); }
    public boolean isStaff() { return "CONSULTANT".equals(role) || "ADMIN".equals(role); }
    public boolean locked() { return paywall && isCorp() && !"PRO".equals(plan); }
    public kr.terre.global.security.actor.Actor toNative() {
        return new kr.terre.global.security.actor.Actor(userId, MemberRole.valueOf(role), orgId);
    }
}
