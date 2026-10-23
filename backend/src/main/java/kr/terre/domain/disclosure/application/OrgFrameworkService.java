package kr.terre.domain.disclosure.application;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import kr.terre.domain.disclosure.model.FrameworkRepository;
import kr.terre.domain.disclosure.model.OrgFrameworkRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 기업이 따르는 공시 기준(org_framework) 유스케이스. */
@Service
@RequiredArgsConstructor
public class OrgFrameworkService {

	// 공시 기준 기준표에 코드가 있는지 확인하는 포트
	private final FrameworkRepository frameworkRepository;
	// 기업의 공시 기준을 저장하는 포트
	private final OrgFrameworkRepository orgFrameworkRepository;

	/**
	 * 기업의 공시 기준을 저장한다. 트랜잭션은 부르는 쪽(OnboardingService.complete)에 참여한다.
	 * 주의: 이 메서드에는 @Transactional 이 없으므로, 단독으로 부르면 저장소 호출마다 따로 트랜잭션이 된다.
	 */
	public void saveFrameworks(long orgId, List<String> frameworkCodes) {
		// 1) 목록이 아예 없거나(null) 비어 있으면 (예: null, [])
		if (frameworkCodes == null || frameworkCodes.isEmpty()) {
			// 1-1) 잘못된 요청(400)으로 거절한다. 포트는 부르지 않는다
			throw new CustomException(ErrorCode.INVALID_REQUEST, "공시 기준을 하나 이상 골라 주세요.");
		}
		// 2) 목록 안에 null 원소가 하나라도 있으면 (예: ["TNFD", null])
		// (List.of 같은 불변 목록은 contains(null) 이 예외를 던져서 stream 으로 검사한다)
		if (frameworkCodes.stream().anyMatch(Objects::isNull)) {
			// 2-1) 없는 코드와 같게 400 으로 거절한다. 포트는 부르지 않는다
			throw new CustomException(ErrorCode.INVALID_REQUEST, "없는 공시 기준입니다.");
		}
		// 3) 순서를 지키며 중복을 없앤다. 예: ["TNFD","ESRS","TNFD"] -> ["TNFD","ESRS"]
		List<String> distinctCodes = frameworkCodes.stream().distinct().toList();
		// 4) 기준표에 실제 있는 코드만 모은다. 예: 받은 코드 ["TNFD","NOPE"] 이면 {"TNFD"} 가 돌아온다
		Set<String> existingCodes = frameworkRepository.findExistingCodes(distinctCodes);
		// 5) 받은 코드 중 기준표에 없는 코드가 하나라도 있으면 (예: "NOPE")
		if (!existingCodes.containsAll(distinctCodes)) {
			// 5-1) 잘못된 요청(400)으로 거절한다. 여기서 끝나므로 저장은 일어나지 않는다
			throw new CustomException(ErrorCode.INVALID_REQUEST, "없는 공시 기준입니다.");
		}
		// 6) 모두 있으면 중복 없는 목록을 그 기업의 공시 기준으로 저장한다
		orgFrameworkRepository.saveAll(orgId, distinctCodes);
	}
}
