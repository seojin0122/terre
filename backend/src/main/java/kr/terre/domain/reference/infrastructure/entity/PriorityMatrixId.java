package kr.terre.domain.reference.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 그룹 판정표 표(priority_matrix)의 복합 기본키. */
@Embeddable
@Getter
@EqualsAndHashCode
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class PriorityMatrixId implements Serializable {

	/** 압력 수준 — → 압력 수준(pressure_level) */
	@Column(name = "pressure_level", length = 4)
	private String pressureLevel;

	/** 위치 민감도 — → 위치 민감도(location_level) */
	@Column(name = "location_level", length = 4)
	private String locationLevel;
}
