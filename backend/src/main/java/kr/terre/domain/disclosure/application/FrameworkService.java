package kr.terre.domain.disclosure.application;

import java.util.List;
import kr.terre.domain.disclosure.model.Framework;
import kr.terre.domain.disclosure.model.FrameworkRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 공시 기준 기준표 조회 유스케이스. 첫 설정 화면이 고를 수 있는 공시 기준 목록을 준다. */
@Service
@RequiredArgsConstructor
public class FrameworkService {

	// 공시 기준 기준표 저장소 포트
	private final FrameworkRepository frameworkRepository;

	/** 모든 공시 기준을 정렬 순서(sort) 순으로 돌려준다. */
	public List<Framework> findAll() {
		// 1) 저장소가 정렬 순서대로 준 목록을 그대로 돌려준다
		return frameworkRepository.findAll();
	}
}
