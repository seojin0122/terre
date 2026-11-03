package kr.terre.domain.report.presentation;

import java.util.List;
import kr.terre.domain.report.application.ReportItemQueryService;
import kr.terre.domain.report.model.IndicatorFulfillment.Status;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 보고서 화면: 공시 기준 하나에 속한 근거항목 목록과 충족 판정(#59). 근거 입력 · 설명 완료 저장은 evidence 도메인의
 * ReportItemInputController(PUT .../evidence · .../explanation)가 맡는다.
 */
@RestController
@RequestMapping("/api/v1/report/items")
@RequiredArgsConstructor
public class ReportItemsController {

	private final ReportItemQueryService reportItemQueryService;

	/**
	 * @param org    컨설턴트 · 관리자가 고른 기업(기업 담당자는 쓰지 않는다)
	 * @param site   사업장 하나로 좁혀 볼 때 그 사업장 번호. 없으면 기업 전체
	 * @param status met · explained · unmet 중 하나로 거를 때. 없으면 전체
	 */
	@GetMapping
	public List<ReportItemResponse> items(@CurrentActor Actor actor, @RequestParam String framework,
			@RequestParam(required = false) Long org, @RequestParam(required = false) Long site,
			@RequestParam(required = false) String status) {
		return reportItemQueryService.items(actor, framework, org, site, statusOf(status)).stream()
				.map(ReportItemResponse::from)
				.toList();
	}

	private static Status statusOf(String status) {
		if (status == null) {
			return null;
		}
		return switch (status) {
			case "met" -> Status.FULFILLED;
			case "explained" -> Status.EXPLAINED;
			case "unmet" -> Status.OPEN;
			default -> throw new CustomException(ErrorCode.INVALID_REQUEST,
					"status 는 met · explained · unmet 중 하나여야 합니다.");
		};
	}
}
