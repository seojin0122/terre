package kr.terre.domain.species.model;

import java.util.List;
import java.util.Map;

/** 기업용 조회 결과에는 관측 좌표·거리·관측 횟수를 담는 칸 자체를 두지 않는다. */
public record RegionSpecies(Summary summary, List<VisibleCard> cards, PhotoStatus photoStatus, SpeciesCardPolicy.Status settingsStatus) {
    public RegionSpecies { cards = List.copyOf(cards); }
    public enum Status { NO_DATA, NO_RECORDS, AVAILABLE, LOCKED }
    public enum PhotoStatus { NO_DATA, AVAILABLE, HIDDEN }
    public record Summary(Long endangeredCount, Long grade1, Long grade2, Integer lastObservedYear,
                          String source, String note, Status status) {}
    public record VisibleCard(Map<String,Object> fields) {}
    public record Scope(boolean administrator, Long orgId, Long creatorId) {}
    public record Card(String ktsn, String koreanName, String scientificName, String taxonGroup, String grade,
                       String photoUrl, String photoCredit, String photoPage, Map<String,String> sourceFields) {
        public Card { sourceFields = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(sourceFields)); }
        public Card(String ktsn,String koreanName,String scientificName,String taxonGroup,String grade,
                    String photoUrl,String photoCredit,String photoPage) {
            this(ktsn,koreanName,scientificName,taxonGroup,grade,photoUrl,photoCredit,photoPage,Map.of());
        }
    }
    public record Observations(boolean datasetPresent, boolean matchingRecords, long total, long grade1,
                               long grade2, Integer lastYear, String source, List<Card> cards) {}
}
