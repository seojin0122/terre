package kr.terre.domain.reference.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 확인 우선 그룹 표(priority_group)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "priority_group")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class PriorityGroupEntity {

	/** 코드 */
	@Id
	@Column(name = "code", length = 20)
	private String code;

	/** 이름 */
	@Column(name = "name", length = 20, nullable = false)
	private String name;

	/** 정렬 순서 */
	@Column(name = "sort", nullable = false)
	private int sort;

	/** 화면에 보이기 — 해당 없음 그룹은 숨겨요 */
	@Column(name = "shown", nullable = false)
	private boolean shown;
}
