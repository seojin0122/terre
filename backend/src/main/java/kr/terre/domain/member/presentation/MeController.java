package kr.terre.domain.member.presentation;

import jakarta.validation.Valid;
import kr.terre.domain.member.application.MeService;
import kr.terre.domain.member.application.OnboardingService;
import kr.terre.domain.member.model.Member;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class MeController {

	private final MeService meService;
	// 첫 설정(온보딩) 유스케이스. 이 컨트롤러가 /me 아래 경로를 모두 맡으므로 여기에 둔다.
	private final OnboardingService onboardingService;

	@GetMapping
	public MeResponse me(@AuthenticationPrincipal Jwt jwt) {
		return MeResponse.from(meService.me(Long.parseLong(jwt.getSubject())));
	}

	/** 첫 설정. 건너뛰기(skipped=true)와 저장을 같은 주소로 받아, 첫 설정을 마친 내 정보를 돌려준다. */
	@PutMapping("/onboarding")
	public MeResponse onboarding(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody OnboardingRequest request) {
		// 1) 로그인한 회원 번호를 토큰에서 꺼낸다
		long memberId = Long.parseLong(jwt.getSubject());
		// 2) 건너뛰기면 skip, 아니면 사용자 유형과 공시 기준을 저장한다(complete)
		Member member = request.skipped()
				? onboardingService.skip(memberId)
				: onboardingService.complete(memberId, request.userType(), request.frameworkCodes());
		// 3) 첫 설정을 마친 회원의 내 정보를 만들어 돌려준다
		return MeResponse.from(meService.profileOf(member));
	}
}
