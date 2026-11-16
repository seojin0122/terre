package kr.terre.domain.evidence.application;

import java.time.OffsetDateTime;
import kr.terre.domain.evidence.model.CompanyEvidenceReview;
import kr.terre.domain.evidence.model.SiteMaterialRepository;
import kr.terre.domain.evidence.model.SiteMaterial;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.domain.disclosure.application.IndicatorInputService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/** 신규 사업장 자료의 권한·모델 전달 정책. 미분류 기존 첨부에는 기존 계약을 적용한다. */
@Service
@RequiredArgsConstructor
public class MaterialAccessService {
    private final SiteMaterialRepository materials;
    private final SiteAccess sites;
    private final IndicatorInputService indicators;
    private final ObjectMapper json;
    private final org.springframework.beans.factory.ObjectProvider<kr.terre.renewal.material.RenewalMaterialPolicy> renewalPolicies;

    private kr.terre.renewal.material.RenewalMaterialPolicy renewal(){return renewalPolicies==null?null:renewalPolicies.getIfAvailable();}

    public boolean canReadUpload(Actor actor, long uploadId) {
        try { checkUploadRead(actor,uploadId); return true; }
        catch(CustomException inaccessible) { return false; }
    }

    public boolean canReadReportEvidence(Actor actor, long orgId, Long siteId, long indicatorId, long uploadId,
                                         OffsetDateTime evidenceUpdatedAt) {
        if (canReadUpload(actor, uploadId)) return true;
        var policy = renewal();
        return actor.role() == MemberRole.CONSULTANT && siteId != null && evidenceUpdatedAt != null
                && policy != null && materials.findByUpload(uploadId).isEmpty()
                && policy.canReadApprovedEvidence(actor, orgId, siteId, indicatorId, uploadId, evidenceUpdatedAt);
    }

    public void checkEvidenceLink(Actor actor,long uploadId,Long siteId,long indicatorId) {
        checkUploadRead(actor,uploadId);
        if(renewal()!=null) for(var material:renewal().of(uploadId)) {
            if(!"DOCUMENT".equals(material.kind())) {
                if(siteId==null || siteId!=material.siteId()) throw new CustomException(ErrorCode.SITE_NOT_FOUND);
                if(!"POST_EIA".equals(material.kind())) throw new CustomException(ErrorCode.MATERIAL_ANALYSIS_NOT_ALLOWED);
                var d=indicators.screeningDefinitions(java.util.List.of(indicatorId)).stream().findFirst().orElseThrow(()->new CustomException(ErrorCode.INDICATOR_NOT_FOUND));
                if(kr.terre.domain.evidence.model.CompanyReviewRules.requiresEmissionQuantity(d.framework(),d.code(),d.name(),d.requirements()))
                    throw new CustomException(ErrorCode.INVALID_REQUEST,"주변 환경 조사값을 오염물질 배출량으로 등록할 수 없습니다.");
            }
        }
        materials.findByUpload(uploadId).ifPresent(material -> {
            if(siteId==null || siteId!=material.siteId()) throw new CustomException(ErrorCode.SITE_NOT_FOUND);
            if(material.type()!=SiteMaterial.Type.POST_SURVEY)
                throw new CustomException(ErrorCode.MATERIAL_ANALYSIS_NOT_ALLOWED);
            var definition=indicators.screeningDefinitions(java.util.List.of(indicatorId)).stream().findFirst()
                    .orElseThrow(()->new CustomException(ErrorCode.INDICATOR_NOT_FOUND));
            if(kr.terre.domain.evidence.model.CompanyReviewRules.requiresEmissionQuantity(
                    definition.framework(),definition.code(),definition.name(),definition.requirements()))
                throw new CustomException(ErrorCode.INVALID_REQUEST,"주변 환경 조사값을 오염물질 배출량으로 등록할 수 없습니다.");
        });
    }

