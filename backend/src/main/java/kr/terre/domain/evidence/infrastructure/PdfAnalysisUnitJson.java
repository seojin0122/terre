package kr.terre.domain.evidence.infrastructure;

import java.util.List;
import kr.terre.domain.evidence.model.PdfAnalysis;

/** 과거 저장값과 분석기 응답의 시도 횟수 누락은 인프라 경계에서 0으로 읽는다. */
public record PdfAnalysisUnitJson(int firstPage, int lastPage, List<Long> indicatorIds,
        PdfAnalysis.UnitStatus status, String errorCode, Integer attempts) {
    public static PdfAnalysisUnitJson from(PdfAnalysis.AnalysisUnit unit) {
        return new PdfAnalysisUnitJson(unit.firstPage(), unit.lastPage(), unit.indicatorIds(),
                unit.status(), unit.errorCode(), unit.attempts());
    }

    public PdfAnalysis.AnalysisUnit toModel() {
        return new PdfAnalysis.AnalysisUnit(firstPage, lastPage, indicatorIds, status, errorCode,
                attempts == null ? 0 : attempts);
    }
}
