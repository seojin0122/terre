package kr.terre.domain.assessment.model;

import java.util.List;
import java.util.Optional;

/** 진단용 실제 관측과 당시의 신뢰도를 저장·조회하는 포트. */
public interface SpeciesEvidenceRepository {
    String transactionId();
    Optional<String> regionAt(double lat, double lng);
    List<SpeciesEvidence.Observation> observations(SpeciesEvidence.Input input);
    /** 같은 트랜잭션에서 만든 미고정 진단에 한 번만 기록한다. */
    boolean saveFresh(long assessmentId, SpeciesEvidence evidence);
    Optional<Long> siteId(long assessmentId);
    Optional<Stored> find(long assessmentId);
    record Stored(long siteId, boolean recorded, SpeciesEvidence.Summary summary, List<SpeciesEvidence.Finding> species) {}
}
