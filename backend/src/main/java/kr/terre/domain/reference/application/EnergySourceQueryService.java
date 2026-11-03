package kr.terre.domain.reference.application;

import java.util.List;
import kr.terre.domain.reference.model.EnergySource;
import kr.terre.domain.reference.model.EnergySourceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 발전원 조회 유스케이스. 다른 도메인(사업장 등)은 발전원 표를 직접 읽지 않고 이 서비스로 묻는다. */
@Service
@RequiredArgsConstructor
public class EnergySourceQueryService {

	// 발전원 저장소 포트 (실제 구현은 infrastructure 의 어댑터)
	private final EnergySourceRepository energySources;

	/** 발전원 코드가 발전원 표에 있는지 확인한다. 예: "SOLAR" 가 표에 있으면 true, "ZZZ" 처럼 없으면 false. */
	public boolean exists(String code) {
		// 저장소에 그대로 물어보고 결과를 돌려준다
		return energySources.existsByCode(code);
	}

	/** 발전원을 정렬 순서대로 전부 돌려준다. 진단 입력 기준(GET /reference/diagnosis) 등에 쓴다. */
	public List<EnergySource> all() {
		return energySources.findAll();
	}
}
