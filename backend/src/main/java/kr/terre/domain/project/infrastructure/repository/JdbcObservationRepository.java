package kr.terre.domain.project.infrastructure.repository;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import kr.terre.domain.project.model.ObservationCsv;
import kr.terre.domain.project.model.ObservationRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class JdbcObservationRepository implements ObservationRepository {
    private final JdbcTemplate db;
    private static final String OBSERVATIONS = """
            SELECT upload_no,row_no,species_name,grade,observed_on,observed_precision,
                   ST_Y(geom) lat,ST_X(geom) lng,ktsn IS NOT NULL matched
            FROM species_observation WHERE project_id=?
            """;
    @Override public boolean lockProject(long projectId) {
        return !db.queryForList("SELECT id FROM customer_project WHERE id=? FOR UPDATE", Long.class, projectId).isEmpty();
    }
    @Override public Map<String, SpeciesMatch> matchNames(List<String> names) {
        var matches = new LinkedHashMap<String, SpeciesMatch>();
        if (!names.isEmpty()) db.query("""
                SELECT DISTINCT ON(korean_name) korean_name,ktsn,endangered_grade FROM species
                WHERE korean_name=ANY(?) ORDER BY korean_name,(endangered_grade IS NULL),ktsn
                """, statement -> statement.setArray(1, statement.getConnection().createArrayOf("text", names.toArray())),
                rs -> { matches.put(rs.getString("korean_name"), new SpeciesMatch(rs.getString("ktsn"), rs.getString("endangered_grade"))); });
        return matches;
    }
    @Override public int nextUploadNo(long projectId) {
        return db.queryForObject("SELECT coalesce(max(upload_no),0)+1 FROM species_observation WHERE project_id=?", Integer.class, projectId);
    }
    @Override public void insertAll(long projectId, int uploadNo, List<ObservationCsv.Row> rows, Map<String, SpeciesMatch> matches) {
        try {
        db.batchUpdate("""
                INSERT INTO species_observation(project_id,upload_no,row_no,species_name,ktsn,grade,observed_on,observed_precision,geom)
                VALUES(?,?,?,?,?,?,?,?,CASE WHEN ?::float8 IS NULL THEN NULL ELSE ST_SetSRID(ST_MakePoint(?,?),4326) END)
                """, rows, 1000, (ps, row) -> {
            var match = matches.get(row.speciesName());
            ps.setLong(1, projectId); ps.setInt(2, uploadNo); ps.setInt(3, row.rowNo()); ps.setString(4, row.speciesName());
            ps.setString(5, match == null ? null : match.ktsn()); ps.setString(6, match == null ? null : match.grade());
            ps.setDate(7, Date.valueOf(row.observedOn())); ps.setString(8, row.precision().name());
            if (row.lng() == null) { ps.setNull(9, Types.DOUBLE); ps.setNull(10, Types.DOUBLE); ps.setNull(11, Types.DOUBLE); }
            else { ps.setDouble(9, row.lng()); ps.setDouble(10, row.lng()); ps.setDouble(11, row.lat()); }
        });
        } catch (DataAccessException exception) {
            // 배치 예외에는 원문과 정밀좌표가 포함될 수 있어 공통 상세 로그에 전달하지 않는다.
            throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE);
        }
    }
    @Override public void log(long projectId, long memberId, String name, long size, boolean saved, Integer rows, String message) {
        try {
        db.update("INSERT INTO upload_log(kind,file_name,size_bytes,uploaded_by,project_id,saved,rows_saved,message) VALUES('OBSERVATION_CSV',?,?,?,?,?,?,?)",
                name, size, memberId, projectId, saved, rows, message);
        } catch (DataAccessException exception) { throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE); }
    }
    @Override public Counts counts(long projectId) {
        return db.queryForObject("SELECT count(*) total,count(geom) coordinates,count(grade) graded FROM species_observation WHERE project_id=?",
                (rs, n) -> new Counts(rs.getLong("total"), rs.getLong("coordinates"), rs.getLong("graded")), projectId);
    }
    @Override public List<Observation> recent(long projectId, int limit) {
        return db.query(OBSERVATIONS + " ORDER BY upload_no DESC,row_no,id LIMIT ?", this::row, projectId, limit);
    }
    @Override public List<Observation> points(long projectId, int limit) {
        return db.query(OBSERVATIONS + " AND geom IS NOT NULL ORDER BY (grade IS NULL),upload_no DESC,row_no,id LIMIT ?", this::row, projectId, limit);
    }
    private Observation row(ResultSet rs, int index) throws SQLException {
        return new Observation(rs.getInt("upload_no"), rs.getInt("row_no"), rs.getString("species_name"), rs.getString("grade"),
                rs.getObject("observed_on", java.time.LocalDate.class), ObservationCsv.Precision.valueOf(rs.getString("observed_precision")),
                rs.getObject("lat", Double.class), rs.getObject("lng", Double.class), rs.getBoolean("matched"));
    }
}
