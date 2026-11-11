package kr.terre.renewal.material;

import kr.terre.renewal.security.Actor;
import kr.terre.renewal.common.ApiException;
import kr.terre.domain.evidence.model.UploadRepository;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Additive, idempotent library projection. Native uploads/analyses/approvals are never changed. */
@Service
public class LegacyMaterialBridge {
    private final JdbcTemplate db;
    private final MaterialRepository materials;
    private final UploadRepository uploads;
    private final kr.terre.global.storage.AttachmentStore store;
    public LegacyMaterialBridge(JdbcTemplate db, MaterialRepository materials, UploadRepository uploads,
                                kr.terre.global.storage.AttachmentStore store) {
        this.db=db; this.materials=materials; this.uploads=uploads; this.store=store;
    }

    @Transactional
    public void importOrg(Actor actor) {
        MaterialAccess.requireCorp(actor);
        var ids=db.queryForList("SELECT DISTINCT site_id FROM site_material WHERE org_id=?",Long.class,actor.orgId());
        ids.forEach(id -> importSite(actor,id));
    }

    @Transactional
    public void importAdmin(Actor actor) {
        if (!"ADMIN".equals(actor.role())) throw new ApiException(HttpStatus.FORBIDDEN,"관리자만 조회할 수 있습니다");
        db.queryForList("SELECT DISTINCT site_id FROM site_material WHERE type='POST_SURVEY'",Long.class).forEach(id -> importSite(actor,id));
    }

