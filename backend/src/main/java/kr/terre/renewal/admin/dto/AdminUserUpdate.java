package kr.terre.renewal.admin.dto;

/** 계정 바꾸기. 바꿀 칸만 보낸다(null 은 그대로) */
public record AdminUserUpdate(String role, String status) {
}
