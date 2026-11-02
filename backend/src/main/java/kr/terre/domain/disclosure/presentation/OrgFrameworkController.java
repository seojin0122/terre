package kr.terre.domain.disclosure.presentation;

import java.util.List;
import kr.terre.domain.disclosure.application.OrgFrameworkSelectionService;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 기업이 고른 공시 기준(org_framework)을 바꾸고 보는 API.
 * 바꾸기는 내 정보(/me) 아래, 보기는 보고서(/report) 아래 주소지만 둘 다 공시 기준 도메인의 일이라 여기에 둔다.
 */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class OrgFrameworkController {

	private final OrgFrameworkSelectionService selectionService;

	/** 보고서의 공시 기준 바꾸기(기업 담당자). 바뀐 목록을 정렬 순서(sort) 순으로 돌려준다. */
	@PutMapping("/me/frameworks")
	public List<FrameworkResponse> change(@CurrentActor Actor actor, @RequestBody OrgFrameworkChangeRequest request) {
		// 1) 요청한 사람과 받은 코드로 바꾸고 2) 바뀐 목록을 응답 DTO 로 바꿔 돌려준다
		return selectionService.change(actor, request.frameworkCodes()).stream()
				.map(FrameworkResponse::from)
				.toList();
	}

	/** 보고서에서 볼 기업의 공시 기준. 기업 담당자는 ?org= 와 상관없이 자기 기업, 컨설턴트 · 관리자는 ?org= 의 기업이다. */
	@GetMapping("/report/frameworks")
	public List<FrameworkResponse> frameworks(@CurrentActor Actor actor,
			@RequestParam(name = "org", required = false) Long org) {
		// 1) 볼 기업의 목록을 받아 2) 응답 DTO 로 바꿔 돌려준다
		return selectionService.frameworks(actor, org).stream()
				.map(FrameworkResponse::from)
				.toList();
	}
}
