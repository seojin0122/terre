package kr.terre.domain.reference.application;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import kr.terre.domain.reference.model.IndustryMatch;
import kr.terre.domain.reference.model.IndustryMatch.Isic;
import kr.terre.domain.reference.model.IndustryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 업종 조회 유스케이스. 다른 도메인(사업장 등)은 업종 표를 직접 읽지 않고 이 서비스로 묻는다. */
@Service
@RequiredArgsConstructor
public class IndustryQueryService {

	/** 업종 검색 한 번에 돌려주는 최대 개수 */
	private static final int SEARCH_LIMIT = 30;

	private final IndustryRepository industries;

	/** 업종 코드(KSIC)에 해당하는 업종 이름. 없는 코드면 빈 Optional. */
	public Optional<String> nameOf(String code) {
		return industries.findNameByCode(code);
	}

	/** 업종의 발전원 처리 방식(auto · select · none). 지정되지 않았으면 빈 Optional. */
	public Optional<String> energyModeOf(String code) {
		return industries.findEnergyModeByCode(code);
	}

	/** 검색어에 맞는 업종을 찾는다(최대 30개). 검색어가 비어 있으면 찾지 않고 빈 목록을 돌려준다. */
	public List<IndustryHit> search(String keyword) {
		// 1) 검색어가 없거나 공백뿐이면 저장소에 묻지 않고 빈 목록
		if (keyword == null || keyword.isBlank()) {
			return List.of();
		}
		// 2) 앞뒤 공백을 지운 검색어로 최대 30개를 찾아, 결과마다 국제 업종을 한 문자열로 묶는다
		return industries.search(keyword.trim(), SEARCH_LIMIT).stream()
				.map(IndustryQueryService::toHit)
				.toList();
	}

	/** 업종 한 건을 검색 결과 한 줄로 바꾼다. 국제 업종은 코드끼리 · 이름끼리 같은 순서로 ", " 로 잇고, 없으면 null. */
	private static IndustryHit toHit(IndustryMatch match) {
		List<Isic> isics = match.isics();
		String codes = isics.isEmpty() ? null : isics.stream().map(Isic::code).collect(Collectors.joining(", "));
		String names = isics.isEmpty() ? null : isics.stream().map(Isic::name).collect(Collectors.joining(", "));
		return new IndustryHit(match.code(), match.name(), codes, names, isics.size() >= 2, match.encoreRows(),
				match.energyMode());
	}
}
