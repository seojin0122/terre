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

/** 압력 종류 표(pressure_type)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "pressure_type")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class PressureTypeEntity {

	/** 코드 */
	@Id
	@Column(name = "code", length = 40)
	private String code;

	/** 이름 */
	@Column(name = "name", length = 200, nullable = false)
	private String name;

	/** 자연 변화 동인 — IPBES 5대 동인 */
	@Column(name = "driver", length = 60)
	private String driver;

	/** 정렬 순서 */
	@Column(name = "sort", nullable = false)
	private int sort;

	/** 분류 체계 */
	@Column(name = "scheme", length = 20, nullable = false)
	@Builder.Default
	private String scheme = "BASIC";

	/** ENCORE 이름 */
	@Column(name = "encore_name", length = 200)
	private String encoreName;
}
