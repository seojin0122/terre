package kr.terre.domain.protectedarea.infrastructure.repository;

import kr.terre.domain.protectedarea.infrastructure.entity.ProtectedKindEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** 보호지역 종류 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface ProtectedKindJpaRepository extends JpaRepository<ProtectedKindEntity, String> {
}
