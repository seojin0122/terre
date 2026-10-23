package kr.terre.domain.disclosure.presentation;

import java.util.List;
import kr.terre.domain.disclosure.application.FrameworkService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/frameworks")
@RequiredArgsConstructor
public class FrameworkController {

	private final FrameworkService frameworkService;

	/** 고를 수 있는 공시 기준 목록. 정렬 순서(sort) 순이고 로그인한 사용자만 볼 수 있다. */
	@GetMapping
	public List<FrameworkResponse> frameworks() {
		// 1) 기준표의 모든 공시 기준을 받아 응답 DTO 로 바꿔 돌려준다
		return frameworkService.findAll().stream().map(FrameworkResponse::from).toList();
	}
}
