package kr.terre.domain.report.model;

import java.time.OffsetDateTime;

/** 내보내기 작업의 상태. 저장한 본문과 실제 파일 경로는 공개 응답에서 별도로 다룬다. */
public record ExportJob(long id, long orgId, ReportFormat format, String framework, Long siteId,
        ReportStatus status, String message, OffsetDateTime createdAt, OffsetDateTime finishedAt,
        String filePath) {
}
