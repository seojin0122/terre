package kr.terre.domain.disclosure.application;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import kr.terre.domain.disclosure.model.Framework;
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
	 * 기업 잠금은 저장이 끝날 때까지 유지돼야 하므로 반드시 부르는 쪽의 트랜잭션 안에서 호출한다.
	 */
	public void saveFrameworks(long orgId, List<String> frameworkCodes) {
		// 1~5) 받은 코드를 검사하고 중복을 없앤다. 틀리면 400 으로 끝나므로 저장은 일어나지 않는다
		List<String> distinctCodes = validCodes(frameworkCodes);
		// 6) 기준 변경과 같은 기업 잠금을 사용한다(첫 설정과 변경이 같은 코드를 동시에 넣어 충돌하지 않게).
		orgFrameworkRepository.lockOrg(orgId);
		// 7) 모두 있으면 중복 없는 목록을 그 기업의 공시 기준으로 저장한다
		orgFrameworkRepository.saveAll(orgId, distinctCodes);
	}

	/**
	 * 기업의 공시 기준을 받은 코드들로 바꾼다(보고서의 "공시 기준 바꾸기"). 첫 설정과 같은 규칙으로 검사하고,
	 * 받은 목록에 없는 기존 기준은 지운다. 바꾼 뒤의 목록을 정렬 순서(sort) 순으로 돌려준다.
	 * 트랜잭션은 부르는 쪽(OrgFrameworkSelectionService.change)에 참여한다. 검사에서 거절되면 아무것도 바꾸지 않고,
	 * 저장 중에 실패하면 부르는 쪽 트랜잭션과 함께 지우기까지 모두 되돌아간다.
	 */
	List<Framework> replaceFrameworks(long orgId, List<String> frameworkCodes) {
		// 1) 첫 설정과 같은 규칙으로 검사하고 중복을 없앤다(틀리면 400 으로 끝나고 기업의 공시 기준은 그대로다)
		List<String> distinctCodes = validCodes(frameworkCodes);
		// 2) 같은 기업의 다른 바꾸기와 줄을 세운다(동시에 온 두 목록이 섞이지 않게)
		orgFrameworkRepository.lockOrg(orgId);
		// 3) 받은 목록에 없는 기존 기준은 지우고 없던 기준은 넣는다. 예: [TNFD, GRI101] → [TNFD, ESRS_E4]
		orgFrameworkRepository.replaceAll(orgId, distinctCodes);
		// 4) 바뀐 목록을 다시 읽어 정렬 순서대로 돌려준다
		return orgFrameworkRepository.findByOrgId(orgId);
	}

	/** 기업이 고른 공시 기준을 정렬 순서(sort) 순으로 돌려준다. 고른 것이 없으면(첫 설정을 건너뛴 경우 등) 빈 목록이다. */
	List<Framework> frameworksOf(long orgId) {
		// 1) 저장소가 정렬 순서대로 준 목록을 그대로 돌려준다
		return orgFrameworkRepository.findByOrgId(orgId);
	}

	/** 첫 설정과 바꾸기가 같이 쓰는 입력 검사. 통과하면 순서를 지킨 중복 없는 코드 목록을 돌려준다. */
	private List<String> validCodes(List<String> frameworkCodes) {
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
		// 6) 모두 있으면 중복 없는 목록을 돌려준다
		return distinctCodes;
	}
}
