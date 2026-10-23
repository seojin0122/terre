package kr.terre.domain.disclosure.model;

/** 공시 기준(예: TNFD, GRI 101). 기준표(framework)의 한 줄이다. */
public record Framework(String code, String name, String version, int sort) {
}
