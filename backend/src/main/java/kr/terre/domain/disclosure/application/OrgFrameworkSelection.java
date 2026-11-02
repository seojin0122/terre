package kr.terre.domain.disclosure.application;

import kr.terre.domain.disclosure.model.Framework;

/** 다른 도메인에도 공개하는 기업의 공시 기준 항목. 내부 정렬값이나 도메인 규칙은 노출하지 않는다. */
public record OrgFrameworkSelection(String code, String name, String version) {

	static OrgFrameworkSelection from(Framework framework) {
		return new OrgFrameworkSelection(framework.code(), framework.name(), framework.version());
	}
}
