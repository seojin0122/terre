package kr.terre.domain.reference.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 발전원별 압력 표(energy_source_pressure)의 복합 기본키. */
@Embeddable
@Getter
@EqualsAndHashCode
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class EnergySourcePressureId implements Serializable {

	/** 대조표 버전 번호 — → 대조표 버전(table_version) */
	@Column(name = "version_id")
	private Long versionId;

	/** 발전원 코드 — → 발전원(energy_source) */
	@Column(name = "source_code", length = 10)
	private String sourceCode;

	/** 압력 코드 — → 압력 종류(pressure_type) */
	@Column(name = "pressure_code", length = 40)
	private String pressureCode;
}
