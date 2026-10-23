package kr.terre.domain.reference.model;

import java.util.Optional;

/** 업종 저장소 포트. 구현은 infrastructure 에 둔다. */
public interface IndustryRepository {

	/** 업종 코드(KSIC)로 이름을 찾는다. 없으면 빈 Optional. */
	Optional<String> findNameByCode(String code);
}
