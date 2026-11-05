package kr.terre.domain.evidence.model;

import java.util.List;
import java.util.Optional;

public interface SiteMaterialRepository {
    Optional<SiteMaterial> find(long id);
    Optional<SiteMaterial> findByUpload(long uploadId);
    List<SiteMaterial> list(long orgId, long siteId);
    boolean hasForOrg(long orgId);
    Optional<String> originalFingerprint(long materialId);
    SiteMaterial insert(long orgId, long siteId, long uploadId, SiteMaterial.Metadata metadata,
            Integer pageCount, long memberId);
    List<SurveySummary> summaries(long materialId);
    boolean replaceSummaries(long materialId, long expectedRevision, List<SurveySummary> rows, long memberId);
}
