package kr.terre.domain.evidence.application;

import kr.terre.domain.evidence.model.CompanyEvidenceReview;
import kr.terre.domain.evidence.model.SiteMaterialRepository;
import kr.terre.domain.evidence.model.SiteMaterial;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.domain.disclosure.application.IndicatorInputService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 신규 사업장 자료의 권한·모델 전달 정책. 미분류 기존 첨부에는 기존 계약을 적용한다. */
@Service
@RequiredArgsConstructor
public class MaterialAccessService {
    private final SiteMaterialRepository materials;
    private final SiteAccess sites;
    private final IndicatorInputService indicators;

    public boolean canReadUpload(Actor actor, long uploadId) {
        try { checkUploadRead(actor,uploadId); return true; }
        catch(CustomException inaccessible) { return false; }
    }

    public void checkEvidenceLink(Actor actor,long uploadId,Long siteId,long indicatorId) {
        checkUploadRead(actor,uploadId);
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
        materials.findByUpload(uploadId).ifPresent(material -> {
            if (!allowed(actor, material.orgId()) || !sites.belongsToOrg(material.siteId(), material.orgId()))
                throw new CustomException(ErrorCode.UPLOAD_NOT_FOUND);
        });
    }

    public void checkAnalysis(Actor actor, long uploadId) {
        checkUploadRead(actor, uploadId);
        if (materials.findByUpload(uploadId).filter(m -> m.type() != SiteMaterial.Type.POST_SURVEY).isPresent())
            throw new CustomException(ErrorCode.MATERIAL_ANALYSIS_NOT_ALLOWED);
    }

    /** 등록된 사후조사도 회사 검토에서는 요약표를 읽고, 원본 OCR은 명시적 요청에서만 실행한다. */
    public boolean automaticAnalysisAllowed(Actor actor, long uploadId) {
        checkUploadRead(actor, uploadId);
        return materials.findByUpload(uploadId).isEmpty();
    }

    public void checkCompanyStart(Actor actor, long orgId) {
        if (!allowed(actor, orgId) && materials.hasForOrg(orgId))
            throw new CustomException(ErrorCode.COMPANY_REVIEW_NOT_FOUND);
    }

    public void checkReviewRead(Actor actor, CompanyEvidenceReview review) {
        if (allowed(actor, review.orgId())) return;
        boolean privateSources = review.snapshot().sources().stream()
                .anyMatch(s -> "SITE_MATERIAL".equals(s.kind()) || "SURVEY_SUMMARY".equals(s.kind()));
        boolean privateDocuments = review.snapshot().documents().stream()
                .filter(d -> d.kind() == CompanyEvidenceReview.DocumentKind.UPLOAD)
                .anyMatch(d -> materials.findByUpload(d.id()).isPresent());
        if (privateSources || privateDocuments) throw new CustomException(ErrorCode.COMPANY_REVIEW_NOT_FOUND);
    }

    private static boolean allowed(Actor actor, long orgId) {
        return actor.role() == MemberRole.ADMIN || actor.role() == MemberRole.CORP
                && actor.orgId() != null && actor.orgId() == orgId;
    }
}
