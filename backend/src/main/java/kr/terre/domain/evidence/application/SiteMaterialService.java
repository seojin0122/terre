package kr.terre.domain.evidence.application;

import java.util.List;
import kr.terre.global.storage.AttachmentStore;
import kr.terre.domain.evidence.model.MaterialPdfReader;
import kr.terre.domain.evidence.model.MaterialTransactionFailure;
import kr.terre.domain.evidence.model.SiteMaterial;
import kr.terre.domain.evidence.model.SiteMaterialRepository;
import kr.terre.domain.evidence.model.SurveySummary;
import kr.terre.domain.evidence.model.UploadFileType;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.InputStreamSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
@Slf4j
public class SiteMaterialService {
    public record View(SiteMaterial material, List<SurveySummary> rows) {}
    private final UploadService uploads;
    private final SiteMaterialRepository materials;
    private final SiteAccess sites;
    private final AttachmentStore files;
    private final MaterialPdfReader pdf;
    private final TransactionTemplate transaction;
    private final MaterialTransactionFailure transactionFailure;

    public SiteMaterialService(UploadService uploads, SiteMaterialRepository materials, SiteAccess sites,
            AttachmentStore files, MaterialPdfReader pdf, PlatformTransactionManager transactions,MaterialTransactionFailure transactionFailure) {
        this.uploads=uploads;this.materials=materials;this.sites=sites;this.files=files;this.pdf=pdf;
        this.transaction=new TransactionTemplate(transactions);
        this.transactionFailure=transactionFailure;
    }

    /** PDF 쪽수. 세는 동안만 사본을 쥔다(오브젝트 저장에서는 캐시 사본이라 닫아야 정리된다). */
    private int pageCountOf(String storageKey) {
        try(var opened=files.open(storageKey)
                .orElseThrow(() -> new CustomException(ErrorCode.UPLOAD_NOT_FOUND))) {
            return pdf.pageCount(opened.path());
        }
    }

    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    public View register(Actor actor,long siteId,SiteMaterial.Metadata metadata,
            String fileName,long sizeBytes,InputStreamSource content) {
        if(actor.role()!=MemberRole.CORP || actor.orgId()==null) throw new CustomException(ErrorCode.FORBIDDEN);
        long orgId=sites.orgIdOf(actor,siteId);
        String extension=UploadFileType.extension(fileName==null?"":fileName.trim());
        if(metadata==null || metadata.type()==SiteMaterial.Type.POST_SURVEY && !extension.equals("pdf")
                || metadata!=null && metadata.type()!=SiteMaterial.Type.POST_SURVEY && !List.of("pdf","xlsx").contains(extension))
            throw new CustomException(ErrorCode.UPLOAD_TYPE_INVALID);
        var prepared=uploads.stage(actor,fileName,sizeBytes,content);
        boolean keepFile=false;
        boolean[] writesComplete={false};
        long[] newUploadId={0};
        try {
            Integer pageCount=extension.equals("pdf")?pageCountOf(prepared.stored().storagePath()):null;
            // execute는 커밋을 마친 뒤 반환한다. 실패는 확정 롤백과 결과 불명을 구분한다.
            var material=transaction.execute(status -> {
                if(!sites.belongsToOrg(siteId,orgId)) throw new CustomException(ErrorCode.SITE_NOT_FOUND);
                var upload=uploads.persist(actor,prepared);
                newUploadId[0]=upload.id();
                var saved=materials.insert(orgId,siteId,upload.id(),metadata,pageCount,actor.memberId());
                writesComplete[0]=true;
                return saved;
            });
            keepFile=true;
            return new View(material,List.of());
        } catch(RuntimeException | Error failure) {
            if(writesComplete[0]) {
                keepFile=true;
                if(transactionFailure.rollbackConfirmed(failure)) keepFile=false;
                else log.warn("자료 커밋 결과가 불명확해 원본 파일을 보존합니다. uploadId={}",newUploadId[0]);
            }
            throw failure;
        } finally { if(!keepFile) cleanupFailedRegistration(prepared,newUploadId[0]); }
    }

    private void cleanupFailedRegistration(UploadService.Prepared prepared,long uploadId) {
        if(uploadId!=0) {
            try {
                // 이미 등록된 원본을 지우지 않도록 정리 전에 한 번 더 확인한다.
                if(materials.findByUpload(uploadId).isPresent()) return;
            } catch(RuntimeException uncertain) {
                log.warn("신규 자료 등록 결과를 확인하지 못해 원본 파일을 보존합니다.");
                return;
            }
        }
        uploads.discard(prepared);
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public View read(Actor actor,long id) {
        var material=authorized(actor,id);
        return new View(material,materials.summaries(id));
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public List<View> list(Actor actor,long siteId) {
        allowedRole(actor);
        long orgId=sites.orgIdOf(actor,siteId);
        return materials.list(orgId,siteId).stream().map(m -> new View(m,materials.summaries(m.id()))).toList();
    }

    public View replaceSummary(Actor actor,long id,long revision,List<SurveySummary> rows) {
        var material=authorized(actor,id);
        if(material.type()!=SiteMaterial.Type.POST_SURVEY || revision<0 || rows==null || rows.size()>1000
                || rows.stream().anyMatch(r -> r==null || material.pageCount()==null || r.sourcePage()>material.pageCount()))
            throw new CustomException(ErrorCode.INVALID_REQUEST,"사후조사 요약표와 원본 쪽을 확인해 주세요.");
        // 사라진 원본을 근거로 새 내용을 등록하지 않는다. 과거 요약·승인은 그대로 조회한다.
        var source=uploads.download(actor,material.uploadId());
        try {
            String original=materials.originalFingerprint(id).orElseThrow(() -> new CustomException(ErrorCode.UPLOAD_NOT_FOUND));
            if(!original.equals(files.fingerprint(source.path()))) throw new CustomException(ErrorCode.UPLOAD_NOT_FOUND);
        } catch(java.io.IOException e) { throw new CustomException(ErrorCode.UPLOAD_NOT_FOUND); }
        return transaction.execute(status -> {
            if(!sites.belongsToOrg(material.siteId(),material.orgId())) throw new CustomException(ErrorCode.SITE_NOT_FOUND);
            if(!materials.replaceSummaries(id,revision,List.copyOf(rows),actor.memberId()))
                throw new CustomException(ErrorCode.MATERIAL_CONFLICT);
            return new View(materials.find(id).orElseThrow(),materials.summaries(id));
        });
    }

    private SiteMaterial authorized(Actor actor,long id) {
        allowedRole(actor);
        var m=materials.find(id).orElseThrow(() -> new CustomException(ErrorCode.UPLOAD_NOT_FOUND));
        if(actor.role()==MemberRole.CORP && (actor.orgId()==null || actor.orgId()!=m.orgId())
                || !sites.belongsToOrg(m.siteId(),m.orgId())) throw new CustomException(ErrorCode.UPLOAD_NOT_FOUND);
        return m;
    }

    private static void allowedRole(Actor actor) {
        if(actor.role()!=MemberRole.CORP && actor.role()!=MemberRole.ADMIN)
            throw new CustomException(ErrorCode.UPLOAD_NOT_FOUND);
    }
}
