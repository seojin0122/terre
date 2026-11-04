package kr.terre.domain.reference.application;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import kr.terre.domain.reference.model.ActivityRecommendationCatalogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 진단 도메인이 기준정보 내부 구현 대신 쓰는 활동 대조표 공개 경계다. */
@Service
@RequiredArgsConstructor
public class ActivityRecommendationCatalog {
    private final ActivityRecommendationCatalogRepository repository;

    @Transactional(readOnly = true)
    public List<Link> links(long versionId) {
        return repository.find(versionId).stream().map(row -> new Link(row.activityCode(), row.issueCode(), row.name(),
                row.groupName(), row.mitigationStep(), row.difficulty(), row.effect(), row.ecosystem(),
                row.description(), row.execAvailable(), row.fitScore())).toList();
    }

    @Transactional(readOnly = true)
    public Map<String, String> groupNames() { return repository.groupNames(); }

    public record Link(String activityCode, String issueCode, String name, String groupName, String mitigationStep,
            String difficulty, String effect, String ecosystem, String description, String execAvailable, BigDecimal fitScore) {}
}
