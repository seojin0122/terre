package kr.terre.domain.site.presentation;

import jakarta.validation.Valid;
import java.util.List;
import kr.terre.domain.site.application.SiteService;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 사업장 목록 · 상세 · 등록 · 수정 · 삭제. 서비스에 위임만 하고 권한 · 업무 규칙은 서비스(AOP 포함)가 맡는다. */
@RestController
@RequestMapping("/api/v1/sites")
@RequiredArgsConstructor
public class SiteController {

	// 사업장 유스케이스.
	private final SiteService siteService;

	/** 목록. 200 과 내가 볼 수 있는 사업장 목록을 돌려준다. */
	@GetMapping
	public ResponseEntity<List<SiteResponse>> list(@CurrentActor Actor actor) {
		// 1) 서비스가 로그인한 사람이 볼 수 있는 사업장만 골라 준다 (권한 판단은 서비스가 한다)
		List<SiteResponse> responses = siteService.list(actor).stream()
				// 2) 사업장마다 응답으로 바꾼다 (영역 자체는 빼고 hasBoundary 만 알린다)
				.map(SiteResponse::from)
				.toList();
		// 3) 200 OK 로 답한다
		return ResponseEntity.ok(responses);
	}

	/** 상세. 200 과 영역(GeoJSON)까지 담긴 사업장을 돌려준다. */
	@GetMapping("/{id}")
	public ResponseEntity<SiteDetailResponse> get(@CurrentActor Actor actor, @PathVariable("id") long id) {
		// 1) 경로의 번호 id 의 사업장을 서비스에서 가져와 상세 응답으로 바꾼다 (없거나 남의 사업장이면 서비스가 404)
		SiteDetailResponse response = SiteDetailResponse.from(siteService.get(actor, id));
		// 2) 200 OK 로 답한다
		return ResponseEntity.ok(response);
	}

	/** 등록. 201 과 만들어진 사업장을 돌려준다. */
	@PostMapping
	public ResponseEntity<SiteResponse> register(@CurrentActor Actor actor, @Valid @RequestBody SiteRequest request) {
		// 1) 요청을 명령으로 바꿔 서비스에 맡기고, 결과를 응답으로 바꾼다 (영역 모양이 틀리면 toCommand 에서 400)
		SiteResponse response = SiteResponse.from(siteService.register(actor, request.toCommand()));
		// 2) 새로 만들었으므로 201 Created 로 답한다
		return ResponseEntity.status(HttpStatus.CREATED).body(response);
	}

	/** 수정. 200 과 바뀐 사업장을 돌려준다. */
	@PutMapping("/{id}")
	public ResponseEntity<SiteResponse> update(@CurrentActor Actor actor, @PathVariable("id") long id,
			@Valid @RequestBody SiteRequest request) {
		// 1) 경로의 번호 id 의 사업장을 요청 값으로 바꾸고, 결과를 응답으로 바꾼다
		SiteResponse response = SiteResponse.from(siteService.update(actor, id, request.toCommand()));
		// 2) 200 OK 로 답한다
		return ResponseEntity.ok(response);
	}

	/** 삭제. 204 로 본문 없이 답한다. */
	@DeleteMapping("/{id}")
	public ResponseEntity<Void> delete(@CurrentActor Actor actor, @PathVariable("id") long id) {
		// 1) 서비스가 지운다 (없거나 남의 사업장이면 404)
		siteService.delete(actor, id);
		// 2) 본문 없는 204 No Content 로 답한다
		return ResponseEntity.noContent().build();
	}
}
