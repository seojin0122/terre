package kr.terre.domain.reference.model;

import java.util.List;
import java.util.Optional;

/** 업종 저장소 포트. 구현은 infrastructure 에 둔다. */
public interface IndustryRepository {

	/** KSIC11 업종과 연결 후보 전체를 찾는다. 다른 분류 체계 또는 없는 코드면 빈 Optional. */
	Optional<IndustryMatch> findByCode(String code);

	/** 저장된 사업장용 조회. BASIC은 기존 압력 근거만 제공하고 ISIC5로 간주하지 않는다. */
	Optional<IndustryMatch> findClassificationByCode(String code);

	/** 업종 코드(KSIC)로 이름을 찾는다. 없으면 빈 Optional. */
	Optional<String> findNameByCode(String code);

	/** 업종 코드로 발전원 처리 방식을 찾는다. 코드나 처리 방식이 없으면 빈 Optional. */
	Optional<String> findEnergyModeByCode(String code);

	/** 업종 코드로 기본(자동) 발전원 코드를 찾는다. 처리 방식이 auto일 때 쓰는 값이다. 없으면 빈 Optional. */
	Optional<String> findEnergySourceByCode(String code);

	/** 업종 코드로 분류 체계(KSIC11/LEGACY/BASIC 등)를 찾는다. 없으면 빈 Optional. */
	Optional<String> findSchemeByCode(String code);

	/**
	 * 검색어에 맞는 업종을 최대 limit 개 찾는다. 업종 코드가 검색어로 시작하거나, 업종 이름이나
	 * 연결된 국제 업종 이름에 검색어가 들어 있으면 걸린다. 맞는 것이 없으면 빈 목록.
	 */
	List<IndustryMatch> search(String keyword, int limit);

	/** 업종 코드에 연결된 국제 업종(ISIC)을 국제 업종 코드순으로 돌려준다. 연결이 없거나 없는 업종이면 빈 목록. */
	List<IndustryMatch.Isic> findIsicsByCode(String code);
}
