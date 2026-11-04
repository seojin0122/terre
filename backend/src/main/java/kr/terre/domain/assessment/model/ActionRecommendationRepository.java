package kr.terre.domain.assessment.model;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.terre.domain.assessment.model.ActionRecommendations.Recommendation;

/** 추천 결과의 행 저장과 진단 당시 고정값 조회. 속성을 현재 활동 표로 보충하지 않는다. */
public interface ActionRecommendationRepository {
    void save(long assessmentId, List<Recommendation> rows);
    Optional<Stored> find(long assessmentId);

    record Stored(long siteId, boolean recorded, List<Recommendation> recommendations,
            List<Map<String, Object>> issues, List<Map<String, Object>> tableVersions) {}
}
