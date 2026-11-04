package kr.terre.domain.report.presentation;

import kr.terre.domain.report.application.ReportItemQueryService;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 보고서 화면: 공시 기준 하나의 대응률 · 근거 3분류 비율(#84). 목록(GET /report/items, #59)과 같은 모집단을 센다. */
@RestController
@RequestMapping("/api/v1/report/summary")
@RequiredArgsConstructor
public class ReportSummaryController {

	private final ReportItemQueryService reportItemQueryService;

	/**
	 * @param org  컨설턴트 · 관리자가 고른 기업(기업 담당자는 쓰지 않는다)
	 * @param site 사업장 하나로 좁혀 볼 때 그 사업장 번호. 없으면 기업 전체
	 */
	@GetMapping
	public ReportSummaryResponse summary(@CurrentActor Actor actor, @RequestParam String framework,
			@RequestParam(required = false) Long org, @RequestParam(required = false) Long site) {
		// 없는 공시 기준 코드면 ReportItemQueryService.summary 가 FRAMEWORK_NOT_FOUND(404)로 거절한다.
		return ReportSummaryResponse.of(reportItemQueryService.summary(actor, framework, org, site));
	}
}
