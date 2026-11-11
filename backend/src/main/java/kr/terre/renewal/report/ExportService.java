package kr.terre.renewal.report;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import kr.terre.domain.report.application.ReportExportService;
import kr.terre.domain.report.application.ReportExportWorker;
import kr.terre.domain.report.model.ExportJob;
import kr.terre.domain.report.model.ReportExportStore;
import kr.terre.domain.report.model.ReportFormat;
import kr.terre.domain.setting.application.IssueAccessService;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.renewal.report.dto.ExportRequest;
import kr.terre.renewal.report.dto.ExportRow;
import kr.terre.renewal.report.dto.ExportStatus;
import kr.terre.renewal.security.Actor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Uses the existing durable export jobs/files, with the selected report scope frozen at request time. */
@Service("renewalReportExportService")
public class ExportService {
    private final ReportService reports;
    private final CoverageService coverage;
    private final ReportExportStore store;
    private final ReportExportService nativeExports;
    private final ReportExportWorker worker;
    private final Executor executor;
    private final TransactionTemplate transactions;
    private final IssueAccessService access;
    private final SiteAccess sites;
    public ExportService(ReportService reports,CoverageService coverage,ReportExportStore store,
            ReportExportService nativeExports,ReportExportWorker worker,
            @Qualifier("reportExportExecutor") Executor executor,
            @Qualifier("reportExportTransactions") TransactionTemplate transactions,IssueAccessService access,SiteAccess sites) {
        this.reports=reports;this.coverage=coverage;this.store=store;this.nativeExports=nativeExports;
        this.worker=worker;this.executor=executor;this.transactions=transactions;this.access=access;this.sites=sites;
    }
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public ExportStatus create(Actor actor,ExportRequest req,Long orgId) {
        long org=coverage.targetOrg(actor,orgId);
        if(access.context(actor.toNative()).limited()) throw new CustomException(ErrorCode.REPORT_EXPORT_PAYMENT_REQUIRED);
        ReportFormat format;
        try {format=ReportFormat.valueOf(req.format().trim().toUpperCase(java.util.Locale.ROOT));} catch(RuntimeException e){throw new CustomException(ErrorCode.INVALID_REQUEST,"PDF 또는 XLSX를 선택해 주세요.");}
        if(req.framework()==null || req.framework().isBlank()) throw new CustomException(ErrorCode.INVALID_REQUEST,"공시 기준을 선택해 주세요.");
        if(req.siteId()!=null && !sites.belongsToOrg(req.siteId(),org)) throw new CustomException(ErrorCode.SITE_NOT_FOUND);
        if(req.scopeSiteId()!=null && !sites.belongsToOrg(req.scopeSiteId(),org)) throw new CustomException(ErrorCode.SITE_NOT_FOUND);
        // 기업 공통 근거가 있어도 활성 사업장이 없으면 새 스냅샷과 작업을 만들지 않는다.
        if(sites.sitesOf(org).isEmpty()) throw new CustomException(ErrorCode.REPORT_EXPORT_NO_SITE);
        Long mapSite=req.scopeSiteId()!=null && !req.scopeSiteId().equals(req.siteId())?null:req.siteId();
        Map<String,Object> snapshot=reports.snapshot(actor,req.framework(),org,req.scopeSiteId(),mapSite);
        snapshot.put("schemaVersion",1);
        String image=mapSite==null?null:ExportMapImage.accept(req.mapImage());
        if(image!=null && format==ReportFormat.PDF) snapshot.put("mapImage",image);
        ExportJob job=store.create(org,actor.userId(),format,req.framework(),mapSite,snapshot);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization(){
            @Override public void afterCommit(){
                try {executor.execute(()->worker.build(job.id()));}
                catch(RuntimeException e){transactions.executeWithoutResult(tx->store.fail(job.id(),"보고서 생성 요청이 많습니다. 다시 요청해 주세요."));}
            }
        });
        return status(job);
    }
    public ExportStatus status(Actor actor,long id){return status(nativeExports.get(actor.toNative(),id));}
    public List<ExportRow> list(Actor actor,Long orgId){
        return nativeExports.list(actor.toNative(),orgId).stream().map(j->{
            Object raw=store.snapshot(j.id()).get("scope"); Map<?,?> scope=raw instanceof Map<?,?> m?m:Map.of();
            return new ExportRow(j.id(),j.framework(),j.format().name(),j.status().name(),j.message(),j.createdAt().toString(),
                    text(scope.get("type")),text(scope.get("siteName")));
        }).toList();
    }
    public ReportExportService.ExportFile file(Actor actor,long id){
        var file=nativeExports.download(actor.toNative(),id);
        var snapshot=store.snapshot(id);Object raw=snapshot.get("scope");
        if(!(raw instanceof Map<?,?> scope)) return file;
        String label="SITE".equals(scope.get("type"))?"사업장_"+text(scope.get("siteName")):"기업전체";
        label=label.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]","").replaceAll("\\s+","_");
        if(label.length()>60)label=label.substring(0,60);
        int dot=file.fileName().lastIndexOf('.');
        String name=dot<0?file.fileName()+"_"+label:file.fileName().substring(0,dot)+"_"+label+file.fileName().substring(dot);
        return new ReportExportService.ExportFile(file.content(),name,file.contentType());
    }
    private static ExportStatus status(ExportJob j){return new ExportStatus(j.id(),j.status().name(),j.format().name(),j.message());}
    private static String text(Object value){return value==null?null:value.toString();}
}
