package kr.terre.domain.site.model;

/** 사업장 기능이 알아야 하는 회원 정보. role 은 역할 이름(예: "CORP"), orgId 는 소속 기업(없으면 null). */
public record SiteActor(long memberId, String role, Long orgId, String orgName) {
}
