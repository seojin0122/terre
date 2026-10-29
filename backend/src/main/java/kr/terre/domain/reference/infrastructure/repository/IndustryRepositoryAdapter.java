package kr.terre.domain.reference.infrastructure.repository;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import kr.terre.domain.reference.infrastructure.entity.IndustryEntity;
import kr.terre.domain.reference.infrastructure.entity.IndustryIsicEntity;
import kr.terre.domain.reference.infrastructure.entity.IsicEntity;
import kr.terre.domain.reference.model.IndustryMatch;
import kr.terre.domain.reference.model.IndustryMatch.Isic;
import kr.terre.domain.reference.model.IndustryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

/** 업종 저장소 포트의 JPA 구현(어댑터). 엔티티에서 도메인이 쓰는 값으로 바꿔 돌려준다. */
@Component
@RequiredArgsConstructor
class IndustryRepositoryAdapter implements IndustryRepository {

	private final IndustryJpaRepository jpa;
	private final IndustryIsicJpaRepository isicLinks;
	private final IsicJpaRepository isics;

	@Override
	public Optional<IndustryMatch> findByCode(String code) {
		return jpa.findById(code).filter(i -> "KSIC11".equals(i.getScheme()))
				.map(i -> matches(List.of(i)).get(0));
	}

	@Override
	public Optional<String> findNameByCode(String code) {
		// 코드가 기본키라 findById 로 찾는다. 있으면 엔티티에서 이름만 꺼낸다
		return jpa.findById(code).map(IndustryEntity::getName);
	}

	@Override
	public Optional<String> findEnergyModeByCode(String code) {
		return jpa.findById(code).map(IndustryEntity::getEnergyMode);
	}

	@Override
	public List<IndustryMatch> search(String keyword, int limit) {
		// 1) 검색어 속 LIKE 특수문자(% _ !)를 글자 그대로 찾도록 바꾸고, 영문 검색용 소문자 검색어도 만든다
		String escaped = escapeLike(keyword);
		List<IndustryEntity> found = jpa.search(escaped, escaped.toLowerCase(Locale.ROOT), PageRequest.of(0, limit));
		return matches(found);
	}

	private List<IndustryMatch> matches(List<IndustryEntity> found) {
		if (found.isEmpty()) {
			return List.of();
		}
		// 2) 찾은 업종들에 연결된 국제 업종 줄과, 그 국제 업종의 이름을 각각 한 번에 읽는다(업종마다 묻지 않는다)
		List<IndustryIsicEntity> links = isicLinks.findByIdIndustryCodeIn(found.stream().map(IndustryEntity::getCode).toList());
		Map<String, IsicEntity> isicByCode = isics.findAllById(links.stream().map(l -> l.getId().getIsicCode()).distinct().toList())
				.stream().collect(Collectors.toMap(IsicEntity::getCode, Function.identity()));
		// 3) 업종 코드별로 국제 업종을 모은다. 국제 업종은 코드순으로 정렬해 코드와 이름의 순서를 고정한다
		Map<String, List<Isic>> isicsByIndustry = links.stream()
				.map(l -> l.getId())
				.sorted(Comparator.comparing(id -> id.getIsicCode()))
				.collect(Collectors.groupingBy(id -> id.getIndustryCode(),
						Collectors.mapping(id -> toIsic(isicByCode.get(id.getIsicCode()), id.getIsicCode()), Collectors.toList())));
		// 4) 업종마다 국제 업종 목록을 붙여 도메인 값으로 바꾼다(검색 순서 유지)
		return found.stream()
				.map(i -> new IndustryMatch(i.getCode(), i.getName(), isicsByIndustry.getOrDefault(i.getCode(), List.of()),
						i.getEncoreRows(), i.getEnergyMode()))
				.toList();
	}

	@Override
	public List<Isic> findIsicsByCode(String code) {
		// 1) 업종 코드에 연결된 국제 업종 코드를 코드순으로 읽는다
		List<String> isicCodes = isicLinks.findByIdIndustryCodeIn(List.of(code)).stream()
				.map(l -> l.getId().getIsicCode()).sorted().toList();
		if (isicCodes.isEmpty()) {
			return List.of();
		}
		// 2) 국제 업종 이름을 한 번에 읽어, 코드순을 지키며 도메인 값으로 바꾼다
		Map<String, IsicEntity> byCode = isics.findAllById(isicCodes).stream()
				.collect(Collectors.toMap(IsicEntity::getCode, Function.identity()));
		return isicCodes.stream().map(c -> toIsic(byCode.get(c), c)).toList();
	}

	/** 국제 업종 표의 줄을 도메인 값으로 바꾼다. 한글 이름이 없으면 영문 이름, 그것도 없으면 코드를 이름으로 쓴다. */
	private static Isic toIsic(IsicEntity entity, String code) {
		if (entity == null) {
			return new Isic(code, code);
		}
		String name = entity.getNameKo() != null ? entity.getNameKo() : entity.getNameEn() != null ? entity.getNameEn() : code;
		return new Isic(code, name, entity.getRevision());
	}

	/** LIKE 검색어에서 특별한 뜻을 가진 글자(% _)와 이스케이프 문자(!) 앞에 !를 붙여 글자 그대로 찾게 한다. */
	private static String escapeLike(String keyword) {
		return keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_");
	}
}
