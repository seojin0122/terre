package kr.terre.renewal.material;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import kr.terre.domain.evidence.application.EvidenceReportQueryService.EvidenceItem;
import kr.terre.renewal.material.MaterialViews.EvidenceLink;
import kr.terre.renewal.security.Actor;
import org.springframework.stereotype.Service;

/** 문서와 공시 화면에 같은 출처를 보여 주되 자료의 읽기 권한을 그대로 적용한다. */
@Service
public class MaterialEvidenceService {
    private final MaterialEvidenceRepository repository;

    public MaterialEvidenceService(MaterialEvidenceRepository repository) { this.repository = repository; }

    public record SourceKey(long indicatorId, Long siteId, long uploadId) {}
    public record Source(long indicatorId, Long siteId, long uploadId, long materialId, long materialFileId,
                         int materialRevisionNo, String pageRef) {
        public SourceKey key() { return new SourceKey(indicatorId, siteId, uploadId); }
    }

    public List<Source> sources(Actor actor, long orgId, String framework, List<EvidenceItem> readableEvidence) {
        if (!actor.isStaff() && (!actor.isCorp() || actor.orgId() == null || actor.orgId() != orgId)) return List.of();
        Set<SourceKey> shared = actor.isConsultant() ? readableEvidence.stream()
                .filter(e -> "manual".equals(e.originKey()) && e.siteId() != null && e.uploadId() != null)
                .map(e -> new SourceKey(e.indicatorId(), e.siteId(), e.uploadId()))
                .collect(Collectors.toSet()) : Set.of();
        return repository.sources(orgId, framework, null).stream()
                .filter(s -> actor.isConsultant() ? "DOCUMENT".equals(s.kind())
                        && shared.contains(new SourceKey(s.indicatorId(), s.siteId(), s.uploadId()))
                        : MaterialAccess.canRead(actor, orgId, s.kind()))
                .map(s -> new Source(s.indicatorId(), s.siteId(), s.uploadId(), s.materialId(), s.fileId(), s.revisionNo(), s.pageRef()))
                .toList();
    }

    /** 호출부에서 자료 본체의 존재와 권한을 확인한 뒤 그 자료의 모든 판에 있는 연결을 읽는다. */
    public List<EvidenceLink> links(Actor actor, MaterialRepository.MaterialHead material) {
        if (!MaterialAccess.canRead(actor, material.orgId(), material.kind())) return List.of();
        return repository.sources(material.orgId(), null, material.id()).stream()
                .map(s -> new EvidenceLink(s.indicatorId(), s.code(), s.name(), s.framework(), s.siteId(), s.siteName(), s.fileId(), s.pageRef()))
                .toList();
    }
}
