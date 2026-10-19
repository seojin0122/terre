package kr.terre.global.entity;

import jakarta.persistence.Column;
import jakarta.persistence.MappedSuperclass;
import java.time.OffsetDateTime;
import lombok.Getter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SourceType;

/**
 * 만든 시각(created_at)을 가진 엔티티의 부모 클래스.
 * 저장할 때 DB 시계로 자동으로 채우고, 한 번 정해지면 바꾸지 않는다(DB 기본값 now() 와 같은 시계).
 */
@Getter
@MappedSuperclass
public abstract class BaseTimeEntity {

	/** 만든 시각 */
	@CreationTimestamp(source = SourceType.DB)
	@Column(name = "created_at", nullable = false, updatable = false)
	private OffsetDateTime createdAt;
}
