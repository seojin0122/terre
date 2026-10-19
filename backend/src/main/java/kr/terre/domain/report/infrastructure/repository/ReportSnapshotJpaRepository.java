package kr.terre.domain.report.infrastructure.repository;

import kr.terre.domain.report.infrastructure.entity.ReportSnapshotEntity;
import org.springframework.data.jpa.repository.JpaRepository;

/** 보고서 내보내기 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
interface ReportSnapshotJpaRepository extends JpaRepository<ReportSnapshotEntity, Long> {
}
