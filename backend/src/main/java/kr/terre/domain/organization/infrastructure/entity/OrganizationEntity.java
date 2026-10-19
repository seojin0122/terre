package kr.terre.domain.organization.infrastructure.entity;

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

/** 기업 표(organization)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "organization")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class OrganizationEntity extends BaseTimeEntity {

	/** 번호 */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "id")
	private Long id;

	/** 이름 */
	@Column(name = "name", length = 200, nullable = false)
	private String name;

	/** 플랜 — 무료(FREE) · 유료(PRO) */
	@Column(name = "plan", length = 20, nullable = false)
	private String plan;

	/** 실행 계약 상태 — 계약 중(ACTIVE)인 기업만 고객 프로젝트를 만들 수 있어요 */
	@Column(name = "contract_status", length = 10, nullable = false)
	private String contractStatus;
}
