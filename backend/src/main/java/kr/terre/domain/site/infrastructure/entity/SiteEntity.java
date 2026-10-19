package kr.terre.domain.site.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import kr.terre.global.entity.BaseTimeEntity;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.generator.EventType;
import org.hibernate.type.SqlTypes;
import org.locationtech.jts.geom.MultiPolygon;
import org.locationtech.jts.geom.Point;

/** 사업장 표(site)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "site")
@DynamicUpdate
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class SiteEntity extends BaseTimeEntity {

	/** 번호 */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "id")
	private Long id;

	/** 기업 번호 — → 기업(organization) */
	@Column(name = "org_id", nullable = false)
	private long orgId;

	/** 사업장 이름 */
	@Column(name = "name", length = 200, nullable = false)
	private String name;

	/** 대표 위치(점) */
	@JdbcTypeCode(SqlTypes.GEOMETRY)
	@Column(name = "geom", columnDefinition = "geometry(POINT,4326)", nullable = false)
	private Point geom;

	/** 읍면동 코드 — → 행정구역(admin_region) */
	@Column(name = "region_code", length = 20)
	private String regionCode;

	/** 업종 코드 — → 업종(industry) */
	@Column(name = "industry_code", length = 40)
	private String industryCode;

	/** 면적(ha) */
	@Column(name = "area_ha", precision = 10, scale = 2)
	private BigDecimal areaHa;

	/** 사업장 영역 — 폴리곤. 그리면 면적과 대표 위치를 계산해요 */
	@JdbcTypeCode(SqlTypes.GEOMETRY)
	@Column(name = "boundary", columnDefinition = "geometry(MULTIPOLYGON,4326)")
	private MultiPolygon boundary;

	/** 발전원 코드 — → 발전원(energy_source) */
	@Column(name = "energy_source", length = 10)
	private String energySource;

	/** 위치 민감도 — 최근 진단 기준 */
	@Column(name = "location_level", length = 4)
	private String locationLevel;

	/** 우선 확인 이슈 수 — 최근 진단 기준, 목록 정렬용 */
	@Column(name = "priority_first")
	private Integer priorityFirst;

	/** 확인 이슈 수 */
	@Column(name = "priority_check")
	private Integer priorityCheck;

	/** 참고 이슈 수 */
	@Column(name = "priority_ref")
	private Integer priorityRef;

	/** 사업 활동 메모 */
	@Column(name = "activity_note", length = 1000)
	private String activityNote;

	/** 공정 · 활동 */
	@Column(name = "process_text", length = 500)
	private String processText;

	/** 규모 */
	@Column(name = "scale_text", length = 200)
	private String scaleText;

	/** 원재료 · 자원 */
	@Column(name = "material_text", length = 500)
	private String materialText;

	/** 입력 변경 번호 — 진단에 쓰는 정보가 바뀔 때마다 DB 트리거가 1씩 올려요 */
	@Generated(event = {EventType.INSERT, EventType.UPDATE})
	@Column(name = "input_revision", nullable = false, insertable = false, updatable = false)
	private long inputRevision;
}
