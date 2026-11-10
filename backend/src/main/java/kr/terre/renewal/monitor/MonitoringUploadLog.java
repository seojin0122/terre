package kr.terre.renewal.monitor;


import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 업로드 현황(기능명세 35행)에 남기는 기록. 컨설턴트 · 관리자가 올린 파일마다 한 줄이고, 형식 오류로 저장하지 않은 파일도 남긴다.
 * 올리기가 실패해 그 트랜잭션이 되돌려져도 기록은 남도록 따로 트랜잭션을 연다.
 */
@Component("renewalMonitorMonitoringUploadLog")
public class MonitoringUploadLog {

    public static final String OBSERVATION_CSV = "OBSERVATION_CSV";
    public static final String COMPANY_TABLES = "COMPANY_TABLES";
    public static final String LAYER_GEOJSON = "LAYER_GEOJSON";
    public static final String MONITORING_CSV = "MONITORING_CSV";
    public static final String EVIDENCE_DOC = "EVIDENCE_DOC";

    private final JdbcTemplate db;

    public MonitoringUploadLog(JdbcTemplate db) {
        this.db = db;
    }

    /**
     * @param saved     저장했는지(형식 오류 · 확인만이면 false)
     * @param rowsSaved 저장한 행 · 도형 수(모르면 null)
     * @param message   결과 한 줄(오류 내용 등, 500자까지)
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String kind, String fileName, long sizeBytes, Long userId, Long projectId, boolean saved, Integer rowsSaved,
                       String message) {
        String name = fileName == null || fileName.isBlank() ? "(이름 없음)" : fileName;
        String msg = message == null ? null : message.length() > 500 ? message.substring(0, 500) : message;
        db.update("""
                INSERT INTO upload_log (kind, file_name, size_bytes, uploaded_by, project_id, saved, rows_saved, message)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)""",
                kind, name.length() > 300 ? name.substring(0, 300) : name, sizeBytes, userId, projectId, saved, rowsSaved, msg);
    }

}
