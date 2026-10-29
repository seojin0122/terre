package kr.terre.domain.site.presentation;

import java.util.List;
import java.util.Map;
import kr.terre.domain.site.model.IndustryMapping;

/** 사업장 응답의 현재 ISIC5 후보와 적용 출처. 기존 ISIC4 압력 참고 필드와 구분한다. */
public record IndustryMappingDetails(String edition, String status, String mappedCode,
        boolean requiresActivityDetail, List<Candidate> candidates, Provenance provenance) {
    public record Candidate(String code, String title) {}
    public record Provenance(long versionId, String label, String fileSha256, Map<String, String> sources) {}

    static IndustryMappingDetails from(IndustryMapping mapping) {
        if (mapping == null) {
            return null;
        }
        var source = mapping.provenance();
        return new IndustryMappingDetails(mapping.edition(), mapping.status(), mapping.mappedCode(),
                mapping.requiresActivityDetail(), mapping.candidates().stream()
                        .map(candidate -> new Candidate(candidate.code(), candidate.title())).toList(),
                new Provenance(source.versionId(), source.label(), source.fileSha256(), source.sources()));
    }
}
