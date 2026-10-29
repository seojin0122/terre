package kr.terre.domain.reference.presentation;

import java.util.List;
import kr.terre.domain.reference.application.IndustryQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** 업종(KSIC) 검색. 서비스에 위임만 한다. 로그인한 사람이면 누구나 쓸 수 있다(SecurityConfig 의 anyRequest). */
@RestController
@RequestMapping("/api/v1/reference/industries")
@RequiredArgsConstructor
public class IndustryController {

	// 업종 조회 유스케이스.
	private final IndustryQueryService industryQueryService;

	/** 저장한 KSIC로 재진입해도 검색과 같은 후보 전체와 미확정 상태를 돌려준다. */
	@GetMapping("/{code}")
	public ResponseEntity<IndustryDetails> find(@PathVariable("code") String code) {
		return ResponseEntity.of(industryQueryService.findByCode(code).map(IndustryDetails::from));
	}

	/** 검색. 200 과 최대 30개의 업종을 돌려준다. q 가 없거나 비어 있으면 빈 목록. */
	@GetMapping
	public ResponseEntity<List<IndustryDetails>> search(@RequestParam(name = "q", required = false) String q) {
		// 1) 서비스가 검색어를 다듬어 업종을 찾고 국제 업종을 묶어 준다
		List<IndustryDetails> responses = industryQueryService.search(q).stream()
				// 2) 결과마다 응답으로 바꾼다
				.map(IndustryDetails::from)
				.toList();
		// 3) 200 OK 로 답한다
		return ResponseEntity.ok(responses);
	}
}
