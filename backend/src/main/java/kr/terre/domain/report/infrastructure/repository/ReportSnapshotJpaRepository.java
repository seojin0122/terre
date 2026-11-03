package kr.terre.domain.report.infrastructure.repository;

import kr.terre.domain.report.infrastructure.entity.ReportSnapshotEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/** 보고서 내보내기 표의 Spring Data 저장소. 업무 규칙은 두지 않고, 도메인의 저장소 포트를 구현하는 쪽에서 써요. */
public interface ReportSnapshotJpaRepository extends JpaRepository<ReportSnapshotEntity, Long> {

    List<ReportSnapshotEntity> findTop20ByOrgIdOrderByIdDesc(long orgId);

    /** 상태를 읽은 뒤 따로 쓰지 않고, 조건부 갱신으로 실행권을 한 번만 얻는다. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE report_snapshot SET status = 'RUNNING', message = NULL,
                file_path = NULL, finished_at = NULL
            WHERE id = ?1 AND status = 'QUEUED'
            """, nativeQuery = true)
    int start(long id);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE report_snapshot SET status = 'DONE', file_path = ?2,
                message = NULL, finished_at = clock_timestamp()
            WHERE id = ?1 AND status = 'RUNNING'
            """, nativeQuery = true)
    int complete(long id, String filePath);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(value = """
            UPDATE report_snapshot SET status = 'FAILED', message = ?2,
                file_path = NULL, finished_at = clock_timestamp()
            WHERE id = ?1 AND status IN ('QUEUED', 'RUNNING')
            """, nativeQuery = true)
    int fail(long id, String message);
}
