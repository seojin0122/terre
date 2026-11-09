package kr.terre.domain.reference.application;

import java.util.List;
import java.util.Optional;
import kr.terre.domain.reference.model.IndustryMatch;
import kr.terre.domain.reference.model.IndustryMatch.Isic;
import kr.terre.domain.reference.model.IndustryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** 업종 조회 유스케이스. 다른 도메인(사업장 등)은 업종 표를 직접 읽지 않고 이 서비스로 묻는다. */
@Service
@RequiredArgsConstructor
public class IndustryQueryService {

	/** 업종 검색 한 번에 돌려주는 최대 개수 */
	private static final int SEARCH_LIMIT = 30;

	private final IndustryRepository industries;

	/**
	 * 업종 선택 후 재진입할 때 저장된 KSIC로 현재 후보 전체를 조회한다.
	 *
	 * <p>저장소의 단건 조회는 한 SQL로 같은 시점의 값을 읽는다. 이 트랜잭션은 조회 호출의
	 * 기본 읽기 격리를 정하지만, 바깥 쓰기 트랜잭션이 있으면 그 격리를 그대로 따른다.
	 */
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public Optional<IndustryMatch> findByCode(String code) {
		return code == null || code.isBlank() ? Optional.empty() : industries.findByCode(code.trim());
	}

	/**
	 * 압력 근거와 현재 분류·출처를 같은 시점의 값으로 전달한다. 기본 업종도 압력 근거는 보존한다.
	 *
	 * <p>{@link #findByCode} 와 같이 단건 SQL 스냅샷을 사용한다.
	 */
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public Optional<IndustryClassificationView> classificationOf(String code) {
		return code == null || code.isBlank() ? Optional.empty()
				: industries.findClassificationByCode(code.trim()).map(IndustryClassificationView::from);
	}

	/** 업종 코드(KSIC)에 해당하는 업종 이름. 없는 코드면 빈 Optional. */
	public Optional<String> nameOf(String code) {
		return industries.findNameByCode(code);
	}

	/** 업종의 발전원 처리 방식(auto · select · none). 지정되지 않았으면 빈 Optional. */
	public Optional<String> energyModeOf(String code) {
		return industries.findEnergyModeByCode(code);
	}

	/** 업종의 기본(자동) 발전원 코드. 처리 방식이 auto일 때 쓰는 값이다. 없으면 빈 Optional. */
	public Optional<String> energySourceOf(String code) {
		return industries.findEnergySourceByCode(code);
	}

	/** 업종의 분류 체계(KSIC11/LEGACY/BASIC 등). 없는 코드면 빈 Optional. */
	public Optional<String> schemeOf(String code) {
		return industries.findSchemeByCode(code);
	}

	/** 검색어에 맞는 업종을 찾는다(최대 30개). 검색어가 비어 있으면 찾지 않고 빈 목록을 돌려준다. */
	public List<IndustryMatch> search(String keyword) {
		// 1) 검색어가 없거나 공백뿐이면 저장소에 묻지 않고 빈 목록
		if (keyword == null || keyword.isBlank()) {
			return List.of();
		}
		// 2) 앞뒤 공백을 지운 검색어로 최대 30개를 찾는다
		return industries.search(keyword.trim(), SEARCH_LIMIT);
	}

	/** 업종 코드에 연결된 국제 업종(ISIC)을 코드순으로 돌려준다. 연결이 없거나 없는 업종이면 빈 목록. */
	public List<Isic> isicsOf(String code) {
		return industries.findIsicsByCode(code);
	}
}
