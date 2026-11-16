package kr.terre.renewal.report;

import java.util.Set;
import kr.terre.domain.disclosure.application.IndicatorInputService;
import kr.terre.domain.evidence.model.CorpEvidence;
import kr.terre.domain.evidence.model.EvidenceInputRepository;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.renewal.common.ApiException;
import kr.terre.renewal.material.MaterialService;
import kr.terre.renewal.report.dto.CorpInputRequest;
import kr.terre.renewal.report.dto.Coverage;
import kr.terre.renewal.report.dto.ExplanationRequest;
import kr.terre.renewal.security.Actor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Renewal contract adapter. Native evidence, verification, and upload ownership remain authoritative. */
@Service("renewalReportEvidenceInputService")
public class EvidenceInputService {
    public static final Set<String> EMISSION_CODES = Set.of("GRI101-101-6-c-1", "TNFD-C2.1-1", "TNFD-C2.4-1");
    private final kr.terre.domain.evidence.application.EvidenceInputService nativeInput;
    private final EvidenceInputRepository inputs;
    private final IndicatorInputService indicators;
    private final CoverageService coverage;
    private final SiteAccess sites;
    private final MaterialService materials;
    private final JdbcTemplate jdbc;
    public EvidenceInputService(kr.terre.domain.evidence.application.EvidenceInputService nativeInput,
            EvidenceInputRepository inputs, IndicatorInputService indicators, CoverageService coverage,
            SiteAccess sites, MaterialService materials, JdbcTemplate jdbc) {
        this.nativeInput=nativeInput; this.inputs=inputs; this.indicators=indicators; this.coverage=coverage;
        this.sites=sites; this.materials=materials; this.jdbc=jdbc;
    }

    @Transactional
    public Coverage saveCorpInput(Actor actor,long id,CorpInputRequest req,Long org,Long siteId) {
        long target=coverage.targetOrg(actor,org);
        var def=definition(id);
        Long scope=site(def,target,siteId);
        Long upload=req.uploadId(); // A selected replacement wins over an earlier remove-file checkbox.
        MaterialService.EvidenceFile material=null;
        if(req.materialFileId()!=null) {
            if(req.uploadId()!=null) throw invalid("근거 문서와 새 첨부 중 하나만 선택해 주세요.");
            material=materials.evidenceFile(actor,req.materialFileId());
            if(material.orgId()!=target || (scope!=null && material.siteId()!=scope)) throw invalid("같은 기업과 사업장의 문서를 선택해 주세요.");
            String code=indicators.listActive(def.frameworkCode()).stream().filter(i->i.id()==id).map(IndicatorInputService.ActiveIndicator::code).findFirst().orElse(null);
            if("POST_EIA".equals(material.kind()) && EMISSION_CODES.contains(code)) throw invalid("주변 환경 조사값은 오염물질 배출량 근거로 붙일 수 없습니다.");
            upload=material.uploadId();
        } else if(upload==null && !req.removing()) {
            upload=inputs.currentUploadId(target,scope,id).orElse(null);
        }
        nativeInput.saveEvidence(actor.toNative(),id,
                new kr.terre.domain.evidence.application.EvidenceInputService.EvidenceCommand(req.valueText(),req.valueNum(),req.unit(),upload),target,scope);
        if(req.removing() || req.uploadId()!=null || material!=null) {
            jdbc.update("DELETE FROM rnw_evidence_source WHERE org_id=? AND indicator_id=? AND site_key=coalesce(?::bigint,0)",target,id,scope);
        }
        if(material!=null) {
            String page=blank(req.pageRef());
            if(page!=null && page.length()>200) throw invalid("원문 위치는 200자 이내로 적어 주세요.");
            linkDocument(target, id, scope, material, page);
            jdbc.update("UPDATE evidence SET source_label=? WHERE org_id=? AND indicator_id=? AND coalesce(site_id,0)=coalesce(?::bigint,0) AND origin_key='manual'",
                    documentLabel(material, page, actor.name()),target,id,scope);
        } else if(!req.removing() && req.uploadId()==null) {
            // Editing text must retain the original document/page attribution along with its upload.
            var saved=jdbc.query("""
                    SELECT m.file_name,s.page_ref FROM rnw_evidence_source s JOIN rnw_material_file m ON m.id=s.material_file_id
                    WHERE s.org_id=? AND s.indicator_id=? AND s.site_key=coalesce(?::bigint,0) AND s.upload_id=?
                    """,(rs,n)->"문서 근거 ("+rs.getString(1)+(blank(rs.getString(2))==null?"":" · "+rs.getString(2))+", "+actor.name()+" 확인)",target,id,scope,upload);
            if(!saved.isEmpty()) jdbc.update("UPDATE evidence SET source_label=? WHERE org_id=? AND indicator_id=? AND coalesce(site_id,0)=coalesce(?::bigint,0) AND origin_key='manual'",label(saved.get(0)),target,id,scope);
        }
        return coverage.coverage(actor,target,def.frameworkCode(),null);
    }

