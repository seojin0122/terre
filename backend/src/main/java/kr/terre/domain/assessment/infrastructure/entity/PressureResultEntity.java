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

/** 진단 압력 결과 표(pressure_result)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "pressure_result")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class PressureResultEntity {

	/** 복합 기본키 (assessment_id, pressure_code) */
	@EmbeddedId
	private PressureResultId id;

	/** 압력 점수 */
	@Column(name = "score", precision = 4, scale = 3)
	private BigDecimal score;

	/** 압력 수준 */
	@Column(name = "level", length = 5)
	private String level;

	/** 출처 */
	@Column(name = "source", length = 300)
	private String source;

	/** 예측 · 확인 */
	@Column(name = "verification", length = 10, nullable = false)
	@Builder.Default
	private String verification = "PREDICTED";
}
