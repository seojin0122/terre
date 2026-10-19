package kr.terre.domain.reference.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SourceType;

/** 대조표 버전 표(table_version)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "table_version")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class TableVersionEntity {

	/** 번호 */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "id")
	private Long id;

	/** 대조표 종류 — 업종-압력 · 이슈-활동 · 공시 지표 */
	@Column(name = "kind", length = 40, nullable = false)
	private String kind;

	/** 버전 이름 */
	@Column(name = "label", length = 200, nullable = false)
	private String label;

	/** 파일 이름 */
	@Column(name = "file_name", length = 300)
	private String fileName;

	/** 올린 사람 — → 회원(member) */
	@Column(name = "uploaded_by")
	private Long uploadedBy;

	/** 올린 시각 */
	@CreationTimestamp(source = SourceType.DB)
	@Column(name = "uploaded_at", nullable = false, updatable = false)
	private OffsetDateTime uploadedAt;

	/** 지금 쓰는 버전 */
	@Column(name = "active", nullable = false)
	@Builder.Default
	private boolean active = true;

	/** 데이터 버전 */
	@Column(name = "data_version", length = 40)
	private String dataVersion;

	/** 기준일 */
	@Column(name = "ref_date")
	private LocalDate refDate;

	/** 파일 지문 — 같은 파일인지 확인 */
	@Column(name = "file_sha256", length = 64)
	private String fileSha256;
}
