package kr.terre.domain.reference.model;

/** 현재 데이터 출처 한 줄. 기준일은 자료마다 표현이 달라 저장된 문자열을 그대로 보존한다. */
public record DataSourceReference(String code, String name, String provider, String license, String asOf,
        String usedFor, String url, int sort) {}
