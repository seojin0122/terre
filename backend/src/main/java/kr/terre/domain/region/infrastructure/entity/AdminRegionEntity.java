package kr.terre.domain.region.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import kr.terre.domain.region.model.RegionLevel;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.locationtech.jts.geom.MultiPolygon;

/** 행정구역 표(admin_region)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "admin_region")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AdminRegionEntity {

	/** 행정구역 코드 */
	@Id
	@Column(name = "code", length = 20)
	private String code;

	/** 이름 */
	@Column(name = "name", length = 100, nullable = false)
	private String name;

	/** 전체 이름 */
	@Column(name = "full_name", length = 200, nullable = false)
	private String fullName;

	/** 단계 — SIDO 시도 · SGG 시군구 · EMD 읍면동 */
	@Enumerated(EnumType.STRING)
	@Column(name = "level", length = 10, nullable = false)
	private RegionLevel level;

	/** 상위 행정구역 코드 */
	@Column(name = "parent_code", length = 20)
	private String parentCode;

	/** 경계(공간) */
	@JdbcTypeCode(SqlTypes.GEOMETRY)
	@Column(name = "geom", columnDefinition = "geometry(MULTIPOLYGON,4326)", nullable = false)
	private MultiPolygon geom;

	/** 출처 */
	@Column(name = "source", length = 200, nullable = false)
	private String source;
}
