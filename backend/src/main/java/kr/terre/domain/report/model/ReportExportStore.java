package kr.terre.domain.report.model;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 요청 시 고정한 본문과 파일 생성 상태를 보관한다. 저장된 본문은 나중에 고치지 않는다. */
public interface ReportExportStore {

    ExportJob create(long orgId, long createdBy, ReportFormat format, String framework, Long siteId,
            Map<String, Object> snapshot);

    Optional<ExportJob> find(long id);

    /** 해당 기업의 최근 내보내기 20건, 새 작업부터. */
    List<ExportJob> list(long orgId);

    /** 고정한 본문의 독립된 읽기 전용 사본. */
    Map<String, Object> snapshot(long id);

    /** 한 작업을 한 실행자만 가져가도록 QUEUED에서 RUNNING으로 원자적으로 바꾼다. */
    boolean start(long id);

    /** RUNNING인 작업만 완료한다. 이미 끝난 작업의 상태·파일은 덮어쓰지 않는다. */
    void complete(long id, String filePath);

    /** 대기·실행 중인 작업만 실패로 끝낸다. 이미 끝난 작업은 그대로 둔다. */
    void fail(long id, String message);
}
