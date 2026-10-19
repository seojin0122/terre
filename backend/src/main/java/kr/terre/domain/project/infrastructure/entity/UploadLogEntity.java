package kr.terre.domain.project.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import kr.terre.domain.project.model.UploadKind;
import kr.terre.global.entity.BaseTimeEntity;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 업로드 기록 표(upload_log)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "upload_log")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class UploadLogEntity extends BaseTimeEntity {

	/** 번호 */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "id")
	private Long id;

	/** 파일 종류 — 관측 CSV · 대조표 · 레이어 · 모니터링 CSV · 근거 문서 */
	@Enumerated(EnumType.STRING)
	@Column(name = "kind", length = 30, nullable = false)
	private UploadKind kind;

	/** 파일 이름 */
	@Column(name = "file_name", length = 300, nullable = false)
	private String fileName;

	/** 파일 크기(바이트) */
	@Column(name = "size_bytes", nullable = false)
	private long sizeBytes;

	/** 올린 사람 — → 회원(member) */
	@Column(name = "uploaded_by")
	private Long uploadedBy;

	/** 고객 프로젝트 번호 — → 고객 프로젝트(customer_project) */
	@Column(name = "project_id")
	private Long projectId;

	/** 저장했는지 */
	@Column(name = "saved", nullable = false)
	private boolean saved;

	/** 저장한 행 수 */
	@Column(name = "rows_saved")
	private Integer rowsSaved;

	/** 메시지 */
	@Column(name = "message", length = 500)
	private String message;
}
