package kr.terre.domain.evidence.infrastructure.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import kr.terre.domain.evidence.model.SiteMaterial;
import kr.terre.domain.evidence.model.SiteMaterialRepository;
import kr.terre.domain.evidence.model.SurveySummary;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@RequiredArgsConstructor
class JdbcSiteMaterialRepository implements SiteMaterialRepository {
    private final JdbcTemplate jdbc;
    @Override public Optional<SiteMaterial> find(long id) {
        return jdbc.query("SELECT * FROM site_material WHERE id=?", (r,n) -> material(r), id).stream().findFirst();
    }
    @Override public Optional<SiteMaterial> findByUpload(long uploadId) {
        return jdbc.query("SELECT * FROM site_material WHERE upload_id=?", (r,n) -> material(r), uploadId).stream().findFirst();
    }
    @Override public List<SiteMaterial> list(long orgId,long siteId) {
        return jdbc.query("SELECT * FROM site_material WHERE org_id=? AND site_id=? ORDER BY id DESC",
                (r,n) -> material(r), orgId,siteId);
    }
    @Override public boolean hasForOrg(long orgId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM site_material WHERE org_id=?)",Boolean.class,orgId));
    }
    @Override public Optional<String> originalFingerprint(long id) {
        return jdbc.query("SELECT u.sha256 FROM site_material m JOIN upload u ON u.id=m.upload_id AND u.org_id=m.org_id WHERE m.id=?",
                (r,n)->r.getString(1),id).stream().filter(java.util.Objects::nonNull).findFirst();
    }
    @Override public SiteMaterial insert(long orgId,long siteId,long uploadId,SiteMaterial.Metadata m,Integer pageCount,long memberId) {
        var found=jdbc.query("""
                INSERT INTO site_material(org_id,site_id,upload_id,type,report_year,survey_year_label,
                    reference_date,report_scope,page_count,created_by,updated_by)
                SELECT ?,s.id,u.id,?,?,?,?,?,?,?,? FROM site s JOIN upload u ON u.id=? AND u.org_id=s.org_id
                WHERE s.id=? AND s.org_id=? AND s.deleted_at IS NULL RETURNING site_material.*
                """,(r,n)->material(r),orgId,m.type().name(),m.reportYear(),m.surveyYearLabel(),m.referenceDate(),
                m.reportScope(),pageCount,memberId,memberId,uploadId,siteId,orgId);
        if(found.isEmpty()) throw new IllegalStateException("자료와 사업장의 소속을 확인하지 못했습니다.");
        return found.get(0);
    }
    @Override public List<SurveySummary> summaries(long id) {
        return jdbc.query("SELECT * FROM survey_summary WHERE material_id=? ORDER BY ordinal", (r,n) ->
                new SurveySummary(r.getString("item"),r.getString("period"),r.getObject("baseline_year",Integer.class),
                        r.getString("baseline_value"),r.getString("current_value"),r.getString("unit"),
                        r.getString("compliance"),r.getString("measures"),r.getString("method"),r.getInt("source_page")), id);
    }
    @Override @Transactional
    public boolean replaceSummaries(long id,long revision,List<SurveySummary> rows,long memberId) {
        int count=jdbc.update("""
                UPDATE site_material m SET revision=revision+1,updated_at=clock_timestamp(),updated_by=?
                WHERE m.id=? AND m.revision=? AND m.type='POST_SURVEY'
                  AND EXISTS(SELECT 1 FROM site s WHERE s.id=m.site_id AND s.org_id=m.org_id AND s.deleted_at IS NULL)
                """,memberId,id,revision);
        if(count==0) return false;
        jdbc.update("DELETE FROM survey_summary WHERE material_id=?",id);
        for(int i=0;i<rows.size();i++) {
            var r=rows.get(i);
            jdbc.update("""
                    INSERT INTO survey_summary(material_id,ordinal,item,period,baseline_year,baseline_value,
                        current_value,unit,compliance,measures,method,source_page) VALUES(?,?,?,?,?,?,?,?,?,?,?,?)
                    """,id,i,r.item(),r.period(),r.baselineYear(),r.baselineValue(),r.currentValue(),r.unit(),
                    r.compliance(),r.measures(),r.method(),r.sourcePage());
        }
        return true;
    }
    private static SiteMaterial material(ResultSet r) throws SQLException {
        return new SiteMaterial(r.getLong("id"),r.getLong("org_id"),r.getLong("site_id"),r.getLong("upload_id"),
                SiteMaterial.Type.valueOf(r.getString("type")),r.getObject("report_year",Integer.class),
                r.getString("survey_year_label"),r.getObject("reference_date",LocalDate.class),r.getString("report_scope"),
                r.getObject("page_count",Integer.class),r.getLong("revision"),
                r.getObject("created_at",OffsetDateTime.class),r.getObject("updated_at",OffsetDateTime.class));
    }
}
