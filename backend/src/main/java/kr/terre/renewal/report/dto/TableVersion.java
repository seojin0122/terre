package kr.terre.renewal.report.dto;

/**
 * 지금 쓰는 대조표 판.
 *
 * @param kind  INDUSTRY_PRESSURE(업종-압력) · ISSUE_ACTIVITY(이슈-활동) 등
 * @param label 화면에 보이는 판 이름 (예: 기본 v1)
 * @param at    올린 때
 */
public record TableVersion(String kind, String label, String at) {
}
