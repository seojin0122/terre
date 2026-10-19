package kr.terre.domain.assessment.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 추천 활동 결과 표(action_recommendation)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "action_recommendation")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ActionRecommendationEntity {

	/** 복합 기본키 (assessment_id, activity_code) */
	@EmbeddedId
	private ActionRecommendationId id;

	/** 이슈 코드 — → 이슈 종류(issue_type) */
	@Column(name = "issue_code", length = 40)
	private String issueCode;

	/** 적합도 */
	@Column(name = "fit_score", precision = 6, scale = 4)
	private BigDecimal fitScore;

	/** 순위 */
	@Column(name = "rank", nullable = false)
	private int rank;
}
