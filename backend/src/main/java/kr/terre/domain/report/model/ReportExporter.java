package kr.terre.domain.report.model;

import java.io.IOException;
import java.util.Map;

/** 저장된 스냅샷만 받아 파일을 만든다. 화면 조회나 현재 기준표를 다시 읽지 않는다. */
public interface ReportExporter {
    boolean supports(ReportFormat format);
    byte[] export(Map<String, Object> snapshot) throws IOException;
}
