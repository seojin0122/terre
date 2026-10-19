package kr.terre.domain.evidence.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import kr.terre.domain.evidence.model.EvidenceSourceKind;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.SourceType;
import org.hibernate.annotations.UpdateTimestamp;

/** 근거 표(evidence)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "evidence")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class EvidenceEntity {

	/** 번호 */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "id")
	private Long id;

	/** 기업 번호 — → 기업(organization) */
	@Column(name = "org_id", nullable = false)
	private long orgId;

	/** 사업장 번호 — → 사업장(site) */
	@Column(name = "site_id")
	private Long siteId;

	/** 공시 지표 번호 — → 공시 지표 (대조표 07)(indicator) */
	@Column(name = "indicator_id", nullable = false)
	private long indicatorId;

	/** 값(글) */
	@Column(name = "value_text")
	private String valueText;

	/** 값(숫자) */
	@Column(name = "value_num", precision = 18, scale = 4)
	private BigDecimal valueNum;

	/** 단위 */
	@Column(name = "unit", length = 30)
	private String unit;

	/** 출처 종류 — MAP 지도 · DIAG 진단 · MANUAL 직접 입력 */
	@Enumerated(EnumType.STRING)
	@Column(name = "source_kind", length = 20, nullable = false)
	private EvidenceSourceKind sourceKind;

	/** 출처 표시 */
	@Column(name = "source_label", length = 300)
	private String sourceLabel;

	/** 첨부 파일 번호 — → 근거 첨부 파일(upload) */
	@Column(name = "upload_id")
	private Long uploadId;

	/** 신뢰도 */
	@Column(name = "confidence", length = 10, nullable = false)
	@Builder.Default
	private String confidence = "MEDIUM";

	/** 예측 · 확인 */
	@Column(name = "verification", length = 10, nullable = false)
	@Builder.Default
	private String verification = "PREDICTED";

	/** 근거 분류 — 확보 완료 · 확보 가능 · 기업 입력 */
	@Column(name = "class", length = 20, nullable = false)
	@Builder.Default
	private String evidenceClass = "OBTAINABLE";

	/** 고친 시각 */
	@UpdateTimestamp(source = SourceType.DB)
	@Column(name = "updated_at", nullable = false)
	private OffsetDateTime updatedAt;

	/** 진단 번호 — → 진단(assessment) */
	@Column(name = "assessment_id")
	private Long assessmentId;

	/** 만든 곳 — assessment 진단 · manual 직접 입력 */
	@Column(name = "origin_key", length = 80, nullable = false)
	@Builder.Default
	private String originKey = "";
}
