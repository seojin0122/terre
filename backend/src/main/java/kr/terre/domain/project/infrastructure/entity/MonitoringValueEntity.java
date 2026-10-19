package kr.terre.domain.project.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import kr.terre.domain.project.model.MonitoringValueSource;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.SourceType;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

/** 모니터링 측정값 표(monitoring_value)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "monitoring_value")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class MonitoringValueEntity {

	/** 번호 */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "id")
	private Long id;

	/** KPI 번호 — → 모니터링 지표 (KPI)(monitoring_kpi) */
	@Column(name = "kpi_id", nullable = false)
	private long kpiId;

	/** 연월 */
	@JdbcTypeCode(SqlTypes.CHAR)
	@Column(name = "month", length = 7, nullable = false)
	private String month;

	/** 측정값 */
	@Column(name = "value", precision = 18, scale = 4, nullable = false)
	private BigDecimal value;

	/** 넣은 방법 — DIRECT 직접 · CSV */
	@Enumerated(EnumType.STRING)
	@Column(name = "source", length = 10, nullable = false)
	private MonitoringValueSource source;

	/** 메모 */
	@Column(name = "note", length = 300)
	private String note;

	/** 만든 사람 — → 회원(member) */
	@Column(name = "created_by")
	private Long createdBy;

	/** 고친 시각 */
	@UpdateTimestamp(source = SourceType.DB)
	@Column(name = "updated_at", nullable = false)
	private OffsetDateTime updatedAt;
}
