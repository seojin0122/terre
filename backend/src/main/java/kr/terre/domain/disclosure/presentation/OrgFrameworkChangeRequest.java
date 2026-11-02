package kr.terre.domain.disclosure.presentation;

import java.util.List;

/**
 * PUT /me/frameworks 요청 본문. frontend/src/lib/api.ts 의 FrameworksRequest 와 같다.
 * 필드 이름과 검사 규칙은 첫 설정(PUT /me/onboarding)의 frameworkCodes 와 같다(하나 이상, 없는 코드는 400, 겹치면 한 번만).
 *
 * @param frameworkCodes 보고서에 반영할 공시 기준 코드들. 예: ["TNFD", "GRI101"]
 */
public record OrgFrameworkChangeRequest(List<String> frameworkCodes) {
}
