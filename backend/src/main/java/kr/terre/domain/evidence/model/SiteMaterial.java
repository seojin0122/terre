package kr.terre.domain.evidence.model;

import java.time.LocalDate;
import java.time.OffsetDateTime;

/** 원본과 사업장 연결은 유지하고 보고서 자체의 범위를 따로 보존한다. */
public record SiteMaterial(long id, long orgId, long siteId, long uploadId, Type type,
        Integer reportYear, String surveyYearLabel, LocalDate referenceDate, String reportScope,
        Integer pageCount, long revision, OffsetDateTime createdAt, OffsetDateTime updatedAt) {
    public enum Type { POST_SURVEY, IBAT, WWF_BRF }

    public record Metadata(Type type, Integer reportYear, String surveyYearLabel,
            LocalDate referenceDate, String reportScope) {
        public Metadata {
            if (type == null || reportYear != null && (reportYear < 1 || reportYear > 9999)
                    || referenceDate != null && (referenceDate.getYear() < 1 || referenceDate.getYear() > 9999)
                    || surveyYearLabel != null && surveyYearLabel.length() > 300
                    || reportScope != null && reportScope.length() > 3000
                    || java.util.stream.Stream.of(surveyYearLabel, reportScope)
                            .anyMatch(value -> value != null && value.indexOf('\0') >= 0))
                throw new IllegalArgumentException("자료 유형·보고 연도·보고서 범위를 확인해 주세요.");
            if (type == Type.POST_SURVEY && (reportYear == null || reportScope == null || reportScope.isBlank()))
                throw new IllegalArgumentException("사후조사의 보고 연도와 보고서 범위를 적어 주세요.");
            if (type != Type.POST_SURVEY && referenceDate == null)
                throw new IllegalArgumentException("분석일 또는 내보낸 날짜를 적어 주세요.");
        }
    }
}
