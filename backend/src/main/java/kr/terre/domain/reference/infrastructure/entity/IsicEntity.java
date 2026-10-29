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

/** 국제 업종 표(isic)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "isic")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class IsicEntity {

	/** 국제 업종 코드(ISIC 4단계, 4자리) */
	@Id
	@Column(name = "code", length = 10)
	private String code;

	/** 국제 업종 한글 이름 */
	@Column(name = "name_ko", length = 300)
	private String nameKo;

	/** 국제 업종 영문 이름 — 영문 검색용 */
	@Column(name = "name_en", length = 500)
	private String nameEn;

	/** 국제 산업분류 개정 차수. 기존 대조표는 Rev.4다. */
	@Column(name = "revision", nullable = false)
	@Builder.Default
	private Integer revision = 4;
}
