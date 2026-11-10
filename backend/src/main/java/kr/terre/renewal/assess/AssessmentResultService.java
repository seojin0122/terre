package kr.terre.renewal.assess;

import java.time.OffsetDateTime;
import java.util.*;
import kr.terre.domain.assessment.application.AssessmentService;
import kr.terre.domain.assessment.application.AssessmentSpeciesEvidenceService;
import kr.terre.domain.assessment.presentation.AssessmentResponse;
import kr.terre.domain.reference.application.CurrentReferenceVersions;
import kr.terre.domain.setting.application.IssueAccessService;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.domain.site.application.SiteService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.renewal.security.Actor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/** Canonical response over native diagnosis snapshots; historical results are never recalculated. */
@Service("renewalAssessAssessmentResultService")
public class AssessmentResultService {
    private final AssessmentService assessments;
    private final AssessmentSpeciesEvidenceService species;
    private final SiteAccess sites;
    private final kr.terre.renewal.core.RenewalCoreController siteService;
    private final IssueAccessService access;
    private final CurrentReferenceVersions versions;
    private final JdbcTemplate db;
    private final ObjectMapper json;
    public AssessmentResultService(AssessmentService assessments,AssessmentSpeciesEvidenceService species,
            SiteAccess sites,kr.terre.renewal.core.RenewalCoreController siteService,IssueAccessService access,CurrentReferenceVersions versions,JdbcTemplate db,ObjectMapper json) {
        this.assessments=assessments;this.species=species;this.sites=sites;this.siteService=siteService;
        this.access=access;this.versions=versions;this.db=db;this.json=json;
    }
    public Map<String,Object> diagnose(long site,Actor actor){return view(assessments.saveAssessment(actor.toNative(),site),actor);}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Optional<Map<String,Object>> latest(long site,Actor actor){return assessments.latest(actor.toNative(),site).map(v->view(v,actor));}
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Map<String,Object> get(long id,Actor actor){return view(stored(id,actor),actor);}

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public List<Map<String,Object>> history(long site,Actor actor){
        long revision=sites.inputRevisionOf(actor.toNative(),site);
        Map<String,Long> active=versions.active();
        return db.query("SELECT id,created_at,summary::text,result_snapshot::text,table_versions::text,site_input_revision FROM assessment WHERE site_id=? ORDER BY id DESC",
                (rs,n)->{
                    var summary=map(rs.getString("summary"));var snapshot=map(rs.getString("result_snapshot"));var used=map(rs.getString("table_versions"));
                    Map<String,Object> row=new LinkedHashMap<>();row.put("id",rs.getLong("id"));row.put("createdAt",rs.getObject("created_at",OffsetDateTime.class).toString());
                    row.put("locationLevel",summary.get("locationLevel"));row.put("groupCounts",counts(rows(snapshot,"issues")));
                    row.put("tableLabels",rows(snapshot,"tableVersions").stream().map(v->v.get("label")).filter(Objects::nonNull).toList());
                    row.put("inputCurrent",Objects.equals(rs.getObject("site_input_revision",Long.class),revision));
                    row.put("referenceCurrent",used.entrySet().stream().allMatch(e->e.getValue() instanceof Number v && Objects.equals(active.get(e.getKey()),v.longValue())));
                    return row;
                },site);
    }
    private AssessmentService.AssessmentView stored(long id,Actor actor){
        return db.query("SELECT id,site_id,created_at,site_input_revision,input::text,summary::text,spatial::text,result_snapshot::text FROM assessment WHERE id=?",(rs,n)->{
            long site=rs.getLong("site_id"); long current=sites.inputRevisionOf(actor.toNative(),site);
            boolean stale=!Objects.equals(rs.getObject("site_input_revision",Long.class),current);
            return new AssessmentService.AssessmentView(id,rs.getObject("created_at",OffsetDateTime.class),stale,
                    stale?"사업장 입력이 바뀌어 지금 결과가 아닙니다.":null,sites.headerOf(actor.toNative(),site),
                    map(rs.getString("input")),map(rs.getString("summary")),map(rs.getString("spatial")),map(rs.getString("result_snapshot")));
        },id).stream().findFirst().orElseThrow(()->new CustomException(ErrorCode.ASSESSMENT_NOT_FOUND));
    }
    @SuppressWarnings("unchecked")
    private Map<String,Object> view(AssessmentService.AssessmentView stored,Actor actor){
        var selection=access.select(actor.toNative(),AssessmentResponse.issueAccessRows(stored));
        var safe=AssessmentResponse.from(stored,selection);
        Map<String,Object> out=new LinkedHashMap<>(json.convertValue(safe,Map.class));
        var snapshot=stored.resultSnapshot()==null?Map.<String,Object>of():stored.resultSnapshot();
        out.put("site",siteService.site(stored.site().id()));
        Map<String,Object> input=new LinkedHashMap<>(stored.input());
        input.put("industryName",safe.input().industryName());out.put("input",input);
        out.put("tableVersions",snapshot.getOrDefault("tableVersions",List.of()));
        Map<String,String> pressureVerification=new HashMap<>();
        db.query("SELECT pressure_code,verification FROM pressure_result WHERE assessment_id=?",rs->{pressureVerification.put(rs.getString(1),rs.getString(2));},stored.id());
        out.put("pressures",rows(snapshot,"pressures").stream().map(p->{
            Map<String,Object> row=new LinkedHashMap<>(p);row.put("verification",pressureVerification.getOrDefault(Objects.toString(p.get("code"),""),"PREDICTED"));return row;
        }).toList());
        Map<String,String> groups=new HashMap<>();
        db.query("SELECT code,name FROM priority_group",rs->{groups.put(rs.getString(1),rs.getString(2));});
        var issues=safe.issues().stream().filter(i->!"NOT_RELEVANT".equals(i.group())).map(i->{
            Map<String,Object> item=new LinkedHashMap<>(json.convertValue(i,Map.class));
            if(!i.locked()) {
                item.put("shortName",i.name());item.put("groupName",groups.get(i.group()));
                item.put("locationLevel",safe.summary().locationLevel());item.put("pressureLevelLabel",pressureLabel(rows(snapshot,"pressures"),i.pressureLevel()));
            }
            return item;
        }).toList();
        out.put("issues",issues);
        out.put("issueGroups",selection.context().limited()?selection.context().freeIssueGroups():null);
        out.put("legend",legend(stored.id()));
        out.put("settingsId",db.queryForObject("SELECT CASE WHEN settings IS NULL THEN NULL ELSE left(md5(settings::text),8) END FROM assessment WHERE id=?",String.class,stored.id()));
        out.put("protectedAreas",db.query("""
                SELECT ref_id,label,min(distance_m) AS distance_m,min(source) AS source,min(confidence) AS confidence,
                       min(verification) AS verification,jsonb_object_agg(coalesce(radius_m,0),overlap_area_m2)::text AS overlap
                FROM spatial_finding WHERE assessment_id=? AND kind='PROTECTED_AREA' GROUP BY ref_id,label ORDER BY min(distance_m)
                """,(rs,n)->{
                    Map<String,Object> row=new LinkedHashMap<>();
                    row.put("id",rs.getString("ref_id"));row.put("name",rs.getString("label"));row.put("distanceM",rs.getBigDecimal("distance_m"));
                    row.put("source",rs.getString("source"));row.put("confidence",rs.getString("confidence"));row.put("verification",rs.getString("verification"));row.put("overlapM2",map(rs.getString("overlap")));return row;
                },stored.id()));
        var found=species.read(actor.toNative(),stored.id());
        // Canonical chips use the same saved core-radius findings, not current taxonomy or description parsing.
        Map<String,Object> summary=new LinkedHashMap<>(json.convertValue(safe.summary(),Map.class));
        Integer core=safe.summary().coreRadiusM();
        if(safe.summary().endangeredWithinCore()!=null) {
            if("RECORDED".equals(found.snapshotStatus()) || safe.summary().endangeredWithinCore()>0) summary.put("speciesLayerAvailable",true);
            var coreFindings=species.exportView(actor.toNative(),stored.id(),core);
            if(coreFindings.species()!=null) {
                var names=coreFindings.species().stream().map(AssessmentSpeciesEvidenceService.ExportSpecies::name).filter(Objects::nonNull).toList();
                if(names.size()==safe.summary().endangeredWithinCore()) summary.put("endangeredSpecies",selection.context().limited()?names.stream().limit(3).toList():names);
            }
            if(found.summary()!=null)summary.put("speciesWithinCore",found.summary().speciesWithinCore());
        }
        out.put("summary",summary);
        out.put("species",found.species());
        out.put("speciesGradeBasis","RECORDED".equals(found.snapshotStatus())?"진단 당시 저장된 등급":"등급 기준 미기록");
        out.put("speciesGradeChanged",found.species().stream().anyMatch(s->!db.query("SELECT endangered_grade FROM species WHERE ktsn=?",(rs,n)->Objects.equals(rs.getString(1),s.grade()),s.ktsn()).stream().allMatch(Boolean::booleanValue)));
        List<Map<String,Object>> changes=new ArrayList<>();
        Map<String,Long> active=versions.active();
        for(var used:rows(snapshot,"tableVersions")) {
            String kind=Objects.toString(used.get("kind"),"");Object id=used.get("id");
            if(id instanceof Number n && active.get(kind)!=null && active.get(kind)!=n.longValue()) {
                Map<String,Object> c=new LinkedHashMap<>();c.put("kind",kind);c.put("usedLabel",used.get("label"));
                c.put("activeLabel",versions.allActive().stream().filter(v->kind.equals(v.kind())).map(v->v.label()).findFirst().orElse(null));changes.add(c);
            }
        }
        out.put("referenceChanges",changes);
        return out;
    }
    private Map<String,Object> legend(long id){
        Map<String,Object> out=new LinkedHashMap<>();
        out.put("pressureLevels",db.queryForList("SELECT code,label AS name,score FROM pressure_level ORDER BY sort"));
        out.put("locationLevels",db.queryForList("SELECT code,name,score,rule FROM location_level ORDER BY sort"));
        out.put("groups",db.queryForList("SELECT code,name,shown FROM priority_group ORDER BY sort"));
        var settings=map(db.queryForObject("SELECT settings::text FROM assessment WHERE id=?",String.class,id));
        Map<String,Object> rule=new LinkedHashMap<>();
        rule.put("firstMin",settings.get("priorityFirstMin"));rule.put("checkMin",settings.get("priorityCheckMin"));
        rule.put("noLocationFirstMin",settings.get("priorityNoLocationFirstMin"));rule.put("noLocationCheckMin",settings.get("priorityNoLocationCheckMin"));
        if(rule.values().stream().allMatch(Number.class::isInstance))out.put("rule",rule);
        return out;
    }
    private static String pressureLabel(List<Map<String,Object>> rows,String code){return rows.stream().filter(r->Objects.equals(code,r.get("level"))).map(r->Objects.toString(r.get("levelLabel"),code)).findFirst().orElse(code);}
    static Map<String,Long> counts(List<Map<String,Object>> issues){Map<String,Long> c=new LinkedHashMap<>();List.of("FIRST","CHECK","REFERENCE","INCALCULABLE").forEach(k->c.put(k,0L));issues.forEach(i->{String k=Objects.toString(i.get("group"),"");if(c.containsKey(k))c.put(k,c.get(k)+1);});return c;}
    @SuppressWarnings("unchecked") private static List<Map<String,Object>> rows(Map<String,Object> map,String key){return map.get(key) instanceof List<?> l?(List<Map<String,Object>>)l:List.of();}
    @SuppressWarnings("unchecked") private Map<String,Object> map(String value){return value==null?Map.of():json.readValue(value,Map.class);}
}
