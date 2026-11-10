package kr.terre.renewal.core;

import jakarta.validation.Valid;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import kr.terre.domain.assessment.presentation.HexMapController;
import kr.terre.domain.disclosure.application.OrgFrameworkSelectionService;
import kr.terre.domain.disclosure.presentation.FrameworkController;
import kr.terre.domain.map.presentation.DemTileController;
import kr.terre.domain.map.presentation.MapLayerController;
import kr.terre.domain.map.presentation.TileController;
import kr.terre.domain.member.application.OnboardingService;
import kr.terre.domain.member.model.UserType;
import kr.terre.domain.reference.presentation.DiagnosisReferenceController;
import kr.terre.domain.reference.presentation.IndustryController;
import kr.terre.domain.region.presentation.RegionController;
import kr.terre.domain.site.application.SiteService;
import kr.terre.domain.site.presentation.SiteDetails;
import kr.terre.domain.site.presentation.SiteDetailResponse;
import kr.terre.domain.site.presentation.SiteNearbyController;
import kr.terre.domain.site.presentation.SiteRequest;
import kr.terre.renewal.common.ApiException;
import kr.terre.renewal.security.Actor;
import kr.terre.renewal.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 리뉴얼의 읽기 모양만 변환한다. 인증·사업장 변경·공간 계산은 기존 팀 서비스를 사용한다. */
@RestController
@RequestMapping("/api/v1/renewal")
@RequiredArgsConstructor
public class RenewalCoreController {
    private final CurrentUser current;
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final Validator validator;
    private final SiteService sites;
    private final SiteNearbyController nearby;
    private final RegionController regions;
    private final MapLayerController layers;
    private final TileController tiles;
    private final DemTileController dem;
    private final DiagnosisReferenceController reference;
    private final IndustryController industries;
    private final HexMapController hex;
    private final FrameworkController frameworks;
    private final OrgFrameworkSelectionService selections;
    private final OnboardingService onboarding;

    @GetMapping("/me")
    public Map<String,Object> me() {
        long userId = current.userId();
        Map<String,Object> m = db.query("""
            SELECT m.id,m.email,m.name,m.role,m.status,m.org_id,m.user_type,m.onboarded_at,
                   o.name AS org_name,o.plan FROM member m LEFT JOIN organization o ON o.id=m.org_id WHERE m.id=?
            """, rs -> {
            if (!rs.next()) throw new ApiException(HttpStatus.UNAUTHORIZED,"계정을 찾을 수 없습니다");
            if ("DISABLED".equals(rs.getString("status"))) throw new ApiException(HttpStatus.FORBIDDEN,"사용이 중지된 계정입니다");
            Map<String,Object> v = new LinkedHashMap<>();
            v.put("id",rs.getLong("id")); v.put("email",rs.getString("email")); v.put("name",rs.getString("name"));
            v.put("role",rs.getString("role")); v.put("status",rs.getString("status"));
            v.put("onboarded",rs.getTimestamp("onboarded_at") != null);
            v.put("userType",userTypeLabel(rs.getString("user_type")));
            Long orgId=rs.getObject("org_id",Long.class);
            Map<String,Object> org=new LinkedHashMap<>();
            org.put("id",orgId);org.put("name",rs.getString("org_name"));org.put("plan",rs.getString("plan"));
            v.put("org",org);v.put("paywall",current.paywall());
            v.put("frameworks",orgId==null?List.of():db.queryForList("SELECT framework_code FROM org_framework WHERE org_id=? ORDER BY framework_code",String.class,orgId));
            return v;
        },userId);
        return m;
    }

