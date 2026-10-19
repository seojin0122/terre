package kr.terre.domain.disclosure.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 공시 기준 표(framework)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "framework")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class FrameworkEntity {

	/** 코드 */
	@Id
	@Column(name = "code", length = 20)
	private String code;

	/** 이름 */
	@Column(name = "name", length = 100, nullable = false)
	private String name;

	/** 버전 */
	@Column(name = "version", length = 40)
	private String version;

	/** 정렬 순서 */
	@Column(name = "sort", nullable = false)
	private int sort;
}
