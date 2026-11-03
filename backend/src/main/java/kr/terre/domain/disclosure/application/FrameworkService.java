package kr.terre.domain.disclosure.application;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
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

	/** 등록된 모든 공시 기준 코드. 엑셀 지표 검사처럼 코드만 필요한 곳에서 쓴다. */
	public Set<String> allCodes() {
		// 1) 저장소의 모든 기준을 가져와 코드만 꺼내 집합으로 만든다
		return frameworkRepository.findAll().stream().map(Framework::code).collect(Collectors.toSet());
	}

	/** 그 코드의 공시 기준이 기준표에 있는지. 다른 도메인(보고서)이 없는 기준을 404 로 거를 때 쓴다. 예: "TNFD" → true */
	public boolean exists(String code) {
		// 1) 저장소에 그 코드가 있는지만 묻는다(대소문자 · 공백을 바꾸지 않고 저장된 코드 그대로 비교한다)
		return frameworkRepository.existsByCode(code);
	}

	/** 공시 기준 하나의 이름 · 판만 담은 공개 값. model.Framework 대신 다른 도메인에는 이 값만 보인다. */
	public record FrameworkInfo(String code, String name, String version) {
	}

	/** 코드로 공시 기준 하나를 찾는다(이름 · 판). 없으면 빈 Optional. */
	public Optional<FrameworkInfo> find(String code) {
		return frameworkRepository.findAll().stream()
				.filter(f -> f.code().equals(code))
				.findFirst()
				.map(f -> new FrameworkInfo(f.code(), f.name(), f.version()));
	}

	/**
	 * 코드 비교용 키(공백 · 밑줄 · 가운뎃점 제거, 대문자). 엑셀 지표 검사가 등록 검사와 같은 규칙으로 코드를 맞추도록
	 * 다른 도메인에는 이 공개 메서드로 내보낸다(규칙 원본은 model 의 Framework.normalizeCode).
	 */
	public static String normalizeCode(String code) {
		// 1) 도메인 규칙을 그대로 쓴다
		return Framework.normalizeCode(code);
	}
}
