package kr.terre.domain.reference.presentation;

import kr.terre.domain.reference.application.CurrentReferenceVersions;
import kr.terre.domain.reference.application.EnergySourceQueryService;
import kr.terre.domain.reference.application.PressureTypeQueryService;
import kr.terre.domain.reference.model.CompanyTableKind;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 진단 입력 기준(압력·발전원 목록, 활성 대조표 버전) 조회. 서비스에 위임만 한다. 로그인한 사람이면 누구나 쓸 수 있다(SecurityConfig 의 anyRequest). */
@RestController
@RequestMapping("/api/v1/reference/diagnosis")
@RequiredArgsConstructor
public class DiagnosisReferenceController {

	// 발전원 조회 유스케이스.
	private final EnergySourceQueryService energySources;
	// 압력 종류 조회 유스케이스.
	private final PressureTypeQueryService pressureTypes;
	// 대조표 활성 버전 조회 유스케이스.
	private final CurrentReferenceVersions tableVersions;

	/** 진단 입력 기준(압력·발전원 목록, 업종-압력 대조표의 활성 버전)을 돌려준다. */
	@GetMapping
	public ResponseEntity<DiagnosisReferenceResponse> find() {
		var activeVersion = tableVersions.activeVersion(CompanyTableKind.INDUSTRY_PRESSURE).orElse(null);
		return ResponseEntity.ok(DiagnosisReferenceResponse.of(energySources.all(), pressureTypes.all(),
				CompanyTableKind.INDUSTRY_PRESSURE.name(), activeVersion));
	}
}
