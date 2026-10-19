package kr.terre.domain.setting.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 기준 숫자 설정 표(app_setting)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "app_setting")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AppSettingEntity {

	/** 설정 이름 — 예: analysis.radii_km */
	@Id
	@Column(name = "key", length = 80)
	private String key;

	/** 설정 값 */
	@Column(name = "value", length = 200, nullable = false)
	private String value;

	/** 메모 */
	@Column(name = "note", length = 300)
	private String note;
}
