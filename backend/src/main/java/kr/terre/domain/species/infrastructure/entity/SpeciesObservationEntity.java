package kr.terre.domain.species.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import kr.terre.domain.species.model.ObservedPrecision;
import kr.terre.global.entity.BaseTimeEntity;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.locationtech.jts.geom.Point;

/** 종 관측 기록 표(species_observation)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "species_observation")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class SpeciesObservationEntity extends BaseTimeEntity {

	/** 번호 */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "id")
	private Long id;

	/** 고객 프로젝트 번호 — → 고객 프로젝트(customer_project) */
	@Column(name = "project_id", nullable = false)
	private long projectId;

	/** 업로드 회차 */
	@Column(name = "upload_no", nullable = false)
	private int uploadNo;

	/** CSV 행 번호 */
	@Column(name = "row_no", nullable = false)
	private int rowNo;

	/** 종 이름 */
	@Column(name = "species_name", length = 200, nullable = false)
	private String speciesName;

	/** 종 번호 — → 생물종(species) */
	@Column(name = "ktsn", length = 20)
	private String ktsn;

	/** 보호 등급 */
	@Column(name = "grade", length = 4)
	private String grade;

	/** 관측일 */
	@Column(name = "observed_on", nullable = false)
	private LocalDate observedOn;

	/** 관측일 정밀도 — DAY · MONTH · YEAR */
	@Enumerated(EnumType.STRING)
	@Column(name = "observed_precision", length = 5, nullable = false)
	private ObservedPrecision observedPrecision;

	/** 관측 위치(공간) — 좌표 없는 행은 비어 있어요 */
	@JdbcTypeCode(SqlTypes.GEOMETRY)
	@Column(name = "geom", columnDefinition = "geometry(POINT,4326)")
	private Point geom;
}
