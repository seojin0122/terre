package kr.terre.domain.reference.model;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** 현재 ISIC5 후보와 그 후보를 적용한 자료. 기존 압력 근거와는 별개다. */
public record IndustryMapping(List<Candidate> candidates, Provenance provenance) {
    public IndustryMapping {
        var unique = new TreeMap<String, Candidate>();
        for (var candidate : candidates) {
            var previous = unique.putIfAbsent(candidate.code(), candidate);
            if (previous != null && !previous.equals(candidate)) {
                throw new IllegalArgumentException("같은 국제 업종 코드의 후보 정보가 다릅니다");
            }
        }
        candidates = List.copyOf(unique.values());
        if (provenance == null) throw new IllegalArgumentException("국제 업종 적용 근거가 필요합니다");
    }

    public String edition() { return "ISIC Rev.5"; }

    public IndustryMappingStatus status() {
        return candidates.isEmpty() ? IndustryMappingStatus.UNMAPPED
                : candidates.size() == 1 ? IndustryMappingStatus.AUTO_MAPPED : IndustryMappingStatus.REQUIRES_ACTIVITY_DETAIL;
    }

    public String mappedCode() { return status() == IndustryMappingStatus.AUTO_MAPPED ? candidates.get(0).code() : null; }

    public boolean requiresActivityDetail() { return status() == IndustryMappingStatus.REQUIRES_ACTIVITY_DETAIL; }

    public record Candidate(String code, String title) {}

    public record Provenance(long versionId, String label, String fileSha256, Map<String, String> sources) {
        public Provenance { sources = Map.copyOf(sources); }
    }
}
