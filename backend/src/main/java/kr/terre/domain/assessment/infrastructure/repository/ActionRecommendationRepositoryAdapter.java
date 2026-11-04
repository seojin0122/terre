package kr.terre.domain.assessment.infrastructure.repository;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.terre.domain.assessment.infrastructure.entity.ActionRecommendationEntity;
import kr.terre.domain.assessment.infrastructure.entity.ActionRecommendationId;
import kr.terre.domain.assessment.model.ActionRecommendationRepository;
import kr.terre.domain.assessment.model.ActionRecommendations.Recommendation;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

@Repository
@RequiredArgsConstructor
class ActionRecommendationRepositoryAdapter implements ActionRecommendationRepository {
    private final AssessmentJpaRepository assessments;
    private final ActionRecommendationJpaRepository recommendations;
    private final ObjectMapper json;

    @Override
    public void save(long assessmentId, List<Recommendation> rows) {
        recommendations.saveAll(rows.stream().map(row -> ActionRecommendationEntity.builder()
                .id(new ActionRecommendationId(assessmentId, row.activityCode())).issueCode(row.issueCode())
                .rank(row.rank()).fitScore(row.fitScore()).build()).toList());
    }

    @Override
    public Optional<Stored> find(long assessmentId) {
        return assessments.findById(assessmentId).map(row -> {
            Map<String, Object> snapshot = row.getResultSnapshot();
            boolean recorded = snapshot != null && snapshot.get("recommendations") instanceof List<?>;
            List<Recommendation> frozen = recorded
                    ? Arrays.asList(json.convertValue(snapshot.get("recommendations"), Recommendation[].class)) : List.of();
            return new Stored(row.getSiteId(), recorded, frozen, maps(snapshot, "issues"), maps(snapshot, "tableVersions"));
        });
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> maps(Map<String, Object> snapshot, String key) {
        return snapshot != null && snapshot.get(key) instanceof List<?> rows ? (List<Map<String, Object>>) rows : List.of();
    }
}
