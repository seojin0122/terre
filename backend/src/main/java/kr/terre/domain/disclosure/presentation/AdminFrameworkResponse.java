package kr.terre.domain.disclosure.presentation;

import kr.terre.domain.disclosure.model.Framework;

/** 관리자 공시 기준 등록 · 수정 응답. 등록(수정)된 공시 기준 한 줄을 그대로 돌려준다. */
public record AdminFrameworkResponse(String code, String name, String version, int sort) {

	/** 도메인 객체 Framework 를 응답 DTO 로 바꾼다. */
	public static AdminFrameworkResponse from(Framework framework) {
		// 1) framework 의 code · name · version · sort 를 그대로 옮겨 응답을 만든다
		return new AdminFrameworkResponse(framework.code(), framework.name(), framework.version(), framework.sort());
	}
}
