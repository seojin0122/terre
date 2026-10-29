package kr.terre.domain.reference.application;

import java.util.List;
import java.util.Map;
import kr.terre.domain.reference.model.IndustryMatch;
import kr.terre.domain.reference.model.IndustryMapping;

/** 다른 도메인이 압력 근거와 현재 분류 연결을 한 번에 읽는 공개 조회 값. */
public record IndustryClassificationView(List<Isic> pressureIsics, IndustryMappingView industryMapping) {
    public IndustryClassificationView {
        pressureIsics = List.copyOf(pressureIsics);
    }

    public record Isic(String code, String name) {}

    public record IndustryMappingView(String edition, String status, String mappedCode,
            boolean requiresActivityDetail, List<Candidate> candidates, Provenance provenance) {
        public IndustryMappingView {
            candidates = List.copyOf(candidates);
        }
    }

    public record Candidate(String code, String title) {}

    public record Provenance(long versionId, String label, String fileSha256, Map<String, String> sources) {
        public Provenance {
            sources = Map.copyOf(sources);
        }
    }

    static IndustryClassificationView from(IndustryMatch match) {
        IndustryMapping mapping = match.industryMapping();
        IndustryMappingView view = null;
        if (mapping != null) {
            var source = mapping.provenance();
            view = new IndustryMappingView(mapping.edition(), mapping.status().name(), mapping.mappedCode(),
                    mapping.requiresActivityDetail(), mapping.candidates().stream()
                            .map(candidate -> new Candidate(candidate.code(), candidate.title())).toList(),
                    new Provenance(source.versionId(), source.label(), source.fileSha256(), source.sources()));
        }
        return new IndustryClassificationView(match.isics().stream()
                .map(isic -> new Isic(isic.code(), isic.name())).toList(), view);
    }
}
