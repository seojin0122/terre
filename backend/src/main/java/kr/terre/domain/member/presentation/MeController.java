package kr.terre.domain.member.presentation;

import kr.terre.domain.member.application.MeService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class MeController {

	private final MeService meService;

	@GetMapping
	public MeResponse me(@AuthenticationPrincipal Jwt jwt) {
		return MeResponse.from(meService.me(Long.parseLong(jwt.getSubject())));
	}
}
