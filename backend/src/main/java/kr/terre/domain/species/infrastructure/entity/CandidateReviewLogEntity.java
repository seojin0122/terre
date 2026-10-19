package kr.terre.domain.species.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import kr.terre.domain.species.model.CandidateStatus;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SourceType;

/** 후보 검토 이력 표(candidate_review_log)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "candidate_review_log")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class CandidateReviewLogEntity {

	/** 번호 */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "id")
	private Long id;

	/** 종 후보 번호 — → 종 후보(species_candidate) */
	@Column(name = "candidate_id", nullable = false)
	private long candidateId;

	/** 바꾸기 전 상태 */
	@Enumerated(EnumType.STRING)
	@Column(name = "from_status", length = 20, nullable = false)
	private CandidateStatus fromStatus;

	/** 바꾼 뒤 상태 */
	@Enumerated(EnumType.STRING)
	@Column(name = "to_status", length = 20, nullable = false)
	private CandidateStatus toStatus;

	/** 의견 */
	@Column(name = "comment", length = 500)
	private String comment;

	/** 검토한 사람 — → 회원(member) */
	@Column(name = "reviewed_by")
	private Long reviewedBy;

	/** 검토한 시각 */
	@CreationTimestamp(source = SourceType.DB)
	@Column(name = "reviewed_at", nullable = false, updatable = false)
	private OffsetDateTime reviewedAt;
}
