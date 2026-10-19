package kr.terre.domain.species.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 생물종 표(species)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "species")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class SpeciesEntity {

	/** 종 번호 */
	@Id
	@Column(name = "ktsn", length = 20)
	private String ktsn;

	/** 국명 */
	@Column(name = "korean_name", length = 200, nullable = false)
	private String koreanName;

	/** 학명 */
	@Column(name = "scientific_name", length = 300)
	private String scientificName;

	/** 분류군 — 예: 조류, 포유류 */
	@Column(name = "taxon_group", length = 60)
	private String taxonGroup;

	/** 멸종위기 등급 — I · II, 아니면 비어 있음 */
	@Column(name = "endangered_grade", length = 5)
	private String endangeredGrade;

	/** 국가 적색목록 */
	@Column(name = "red_list", length = 10)
	private String redList;

	/** IUCN 등급 */
	@Column(name = "iucn", length = 10)
	private String iucn;

	/** 고유종 여부 */
	@Column(name = "endemic")
	private Boolean endemic;

	/** 사진 주소 */
	@Column(name = "photo_url")
	private String photoUrl;

	/** 사진 저작자 */
	@Column(name = "photo_credit")
	private String photoCredit;

	/** 출처 */
	@Column(name = "source", length = 300, nullable = false)
	private String source;

	/** 사진 원본 페이지 */
	@Column(name = "photo_page")
	private String photoPage;
}