    /** 분석 서비스에서 권한을 잠근 문서와 승인 후보의 저장을 한 트랜잭션으로 묶는다. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void insertApprovedCandidate(Actor actor, long indicatorId, CorpEvidence evidence,
                                        MaterialService.EvidenceFile file, int sourcePage) {
        String page = sourcePage + "쪽";
        if (!inputs.insertManualIfAbsent(file.orgId(), file.siteId(), indicatorId, evidence,
                documentLabel(file, page, actor.name()))) {
            throw new ApiException(HttpStatus.CONFLICT, "EVIDENCE_ALREADY_EXISTS", "이미 입력된 공시 근거가 있습니다.");
        }
        linkDocument(file.orgId(), indicatorId, file.siteId(), file, page);
    }

    private void linkDocument(long orgId, long indicatorId, Long siteId, MaterialService.EvidenceFile file, String page) {
        jdbc.update("""
                INSERT INTO rnw_evidence_source(org_id,indicator_id,site_key,material_file_id,upload_id,page_ref)
                VALUES(?,?,coalesce(?::bigint,0),?,?,?)
                """, orgId, indicatorId, siteId, file.fileId(), file.uploadId(), page);
    }

    private static String documentLabel(MaterialService.EvidenceFile file, String page, String confirmedBy) {
        return label("문서 근거 (" + file.fileName() + (page == null ? "" : " · " + page) + ", " + confirmedBy + " 확인)");
    }

    @Transactional
    public Coverage saveExplanation(Actor actor,long id,ExplanationRequest req,Long org,Long siteId) {
        long target=coverage.targetOrg(actor,org); var def=definition(id); Long scope=site(def,target,siteId);
        nativeInput.saveExplanation(actor.toNative(),id,new kr.terre.domain.evidence.application.EvidenceInputService.ExplanationCommand(
                req.kind(),req.reason(),req.plan(),req.estimateValue(),req.method(),req.assumption()),target,scope);
        return coverage.coverage(actor,target,def.frameworkCode(),null);
    }

    @Transactional
    public Coverage deleteExplanation(Actor actor,long id,Long org,Long siteId) {
        long target=coverage.targetOrg(actor,org); var def=definition(id); Long scope=site(def,target,siteId);
        jdbc.update("DELETE FROM indicator_explanation WHERE org_id=? AND indicator_id=? AND coalesce(site_id,0)=coalesce(?::bigint,0)",target,id,scope);
        return coverage.coverage(actor,target,def.frameworkCode(),null);
    }
    private IndicatorInputService.Definition definition(long id) {
        return indicators.activeDefinition(id).orElseThrow(()->new CustomException(ErrorCode.INDICATOR_NOT_FOUND));
    }
    private Long site(IndicatorInputService.Definition def,long org,Long site) {
        boolean perSite=def.siteScoped() && "corp".equals(def.evidenceRule());
        if(!perSite && site!=null) throw invalid("이 근거항목은 기업 공통으로 적습니다.");
        if(perSite && site==null) throw invalid("사업장을 골라 주세요.");
        if(site!=null && !sites.belongsToOrg(site,org)) throw new CustomException(ErrorCode.SITE_NOT_FOUND);
        return site;
    }
    private static String blank(String text){return text==null || text.isBlank()?null:text.trim();}
    private static String label(String text){return text.length()<=300?text:text.substring(0,299)+"…";}
    private static CustomException invalid(String message){return new CustomException(ErrorCode.INVALID_REQUEST,message);}
}
