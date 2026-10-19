package kr.terre.domain.site.infrastructure.repository;

import kr.terre.domain.site.infrastructure.entity.SiteEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** 사업장 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface SiteJpaRepository extends JpaRepository<SiteEntity, Long> {
}
