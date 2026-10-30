package kr.terre.domain.project.presentation;

import java.util.List;
import kr.terre.domain.project.application.ObservationService;
import kr.terre.domain.project.model.ObservationRepository;

/** 관측 원본은 직원 전용 프로젝트 API에서만 응답한다. */
final class ObservationResponses {
    private ObservationResponses() {}
    record Row(int uploadNo, int rowNo, String speciesName, String grade, String observedOn,
               Double lat, Double lng, boolean matched) {
        static Row from(ObservationRepository.Observation row) {
            return new Row(row.uploadNo(), row.rowNo(), row.speciesName(), row.grade(), row.displayDate(), row.lat(), row.lng(), row.matched());
        }
    }
    record Detail(ProjectResponse project, long records, long withCoordinates, long graded, List<Row> recent) {
        static Detail from(ObservationService.Detail value) {
            return new Detail(ProjectResponse.from(value.project()), value.counts().records(), value.counts().withCoordinates(),
                    value.counts().graded(), value.recent().stream().map(Row::from).toList());
        }
    }
    record Point(double lat, double lng, String speciesName, String grade, String observedOn) {
        static Point from(ObservationRepository.Observation row) {
            return new Point(row.lat(), row.lng(), row.speciesName(), row.grade(), row.displayDate());
        }
    }
    record Points(long withCoordinates, int limit, List<Point> points) {
        static Points from(ObservationService.Points value) {
            return new Points(value.withCoordinates(), value.limit(), value.points().stream().map(Point::from).toList());
        }
    }
    record RowError(int row, String reason) {}
    record Upload(boolean saved, int uploadNo, int rows, int withCoordinates, int withoutCoordinates, int graded,
                  int unmatched, List<RowError> errors, int errorCount, String code, String message) {
        static Upload from(ObservationService.Upload value) {
            return new Upload(value.saved(), value.uploadNo(), value.rows(), value.withCoordinates(), value.withoutCoordinates(),
                    value.graded(), value.unmatched(), value.errors().stream().map(e -> new RowError(e.row(), e.reason())).toList(),
                    value.errorCount(), value.saved() ? null : "INVALID_ROWS", value.saved() ? null : "CSV의 오류 행을 확인해 주세요.");
        }
    }
}
