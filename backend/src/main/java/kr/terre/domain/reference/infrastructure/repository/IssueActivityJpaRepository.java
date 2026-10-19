package kr.terre.domain.reference.infrastructure.repository;

import kr.terre.domain.reference.infrastructure.entity.IssueActivityEntity;
import kr.terre.domain.reference.infrastructure.entity.IssueActivityId;
import org.springframework.data.jpa.repository.JpaRepository;

/** 이슈별 추천 활동 (대조표 2) 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface IssueActivityJpaRepository extends JpaRepository<IssueActivityEntity, IssueActivityId> {
}
