package kr.terre.domain.reference.presentation;

import kr.terre.domain.reference.application.EnergySourceQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 진단 입력 기준(발전원 목록 등) 조회. 서비스에 위임만 한다. 로그인한 사람이면 누구나 쓸 수 있다(SecurityConfig 의 anyRequest). */
@RestController
@RequestMapping("/api/v1/reference/diagnosis")
@RequiredArgsConstructor
public class DiagnosisReferenceController {

	// 발전원 조회 유스케이스.
	private final EnergySourceQueryService energySources;

	/** 진단 입력 기준을 돌려준다. 지금은 발전원 목록만 담는다. */
	@GetMapping
	public ResponseEntity<DiagnosisReferenceResponse> find() {
		return ResponseEntity.ok(DiagnosisReferenceResponse.of(energySources.all()));
	}
}
