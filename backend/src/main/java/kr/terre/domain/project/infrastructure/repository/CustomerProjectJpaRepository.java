package kr.terre.domain.project.infrastructure.repository;

import kr.terre.domain.project.infrastructure.entity.CustomerProjectEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** 고객 프로젝트 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface CustomerProjectJpaRepository extends JpaRepository<CustomerProjectEntity, Long> {
}
