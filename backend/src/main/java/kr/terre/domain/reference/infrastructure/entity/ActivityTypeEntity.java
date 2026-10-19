package kr.terre.domain.reference.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 보전 · 복원 활동 표(activity_type)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "activity_type")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ActivityTypeEntity {

	/** 코드 */
	@Id
	@Column(name = "code", length = 40)
	private String code;

	/** 이름 */
	@Column(name = "name", length = 200, nullable = false)
	private String name;

	/** 그룹 코드 */
	@Column(name = "group_code", length = 60, nullable = false)
	private String groupCode;

	/** 활동 그룹 이름 */
	@Column(name = "group_name", length = 200, nullable = false)
	private String groupName;

	/** 규모 */
	@Column(name = "scale", length = 100)
	private String scale;

	/** 면적(ha) */
	@Column(name = "size_ha", precision = 8, scale = 2)
	private BigDecimal sizeHa;

	/** 기간(개월) */
	@Column(name = "duration_months")
	private Integer durationMonths;

	/** 관련 기준 */
	@JdbcTypeCode(SqlTypes.ARRAY)
	@Column(name = "standards", columnDefinition = "varchar(60)[]")
	private String[] standards;

	/** 분류 체계 */
	@Column(name = "scheme", length = 20, nullable = false)
	@Builder.Default
	private String scheme = "BASIC";

	/** 완화 위계 — 회피 · 저감 · 복원 · 재생 · 전환 · 기반 */
	@Column(name = "mitigation_step", length = 20)
	private String mitigationStep;

	/** 생태계 유형 */
	@Column(name = "ecosystem", length = 60)
	private String ecosystem;

	/** 설명 */
	@Column(name = "description")
	private String description;

	/** 난이도 */
	@Column(name = "difficulty", length = 10)
	private String difficulty;

	/** 기대 효과 */
	@Column(name = "expected_effect", length = 10)
	private String expectedEffect;

	/** 실행 가능 여부 */
	@Column(name = "exec_available", length = 20)
	private String execAvailable;

	/** 추천 근거 */
	@Column(name = "basis", length = 300)
	private String basis;
}
