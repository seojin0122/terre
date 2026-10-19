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

/** 업종별 압력 (대조표 1) 표(industry_pressure)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "industry_pressure")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class IndustryPressureEntity {

	/** 복합 기본키 (version_id, industry_code, pressure_code) */
	@EmbeddedId
	private IndustryPressureId id;

	/** 압력 수준 — → 압력 수준(pressure_level) */
	@Column(name = "level", length = 5)
	private String level;

	/** 압력 점수 */
	@Column(name = "score", precision = 4, scale = 3)
	private BigDecimal score;

	/** 출처 */
	@Column(name = "source", length = 200)
	private String source;
}
