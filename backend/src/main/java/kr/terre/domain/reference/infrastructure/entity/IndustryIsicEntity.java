package kr.terre.domain.reference.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 업종-국제 업종 연결 표(industry_isic)와 짝인 JPA 엔티티. KSIC 하나와 ISIC 하나의 짝이에요. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "industry_isic")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class IndustryIsicEntity {

	/** 복합 기본키 (industry_code, isic_code) */
	@EmbeddedId
	private IndustryIsicId id;

	/** 관계 종류(KSIC→ISIC 대응 방향, 예: N:N) */
	@Column(name = "relation", length = 10)
	private String relation;

	/** 이 업종이 국제 업종 여러 개에 대응하는지(검토 필요 표시) */
	@Column(name = "multi_isic", nullable = false)
	private boolean multiIsic;

	/** 기준 활동 대응 단위(예: class) */
	@Column(name = "encore_match", length = 20)
	private String encoreMatch;

	/** 기준 활동 행 번호 */
	@Column(name = "encore_row_id", length = 40)
	private String encoreRowId;

	/** 대응표 버전 */
	@Column(name = "version", length = 40)
	private String version;

	/** 대응표 기준일 */
	@Column(name = "ref_date")
	private LocalDate refDate;
}
