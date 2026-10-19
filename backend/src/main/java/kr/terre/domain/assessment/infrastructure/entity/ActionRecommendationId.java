package kr.terre.domain.assessment.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 추천 활동 결과 표(action_recommendation)의 복합 기본키. */
@Embeddable
@Getter
@EqualsAndHashCode
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class ActionRecommendationId implements Serializable {

	/** 진단 번호 — → 진단(assessment) */
	@Column(name = "assessment_id")
	private Long assessmentId;

	/** 활동 코드 — → 보전 · 복원 활동(activity_type) */
	@Column(name = "activity_code", length = 40)
	private String activityCode;
}
