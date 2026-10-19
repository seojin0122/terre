package kr.terre.domain.assessment.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 진단 이슈 결과 표(issue_result)의 복합 기본키. */
@Embeddable
@Getter
@EqualsAndHashCode
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class IssueResultId implements Serializable {

	/** 진단 번호 — → 진단(assessment) */
	@Column(name = "assessment_id")
	private Long assessmentId;

	/** 이슈 코드 — → 이슈 종류(issue_type) */
	@Column(name = "issue_code", length = 40)
	private String issueCode;
}
