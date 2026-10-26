package kr.terre.domain.reference.application;

import java.util.List;
import java.util.Optional;
import kr.terre.domain.reference.model.IndustryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 업종 조회 유스케이스. 다른 도메인(사업장 등)은 업종 표를 직접 읽지 않고 이 서비스로 묻는다. */
@Service
@RequiredArgsConstructor
public class IndustryQueryService {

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
		// 뼈대: 아직 구현하지 않았다 (GREEN 단계에서 검색어를 다듬어 찾고 국제 업종을 ", " 로 이어 담는다)
		throw new UnsupportedOperationException();
	}
}
