package kr.terre.renewal.report.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 보고서 범위. 화면 응답과 내보내기 스냅샷에 같은 모양으로 들어간다.
 * 지도에 표시할 사업장(?site=, 내보내기의 siteId)과 다른 값이다. 이 값이 없는 예전 스냅샷을 사업장 보고서로 읽지 않는다.
 *
 * @param type              ORGANIZATION(기업 전체) · SITE(사업장 하나)
 * @param siteId            사업장 하나일 때 그 사업장
 * @param siteName          사업장 하나일 때 그 이름(내보낸 뒤 이름이 바뀌어도 스냅샷은 그대로다)
 * @param siteCount         범위에 든 사업장 수
 * @param currentAssessment 사업장 하나일 때 현재 입력과 맞는 진단이 있는지
 */
public record ReportScope(String type, @JsonInclude(JsonInclude.Include.NON_NULL) Long siteId,
                          @JsonInclude(JsonInclude.Include.NON_NULL) String siteName, int siteCount,
                          @JsonInclude(JsonInclude.Include.NON_NULL) Boolean currentAssessment) {

    public static final String ORGANIZATION = "ORGANIZATION";
    public static final String SITE = "SITE";

    public static ReportScope organization(int siteCount) {
        return new ReportScope(ORGANIZATION, null, null, siteCount, null);
    }

    public static ReportScope site(long siteId, String siteName, boolean currentAssessment) {
        return new ReportScope(SITE, siteId, siteName, 1, currentAssessment);
    }
}
