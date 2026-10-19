package kr.terre.domain.region.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 지역 고도 표(region_elevation)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "region_elevation")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class RegionElevationEntity {

	/** 행정구역 코드 — → 행정구역(admin_region) */
	@Id
	@Column(name = "region_code", length = 20)
	private String regionCode;

	/** 최저 고도(m) */
	@Column(name = "min_m", precision = 7, scale = 1)
	private BigDecimal minM;

	/** 최고 고도(m) */
	@Column(name = "max_m", precision = 7, scale = 1)
	private BigDecimal maxM;

	/** 평균 고도(m) */
	@Column(name = "mean_m", precision = 7, scale = 1)
	private BigDecimal meanM;

	/** 계산한 칸 수 */
	@Column(name = "cells", nullable = false)
	private int cells;

	/** 출처 */
	@Column(name = "source", length = 200, nullable = false)
	private String source;
}
