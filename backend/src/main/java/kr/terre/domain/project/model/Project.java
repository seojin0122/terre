package kr.terre.domain.project.model;

/** 고객 프로젝트와 프로젝트별 관측 집계. 마지막 기록월은 관측일 기준이다. */
public record Project(long id, long orgId, String orgName, String regionCode, String regionName,
                      String startMonth, String lastRecordMonth, long records) {
}
