package kr.terre.domain.report.model;

import java.io.IOException;

/** 저장 위치는 구현체 안에서만 다루고, 외부에서 받은 파일 경로를 사용하지 않는다. */
public interface ReportFileStorage {
    String save(long orgId, long id, ReportFormat format, byte[] content) throws IOException;
    byte[] read(long orgId, long id, ReportFormat format, String storedPath) throws IOException;
    void delete(long orgId, long id, ReportFormat format) throws IOException;
}
