package kr.terre.domain.report.application;

import java.util.List;
import kr.terre.domain.report.model.ReportExporter;
import kr.terre.domain.report.model.ReportExportStore;
import kr.terre.domain.report.model.ReportFileStorage;
import org.springframework.beans.factory.annotation.Qualifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 커밋된 스냅샷으로만 파일을 만들고, 파일이 완성된 뒤에만 DONE으로 바꾼다. */
@Service
public class ReportExportWorker {
    private static final Logger log = LoggerFactory.getLogger(ReportExportWorker.class);
    private final ReportExportStore store;
    private final ReportFileStorage files;
    private final List<ReportExporter> exporters;
    private final TransactionTemplate transactions;

    public ReportExportWorker(ReportExportStore store, ReportFileStorage files, List<ReportExporter> exporters,
            @Qualifier("reportExportTransactions") TransactionTemplate transactions) {
        this.store = store;
        this.files = files;
        this.exporters = exporters;
        this.transactions = transactions;
    }

    public void build(long id) {
        var job = transactions.execute(tx -> {
            if (!store.start(id)) return null;
            return store.find(id).orElseThrow();
        });
        if (job == null) return;
        boolean saved = false;
        try {
            var snapshot = transactions.execute(tx -> store.snapshot(id));
            var exporter = exporters.stream().filter(e -> e.supports(job.format())).findFirst().orElseThrow();
            var content = exporter.export(snapshot);
            if (content == null || content.length == 0) throw new IllegalStateException("빈 보고서 파일");
            var path = files.save(job.orgId(), id, job.format(), content);
            saved = true;
            transactions.executeWithoutResult(tx -> store.complete(id, path));
        } catch (Exception ex) {
            // 저장소 경로나 입력 원문을 사용자용 실패 메시지에 노출하지 않는다.
            log.error("보고서 파일 생성 실패 id={}", id, ex);
            // 커밋은 됐지만 완료 응답이 유실됐을 수 있다. 완료된 파일은 실패 정리로 지우지 않는다.
            try {
                var current = transactions.execute(tx -> store.find(id));
                if (current != null && current.isPresent()
                        && current.get().status() == kr.terre.domain.report.model.ReportStatus.DONE) return;
            } catch (Exception unavailable) {
                log.error("보고서 완료 상태 확인 실패, 파일 보존 id={}", id, unavailable);
                return;
            }
            if (saved) {
                try {
                    files.delete(job.orgId(), id, job.format());
                } catch (Exception cleanup) {
                    log.error("보고서 미완성 파일 정리 실패 id={}", id, cleanup);
                }
            }
            transactions.executeWithoutResult(tx -> store.fail(id, "보고서를 만들지 못했습니다. 다시 요청해 주세요."));
        }
    }
}
