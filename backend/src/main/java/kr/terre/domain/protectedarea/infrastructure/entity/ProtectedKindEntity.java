package kr.terre.domain.protectedarea.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 보호지역 종류 표(protected_kind)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "protected_kind")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ProtectedKindEntity {

	/** 코드 */
	@Id
	@Column(name = "code", length = 40)
	private String code;

	/** 이름 */
	@Column(name = "name", length = 100, nullable = false)
	private String name;

	/** 정렬 순서 */
	@Column(name = "sort", nullable = false)
	private int sort;

	/** 메모 */
	@Column(name = "note", length = 300)
	private String note;

	/** 민감지역 여부 — 참이면 위치 민감도 계산에 넣어요 */
	@Column(name = "sensitive_area", nullable = false)
	@Builder.Default
	private boolean sensitiveArea = true;

	/** 지도 색 */
	@Column(name = "color", length = 7, nullable = false)
	@Builder.Default
	private String color = "#1f9d61";

	/** 처음부터 켜기 */
	@Column(name = "default_on", nullable = false)
	@Builder.Default
	private boolean defaultOn = true;

	/** 공개 여부 — 공개한 레이어만 지도 · 진단에 써요 */
	@Column(name = "is_public", nullable = false)
	@Builder.Default
	private boolean isPublic = true;

	/** 민감지역 유형 — GRI 101 분류 */
	@Column(name = "sensitive_type", length = 100)
	private String sensitiveType;

	/** 출처 */
	@Column(name = "source", length = 200)
	private String source;

	/** 기준일 */
	@Column(name = "ref_date")
	private LocalDate refDate;

	/** 파일 이름 */
	@Column(name = "file_name", length = 300)
	private String fileName;

	/** 등록한 관리자 — → 회원(member) */
	@Column(name = "registered_by")
	private Long registeredBy;

	/** 등록한 시각 */
	@Column(name = "registered_at")
	private OffsetDateTime registeredAt;
}
