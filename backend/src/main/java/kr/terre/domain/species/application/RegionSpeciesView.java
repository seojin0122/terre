package kr.terre.domain.species.application;

import java.util.List;
import java.util.Map;
import kr.terre.domain.species.model.RegionSpecies;

/** 다른 도메인은 종 저장소·모델 대신 이 공개 조회 결과를 사용한다. */
public record RegionSpeciesView(Summary summary, List<Map<String,String>> cards, String photoStatus, String settingsStatus) {
    public record Summary(Long endangeredCount, Long grade1, Long grade2, Integer lastObservedYear,
                          String source, String note, String status) {}
    static RegionSpeciesView from(RegionSpecies result) {
        var s=result.summary();
        return new RegionSpeciesView(new Summary(s.endangeredCount(),s.grade1(),s.grade2(),s.lastObservedYear(),s.source(),s.note(),s.status().name()),
                result.cards().stream().map(RegionSpecies.VisibleCard::fields).toList(),result.photoStatus().name(),result.settingsStatus().name());
    }
}
