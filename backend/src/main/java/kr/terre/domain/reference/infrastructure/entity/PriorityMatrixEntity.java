package kr.terre.domain.reference.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 그룹 판정표 표(priority_matrix)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "priority_matrix")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class PriorityMatrixEntity {

	/** 복합 기본키 (pressure_level, location_level) */
	@EmbeddedId
	private PriorityMatrixId id;

	/** 확인 우선 그룹 — → 확인 우선 그룹(priority_group) */
	@Column(name = "group_code", length = 20, nullable = false)
	private String groupCode;
}
