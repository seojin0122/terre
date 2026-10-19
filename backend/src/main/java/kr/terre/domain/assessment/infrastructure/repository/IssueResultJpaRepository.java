package kr.terre.domain.assessment.infrastructure.repository;

import kr.terre.domain.assessment.infrastructure.entity.IssueResultEntity;
import kr.terre.domain.assessment.infrastructure.entity.IssueResultId;
import org.springframework.data.jpa.repository.JpaRepository;

/** 진단 이슈 결과 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface IssueResultJpaRepository extends JpaRepository<IssueResultEntity, IssueResultId> {
}
