package kr.terre.renewal.admin.dto;

/** 기업 바꾸기: 플랜 · 실행 계약 상태. 바꿀 칸만 보낸다(null 은 그대로) */
public record AdminOrgUpdate(String plan, String contractStatus) {
}
