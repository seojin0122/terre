package kr.terre.domain.reference.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 업종-국제 업종 연결 표(industry_isic)의 복합 기본키. */
@Embeddable
@Getter
@EqualsAndHashCode
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class IndustryIsicId implements Serializable {

	/** 업종 코드 — → 업종(industry) */
	@Column(name = "industry_code", length = 40)
	private String industryCode;

	/** 국제 업종 코드 — → 국제 업종(isic) */
	@Column(name = "isic_code", length = 10)
	private String isicCode;
}
