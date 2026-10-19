package kr.terre.domain.assessment.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 진단 이슈 결과 표(issue_result)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "issue_result")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class IssueResultEntity {

	/** 복합 기본키 (assessment_id, issue_code) */
	@EmbeddedId
	private IssueResultId id;

	/** 순위 */
	@Column(name = "rank", nullable = false)
	private int rank;

	/** 점수 */
	@Column(name = "score", precision = 6, scale = 4)
	private BigDecimal score;

	/** 판정 근거 */
	@JdbcTypeCode(SqlTypes.JSON)
	@Column(name = "evidence", columnDefinition = "jsonb", nullable = false)
	@Builder.Default
	private List<Object> evidence = new ArrayList<>();

	/** 잠금(안 씀) — 초기 설계에서 남은 열. 무료 잠금은 볼 때 정해요 */
	@Column(name = "locked", nullable = false)
	private boolean locked;

	/** 압력 수준 */
	@Column(name = "pressure_level", length = 4)
	private String pressureLevel;

	/** 위치 민감도 */
	@Column(name = "location_level", length = 4)
	private String locationLevel;

	/** 확인 우선 그룹 */
	@Column(name = "priority_group", length = 20)
	private String priorityGroup;

	/** 위치 정보 없음 */
	@Column(name = "no_location", nullable = false)
	private boolean noLocation;
}
