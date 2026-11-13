package kr.terre.renewal.material;

import kr.terre.global.security.actor.Actor;
import kr.terre.domain.evidence.model.CompanyEvidenceReview.Source;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.time.OffsetDateTime;
import java.util.List;

/** Native upload/AI entry points consult the same private-material policy as the renewal library. */
@Component
public class RenewalMaterialPolicy {
    private final JdbcTemplate db;
    private final MaterialRepository documents;

    public RenewalMaterialPolicy(JdbcTemplate db, MaterialRepository documents) {
        this.db = db;
        this.documents = documents;
    }

    public boolean canReadApprovedEvidence(Actor actor, long orgId, long siteId, long indicatorId, long uploadId,
                                           OffsetDateTime evidenceUpdatedAt) {
        return documents.canReadApprovedEvidence(actor.memberId(), orgId, siteId, indicatorId, uploadId, evidenceUpdatedAt);
    }
    public record Info(long orgId,long siteId,String kind,boolean archived,boolean deletedSite){}
    public List<Info> of(long uploadId){
        return db.query("""
            SELECT DISTINCT m.org_id,m.site_id,m.kind,m.archived_at IS NOT NULL,s.deleted_at IS NOT NULL
            FROM rnw_material_file f JOIN rnw_material_revision r ON r.id=f.revision_id
            JOIN rnw_material m ON m.id=r.material_id JOIN site s ON s.id=m.site_id WHERE f.upload_id=?
            UNION
            SELECT p.org_id,p.site_id,p.kind,true,s.deleted_at IS NOT NULL FROM rnw_upload_policy p
            JOIN site s ON s.id=p.site_id WHERE p.upload_id=?
              AND NOT EXISTS(SELECT 1 FROM rnw_material_file f WHERE f.upload_id=p.upload_id)
            """,(rs,n)->new Info(rs.getLong(1),rs.getLong(2),rs.getString(3),rs.getBoolean(4),rs.getBoolean(5)),uploadId,uploadId);
    }
    public boolean canRead(Actor actor,Info i){
        if(i.deletedSite()) return false;
        var a=new kr.terre.renewal.security.Actor(actor.memberId(),actor.role().name(),actor.orgId(),null,null,null,false);
        return MaterialAccess.canRead(a,i.orgId(),i.kind());
    }
    public boolean hasForOrg(long orgId){return db.queryForObject("SELECT (SELECT count(*) FROM rnw_material WHERE org_id=?)+(SELECT count(*) FROM rnw_upload_policy WHERE org_id=?)",Integer.class,orgId,orgId)>0;}

    /** Values remain manually recorded evidence; no raw premium PDF is sent to a model. */
    public List<Source> reviewSources(long orgId){
        return db.query("""
            SELECT q.id,m.site_id,jsonb_build_object('materialId',m.id,'type',m.kind,'reportYear',r.report_year,
              'reportScope',r.survey_scope,'item',q.item,'period',q.period,'baselinePeriod',q.baseline_period,
              'baselineValue',q.baseline_value,'currentValue',q.current_value,'unit',q.unit,
              'criterion',q.criterion,'criterionMet',q.criterion_met,'measures',q.action_taken,'method',q.method,
              'fileName',f.file_name,'fileSha256',f.sha256,'sourcePage',q.source_page)::text AS content
            FROM rnw_material_survey_row q JOIN rnw_material_revision r ON r.id=q.revision_id
            JOIN rnw_material m ON m.current_revision_id=r.id JOIN site s ON s.id=m.site_id
            JOIN rnw_material_file f ON f.id=q.source_file_id
            WHERE m.org_id=? AND m.archived_at IS NULL AND s.deleted_at IS NULL AND m.kind='POST_EIA'
              ORDER BY m.id,q.id
            """,(rs,n)->new Source("renewal-survey:"+rs.getLong(1),"SURVEY_SUMMARY",rs.getString(3),true,
                "USER_RECORDED",rs.getLong(2),"REVIEW_REQUIRED",null,false),orgId);
    }
}