    @Transactional
    public void importSite(Actor actor,long siteId) {
        // Staff reads also use the library's narrower per-kind policy below.
        if(actor.isCorp() && db.queryForObject("SELECT count(*) FROM site WHERE id=? AND org_id=?",Integer.class,siteId,actor.orgId())==0)
            throw new ApiException(HttpStatus.NOT_FOUND,"사업장을 찾을 수 없습니다");
        var old=db.queryForList("""
            SELECT m.*,u.file_name,u.mime,u.size_bytes,u.storage_path,u.sha256 FROM site_material m
            JOIN upload u ON u.id=m.upload_id WHERE m.site_id=?
            AND NOT EXISTS(SELECT 1 FROM rnw_material n WHERE n.legacy_material_id=m.id) ORDER BY m.id
            """,siteId);
        for(var row:old) {
            long oldId=((Number)row.get("id")).longValue();
            long org=((Number)row.get("org_id")).longValue();
            String kind="POST_SURVEY".equals(row.get("type"))?"POST_EIA":String.valueOf(row.get("type"));
            if(!MaterialAccess.canRead(actor,org,kind)) continue;
            materials.lockSiteTitles(siteId);
            if(db.queryForObject("SELECT count(*) FROM rnw_material WHERE legacy_material_id=?",Integer.class,oldId)>0) continue;
            long owner=((Number)row.get("created_by")).longValue();
            long id=materials.insertMaterial(org,siteId,kind,owner);
            String label=(String)row.get("survey_year_label"); Integer round=null;
            if(label!=null && label.matches("\\d+")) try {round=Integer.valueOf(label);}catch(NumberFormatException ignored){}
            Integer year=row.get("report_year")==null?null:((Number)row.get("report_year")).intValue();
            java.time.LocalDate date=row.get("reference_date")==null?null:((java.sql.Date)row.get("reference_date")).toLocalDate();
            long rev=materials.insertRevision(id,1,year,round,(String)row.get("report_scope"),date,"POST_EIA".equals(kind)?"MANUAL":"REGISTERED",owner);
            String name=(String)row.get("file_name"), key=(String)row.get("storage_path"),sha=(String)row.get("sha256");
            if(sha==null || sha.isBlank()) {
                try(var local=store.open(key).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,"기존 원본 파일을 찾을 수 없습니다"))) {
                    sha=store.fingerprint(local.path());
                }catch(java.io.IOException e){throw new ApiException(HttpStatus.CONFLICT,"기존 원본 지문을 확인하지 못했습니다");}
            }
            String role="POST_EIA".equals(kind)?"ORIGINAL":name.toLowerCase(Locale.ROOT).endsWith(".xlsx")?"SOURCE_XLSX":"VIEW_PDF";
            // 기존 upload 의 형식 · 크기는 비어 있을 수 있다(V8). 원본 행은 그대로 두고, 새 표에는 이름 · 저장된 파일로 확인한 값을 넣는다
            String mime=row.get("mime") instanceof String m && !m.isBlank()?m:mimeOf(name);
            long size=row.get("size_bytes") instanceof Number n?n.longValue():storedSize(key);
            long file=materials.insertFile(rev,role,name,mime,size,sha,key);
            db.update("UPDATE rnw_material_file SET upload_id=? WHERE id=?",row.get("upload_id"),file);
            if("POST_EIA".equals(kind)) db.update("""
                INSERT INTO rnw_material_survey_row(revision_id,item,period,baseline_period,baseline_value,current_value,unit,
                    criterion,criterion_met,action_taken,method,source_file_id,source_page,created_by,created_at)
                SELECT ?,item,period,baseline_year::text,baseline_value,current_value,unit,compliance,'UNKNOWN',measures,method,?,source_page,?,now()
                FROM survey_summary WHERE material_id=? ORDER BY ordinal
                """,rev,file,owner,oldId);
            db.update("UPDATE rnw_material SET legacy_material_id=?,legacy_survey_year_label=?,created_at=? WHERE id=?",oldId,label,row.get("created_at"),id);
            materials.setCurrent(id,rev);
        }
    }

    static String mimeOf(String fileName) {
        String n=fileName==null?"":fileName.toLowerCase(Locale.ROOT);
        if(n.endsWith(".pdf")) return "application/pdf";
        if(n.endsWith(".xlsx")) return "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
        return "application/octet-stream";
    }

    private long storedSize(String key) {
        try(var local=store.open(key).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,"기존 원본 파일을 찾을 수 없습니다"))) {
            return java.nio.file.Files.size(local.path());
        }catch(java.io.IOException e){throw new ApiException(HttpStatus.CONFLICT,"기존 원본 크기를 확인하지 못했습니다");}
    }

    /** Returns a native upload ID without copying bytes or using another company's source. */
    @Transactional
    public long ensureNativeUpload(MaterialRepository.StoredFile f,long memberId) {
        db.query("SELECT id FROM rnw_material_file WHERE id=? FOR UPDATE",rs -> null,f.id());
        var existing=db.queryForList("SELECT upload_id FROM rnw_material_file WHERE storage_path=? AND upload_id IS NOT NULL ORDER BY id LIMIT 1",Long.class,f.storagePath());
        long id=existing.isEmpty()?uploads.insert(f.orgId(),f.fileName(),f.mime(),f.sizeBytes(),f.storagePath(),memberId,f.sha256()).id():existing.get(0);
        db.update("UPDATE rnw_material_file SET upload_id=? WHERE storage_path=?",id,f.storagePath());
        db.update("""
            INSERT INTO rnw_upload_policy(upload_id,org_id,site_id,kind)
            SELECT ?,m.org_id,m.site_id,m.kind FROM rnw_material m WHERE m.id=?
            ON CONFLICT(upload_id) DO NOTHING
            """,id,f.materialId());
        return id;
    }

    public record LegacyUpload(long id,String fileName,String mime,long sizeBytes,String createdAt,int analyses){}
    /** 단건 메타 조회. 호출 서비스가 기업 소속과 자료별 읽기 권한을 먼저 확인한다. */
    public Optional<LegacyUpload> upload(long orgId, long uploadId) {
        return db.query("""
            SELECT u.id,u.file_name,u.mime,u.size_bytes,u.uploaded_at::text,
              (SELECT count(*) FROM pdf_analysis a WHERE a.upload_id=u.id) AS analyses
            FROM upload u WHERE u.org_id=? AND u.id=?
            """,(rs,n)->new LegacyUpload(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getLong(4),rs.getString(5),rs.getInt(6)),orgId,uploadId).stream().findFirst();
    }

    public List<LegacyUpload> uploads(Actor actor) {
        MaterialAccess.requireCorp(actor);
        return db.query("""
            SELECT u.id,u.file_name,u.mime,u.size_bytes,u.uploaded_at::text,
              (SELECT count(*) FROM pdf_analysis a WHERE a.upload_id=u.id) AS analyses
            FROM upload u WHERE u.org_id=? ORDER BY u.uploaded_at DESC,u.id DESC
            """,(rs,n)->new LegacyUpload(rs.getLong(1),rs.getString(2),rs.getString(3),rs.getLong(4),rs.getString(5),rs.getInt(6)),actor.orgId());
    }
}
