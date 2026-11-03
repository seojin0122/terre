package kr.terre.domain.reference.model;

/** 발전원 하나(코드·이름). 진단 입력 기준 등 목록 조회에 쓴다. */
public record EnergySource(String code, String name) {}