    public record OnboardBody(String userType,List<String> frameworkCodes,boolean skipped) {}
    @PutMapping("/me/onboarding")
    public Map<String,Object> onboard(@RequestBody OnboardBody request) {
        if (request==null) throw new ApiException(HttpStatus.BAD_REQUEST,"첫 설정을 확인해 주세요");
        long id=current.userId();
        if (request.skipped()) onboarding.skip(id);
        else {
            if (request.frameworkCodes()==null || request.frameworkCodes().isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST,"공시 기준을 골라 주세요");
            onboarding.complete(id,parseUserType(request.userType()),request.frameworkCodes());
        }
        return me();
    }
    public record FrameworkBody(List<String> frameworks) {}
    @PutMapping("/me/frameworks")
    public Map<String,Object> frameworkChange(@RequestBody FrameworkBody body) {
        if (body==null) throw new ApiException(HttpStatus.BAD_REQUEST,"공시 기준을 골라 주세요");
        selections.change(current.actor().toNative(),body.frameworks()); return me();
    }
    @GetMapping("/frameworks")
    public List<Map<String,Object>> frameworks() {
        return frameworks.frameworks().stream().map(f->{
            Map<String,Object> m=map(f);
            m.put("indicator_count",db.queryForObject("SELECT count(*) FROM indicator WHERE framework_code=? AND active",Long.class,f.code()));
            return m;
        }).toList();
    }
    @GetMapping("/orgs")
    public List<Map<String,Object>> orgs() {
        if (!current.actor().isStaff()) throw new ApiException(HttpStatus.FORBIDDEN,"권한이 없습니다");
        return db.query("SELECT id,name,plan,contract_status FROM organization ORDER BY name,id",(rs,i)->{
            Map<String,Object> m=new LinkedHashMap<>();m.put("id",rs.getLong("id"));m.put("name",rs.getString("name"));
            m.put("plan",rs.getString("plan"));m.put("contractStatus",rs.getString("contract_status"));return m;
        });
    }

