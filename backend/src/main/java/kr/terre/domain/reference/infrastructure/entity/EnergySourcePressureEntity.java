package kr.terre.domain.reference.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 발전원별 압력 표(energy_source_pressure)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "energy_source_pressure")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class EnergySourcePressureEntity {

	/** 복합 기본키 (version_id, source_code, pressure_code) */
	@EmbeddedId
	private EnergySourcePressureId id;

	/** 압력 수준 — → 압력 수준(pressure_level) */
	@Column(name = "level", length = 4, nullable = false)
	private String level;
}
