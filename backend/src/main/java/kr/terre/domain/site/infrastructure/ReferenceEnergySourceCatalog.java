package kr.terre.domain.site.infrastructure;

import kr.terre.domain.reference.application.EnergySourceQueryService;
import kr.terre.domain.site.model.EnergySourceCatalog;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 발전원 조회 포트의 구현(어댑터). 발전원 표는 reference 도메인 소속이라 직접 읽지 않고,
 * reference 의 공개 서비스(EnergySourceQueryService)로만 묻는다. 업무 판단은 하지 않는다.
 */
@Component
@RequiredArgsConstructor
class ReferenceEnergySourceCatalog implements EnergySourceCatalog {

	// 발전원 도메인(reference)의 공개 서비스
	private final EnergySourceQueryService energySources;

	@Override
	public boolean exists(String code) {
		// 공개 서비스에 그대로 물어본다
		return energySources.exists(code);
	}
}
