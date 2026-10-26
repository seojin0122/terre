package kr.terre.domain.site.infrastructure;

import java.util.List;
import java.util.Optional;
import kr.terre.domain.reference.application.IndustryQueryService;
import kr.terre.domain.site.model.EnergyMode;
import kr.terre.domain.site.model.IndustryCatalog;
import kr.terre.domain.site.model.IndustryIsic;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 업종 조회 포트의 구현(어댑터). 업종 표는 reference 도메인 소속이라 직접 읽지 않고,
 * reference 의 공개 서비스(IndustryQueryService)로만 묻는다. 업무 판단은 하지 않는다.
 */
@Component
@RequiredArgsConstructor
class ReferenceIndustryCatalog implements IndustryCatalog {

	// 업종 도메인(reference)의 공개 서비스
	private final IndustryQueryService industries;

	@Override
	public Optional<String> nameOf(String code) {
		return industries.nameOf(code);
	}

	@Override
	public EnergyMode energyModeOf(String code) {
		return EnergyMode.fromCode(industries.energyModeOf(code).orElse(null));
	}

	@Override
	public List<IndustryIsic> isicsOf(String code) {
		// reference 의 국제 업종 값을 사업장 도메인의 값으로 옮긴다
		return industries.isicsOf(code).stream().map(i -> new IndustryIsic(i.code(), i.name())).toList();
	}
}
