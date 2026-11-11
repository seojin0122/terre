package kr.terre.renewal.material;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 공시의 현재 수동 근거와 자료 파일 사이의 저장된 연결을 조회한다. */
@Repository
public class MaterialEvidenceRepository {
    private final JdbcTemplate db;

    public MaterialEvidenceRepository(JdbcTemplate db) { this.db = db; }

    public record StoredSource(long indicatorId, String code, String name, String framework, Long siteId, String siteName,
                               long uploadId, long materialId, String kind, int revisionNo, long fileId, String pageRef) {}

    /**
     * 명시한 파일 연결을 우선한다. 옛 첨부는 대응 자료가 하나일 때만 최초 판으로 연결한다.
     * 원래 API에서 첨부를 뺀 뒤 남은 출처 행은 upload 번호가 다르므로 연결되지 않는다.
     * 명시한 자료가 숨겨졌어도 다른 자료를 대신 원문으로 추정하지 않는다.
     */
    public List<StoredSource> sources(long orgId, String framework, Long materialId) {
        return db.query("""
            WITH candidates AS (
              SELECT e.indicator_id, i.code, i.name, i.framework_code, e.site_id, es.name AS site_name,
                     e.upload_id, m.id AS material_id, m.kind, r.revision_no, f.id AS file_id,
                     src.page_ref, src.material_file_id IS NOT NULL AS explicit_source
              FROM evidence e JOIN indicator i ON i.id=e.indicator_id
              JOIN rnw_material_file f ON f.upload_id=e.upload_id
              JOIN rnw_material_revision r ON r.id=f.revision_id
              JOIN rnw_material m ON m.id=r.material_id AND m.org_id=e.org_id
              JOIN site ms ON ms.id=m.site_id AND ms.deleted_at IS NULL
              LEFT JOIN site es ON es.id=e.site_id
              LEFT JOIN rnw_evidence_source src ON src.org_id=e.org_id AND src.indicator_id=e.indicator_id
                AND src.site_key=coalesce(e.site_id,0) AND src.upload_id=e.upload_id AND src.material_file_id=f.id
              WHERE e.org_id=? AND e.origin_key='manual' AND i.active AND m.archived_at IS NULL
                AND (m.kind='DOCUMENT' OR e.site_id IS NULL OR m.site_id=e.site_id)
                AND (e.site_id IS NULL OR es.deleted_at IS NULL)
                AND (src.material_file_id IS NOT NULL OR NOT EXISTS (
                  SELECT 1 FROM rnw_evidence_source saved WHERE saved.org_id=e.org_id
                    AND saved.indicator_id=e.indicator_id AND saved.site_key=coalesce(e.site_id,0)
                    AND saved.upload_id=e.upload_id
                ))
                AND (?::text IS NULL OR i.framework_code=?)
            ), unambiguous AS (
              SELECT indicator_id, coalesce(site_id,0) AS site_key, upload_id FROM candidates
              GROUP BY indicator_id, coalesce(site_id,0), upload_id
              HAVING bool_or(explicit_source) OR count(DISTINCT material_id)=1
            ), ranked AS (
              SELECT c.*, row_number() OVER (
                PARTITION BY c.indicator_id, coalesce(c.site_id,0), c.upload_id
                ORDER BY c.explicit_source DESC, c.revision_no, c.file_id) AS source_order
              FROM candidates c JOIN unambiguous u ON u.indicator_id=c.indicator_id
                AND u.site_key=coalesce(c.site_id,0) AND u.upload_id=c.upload_id
            )
            SELECT * FROM ranked WHERE source_order=1 AND (?::bigint IS NULL OR material_id=?)
            ORDER BY framework_code, code, site_id NULLS FIRST, file_id
            """, (rs, n) -> new StoredSource(rs.getLong("indicator_id"), rs.getString("code"), rs.getString("name"),
                rs.getString("framework_code"), rs.getObject("site_id", Long.class), rs.getString("site_name"),
                rs.getLong("upload_id"), rs.getLong("material_id"), rs.getString("kind"), rs.getInt("revision_no"),
                rs.getLong("file_id"), rs.getString("page_ref")), orgId, framework, framework, materialId, materialId);
    }
}
