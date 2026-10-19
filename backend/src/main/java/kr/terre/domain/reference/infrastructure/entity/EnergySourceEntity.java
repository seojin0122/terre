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

/** 발전원 표(energy_source)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "energy_source")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class EnergySourceEntity {

	/** 코드 */
	@Id
	@Column(name = "code", length = 10)
	private String code;

	/** 이름 */
	@Column(name = "name", length = 100, nullable = false)
	private String name;

	/** ENCORE 활동 이름 */
	@Column(name = "encore_activity", length = 200)
	private String encoreActivity;

	/** 정렬 순서 */
	@Column(name = "sort", nullable = false)
	private int sort;
}
