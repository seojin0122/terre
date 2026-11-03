package kr.terre.domain.reference.model;

/** 압력 종류 하나(코드·이름·자연 변화 동인). 압력 계산 결과가 아니라 진단 입력 기준이다. */
public record PressureType(String code, String name, String driver) {}
