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

/** 데이터 출처 표(data_source)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "data_source")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class DataSourceEntity {

	/** 코드 */
	@Id
	@Column(name = "code")
	private String code;

	/** 이름 */
	@Column(name = "name", nullable = false)
	private String name;

	/** 제공 기관 */
	@Column(name = "provider", nullable = false)
	private String provider;

	/** 라이선스 */
	@Column(name = "license", nullable = false)
	private String license;

	/** 기준일 */
	@Column(name = "as_of")
	private String asOf;

	/** 쓰는 곳 */
	@Column(name = "used_for", nullable = false)
	private String usedFor;

	/** 주소 */
	@Column(name = "url")
	private String url;

	/** 정렬 순서 */
	@Column(name = "sort", nullable = false)
	private int sort;
}
