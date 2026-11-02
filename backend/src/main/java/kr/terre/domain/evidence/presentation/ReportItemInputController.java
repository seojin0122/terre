package kr.terre.domain.evidence.presentation;

import jakarta.validation.Valid;
import kr.terre.domain.evidence.application.EvidenceInputService;
import kr.terre.domain.evidence.application.EvidenceInputService.EvidenceCommand;
import kr.terre.domain.evidence.application.EvidenceInputService.ExplanationCommand;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 보고서 근거항목에 기업이 근거를 넣거나 못 채운 이유를 적는 API(#60).
 * {id} 는 근거항목(지표) 번호다. ?org= 는 직원이 고른 기업, ?site= 는 사업장별 근거항목의 사업장이다.
 */
@RestController
@RequestMapping("/api/v1/report/items")
@RequiredArgsConstructor
public class ReportItemInputController {

	private final EvidenceInputService evidenceInputService;

	/** 근거 입력(글 · 숫자 · 첨부 파일). 저장된 입력 상태를 돌려준다. */
	@PutMapping("/{id}/evidence")
	public ItemInputResponse evidence(@CurrentActor Actor actor, @PathVariable("id") long id,
			@Valid @RequestBody EvidenceInputRequest request,
			@RequestParam(name = "org", required = false) Long org,
			@RequestParam(name = "site", required = false) Long site) {
		// 1) 요청 값을 유스케이스 명령으로 옮겨 저장하고 2) 저장된 상태를 응답 DTO 로 바꿔 돌려준다
		EvidenceCommand command = new EvidenceCommand(request.valueText(), request.valueNum(), request.unit(),
				request.uploadId());
		return ItemInputResponse.from(evidenceInputService.saveEvidence(actor, id, command, org, site));
	}

	/** 못 채운 이유(해당 없음 · 측정 불가 · 추정값) 저장. 저장된 입력 상태를 돌려준다. */
	@PutMapping("/{id}/explanation")
	public ItemInputResponse explanation(@CurrentActor Actor actor, @PathVariable("id") long id,
			@Valid @RequestBody ExplanationInputRequest request,
			@RequestParam(name = "org", required = false) Long org,
			@RequestParam(name = "site", required = false) Long site) {
		// 1) 요청 값을 유스케이스 명령으로 옮겨 저장하고 2) 저장된 상태를 응답 DTO 로 바꿔 돌려준다
		ExplanationCommand command = new ExplanationCommand(request.kind(), request.reason(), request.plan(),
				request.estimateValue(), request.method(), request.assumption());
		return ItemInputResponse.from(evidenceInputService.saveExplanation(actor, id, command, org, site));
	}
}
