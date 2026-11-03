package kr.terre.domain.report.presentation;

import kr.terre.domain.disclosure.application.FrameworkService;
import kr.terre.domain.report.application.ReportItemQueryService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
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
	// 공시 기준 이름 · 판을 읽는 공시 도메인 공개 서비스(응답의 framework 칸을 채운다)
	private final FrameworkService frameworkService;

	/**
	 * @param org  컨설턴트 · 관리자가 고른 기업(기업 담당자는 쓰지 않는다)
	 * @param site 사업장 하나로 좁혀 볼 때 그 사업장 번호. 없으면 기업 전체
	 */
	@GetMapping
	public ReportSummaryResponse summary(@CurrentActor Actor actor, @RequestParam String framework,
			@RequestParam(required = false) Long org, @RequestParam(required = false) Long site) {
		// 1) 요약을 먼저 계산하고(없는 공시 기준 코드라도 근거항목이 0개인 요약이 나온다) 2) 공시 기준 이름·판을 찾아 합친다.
		// 등록되지 않은 공시 기준 코드면 이름·판을 채울 수 없으므로 여기서 404 로 거절한다.
		ReportItemQueryService.Summary summaryResult = reportItemQueryService.summary(actor, framework, org, site);
		return frameworkService.findAll().stream()
				.filter(f -> f.code().equals(framework))
				.findFirst()
				.map(f -> ReportSummaryResponse.of(f.code(), f.name(), f.version(), summaryResult))
				.orElseThrow(() -> new CustomException(ErrorCode.FRAMEWORK_NOT_FOUND));
	}
}
