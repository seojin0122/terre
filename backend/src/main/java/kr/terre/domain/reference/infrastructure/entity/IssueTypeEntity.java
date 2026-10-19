package kr.terre.domain.reference.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 이슈 종류 표(issue_type)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "issue_type")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class IssueTypeEntity {

	/** 코드 */
	@Id
	@Column(name = "code", length = 40)
	private String code;

	/** 이름 */
	@Column(name = "name", length = 200, nullable = false)
	private String name;

	/** 이어진 압력들 */
	@JdbcTypeCode(SqlTypes.ARRAY)
	@Column(name = "pressure_codes", columnDefinition = "varchar(40)[]", nullable = false)
	private String[] pressureCodes;

	/** 공간 조건 — 예: 바닷가 근처, 보호지역 근처 */
	@Column(name = "spatial_trigger", length = 60)
	private String spatialTrigger;

	/** 필요한 입력 */
	@JdbcTypeCode(SqlTypes.ARRAY)
	@Column(name = "input_codes", columnDefinition = "varchar(40)[]", nullable = false)
	@Builder.Default
	private String[] inputCodes = new String[0];

	/** 짧은 이름 */
	@Column(name = "short_name", length = 60)
	private String shortName;

	/** 분류 체계 */
	@Column(name = "scheme", length = 20, nullable = false)
	@Builder.Default
	private String scheme = "BASIC";

	/** 위치 설명 */
	@Column(name = "location_note", length = 200)
	private String locationNote;

	/** 정렬 순서 */
	@Column(name = "sort", nullable = false)
	private int sort;
}
