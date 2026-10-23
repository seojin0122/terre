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

/** 업종 표(industry)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. 국제 업종(ISIC) 대응은 industry_isic 표가 맡아요(V12). */
@Entity
@Table(name = "industry")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class IndustryEntity {

	/** 업종 코드(KSIC) */
	@Id
	@Column(name = "code", length = 40)
	private String code;

	/** 업종 이름 */
	@Column(name = "name", length = 200, nullable = false)
	private String name;

	/** 상위 코드 */
	@Column(name = "parent_code", length = 40)
	private String parentCode;

	/** 출처 */
	@Column(name = "source", length = 200)
	private String source;

	/** 분류 체계 */
	@Column(name = "scheme", length = 20, nullable = false)
	@Builder.Default
	private String scheme = "BASIC";

	/** 기준 활동 수 — 2개 이상이면 가장 큰 압력을 써요 */
	@Column(name = "encore_rows")
	private Integer encoreRows;

	/** 발전원 고르기 — 발전업일 때 auto · select · none */
	@Column(name = "energy_mode", length = 10)
	private String energyMode;

	/** 기본 발전원 */
	@Column(name = "energy_source", length = 10)
	private String energySource;

	/** 합친 방법 메모 */
	@Column(name = "agg_note", length = 200)
	private String aggNote;
}
