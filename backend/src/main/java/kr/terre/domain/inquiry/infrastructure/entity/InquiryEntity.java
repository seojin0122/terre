package kr.terre.domain.inquiry.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import kr.terre.global.entity.BaseTimeEntity;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 프로젝트 문의 표(inquiry)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "inquiry")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class InquiryEntity extends BaseTimeEntity {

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

	/** 문의 종류 */
	@Column(name = "type", length = 40, nullable = false)
	private String type;

	/** 관심 활동 그룹 */
	@Column(name = "activity_group", length = 40)
	private String activityGroup;

	/** 담당자 이름 */
	@Column(name = "contact_name", length = 100)
	private String contactName;

	/** 이메일 */
	@Column(name = "email", length = 320)
	private String email;

	/** 희망 시기 */
	@Column(name = "wish_period", length = 60)
	private String wishPeriod;

	/** 문의 내용 */
	@Column(name = "message")
	private String message;

	/** 상태 */
	@Column(name = "status", length = 20, nullable = false)
	@Builder.Default
	private String status = "NEW";

	/** 접수 번호 */
	@Column(name = "ticket_no", length = 40, nullable = false)
	private String ticketNo;

	/** 만든 사람 — → 회원(member) */
	@Column(name = "created_by")
	private Long createdBy;
}
