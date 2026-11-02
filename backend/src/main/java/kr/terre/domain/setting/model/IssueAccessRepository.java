package kr.terre.domain.setting.model;

/** 무료 정책 세 값과 기업 플랜을 같은 DB 스냅샷에서 읽는다. */
public interface IssueAccessRepository {
    Snapshot find(Long organizationId);
    record Snapshot(String paywallEnabled,String freeIssueGroups,String freeIssueLimit,String organizationPlan) {}
}
