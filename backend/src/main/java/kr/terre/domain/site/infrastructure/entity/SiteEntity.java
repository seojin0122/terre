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
import org.hibernate.annotations.SoftDelete;
import org.hibernate.annotations.SoftDeleteType;
import org.hibernate.generator.EventType;
import org.hibernate.type.SqlTypes;
import org.locationtech.jts.geom.MultiPolygon;
import org.locationtech.jts.geom.Point;

/**
 * 사업장 표(site)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요.
 *
 * <p>소프트 삭제: 지우면 행을 남기고 deleted_at 에 지운 시각만 적어요(V14). Hibernate 가 JPA 조회(findById 등)에서
 * 지운 행을 자동으로 빼요. 네이티브 SQL 로 site 를 읽을 때는 {@code deleted_at IS NULL} 을 직접 붙여야 해요.
 */
@Entity
@SoftDelete(strategy = SoftDeleteType.TIMESTAMP, columnName = "deleted_at")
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

	/**
	 * 사업장 영역 — 폴리곤. 그리면 면적과 대표 위치를 계산해요.
	 *
	 * <p>좌표계는 WGS84(SRID 4326)이고 좌표는 (경도 위도) 순서예요. 도형은 닫혀 있어야 해서 첫 점과 마지막 점이 같아요.
	 * 땅이 둘로 나뉘면 폴리곤을 여러 개 넣어요(MULTIPOLYGON).
	 *
	 * <p>예시 (WKT, 서울 시청 근처 사각형 하나)
	 * <pre>
	 * SRID=4326;MULTIPOLYGON(((126.9780 37.5660, 126.9800 37.5660, 126.9800 37.5675, 126.9780 37.5675, 126.9780 37.5660)))
	 * </pre>
	 *
	 * <p>예시 (WKT, 떨어진 두 구역)
	 * <pre>
	 * SRID=4326;MULTIPOLYGON(
	 *   ((126.9780 37.5660, 126.9800 37.5660, 126.9800 37.5675, 126.9780 37.5675, 126.9780 37.5660)),
	 *   ((126.9850 37.5700, 126.9870 37.5700, 126.9870 37.5715, 126.9850 37.5715, 126.9850 37.5700)))
	 * </pre>
	 *
	 * <p>자바에서는 JTS 로 이렇게 만들어요.
	 * <pre>
	 * MultiPolygon boundary = (MultiPolygon) new WKTReader(new GeometryFactory(new PrecisionModel(), 4326))
	 *         .read("MULTIPOLYGON(((126.9780 37.5660, 126.9800 37.5660, 126.9800 37.5675, 126.9780 37.5675, 126.9780 37.5660)))");
	 * </pre>
	 */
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

	/**
	 * 수정할 때 바뀌는 칸과 대표 위치로 확인한 읍면동 코드를 덮어쓴다. 위치 민감도·이슈 수는 DB 트리거가 관리한다.
	 * (필드 대입만 하는 단순 메서드이고, 번호 · 기업 · 만든 시각은 바꾸지 않는다)
	 */
	public void apply(String name, Point geom, String industryCode, BigDecimal areaHa, MultiPolygon boundary,
			String energySource, String activityNote, String processText, String scaleText, String materialText,
			String regionCode) {
		this.name = name;
		this.geom = geom;
		this.industryCode = industryCode;
		this.areaHa = areaHa;
		this.boundary = boundary;
		this.energySource = energySource;
		this.activityNote = activityNote;
		this.processText = processText;
		this.scaleText = scaleText;
		this.materialText = materialText;
		this.regionCode = regionCode;
	}
}
