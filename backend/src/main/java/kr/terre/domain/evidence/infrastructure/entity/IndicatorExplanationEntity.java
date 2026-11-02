package kr.terre.domain.evidence.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import kr.terre.domain.evidence.model.ExplanationKind;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.SourceType;
import org.hibernate.annotations.UpdateTimestamp;

/** 못 채운 이유 표(indicator_explanation)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "indicator_explanation")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class IndicatorExplanationEntity {

	/** 번호 */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "id")
	private Long id;

	/** 기업 번호 — → 기업(organization) */
	@Column(name = "org_id", nullable = false)
	private long orgId;

	/** 공시 지표 번호 — → 공시 지표 (대조표 07)(indicator) */
	@Column(name = "indicator_id", nullable = false)
	private long indicatorId;

	/** 못 채운 이유 종류 — NOT_MATERIAL 해당 없음 · NOT_MEASURABLE 측정 불가 · ESTIMATE 추정값 */
	@Enumerated(EnumType.STRING)
	@Column(name = "kind", length = 20, nullable = false)
	private ExplanationKind kind;

	/** 이유 */
	@Column(name = "reason", nullable = false)
	private String reason;

	/** 앞으로 계획 */
	@Column(name = "plan")
	private String plan;

	/** 고친 사람 — → 회원(member) */
	@Column(name = "updated_by")
	private Long updatedBy;

	/** 고친 시각 */
	@UpdateTimestamp(source = SourceType.DB)
	@Column(name = "updated_at", nullable = false)
	private OffsetDateTime updatedAt;

	/** 사업장 번호 — → 사업장(site) */
	@Column(name = "site_id")
	private Long siteId;

	/** 추정값 */
	@Column(name = "estimate_value", length = 200)
	private String estimateValue;

	/** 산출 방법(추정값일 때) — V20 */
	@Column(name = "method")
	private String method;

	/** 가정(추정값일 때) — V20 */
	@Column(name = "assumption")
	private String assumption;
}
