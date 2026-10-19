package kr.terre.domain.reference.infrastructure.entity;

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

/** 이슈별 추천 활동 (대조표 2) 표(issue_activity)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "issue_activity")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class IssueActivityEntity {

	/** 복합 기본키 (version_id, issue_code, activity_code) */
	@EmbeddedId
	private IssueActivityId id;

	/** 적합도 — 높을수록 잘 맞아요 */
	@Column(name = "fit_score", precision = 4, scale = 3, nullable = false)
	private BigDecimal fitScore;

	/** 출처 */
	@Column(name = "source", length = 200)
	private String source;
}
