package kr.terre.domain.disclosure.infrastructure.repository;

import kr.terre.domain.disclosure.infrastructure.entity.FrameworkEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** 공시 기준 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface FrameworkJpaRepository extends JpaRepository<FrameworkEntity, String> {
}
