package kr.terre.domain.reference.presentation;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import kr.terre.domain.reference.model.IndustryMatch;
import kr.terre.domain.reference.model.IndustryMatch.Isic;
import kr.terre.domain.reference.model.IndustryMapping;
import kr.terre.domain.reference.model.IndustryMappingStatus;

/**
 * 업종 검색 결과 한 줄 응답. frontend/src/lib/api.ts 의 IndustryHit 와 JSON 이름이 같다. 없는 값은 null 로 내려간다.
 * 기존 isicCodes/isicNames/multiIsic는 압력 버전의 ISIC4 근거다. 현재 ISIC5 후보는 industryMapping이다.
 *
 * @param isicCodes 국제 업종 코드들. 연결된 것이 없으면 null
 * @param isicNames 국제 업종 이름들(코드와 같은 순서). 연결된 것이 없으면 null
 * @param multiIsic 국제 업종이 2개 이상이면 true
 * @param encoreRows 기준 활동 수. 없으면 null
 * @param energyMode 발전원 처리 방식(auto · select · none). 없으면 null
 */
public record IndustryDetails(String code, String name, String isicCodes, String isicNames, boolean multiIsic,
		Integer encoreRows, String energyMode, List<Candidate> candidates, IndustryMappingStatus mappingStatus,
		String mappedCode, boolean requiresActivityDetail, Integer isicRevision, MappingDetails industryMapping) {

	public IndustryDetails {
		candidates = List.copyOf(candidates);
	}

	/** 후보 명칭은 쉼표를 포함할 수 있으므로 문자열을 나눠 재구성하지 않고 각각 제공한다. */
	public record Candidate(String code, String title) {}

	public record Provenance(long versionId, String label, String fileSha256, Map<String, String> sources) {
		public Provenance { sources = Map.copyOf(sources); }
	}

	public record MappingDetails(String edition, String status, String mappedCode, boolean requiresActivityDetail,
			List<Candidate> candidates, Provenance provenance) {
		public MappingDetails { candidates = List.copyOf(candidates); }
		private static MappingDetails from(IndustryMapping mapping, List<Candidate> candidates) {
			var source = mapping.provenance();
			return new MappingDetails(mapping.edition(), mapping.status().name(), mapping.mappedCode(),
					mapping.requiresActivityDetail(), candidates,
					new Provenance(source.versionId(), source.label(), source.fileSha256(), source.sources()));
		}
	}

	/** 검색에 걸린 업종을 응답으로 바꾼다. 국제 업종은 코드끼리 · 이름끼리 같은 순서로 ", " 로 잇고, 없으면 null. */
	public static IndustryDetails from(IndustryMatch match) {
		List<Isic> isics = match.isics();
		String codes = isics.isEmpty() ? null : isics.stream().map(Isic::code).collect(Collectors.joining(", "));
		String names = isics.isEmpty() ? null : isics.stream().map(Isic::name).collect(Collectors.joining(", "));
		var mapping = match.industryMapping();
		var candidates = mapping == null ? List.<Candidate>of()
				: mapping.candidates().stream().map(i -> new Candidate(i.code(), i.title())).toList();
		return new IndustryDetails(match.code(), match.name(), codes, names, isics.size() >= 2, match.encoreRows(),
				match.energyMode(), candidates, match.mappingStatus(), match.mappedCode(), match.requiresActivityDetail(),
				match.isicRevision(), mapping == null ? null : MappingDetails.from(mapping, candidates));
	}
}
