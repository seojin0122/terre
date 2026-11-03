package kr.terre.domain.report.model;

import java.util.Map;

/**
 * 공통 보고서 판정(#59)·대응률(#84) 결과를 생성 시점으로 수집하는 경계.
 * siteId는 첨부 지도 맥락이며 집계는 기업 전체다. 유효 진단과 당시 근거만 포함한다.
 * 구현 전에는 빈 보고서를 반환하지 않고 내보내기를 준비 중으로 처리한다.
 */
public interface ReportSnapshotSource {
    Map<String, Object> capture(long orgId, String framework, Long siteId);
}
