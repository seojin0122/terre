package kr.terre.domain.disclosure.presentation;

import kr.terre.domain.disclosure.model.Framework;

/** GET /frameworks 의 항목. frontend/src/lib/api.ts 의 Framework 와 같다(version 은 화면의 부제용). */
public record FrameworkResponse(String code, String name, String version) {

	public static FrameworkResponse from(Framework framework) {
		return new FrameworkResponse(framework.code(), framework.name(), framework.version());
	}
}
