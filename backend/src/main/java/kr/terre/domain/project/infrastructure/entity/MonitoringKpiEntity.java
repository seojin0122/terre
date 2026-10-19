package kr.terre.domain.project.infrastructure.entity;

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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 모니터링 지표 (KPI) 표(monitoring_kpi)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "monitoring_kpi")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class MonitoringKpiEntity extends BaseTimeEntity {

	/** 번호 */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "id")
	private Long id;

	/** 고객 프로젝트 번호 — → 고객 프로젝트(customer_project) */
	@Column(name = "project_id", nullable = false)
	private long projectId;

	/** 활동 코드 */
	@Column(name = "activity_code", length = 40)
	private String activityCode;

	/** 지표 이름 — 같은 프로젝트에서 겹치면 안 돼요 */
	@Column(name = "name", length = 100, nullable = false)
	private String name;

	/** 단위 */
	@Column(name = "unit", length = 30, nullable = false)
	private String unit;

	/** 기준선 값 */
	@Column(name = "baseline", precision = 18, scale = 4, nullable = false)
	private BigDecimal baseline;

	/** 기준선 월 */
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "baseline_month", length = 7, nullable = false)
	private String baselineMonth;

	/** 목표 값 */
	@Column(name = "target", precision = 18, scale = 4, nullable = false)
	private BigDecimal target;

	/** 목표 월 */
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "target_month", length = 7)
	private String targetMonth;

	/** 채우는 공시 지표 */
	@JdbcTypeCode(SqlTypes.ARRAY)
	@Column(name = "indicator_codes", columnDefinition = "varchar(40)[]", nullable = false)
	@Builder.Default
	private String[] indicatorCodes = new String[0];

	/** 메모 */
	@Column(name = "note", length = 500)
	private String note;

	/** 만든 사람 — → 회원(member) */
	@Column(name = "created_by")
	private Long createdBy;
}
