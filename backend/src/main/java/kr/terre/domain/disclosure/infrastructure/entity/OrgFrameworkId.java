package kr.terre.domain.disclosure.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 기업별 공시 기준 표(org_framework)의 복합 기본키. */
@Embeddable
@Getter
@EqualsAndHashCode
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class OrgFrameworkId implements Serializable {

	/** 기업 번호 — → 기업(organization) */
	@Column(name = "org_id")
	private Long orgId;

	/** 공시 기준 코드 — → 공시 기준(framework) */
	@Column(name = "framework_code", length = 20)
	private String frameworkCode;
}
