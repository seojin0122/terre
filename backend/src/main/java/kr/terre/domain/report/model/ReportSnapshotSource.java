package kr.terre.domain.report.model;

import java.util.Map;

/**
 * 공통 보고서 판정(#59)·대응률(#84) 결과를 생성 시점으로 수집하는 경계.
 * siteId는 첨부 지도 맥락이며 집계는 기업 전체다. 유효 진단과 당시 근거만 포함한다.
 * 구현 전에는 빈 보고서를 반환하지 않고 내보내기를 준비 중으로 처리한다.
 */
public interface ReportSnapshotSource {
    Map<String, Object> capture(long orgId, String framework, Long siteId, Viewer viewer);

    /**
     * Optional report aggregation scope, independent of the map attachment's siteId.
     * Existing corporate-wide implementations keep their capture contract. A collector that has not implemented
     * site scoping must reject it instead of reading unrelated/private sites and filtering afterwards.
     */
    default Map<String,Object> captureScoped(long orgId,String framework,Long siteId,Viewer viewer,Long scopeSiteId) {
        if(scopeSiteId!=null) throw new UnsupportedOperationException("사업장 범위 보고서 수집을 지원하지 않습니다.");
        return capture(orgId,framework,siteId,viewer);
    }

    /** 요청에서 확인한 실제 사용자를 전달한다. 수집을 위해 관리자 권한을 만들어 내지 않는다. */
    record Viewer(long memberId, String role, Long orgId) {}
}
