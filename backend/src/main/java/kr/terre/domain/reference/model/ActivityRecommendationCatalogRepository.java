package kr.terre.domain.reference.model;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/** 지정한 이슈-활동 대조표 버전의 활동 속성을 읽는다. */
public interface ActivityRecommendationCatalogRepository {
    List<Entry> find(long versionId);
    Map<String, String> groupNames();
    record Entry(String activityCode, String issueCode, String name, String groupName, String mitigationStep,
            String difficulty, String effect, String ecosystem, String description, String execAvailable, BigDecimal fitScore) {}
}
