package kr.terre.domain.site.model;

import java.util.List;
import java.util.Map;

/** 현재 국제 분류의 전체 후보와 그 후보를 제공한 적용 이력. 사업장 입력에는 저장하지 않는다. */
public record IndustryMapping(String edition, String status, String mappedCode, boolean requiresActivityDetail,
        List<Candidate> candidates, Provenance provenance) {
    public IndustryMapping {
        candidates = List.copyOf(candidates);
    }

    public record Candidate(String code, String title) {}

    public record Provenance(long versionId, String label, String fileSha256, Map<String, String> sources) {
        public Provenance {
            sources = Map.copyOf(sources);
        }
    }
}
