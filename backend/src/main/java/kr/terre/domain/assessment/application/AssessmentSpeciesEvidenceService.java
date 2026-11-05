package kr.terre.domain.assessment.application;

import java.math.BigDecimal;
import java.util.List;
import kr.terre.domain.assessment.model.SpeciesEvidence;
import kr.terre.domain.assessment.model.SpeciesEvidenceRepository;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.domain.species.application.CandidateApprovalService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.permission.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 진단 실행 트랜잭션이 준비→진단 INSERT→저장→결과 고정 순으로 사용하는 공개 경계다. */
@Service
@RequiredArgsConstructor
public class AssessmentSpeciesEvidenceService {
    private final SpeciesEvidenceRepository repository;
    private final CandidateApprovalService approvals;
    private final SiteAccess sites;

    @Transactional(propagation=Propagation.MANDATORY)
    public Prepared prepare(double lat, double lng, List<Integer> radiiM, int coreRadiusM) {
        requireDiagnosisTransaction();
        SpeciesEvidence.Input input;
        try { input = new SpeciesEvidence.Input(lat,lng,radiiM,coreRadiusM); }
        catch (IllegalArgumentException e) { throw new CustomException(ErrorCode.INVALID_REQUEST,e.getMessage()); }
        String region = repository.regionAt(lat,lng).orElse(null);
        var evidence = SpeciesEvidence.evaluate(input,region,repository.observations(input),approvals.approvedSpecies(region));
        return new Prepared(evidence,repository.transactionId());
    }

    @Transactional(propagation=Propagation.MANDATORY)
    public void save(long assessmentId, Prepared prepared) {
        requireDiagnosisTransaction();
        if (prepared == null || prepared.evidence() == null) throw new CustomException(ErrorCode.INVALID_REQUEST);
        if (!repository.transactionId().equals(prepared.transactionId())
                || !repository.saveFresh(assessmentId,prepared.evidence()))
            throw new CustomException(ErrorCode.SPECIES_EVIDENCE_CONFLICT);
    }

    @RequireRole({MemberRole.CORP,MemberRole.CONSULTANT,MemberRole.ADMIN})
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public View read(Actor actor, long assessmentId) {
        long siteId = repository.siteId(assessmentId).orElseThrow(() -> new CustomException(ErrorCode.ASSESSMENT_NOT_FOUND));
        sites.readPoint(actor,siteId);
        var stored = repository.find(assessmentId).orElseThrow(() -> new CustomException(ErrorCode.ASSESSMENT_NOT_FOUND));
        boolean hideDistance = actor.role() == MemberRole.CORP;
        return new View(stored.recorded() ? "RECORDED" : "UNRECORDED",stored.summary(),stored.species().stream()
                .map(s -> new Species(s.ktsn(),s.koreanName(),s.scientificName(),s.taxonGroup(),s.grade(),
                        hideDistance ? null : s.nearestM(),hideDistance ? null : s.withinRadiusM(),
                        s.source(),s.confidence(),s.verification().name())).toList());
    }

    /** 저장 당시 기준 반경의 보호종만 내보낸다. 원본 관측 좌표·거리와 현재 종 기준표는 사용하지 않는다. */
    @RequireRole({MemberRole.CORP,MemberRole.CONSULTANT,MemberRole.ADMIN})
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public ExportView exportView(Actor actor, long assessmentId, Integer coreRadiusM) {
        long siteId = repository.siteId(assessmentId).orElseThrow(() -> new CustomException(ErrorCode.ASSESSMENT_NOT_FOUND));
        sites.readPoint(actor, siteId);
        var stored = repository.find(assessmentId).orElseThrow(() -> new CustomException(ErrorCode.ASSESSMENT_NOT_FOUND));
        if (!stored.recorded() || coreRadiusM == null || coreRadiusM <= 0) return new ExportView("UNRECORDED", null);
        return new ExportView("RECORDED", stored.species().stream()
                .filter(s -> s.grade() != null && s.withinRadiusM() != null && s.withinRadiusM() <= coreRadiusM)
                .map(s -> new ExportSpecies(s.ktsn(), s.koreanName(), s.scientificName(), s.taxonGroup(), s.grade(),
                        s.source(), s.confidence(), s.verification().name())).toList());
    }

    public record ExportView(String snapshotStatus, List<ExportSpecies> species) {}
    public record ExportSpecies(String ktsn, String name, String scientificName, String taxonGroup, String grade,
            String source, String confidence, String verification) {}

    private static void requireDiagnosisTransaction() {
        Integer isolation = TransactionSynchronizationManager.getCurrentTransactionIsolationLevel();
        if (isolation == null || isolation < TransactionDefinition.ISOLATION_REPEATABLE_READ
                || TransactionSynchronizationManager.isCurrentTransactionReadOnly())
            throw new CustomException(ErrorCode.INVALID_REQUEST,"신뢰도 준비·저장은 같은 REPEATABLE_READ 진단 트랜잭션에서 호출해 주세요.");
    }

    public record View(String snapshotStatus, SpeciesEvidence.Summary summary, List<Species> species) {}
    public record Prepared(SpeciesEvidence evidence,String transactionId) {}
    public record Species(String ktsn,String koreanName,String scientificName,String taxonGroup,String grade,
                          BigDecimal nearestM,Integer withinRadiusM,String source,String confidence,String verification) {}
}
