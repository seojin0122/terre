package kr.terre.domain.report.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.Map;
import kr.terre.domain.report.model.ReportFormat;
import kr.terre.domain.report.model.ReportStatus;
import kr.terre.global.entity.BaseTimeEntity;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 보고서 내보내기 표(report_snapshot)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "report_snapshot")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ReportSnapshotEntity extends BaseTimeEntity {

	/** 번호 */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "id")
	private Long id;

	/** 기업 번호 — → 기업(organization) */
	@Column(name = "org_id", nullable = false)
	private long orgId;

	/** 공시 기준 코드 — → 공시 기준(framework) */
	@Column(name = "framework_code", length = 20, nullable = false)
	private String frameworkCode;

	/** 파일 형식 — PDF · XLSX */
	@Enumerated(EnumType.STRING)
	@Column(name = "format", length = 10, nullable = false)
	private ReportFormat format;

	/** 만들기 상태 — QUEUED 대기 · RUNNING 만드는 중 · DONE 완료 · FAILED 실패 */
	@Enumerated(EnumType.STRING)
	@Column(name = "status", length = 20, nullable = false)
	@Builder.Default
	private ReportStatus status = ReportStatus.QUEUED;

	/** 고정한 데이터 */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "data", columnDefinition = "jsonb", nullable = false)
	private Map<String, Object> data;

	/** 파일 저장 위치 */
	@Column(name = "file_path", length = 500)
	private String filePath;

	/** 만든 사람 — → 회원(member) */
	@Column(name = "created_by")
	private Long createdBy;

	/** 메시지 */
	@Column(name = "message")
	private String message;

	/** 사업장 번호 — → 사업장(site) */
	@Column(name = "site_id")
	private Long siteId;

	/** 끝난 시각 */
	@Column(name = "finished_at")
	private OffsetDateTime finishedAt;
}
