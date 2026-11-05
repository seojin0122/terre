package kr.terre.domain.member.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.member.model.MemberStatus;
import kr.terre.domain.member.model.UserType;
import kr.terre.global.entity.BaseTimeEntity;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 회원 표(member)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "member")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
	public class MemberEntity extends BaseTimeEntity {

	/** 번호 */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "id")
	private Long id;

	/** 기업 번호 — → 기업(organization) */
	@Column(name = "org_id")
	private Long orgId;

	/** 이메일 */
	@Column(name = "email", length = 320, nullable = false)
	private String email;

	/** 비밀번호(암호화) — 원래 비밀번호는 저장하지 않아요 */
	@Column(name = "password_hash", length = 200, nullable = false)
	private String passwordHash;

	/** 이름 */
	@Column(name = "name", length = 100, nullable = false)
	private String name;

	/** 부서 */
	@Column(name = "department", length = 100)
	private String department;

	/** 역할 — CORP 기업 담당자 · CONSULTANT 컨설턴트 · ADMIN 관리자 */
	@Enumerated(EnumType.STRING)
	@Column(name = "role", length = 20, nullable = false)
	@Builder.Default
	private MemberRole role = MemberRole.CORP;

	/** 계정 상태 — ACTIVE 사용 중 · DISABLED 정지 */
	@Enumerated(EnumType.STRING)
	@Column(name = "status", length = 20, nullable = false)
	@Builder.Default
	private MemberStatus status = MemberStatus.ACTIVE;

	/** 사용자 유형 — 첫 설정에서 고른 직무 */
	@Enumerated(EnumType.STRING)
	@Column(name = "user_type", length = 50)
	private UserType userType;

	/** 첫 설정 마친 시각 */
	@Column(name = "onboarded_at")
	private OffsetDateTime onboardedAt;

	/** 도메인 회원의 값으로 이 엔티티의 칸들을 갱신한다(번호·생성 시각은 그대로 둔다). */
	public void updateFrom(Long orgId, String email, String passwordHash, String name, String department,
			MemberRole role, MemberStatus status, UserType userType, OffsetDateTime onboardedAt) {
		// 1) 받은 값을 필드에 그대로 옮긴다(업무 판단은 하지 않는다)
		this.orgId = orgId;
		this.email = email;
		this.passwordHash = passwordHash;
		this.name = name;
		this.department = department;
		this.role = role;
		this.status = status;
		this.userType = userType;
		this.onboardedAt = onboardedAt;
	}
}
