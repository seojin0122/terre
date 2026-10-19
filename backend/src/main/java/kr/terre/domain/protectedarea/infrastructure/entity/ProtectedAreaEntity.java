package kr.terre.domain.protectedarea.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.locationtech.jts.geom.MultiPolygon;

/** 보호지역 표(protected_area)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "protected_area")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ProtectedAreaEntity {

	/** 번호 */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "id")
	private Long id;

	/** 이름 */
	@Column(name = "name", length = 200, nullable = false)
	private String name;

	/** 보호지역 종류 코드 — → 보호지역 종류(protected_kind) */
	@Column(name = "kind", length = 40, nullable = false)
	private String kind;

	/** 지정 제도 */
	@Column(name = "designation", length = 200)
	private String designation;

	/** 경계(공간) */
	@JdbcTypeCode(SqlTypes.GEOMETRY)
	@Column(name = "geom", columnDefinition = "geometry(MULTIPOLYGON,4326)", nullable = false)
	private MultiPolygon geom;

	/** 출처 */
	@Column(name = "source", length = 200, nullable = false)
	private String source;

	/** 받은 날 — 이 날짜가 기준일 */
	@Column(name = "source_date")
	private LocalDate sourceDate;

	/** 원본 데이터 번호 */
	@Column(name = "ext_id", length = 60)
	private String extId;

	/** 구역 이름 */
	@Column(name = "zone_label")
	private String zoneLabel;
}
