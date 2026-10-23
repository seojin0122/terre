package kr.terre.domain.member.presentation;

import jakarta.validation.constraints.AssertTrue;
import java.util.List;
import kr.terre.domain.member.model.UserType;

/** PUT /me/onboarding 요청 본문. frontend/src/lib/api.ts 의 OnboardingRequest 와 같다. */
public record OnboardingRequest(UserType userType, List<String> frameworkCodes, boolean skipped) {

	/** 저장(skipped=false)이면 공시 기준이 하나 이상 있어야 한다. 건너뛰기는 값이 없어도 통과한다. */
	@AssertTrue(message = "공시 기준을 하나 이상 골라 주세요.")
	public boolean isFrameworkCodesValid() {
		// 1) 건너뛰기면 공시 기준을 검사하지 않고 통과(true)시킨다
		if (skipped) {
			return true;
		}
		// 2) 저장이면 frameworkCodes 가 null 이 아니고 비어 있지 않을 때만 true
		//    예: null 또는 [] 이면 false -> @Valid 가 MethodArgumentNotValidException(400)을 낸다
		return frameworkCodes != null && !frameworkCodes.isEmpty();
	}
}
