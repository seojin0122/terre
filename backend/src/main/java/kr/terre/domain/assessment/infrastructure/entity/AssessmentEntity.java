package kr.terre.domain.assessment.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.HashMap;
import java.util.Map;
import kr.terre.global.entity.BaseTimeEntity;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 진단 표(assessment)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "assessment")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AssessmentEntity extends BaseTimeEntity {

	/** 번호 */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "id")
	private Long id;

	/** 사업장 번호 — → 사업장(site) */
	@Column(name = "site_id", nullable = false)
	private long siteId;

	/** 만든 사람 — → 회원(member) */
	@Column(name = "created_by")
	private Long createdBy;

	/** 쓴 대조표 버전 */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "table_versions", columnDefinition = "jsonb", nullable = false)
	@Builder.Default
	private Map<String, Object> tableVersions = new HashMap<>();

	/** 분석 반경들(m) */
	@JdbcTypeCode(SqlTypes.ARRAY)
	@Column(name = "radius_m", columnDefinition = "integer[]", nullable = false)
	private Integer[] radiusM;

	/** 요약 */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "summary", columnDefinition = "jsonb", nullable = false)
	@Builder.Default
	private Map<String, Object> summary = new HashMap<>();

	/** 진단 입력 — 업종 · 활동 등 그때 입력 전체 */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "input", columnDefinition = "jsonb", nullable = false)
	@Builder.Default
	private Map<String, Object> input = new HashMap<>();

	/** 공간 분석 값 */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "spatial", columnDefinition = "jsonb", nullable = false)
	@Builder.Default
	private Map<String, Object> spatial = new HashMap<>();

	/** 그때 기준 숫자 */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "settings", columnDefinition = "jsonb")
	private Map<String, Object> settings;

	/** 진단 때 사업장 입력 번호 — 지금 사업장 정보로 한 진단인지 비교 */
	@Column(name = "site_input_revision")
	private Long siteInputRevision;

	/** 고정한 결과 — 나중에 기준이 바뀌어도 그때 결과를 보여 줘요 */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "result_snapshot", columnDefinition = "jsonb")
	private Map<String, Object> resultSnapshot;

	/**
	 * 결과 스냅샷을 나중에 붙인다.
	 *
	 * <p>진단 저장은 두 걸음으로 나뉜다. 종 근거를 저장하는 쪽이 "아직 스냅샷이 붙지 않은 행"만
	 * 건드리도록 막아 놔서(과거 진단 소급 적용 차단), 종 근거를 먼저 쓰고 스냅샷을 그다음에 붙인다.
	 */
	public void attachResultSnapshot(Map<String, Object> value) {
		this.resultSnapshot = value;
	}
}
