package kr.terre.domain.assessment.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 진단 압력 결과 표(pressure_result)의 복합 기본키. */
@Embeddable
@Getter
@EqualsAndHashCode
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class PressureResultId implements Serializable {

	/** 진단 번호 — → 진단(assessment) */
	@Column(name = "assessment_id")
	private Long assessmentId;

	/** 압력 코드 — → 압력 종류(pressure_type) */
	@Column(name = "pressure_code", length = 40)
	private String pressureCode;
}
