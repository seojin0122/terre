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

/** 압력 수준 표(pressure_level)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "pressure_level")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class PressureLevelEntity {

	/** 코드 */
	@Id
	@Column(name = "code", length = 4)
	private String code;

	/** 이름 */
	@Column(name = "name", length = 20, nullable = false)
	private String name;

	/** 짧은 표시 */
	@Column(name = "label", length = 20, nullable = false)
	private String label;

	/** 점수 */
	@Column(name = "score", nullable = false)
	private int score;

	/** 정렬 순서 */
	@Column(name = "sort", nullable = false)
	private int sort;
}
