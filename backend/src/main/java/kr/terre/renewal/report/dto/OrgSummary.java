package kr.terre.renewal.report.dto;

/** 기업 이름과 요금제 (홈 화면·보고서 머리말) */
public record OrgSummary(long id, String name, String plan) {
}
