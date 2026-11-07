package kr.terre.domain.evidence.infrastructure.repository;

import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import kr.terre.domain.evidence.model.CompanyEvidenceReview.*;
import kr.terre.domain.evidence.model.CompanyEvidenceSources;
import kr.terre.domain.evidence.model.PdfAnalysis;
import kr.terre.global.storage.AttachmentStore;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * 자료를 같은 읽기 시점으로 모은다. 저장소 키만 다루고 파일을 어디서 어떻게 여는지는 저장소가 정한다.
 * 저장 위치는 외부 응답·분석 요청 본문에 포함하지 않는다.
 */
@Repository
@RequiredArgsConstructor
public class JdbcCompanyEvidenceSources implements CompanyEvidenceSources {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final AttachmentStore files;

    @Override
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Captured capture(long orgId,Criteria criteria,String analyzerVersion) {
        List<Target> targets=jdbc.query("""
                SELECT i.* FROM indicator i JOIN framework f ON f.code=i.framework_code
                JOIN org_framework o ON o.framework_code=f.code
                WHERE o.org_id=? AND i.active ORDER BY i.id
                """,(r,n) -> new Target(new PdfAnalysis.Definition(r.getLong("id"),r.getString("framework_code"),
                r.getString("code"),r.getString("name"),
                java.util.stream.Stream.of(r.getString("required_data"),r.getString("summary"))
                        .filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.joining("\n")),
                r.getString("input_type"),r.getBoolean("site_scoped")),r.getString("evidence_rule")),orgId);
        var registeredSites=jdbc.query("""
                SELECT s.id,s.name,s.input_revision,jsonb_build_object(
                    'name',s.name,'industryCode',s.industry_code,'industryName',i.name,
                    'regionCode',s.region_code,'regionName',r.full_name,
                    'latitude',ST_Y(s.geom),'longitude',ST_X(s.geom),
                    'areaHa',s.area_ha,'hasBoundary',s.boundary IS NOT NULL AND NOT ST_IsEmpty(s.boundary),
                    'process',nullif(btrim(s.process_text,E' \\t\\r\\n'),''),
                    'scale',nullif(btrim(s.scale_text,E' \\t\\r\\n'),''),
                    'materials',nullif(btrim(s.material_text,E' \\t\\r\\n'),''),
                    'activityNote',nullif(btrim(s.activity_note,E' \\t\\r\\n'),''),
                    'energySourceCode',s.energy_source)::text AS facts
                FROM site s LEFT JOIN industry i ON i.code=s.industry_code
                LEFT JOIN admin_region r ON r.code=s.region_code
                WHERE s.org_id=? AND s.deleted_at IS NULL ORDER BY s.id
                """,(r,n) -> new RegisteredSite(new Site(r.getLong("id"),r.getString("name"),r.getLong("input_revision")),
                        r.getString("facts")),orgId);
        List<Site> sites=registeredSites.stream().map(RegisteredSite::site).toList();
        List<Document> docs=new ArrayList<>(jdbc.query("""
                SELECT u.id,u.file_name,coalesce(u.sha256,md5(u.storage_path||u.uploaded_at::text)) AS fingerprint
                FROM upload u WHERE u.org_id=?
                  AND NOT EXISTS (SELECT 1 FROM site_material m WHERE m.upload_id=u.id)
                ORDER BY u.id
                """,(r,n) -> new Document(r.getLong(1),DocumentKind.UPLOAD,r.getString(2),r.getString(3)),orgId));
        docs.addAll(jdbc.query("""
                SELECT min(c.id) AS id,md5(c.file_path) AS fingerprint,
                    CASE WHEN lower(c.file_path) LIKE '%.pdf' THEN '.pdf' ELSE '.unsupported' END AS extension
                FROM species_candidate c JOIN customer_project p ON p.id=c.project_id
                WHERE p.org_id=? AND c.file_path IS NOT NULL
                  AND NOT EXISTS (SELECT 1 FROM site_material m JOIN upload u ON u.id=m.upload_id
                      WHERE m.org_id=p.org_id AND u.org_id=p.org_id AND u.storage_path=c.file_path)
                GROUP BY c.file_path ORDER BY min(c.id)
                """,(r,n) -> new Document(r.getLong(1),DocumentKind.PROJECT_DOCUMENT,
                "project-document-"+r.getLong(1)+r.getString(3),r.getString(2)),orgId));
        List<Source> sources=new ArrayList<>();
        Map<Long,String> materialFingerprints=new HashMap<>();
        for(var registered:registeredSites) {
            long id=registered.site().id();
            sources.add(new Source("site:"+id,"SITE_REGISTRATION",registered.facts(),true,
                    "USER_RECORDED",id,"REGISTERED_FACTS",null,false));
        }
        sources.addAll(jdbc.query("""
                SELECT m.id,m.site_id,m.upload_id,jsonb_build_object(
                    'materialId',m.id,'type',m.type,'uploadId',m.upload_id,'fileName',u.file_name,
                    'fileSha256',u.sha256,'reportYear',m.report_year,'surveyYearLabel',m.survey_year_label,
                    'referenceDate',m.reference_date,'reportScope',m.report_scope,'revision',m.revision)::text AS content
                FROM site_material m JOIN upload u ON u.id=m.upload_id AND u.org_id=m.org_id
                JOIN site s ON s.id=m.site_id AND s.org_id=m.org_id AND s.deleted_at IS NULL
                WHERE m.org_id=? ORDER BY m.id
                """,(r,n) -> new Source("material:"+r.getLong("id"),"SITE_MATERIAL",
                materialContent(r.getString("content"),orgId,r.getLong("upload_id"),materialFingerprints),true,
                "USER_RECORDED",r.getLong("site_id"),"REVIEW_REQUIRED",null,false),orgId));
        sources.addAll(jdbc.query("""
                SELECT m.id,m.site_id,m.upload_id,q.ordinal,jsonb_build_object(
                    'materialId',m.id,'type',m.type,'uploadId',m.upload_id,'fileName',u.file_name,
                    'fileSha256',u.sha256,'reportYear',m.report_year,'surveyYearLabel',m.survey_year_label,
                    'referenceDate',m.reference_date,'reportScope',m.report_scope,'revision',m.revision,
                    'item',q.item,'period',q.period,'baselineYear',q.baseline_year,
                    'baselineValue',q.baseline_value,'currentValue',q.current_value,'unit',q.unit,
                    'compliance',q.compliance,'measures',q.measures,'method',q.method,
                    'sourcePage',q.source_page)::text AS content
                FROM survey_summary q JOIN site_material m ON m.id=q.material_id AND m.type='POST_SURVEY'
                JOIN upload u ON u.id=m.upload_id AND u.org_id=m.org_id
                JOIN site s ON s.id=m.site_id AND s.org_id=m.org_id AND s.deleted_at IS NULL
                WHERE m.org_id=? ORDER BY m.id,q.ordinal
                """,(r,n) -> new Source("survey:"+r.getLong("id")+":"+r.getInt("ordinal"),"SURVEY_SUMMARY",
                materialContent(r.getString("content"),orgId,r.getLong("upload_id"),materialFingerprints),
                true,"USER_RECORDED",r.getLong("site_id"),"REVIEW_REQUIRED",null,false),orgId));
        sources.addAll(jdbc.query("""
                SELECT e.id,e.indicator_id,e.site_id,e.verification,
                    (m.id IS NOT NULL) AS from_survey,
                    (e.pdf_range_details IS NOT NULL) AS has_pdf_range,
                    e.pdf_range_details->>'statementKind' AS statement_kind,
                    (e.value_num IS NOT NULL OR nullif(btrim(e.value_text),'') IS NOT NULL
                     OR e.upload_id IS NOT NULL) AS has_value,
                    jsonb_build_object('evidence',to_jsonb(e)-'org_id','indicatorCode',i.code,'indicatorName',i.name)::text AS content,
                    (i.active AND (e.assessment_id IS NULL OR
                      (a.id=(SELECT max(x.id) FROM assessment x WHERE x.site_id=e.site_id AND x.result_snapshot IS NOT NULL)
                       AND a.site_input_revision=s.input_revision))) AS current
                FROM evidence e JOIN indicator i ON i.id=e.indicator_id
                LEFT JOIN site_material m ON m.upload_id=e.upload_id AND m.org_id=e.org_id AND m.type='POST_SURVEY'
                LEFT JOIN site s ON s.id=e.site_id LEFT JOIN assessment a ON a.id=e.assessment_id
                WHERE e.org_id=? AND (e.site_id IS NULL OR (s.org_id=e.org_id AND s.deleted_at IS NULL)) ORDER BY e.id
                """,(r,n) -> new Source("evidence:"+r.getLong("id"),
                r.getBoolean("from_survey") ? "SURVEY_EVIDENCE" : "REGISTERED_EVIDENCE",r.getString("content"),
                r.getBoolean("current"),r.getString("verification"),r.getObject("site_id",Long.class),
                evidenceState(r.getBoolean("has_pdf_range"),r.getString("statement_kind"),r.getBoolean("has_value")),
                r.getLong("indicator_id"),true),orgId));
        sources.addAll(jdbc.query("""
                SELECT x.id,x.indicator_id,x.site_id,x.kind,(to_jsonb(x)-'org_id'-'updated_by')::text AS content,i.active
                FROM indicator_explanation x JOIN indicator i ON i.id=x.indicator_id
                LEFT JOIN site s ON s.id=x.site_id
                WHERE x.org_id=? AND (x.site_id IS NULL OR (s.org_id=x.org_id AND s.deleted_at IS NULL)) ORDER BY x.id
                """,(r,n) -> new Source("explanation:"+r.getLong("id"),"EXPLANATION",r.getString("content"),r.getBoolean("active"),
                "USER_RECORDED",r.getObject("site_id",Long.class),r.getString("kind"),r.getLong("indicator_id"),true),orgId));
        sources.addAll(jdbc.query("""
                SELECT a.id,a.site_id,(a.result_snapshot IS NOT NULL AND a.site_input_revision=s.input_revision
                    AND a.id=(SELECT max(x.id) FROM assessment x WHERE x.site_id=s.id AND x.result_snapshot IS NOT NULL)) AS current,
                    (to_jsonb(a)-'created_by'-'input'-'settings')::text AS content
                FROM assessment a JOIN site s ON s.id=a.site_id WHERE s.org_id=? AND s.deleted_at IS NULL ORDER BY a.id
                """,(r,n) -> new Source("assessment:"+r.getLong("id"),"ASSESSMENT",r.getString("content"),r.getBoolean("current"),
                "SNAPSHOT",r.getLong("site_id"),null,null,false),orgId));
        sources.addAll(jdbc.query("""
                SELECT r.id,r.site_id,(to_jsonb(r)-'file_path'-'created_by'-'org_id')::text AS content,
                    CASE WHEN EXISTS (
                        SELECT 1 FROM jsonb_array_elements_text(
                            jsonb_path_query_array(r.data,'$.**.uploadId') ||
                            jsonb_path_query_array(r.data,'$.**.upload_id')) refs(upload_id)
                        JOIN site_material m ON m.upload_id::text=refs.upload_id
                        WHERE m.org_id=r.org_id AND m.type='POST_SURVEY'
                    ) THEN 'SURVEY_REPORT' ELSE 'PAST_REPORT' END AS source_kind
                FROM report_snapshot r LEFT JOIN site s ON s.id=r.site_id
                WHERE r.org_id=? AND r.status='DONE' AND (r.site_id IS NULL OR (s.org_id=r.org_id AND s.deleted_at IS NULL))
                ORDER BY r.id
                """,(r,n) -> new Source("report:"+r.getLong("id"),r.getString("source_kind"),r.getString("content"),false,
                "HISTORICAL_SNAPSHOT",r.getObject("site_id",Long.class),null,null,false),orgId));
        sources.addAll(jdbc.query("""
                SELECT k.id,jsonb_build_object('kpi',to_jsonb(k)-'created_by','values',coalesce(
                    (SELECT jsonb_agg(to_jsonb(v)-'created_by' ORDER BY v.month) FROM monitoring_value v WHERE v.kpi_id=k.id),'[]'::jsonb))::text AS content
                FROM monitoring_kpi k JOIN customer_project p ON p.id=k.project_id WHERE p.org_id=? ORDER BY k.id
                """,(r,n) -> new Source("monitoring:"+r.getLong("id"),"MONITORING",r.getString("content"),true,
                "USER_RECORDED",null,null,null,false),orgId));
        // 좌표·미매칭 행을 확정된 종 관측으로 내보내지 않고 프로젝트별 집계와 검토 상태를 보존한다.
        sources.addAll(jdbc.query("""
                SELECT p.id,jsonb_build_object('projectId',p.id,'regionCode',p.region_code,
                    'matchedObservations',(SELECT count(*) FROM species_observation o JOIN species sp ON sp.ktsn=o.ktsn WHERE o.project_id=p.id),
                    'unmatchedObservations',(SELECT count(*) FROM species_observation o WHERE o.project_id=p.id AND o.ktsn IS NULL),
                    'lastMatchedDate',(SELECT max(o.observed_on) FROM species_observation o JOIN species sp ON sp.ktsn=o.ktsn WHERE o.project_id=p.id),
                    'reviewStatuses',(SELECT jsonb_object_agg(q.status,q.cnt) FROM
                        (SELECT c.status,count(*) AS cnt FROM species_candidate c WHERE c.project_id=p.id GROUP BY c.status) q))::text AS content
                FROM customer_project p WHERE p.org_id=? ORDER BY p.id
                """,(r,n) -> new Source("project:"+r.getLong("id"),"SPECIES_PROJECT_SUMMARY",r.getString("content"),true,
                "REVIEW_REQUIRED",null,null,null,false),orgId));
        docs=docs.stream().map(d -> new Document(d.id(),d.kind(),d.fileName(),fingerprint(orgId,d)))
                .sorted(Comparator.comparing(Document::ref)).toList();
        sources.sort(Comparator.comparing(Source::ref));
        Snapshot snapshot=new Snapshot(criteria,targets,sites,List.copyOf(docs),List.copyOf(sources),analyzerVersion);
        try {
            byte[] bytes=json.writeValueAsBytes(snapshot);
            if(bytes.length>8*1024*1024) throw new InputTooLarge();
            return new Captured(snapshot,HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)));
        } catch(InputTooLarge e) { throw e; }
        catch(Exception e) { throw new IllegalStateException("검토 입력의 지문을 만들지 못했습니다."); }
    }

    private record RegisteredSite(Site site,String facts) {}

    private String materialContent(String content,long orgId,long uploadId,Map<Long,String> fingerprints) {
        String current=fingerprints.computeIfAbsent(uploadId,id -> fingerprint(orgId,
                new Document(id,DocumentKind.UPLOAD,"",null)));
        var facts=(ObjectNode)json.readTree(content);
        facts.put("currentFileFingerprint",current);
        return json.writeValueAsString(facts);
    }

    private String fingerprint(long org,Document document) {
        try(var copy=open(org,document).orElse(null)) {
            return copy!=null?files.fingerprint(copy.path()):"FILE_UNAVAILABLE";
        } catch(Exception e) { return "FILE_UNAVAILABLE"; }
    }

    @Override
    public Optional<AttachmentStore.LocalCopy> open(long orgId,Document document) {
        // 1) 볼 수 있는 기업의 문서인지 확인하면서 저장소 키를 얻는다
        List<String> keys=document.kind()==DocumentKind.UPLOAD
                ?jdbc.query("SELECT storage_path FROM upload WHERE org_id=? AND id=?",
                    (r,n)->r.getString(1),orgId,document.id())
                :jdbc.query("""
                    SELECT c.file_path FROM species_candidate c JOIN customer_project p ON p.id=c.project_id
                    WHERE p.org_id=? AND c.id=?
                    """,(r,n)->r.getString(1),orgId,document.id());
        if(keys.isEmpty() || keys.get(0)==null) return Optional.empty();
        // 2) 파일을 여는 일도, 저장소 밖을 가리키는 키를 막는 일도 저장소가 한다.
        //    여기서 upload-dir 아래 경로로 직접 풀면 오브젝트 저장에서는 늘 "파일 없음"이 된다
        return files.open(keys.get(0));
    }

    /** PDF 구간에 적힐 수 있는 진술 종류. 목록에 없는 값은 알 수 없는 것으로 본다. */
    private static final Set<String> STATEMENT_KINDS =
            Set.of("DOCUMENTED","NEGATIVE","PLANNED","NOT_MEASURED","UNCLEAR");

    /**
     * 근거 한 줄의 상태를 정한다. SQL 의 중첩 CASE 를 대신한다.
     *
     * <p>PDF 구간이 붙어 있으면 거기 적힌 진술 종류를 쓰되, 아는 종류가 아니면 UNCLEAR 다.
     * 구간이 없으면 값·첨부가 하나라도 있는지로 DOCUMENTED 와 EMPTY 를 가른다.
     *
     * <p>진술 종류가 비어 있는 과거 자료도 UNCLEAR 다. SQL 의 {@code NULL IN (...)} 은 조용히
     * 거짓이 되지만 {@code Set.of(...).contains(null)} 은 예외를 던지므로 null 을 먼저 거른다.
     */
    private static String evidenceState(boolean hasPdfRange,String statementKind,boolean hasValue) {
        if(hasPdfRange) {
            return statementKind!=null && STATEMENT_KINDS.contains(statementKind) ? statementKind : "UNCLEAR";
        }
        return hasValue ? "DOCUMENTED" : "EMPTY";
    }
}