    public void checkUploadRead(Actor actor, long uploadId) {
        if(renewal()!=null && renewal().of(uploadId).stream().anyMatch(m -> !renewal().canRead(actor,m)))
            throw new CustomException(ErrorCode.UPLOAD_NOT_FOUND);
        materials.findByUpload(uploadId).ifPresent(material -> {
            if (!allowed(actor, material.orgId()) || !sites.belongsToOrg(material.siteId(), material.orgId()))
                throw new CustomException(ErrorCode.UPLOAD_NOT_FOUND);
        });
    }

    public void checkAnalysis(Actor actor, long uploadId) {
        checkUploadRead(actor, uploadId);
        if(renewal()!=null && renewal().of(uploadId).stream().anyMatch(m -> "IBAT".equals(m.kind()) || "WWF_BRF".equals(m.kind()) || m.archived()))
            throw new CustomException(ErrorCode.MATERIAL_ANALYSIS_NOT_ALLOWED);
        if (materials.findByUpload(uploadId).filter(m -> m.type() != SiteMaterial.Type.POST_SURVEY).isPresent())
            throw new CustomException(ErrorCode.MATERIAL_ANALYSIS_NOT_ALLOWED);
    }

    /** 등록된 사후조사도 회사 검토에서는 요약표를 읽고, 원본 OCR은 명시적 요청에서만 실행한다. */
    public boolean automaticAnalysisAllowed(Actor actor, long uploadId) {
        checkUploadRead(actor, uploadId);
        return materials.findByUpload(uploadId).isEmpty() && (renewal()==null || renewal().of(uploadId).stream().allMatch(m -> "DOCUMENT".equals(m.kind()) && !m.archived()));
    }

    public void checkCompanyStart(Actor actor, long orgId) {
        if (!allowed(actor, orgId) && (materials.hasForOrg(orgId) || renewal()!=null && renewal().hasForOrg(orgId)))
            throw new CustomException(ErrorCode.COMPANY_REVIEW_NOT_FOUND);
    }

    public void checkReviewRead(Actor actor, CompanyEvidenceReview review) {
        if (allowed(actor, review.orgId())) return;
        boolean privateSources = review.snapshot().sources().stream()
                .anyMatch(s -> java.util.List.of("SITE_MATERIAL", "SURVEY_SUMMARY", "SURVEY_EVIDENCE", "SURVEY_REPORT").contains(s.kind())
                        || !readableSourceReferences(actor,s));
        boolean privateDocuments = review.snapshot().documents().stream()
                .filter(d -> d.kind() == CompanyEvidenceReview.DocumentKind.UPLOAD)
                .anyMatch(d -> materials.findByUpload(d.id()).isPresent() || renewal()!=null && !renewal().of(d.id()).isEmpty());
        if (privateSources || privateDocuments) throw new CustomException(ErrorCode.COMPANY_REVIEW_NOT_FOUND);
    }

    private boolean readableSourceReferences(Actor actor,CompanyEvidenceReview.Source source) {
        if(!java.util.List.of("PAST_REPORT","REGISTERED_EVIDENCE").contains(source.kind())) return true;
        // 삭제 사업장도 과거 보고서에 남을 수 있어, 현재 목록 대신 당시 첨부 참조로 확인한다.
        try { return readableReferences(actor,json.readValue(source.content(),Object.class)); }
        catch(RuntimeException invalid) { return false; }
    }

    private boolean readableReferences(Actor actor,Object value) {
        if(value instanceof java.util.Map<?,?> map) {
            for(String key:java.util.List.of("uploadId","upload_id")) {
                Object id=map.get(key);
                if(id!=null) {
                    try {
                        long upload=new java.math.BigDecimal(id.toString()).longValueExact();
                        if(upload<=0 || !canReadUpload(actor,upload)) return false;
                    } catch(NumberFormatException | ArithmeticException invalid) { return false; }
                }
            }
            return map.values().stream().allMatch(item -> readableReferences(actor,item));
        }
        return !(value instanceof java.util.List<?> list) || list.stream().allMatch(item -> readableReferences(actor,item));
    }

    private static boolean allowed(Actor actor, long orgId) {
        return actor.role() == MemberRole.ADMIN || actor.role() == MemberRole.CORP
                && actor.orgId() != null && actor.orgId() == orgId;
    }
}
