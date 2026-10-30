package kr.terre.domain.project.model;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** 프로젝트별 관측과 업로드 이력의 저장·조회 포트. */
public interface ObservationRepository {
    boolean lockProject(long projectId);
    Map<String, SpeciesMatch> matchNames(List<String> names);
    int nextUploadNo(long projectId);
    void insertAll(long projectId, int uploadNo, List<ObservationCsv.Row> rows, Map<String, SpeciesMatch> matches);
    void log(long projectId, long memberId, String fileName, long size, boolean saved, Integer rows, String message);
    Counts counts(long projectId);
    List<Observation> recent(long projectId, int limit);
    List<Observation> points(long projectId, int limit);
    record SpeciesMatch(String ktsn, String grade) {}
    record Counts(long records, long withCoordinates, long graded) {}
    record Observation(int uploadNo, int rowNo, String speciesName, String grade, LocalDate observedOn,
                       ObservationCsv.Precision precision, Double lat, Double lng, boolean matched) {
        public String displayDate() {
            String date = observedOn.toString();
            return switch (precision) { case DAY -> date; case MONTH -> date.substring(0, 7); case YEAR -> date.substring(0, 4); };
        }
    }
}
