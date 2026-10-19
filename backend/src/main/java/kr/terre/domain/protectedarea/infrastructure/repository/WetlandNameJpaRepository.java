package kr.terre.domain.protectedarea.infrastructure.repository;

import kr.terre.domain.protectedarea.infrastructure.entity.WetlandNameEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** 습지 이름 대조 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface WetlandNameJpaRepository extends JpaRepository<WetlandNameEntity, String> {
}
