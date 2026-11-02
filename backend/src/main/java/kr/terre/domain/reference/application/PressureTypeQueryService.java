package kr.terre.domain.reference.application;

import java.util.List;
import kr.terre.domain.reference.model.PressureType;
import kr.terre.domain.reference.model.PressureTypeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 압력 종류 조회 유스케이스. 다른 도메인은 압력 종류 표를 직접 읽지 않고 이 서비스로 묻는다. */
@Service
@RequiredArgsConstructor
public class PressureTypeQueryService {

	private final PressureTypeRepository pressureTypes;

	/** 압력 종류 전체를 정렬 순서대로 돌려준다. */
	public List<PressureType> all() {
		return pressureTypes.findAllOrderedBySort();
	}
}
