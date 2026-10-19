package kr.terre.domain.evidence.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SourceType;

/** 근거 첨부 파일 표(upload)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "upload")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class UploadEntity {

	/** 번호 */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "id")
	private Long id;

	/** 기업 번호 — → 기업(organization) */
	@Column(name = "org_id", nullable = false)
	private long orgId;

	/** 파일 이름 */
	@Column(name = "file_name", length = 300, nullable = false)
	private String fileName;

	/** 파일 형식 */
	@Column(name = "mime", length = 100)
	private String mime;

	/** 파일 크기(바이트) */
	@Column(name = "size_bytes")
	private Long sizeBytes;

	/** 저장 위치 */
	@Column(name = "storage_path", length = 500, nullable = false)
	private String storagePath;

	/** 올린 사람 — → 회원(member) */
	@Column(name = "uploaded_by")
	private Long uploadedBy;

	/** 올린 시각 */
	@CreationTimestamp(source = SourceType.DB)
	@Column(name = "uploaded_at", nullable = false, updatable = false)
	private OffsetDateTime uploadedAt;

	/** 파일 지문 */
	@Column(name = "sha256", length = 64)
	private String sha256;
}
