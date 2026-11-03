package kr.terre.domain.site.infrastructure;

import java.util.Optional;
import kr.terre.domain.reference.application.IndustryQueryService;
import kr.terre.domain.site.model.EnergyMode;
import kr.terre.domain.site.model.IndustryCatalog;
import kr.terre.domain.site.model.IndustryClassification;
import kr.terre.domain.site.model.IndustryIsic;
import kr.terre.domain.site.model.IndustryMapping;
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
	public Optional<String> energySourceOf(String code) {
		return industries.energySourceOf(code);
	}

	@Override
	public Optional<IndustryClassification> classificationOf(String code) {
		return industries.classificationOf(code).map(classification -> {
			var mapping = classification.industryMapping();
			IndustryMapping current = null;
			if (mapping != null) {
				var source = mapping.provenance();
				current = new IndustryMapping(mapping.edition(), mapping.status(), mapping.mappedCode(),
						mapping.requiresActivityDetail(), mapping.candidates().stream()
								.map(candidate -> new IndustryMapping.Candidate(candidate.code(), candidate.title())).toList(),
						new IndustryMapping.Provenance(source.versionId(), source.label(), source.fileSha256(), source.sources()));
			}
			return new IndustryClassification(classification.pressureIsics().stream()
					.map(isic -> new IndustryIsic(isic.code(), isic.name())).toList(), current);
		});
	}
}
