package kr.terre.domain.assessment.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import kr.terre.domain.assessment.model.SpatialFindingKind;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 진단 공간 결과 표(spatial_finding)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "spatial_finding")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class SpatialFindingEntity {

	/** 번호 */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "id")
	private Long id;

	/** 진단 번호 — → 진단(assessment) */
	@Column(name = "assessment_id", nullable = false)
	private long assessmentId;

	/** 찾은 것 — PROTECTED_AREA 보호지역 · SPECIES 보호종 */
	@Enumerated(EnumType.STRING)
	@Column(name = "kind", length = 30, nullable = false)
	private SpatialFindingKind kind;

	/** 찾은 것의 번호 */
	@Column(name = "ref_id", length = 40, nullable = false)
	private String refId;

	/** 표시 이름 */
	@Column(name = "label", length = 200)
	private String label;

	/** 거리(m) */
	@Column(name = "distance_m", precision = 12, scale = 1)
	private BigDecimal distanceM;

	/** 겹친 면적(m²) */
	@Column(name = "overlap_area_m2", precision = 16, scale = 1)
	private BigDecimal overlapAreaM2;

	/** 반경(m) */
	@Column(name = "radius_m")
	private Integer radiusM;

	/** 출처 */
	@Column(name = "source", length = 300)
	private String source;

	/** 신뢰도 */
	@Column(name = "confidence", length = 10, nullable = false)
	@Builder.Default
	private String confidence = "MEDIUM";

	/** 예측 · 확인 */
	@Column(name = "verification", length = 10, nullable = false)
	@Builder.Default
	private String verification = "PREDICTED";
}
