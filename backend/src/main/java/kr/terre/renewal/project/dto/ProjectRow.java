package kr.terre.renewal.project.dto;

/**
 * 고객 프로젝트 한 줄: 고객사, 대상지(읍면동), 시작월, 마지막 기록월(관측 기록을 마지막으로 올린 달, 없으면 null), 관측 기록 수
 */
public record ProjectRow(long id, long orgId, String orgName, String regionCode, String regionName, String startMonth,
                         String lastRecordMonth, long records) {
}
