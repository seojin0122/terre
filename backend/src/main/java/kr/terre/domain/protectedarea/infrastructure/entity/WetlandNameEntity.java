package kr.terre.domain.protectedarea.infrastructure.entity;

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

/** 습지 이름 대조 표(wetland_name)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "wetland_name")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class WetlandNameEntity {

	/** 구역 이름 */
	@Id
	@Column(name = "zone_label")
	private String zoneLabel;

	/** 공식 이름 */
	@Column(name = "official_name", nullable = false)
	private String officialName;

	/** 면적(km²) */
	@Column(name = "area_km2")
	private BigDecimal areaKm2;

	/** 메모 */
	@Column(name = "note")
	private String note;
}
