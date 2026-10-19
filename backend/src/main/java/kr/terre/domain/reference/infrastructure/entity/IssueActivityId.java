package kr.terre.domain.reference.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 이슈별 추천 활동 (대조표 2) 표(issue_activity)의 복합 기본키. */
@Embeddable
@Getter
@EqualsAndHashCode
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class IssueActivityId implements Serializable {

	/** 대조표 버전 번호 — → 대조표 버전(table_version) */
	@Column(name = "version_id")
	private Long versionId;

	/** 이슈 코드 — → 이슈 종류(issue_type) */
	@Column(name = "issue_code", length = 40)
	private String issueCode;

	/** 활동 코드 — → 보전 · 복원 활동(activity_type) */
	@Column(name = "activity_code", length = 40)
	private String activityCode;
}