    @GetMapping("/sites")
    public List<Map<String,Object>> sites(@RequestParam(required=false) Long orgId) {
        Actor actor=current.actor();
        if(actor.isStaff()&&orgId==null) {
            var result=new ArrayList<Map<String,Object>>();
            for(Long target:db.queryForList("SELECT id FROM organization ORDER BY name,id",Long.class))
                result.addAll(sites.listForStaff(actor.toNative(),target).stream().map(v->siteMap(SiteDetails.from(v))).toList());
            return result;
        }
        return (actor.isStaff()?sites.listForStaff(actor.toNative(),orgId):sites.list(actor.toNative())).stream().map(v->siteMap(SiteDetails.from(v))).toList();
    }
    @GetMapping("/sites/{id}")
    public Map<String,Object> site(@PathVariable long id) {
        Actor a=current.actor();return siteMap(SiteDetailResponse.from(a.isStaff()?sites.getForStaff(a.toNative(),id):sites.get(a.toNative(),id)));
    }
    @PostMapping("/sites")
    public ResponseEntity<Map<String,Object>> createSite(@RequestBody Map<String,Object> body) {
        Actor a=current.actor();if(!a.isCorp())throw new ApiException(HttpStatus.FORBIDDEN,"기업 담당자만 사업장을 등록할 수 있습니다");
        var req=siteRequest(body,null);return ResponseEntity.status(HttpStatus.CREATED).body(siteMap(SiteDetails.from(sites.register(a.toNative(),req.toCommand()))));
    }
    @PutMapping("/sites/{id}")
    public Map<String,Object> updateSite(@PathVariable long id,@RequestBody Map<String,Object> body) {
        Actor a=current.actor();if(!a.isCorp())throw new ApiException(HttpStatus.FORBIDDEN,"기업 담당자만 사업장을 수정할 수 있습니다");
        var old=sites.get(a.toNative(),id);var req=siteRequest(body,old.site().scaleText());
        return siteMap(SiteDetails.from(sites.update(a.toNative(),id,req.toCommand())));
    }
    @DeleteMapping("/sites/{id}")
    @Transactional
    public ResponseEntity<Void> deleteSite(@PathVariable long id) {
        Actor actor=current.actor();
        if(!actor.isCorp())throw new ApiException(HttpStatus.FORBIDDEN,"기업 담당자만 사업장을 삭제할 수 있습니다");
        var owned=db.queryForList("SELECT id FROM site WHERE id=? AND org_id=? AND deleted_at IS NULL FOR UPDATE",Long.class,id,actor.orgId());
        if(owned.isEmpty())throw new ApiException(HttpStatus.NOT_FOUND,"사업장을 찾을 수 없습니다");
        boolean hasMaterials=Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM rnw_material WHERE site_id=?) OR EXISTS(SELECT 1 FROM site_material WHERE site_id=?)",Boolean.class,id,id));
        if(hasMaterials)throw new ApiException(HttpStatus.CONFLICT,"SITE_HAS_MATERIALS","이 사업장에 등록한 자료(숨긴 자료 포함)가 있어 삭제할 수 없습니다");
        sites.delete(actor.toNative(),id);return ResponseEntity.noContent().build();
    }
    @GetMapping("/sites/{id}/nearby")
    public Object nearby(@PathVariable long id) {return nearby.nearby(current.actor().toNative(),id).getBody();}
    @GetMapping("/sites/{id}/hex")
    public Object hex(@PathVariable long id) {return hex.params(current.actor().toNative(),id);}
    @PostMapping("/sites/{id}/hex")
    public Object hex(@PathVariable long id,@RequestBody HexMapController.Request request) {return hex.evaluate(current.actor().toNative(),id,request);}

    @GetMapping("/reference/diagnosis") public Object reference(){return reference.find().getBody();}
    @GetMapping("/reference/industries") public Object industries(@RequestParam(defaultValue="") String q){return industries.search(q).getBody();}
    @GetMapping("/reference/industries/{code}") public ResponseEntity<?> industry(@PathVariable String code){return industries.find(code);}
    @GetMapping("/layers") public Object layers(){return layers.layers().getBody();}
    @GetMapping("/regions") public Object regions(@RequestParam(defaultValue="") String q){return regions.search(q).getBody();}
    @GetMapping("/regions/list") public Object regionList(@RequestParam(required=false) String parent){return regions.children(parent).getBody();}
    @GetMapping("/regions/species") public Object regionSpecies(@RequestParam String codes){return regions.species(current.actor().toNative(),codes);}
    @GetMapping("/regions/summary") public Object regionSummary(@RequestParam String codes){return regionMap(regions.summary(current.actor().toNative(),codes).getBody());}
    @GetMapping("/regions/{code}") public Object region(@PathVariable String code){return regionMap(regions.detail(current.actor().toNative(),code).getBody());}
    @GetMapping("/tiles/{layer}/{z}/{x}/{y}.mvt") public Object tile(@PathVariable String layer,@PathVariable String z,@PathVariable String x,@PathVariable String y){return tiles.tile(layer,z,x,y);}
    @GetMapping("/tiles/dem/{z}/{x}/{y}.png") public Object dem(@PathVariable String z,@PathVariable String x,@PathVariable String y){return dem.tile(z,x,y);}

    @GetMapping("/meta")
    public Map<String,Object> meta() {
        Map<String,String> settings=new LinkedHashMap<>();db.query("SELECT key,value FROM app_setting",rs->{settings.put(rs.getString(1),rs.getString(2));});
        List<Double> radii=Arrays.stream(settings.getOrDefault("analysis.radii_km","1,5,10").split(",")).map(String::trim).map(Double::parseDouble).distinct().sorted().toList();
        Map<String,Object> priority=new LinkedHashMap<>();
        priority.put("firstMin",optionalNumber(settings,"priority.first_min"));priority.put("checkMin",optionalNumber(settings,"priority.check_min"));
        priority.put("noLocationFirstMin",optionalNumber(settings,"priority.no_location.first_min"));priority.put("noLocationCheckMin",optionalNumber(settings,"priority.no_location.check_min"));
        Map<String,Object> m=new LinkedHashMap<>();
        m.put("tableVersions",db.queryForList("SELECT kind,label FROM table_version WHERE active ORDER BY kind"));
        m.put("sources",db.queryForList("SELECT code,name,provider,license,as_of AS \"asOf\",used_for AS \"usedFor\",url FROM data_source ORDER BY sort,code"));
        m.put("thresholds",Map.of("priority",priority));m.put("analysis",Map.of("radiiKm",radii,"coreKm",number(settings,"analysis.core_radius_km",5)));
        m.put("userTypes",List.of("ESG 담당","환경 · 안전","경영기획 · 재무","기타"));return m;
    }

    private Map<String,Object> regionMap(Object value){
        Map<String,Object> m=map(value); List<?> codes=(List<?>)m.get("codes");
        if(codes!=null&&!codes.isEmpty()){
            String geometry=db.queryForObject("SELECT ST_AsGeoJSON(ST_UnaryUnion(ST_Collect(geom))) FROM admin_region WHERE code=ANY(string_to_array(?,','))",String.class,String.join(",",codes.stream().map(Object::toString).toList()));
            m.put("geometry",geometry==null?null:json.readTree(geometry));
        }
        Object sp=m.get("species");if(sp instanceof Map<?,?>){Map<String,Object>s=map(sp);s.put("dataAvailable","AVAILABLE".equals(s.get("status")));s.put("confidence","AVAILABLE".equals(s.get("status"))?"HIGH":"LOW");m.put("species",s);}
        if(m.get("protectedAreas") instanceof List<?> areas)m.put("protectedAreas",areas.stream().map(a->{var x=map(a);x.put("confidence","HIGH");return x;}).toList());
        return m;
    }
    private Map<String,Object> siteMap(Object value){
        Map<String,Object> m=map(value);long id=((Number)m.get("id")).longValue();String scale=(String)m.get("scaleText");
        m.put("scaleM2",parseScale(scale));if(parseScale(scale)!=null)m.put("scaleText",null);
        m.put("industryScheme",m.get("industryCode")==null?null:db.query("SELECT scheme FROM industry WHERE code=?",rs->rs.next()?rs.getString(1):null,m.get("industryCode")));m.put("energySourceName",m.get("energySource")==null?null:db.query("SELECT name FROM energy_source WHERE code=?",rs->rs.next()?rs.getString(1):null,m.get("energySource")));
        var latest=db.queryForList("SELECT id,created_at FROM assessment WHERE site_id=? ORDER BY created_at DESC,id DESC LIMIT 1",id);
        m.put("lastAssessmentId",latest.isEmpty()?null:latest.get(0).get("id"));m.put("lastAssessedAt",latest.isEmpty()?null:latest.get(0).get("created_at"));
        Long assessment=latest.isEmpty()?null:((Number)latest.get(0).get("id")).longValue();
        m.put("priorityRef",assessment==null?null:db.queryForObject("SELECT count(*) FROM issue_result WHERE assessment_id=? AND priority_group='REFERENCE'",Integer.class,assessment));
        m.put("topIssue",assessment==null?null:db.query("SELECT t.name FROM issue_result r JOIN issue_type t ON t.code=r.issue_code WHERE assessment_id=? AND priority_group<>'NOT_RELEVANT' ORDER BY rank LIMIT 1",rs->rs.next()?rs.getString(1):null,assessment));
        return m;
    }
    private SiteRequest siteRequest(Map<String,Object> body,String previousScale){
        Map<String,Object> converted=new LinkedHashMap<>(body);
        if(body.containsKey("scaleM2")&&body.get("scaleM2")!=null){
            BigDecimal scale;
            try {
                String text=body.get("scaleM2").toString();
                if(text.length()>200)throw new NumberFormatException();
                scale=new BigDecimal(text);
                if(scale.precision()>100||Math.abs((long)scale.scale())>100)throw new NumberFormatException();
            } catch(NumberFormatException ex) {throw new ApiException(HttpStatus.BAD_REQUEST,"규모를 숫자로 입력해 주세요");}
            if(scale.signum()<0)throw new ApiException(HttpStatus.BAD_REQUEST,"규모는 0 이상이어야 합니다");
            scale=scale.setScale(4,RoundingMode.HALF_UP);
            BigDecimal previous=parseScale(previousScale);
            converted.put("scaleText",previous!=null&&previous.compareTo(scale)==0?previousScale:scale.stripTrailingZeros().toPlainString()+" ㎡");
        }
        SiteRequest req=json.convertValue(converted,SiteRequest.class);var violations=validator.validate(req);
        if(!violations.isEmpty())throw new ApiException(HttpStatus.BAD_REQUEST,violations.iterator().next().getMessage());
        return req;
    }
    public static BigDecimal parseScale(String value){
        if(value==null||!value.matches("\\s*\\d+(?:\\.\\d+)?\\s*㎡\\s*"))return null;
        return new BigDecimal(value.replace("㎡","").trim());
    }
    @SuppressWarnings("unchecked") private Map<String,Object> map(Object o){return new LinkedHashMap<>(json.convertValue(o,Map.class));}
    private static Double optionalNumber(Map<String,String> settings,String key){String s=settings.get(key);return s==null?null:Double.valueOf(s);}
    private static double number(Map<String,String> settings,String key,double fallback){String s=settings.get(key);return s==null?fallback:Double.parseDouble(s);}
    private static String userTypeLabel(String v){if(v==null)return null;return switch(v){case "ESG"->"ESG 담당";case "ENV"->"환경 · 안전";case "PLANNING"->"경영기획 · 재무";default->"기타";};}
    private static UserType parseUserType(String v){if(v==null||v.isBlank())return null;return switch(v){case "ESG","ESG 담당"->UserType.ESG;case "ENV","환경 · 안전"->UserType.ENV;case "PLANNING","경영기획 · 재무"->UserType.PLANNING;case "OTHER","기타"->UserType.OTHER;default->throw new ApiException(HttpStatus.BAD_REQUEST,"담당 업무를 확인해 주세요");};}
}
