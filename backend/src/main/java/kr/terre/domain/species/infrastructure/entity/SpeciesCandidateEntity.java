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
import kr.terre.domain.species.model.CandidateSourceKind;
import kr.terre.domain.species.model.CandidateStatus;
import kr.terre.global.entity.BaseTimeEntity;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 종 후보 표(species_candidate)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "species_candidate")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class SpeciesCandidateEntity extends BaseTimeEntity {

	/** 번호 */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "id")
	private Long id;

	/** 읍면동 코드 — → 행정구역(admin_region) */
	@Column(name = "region_code", length = 20, nullable = false)
	private String regionCode;

	/** 고객 프로젝트 번호 — → 고객 프로젝트(customer_project) */
	@Column(name = "project_id")
	private Long projectId;

	/** 종 번호 — → 생물종(species) */
	@Column(name = "ktsn", length = 20)
	private String ktsn;

	/** 종 이름 */
	@Column(name = "species_name", length = 200, nullable = false)
	private String speciesName;

	/** 보호 등급 */
	@Column(name = "grade", length = 4)
	private String grade;

	/** 출처 종류 — DOCUMENT 문서 · PUBLIC_RECORD 공공 기록 · MANUAL 직접 입력 */
	@Enumerated(EnumType.STRING)
	@Column(name = "source_kind", length = 20, nullable = false)
	private CandidateSourceKind sourceKind;

	/** 기존 출처 표시 또는 신규 문서 후보의 중복 식별값 */
	@Column(name = "source_label", length = 300, nullable = false)
	private String sourceLabel;

	/** 신규 문서 후보에 표시하는 파일 이름 */
	@Column(name = "document_name", length = 300)
	private String documentName;

	/** 출처 위치 */
	@Column(name = "source_ref", length = 100, nullable = false)
	@Builder.Default
	private String sourceRef = "";

	/** 찾은 문장 */
	@Column(name = "quote", length = 400)
	private String quote;

	/** 나온 횟수 */
	@Column(name = "mention_count")
	private Integer mentionCount;

	/** 관측 연도 */
	@Column(name = "observed_year")
	private Integer observedYear;

	/** 라이선스 */
	@Column(name = "license", length = 60)
	private String license;

	/** 찾은 방법 */
	@Column(name = "extractor", length = 60)
	private String extractor;

	/** 파일 저장 위치 */
	@Column(name = "file_path", length = 500)
	private String filePath;

	/** 검토 상태 — UNREVIEWED 미검토 · KEEP 유지 · NEED_MORE 추가 근거 필요 · EXCLUDED 제외 */
	@Enumerated(EnumType.STRING)
	@Column(name = "status", length = 20, nullable = false)
	@Builder.Default
	private CandidateStatus status = CandidateStatus.UNREVIEWED;

	/** 검토 의견 */
	@Column(name = "status_comment", length = 500)
	private String statusComment;

	/** 검토한 사람 — → 회원(member) */
	@Column(name = "reviewed_by")
	private Long reviewedBy;

	/** 검토한 시각 */
	@Column(name = "reviewed_at")
	private OffsetDateTime reviewedAt;

	/** 만든 사람 — → 회원(member) */
	@Column(name = "created_by")
	private Long createdBy;
}
