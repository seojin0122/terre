package kr.terre.domain.reference.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 업종별 압력 (대조표 1) 표(industry_pressure)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요.
 *
 * <p>업종 코드(industry_code)는 ISIC4 가 아니라 KSIC(업종 표 industry.code 참조)예요. 기본키가
 * (version_id, industry_code, pressure_code) 라서, 같은 대조표 버전·같은 업종의 같은 압력은 행이 딱 하나만
 * 있을 수 있어요. 한 업종에 국제 업종(ISIC4)이나 ENCORE 기준 활동이 여러 개 걸려도, "복수 활동 중 최댓값"
 * 합치기는 이 표에 적재되기 전(대조표 적용 로직, S15P31C107-80)에 이미 끝나 있어요. 그래서 이 표를 읽는 쪽은
 * 업종 코드 하나로 바로 조회하면 되고, 같은 압력에 대해 여러 행을 받아서 다시 합칠 필요가 없어요.
 */
@Entity
@Table(name = "industry_pressure")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class IndustryPressureEntity {

	/** 복합 기본키 (version_id, industry_code, pressure_code) */
	@EmbeddedId
	private IndustryPressureId id;

	/** 압력 수준 — → 압력 수준(pressure_level) */
	@Column(name = "level", length = 5)
	private String level;

	/** 압력 점수 */
	@Column(name = "score", precision = 4, scale = 3)
	private BigDecimal score;

	/** 출처 */
	@Column(name = "source", length = 200)
	private String source;
}
