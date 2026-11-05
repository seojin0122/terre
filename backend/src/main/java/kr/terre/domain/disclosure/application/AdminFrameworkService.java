package kr.terre.domain.disclosure.application;

import kr.terre.domain.disclosure.model.Framework;
import kr.terre.domain.disclosure.model.FrameworkAlreadyExistsException;
import kr.terre.domain.disclosure.model.FrameworkRepository;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.permission.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 공시 기준 기준표 등록 유스케이스(관리자용).
 * ADMIN 권한 확인 → (등록은 잠금 안에서) 중복 · 키 충돌 확인 → 저장 순서로 처리한다.
 */
@Service
@RequiredArgsConstructor
public class AdminFrameworkService {

	// 공시 기준 기준표 저장소 포트
	private final FrameworkRepository frameworkRepository;

	/** 새 공시 기준 한 줄을 등록한다. ADMIN 만 호출할 수 있고, 이미 있는 코드면 거절한다. */
	@RequireRole(MemberRole.ADMIN)
	@Transactional
	public Framework register(Framework framework) {
		// 1) 지표 엑셀 검사와 같은 규칙으로 코드 비교용 키를 만든다(공백 · 밑줄 · 가운뎃점 제거, 대문자).
		String key = Framework.normalizeCode(framework.code());
		// 2) 키가 비면(구분자로만 된 코드) 엑셀의 어떤 행과도 맞출 수 없으므로 400(FRAMEWORK_CODE_INVALID)으로 거절한다.
		if (key.isEmpty()) {
			throw new CustomException(ErrorCode.FRAMEWORK_CODE_INVALID);
		}
		// 3) 등록끼리 줄을 세운다. 아래 확인과 추가를 이 트랜잭션의 잠금 안에서 해야, 동시에 들어온
		//    다른 등록(같은 코드 · 키만 같은 코드)의 결과를 놓치지 않는다. 잠금은 트랜잭션이 끝나면 풀린다.
		frameworkRepository.lockForRegistration();
		// 4) 등록하려는 코드(framework.code())가 기준표에 이미 있으면 저장하지 않고 409(FRAMEWORK_ALREADY_EXISTS)로 거절한다.
		if (frameworkRepository.existsByCode(framework.code())) {
			throw new CustomException(ErrorCode.FRAMEWORK_ALREADY_EXISTS);
		}
		// 5) 원문은 달라도 키가 같은 코드(예: ESRS_E4 와 esrs_e4)가 있으면, 엑셀 검사가 둘을 구분하지 못해
		//    기존 코드의 행까지 건너뛰게 되므로 409(FRAMEWORK_CODE_CONFLICT)로 거절한다.
		boolean sameKeyExists = frameworkRepository.findAll().stream()
				.anyMatch(existing -> Framework.normalizeCode(existing.code()).equals(key));
		if (sameKeyExists) {
			throw new CustomException(ErrorCode.FRAMEWORK_CODE_CONFLICT);
		}
		// 6) 새 코드이면 INSERT 만 한다. 잠금을 거치지 않는 다른 경로가 같은 코드를 먼저 넣었더라도 기존 값을 덮지 않고
		//    저장소가 FrameworkAlreadyExistsException 을 던지므로, 그때도 409(FRAMEWORK_ALREADY_EXISTS)로 답한다.
		try {
			frameworkRepository.insert(framework);
		} catch (FrameworkAlreadyExistsException e) {
			throw new CustomException(ErrorCode.FRAMEWORK_ALREADY_EXISTS);
		}
		// 7) 등록 요청에 썼던 framework 값을 그대로 응답으로 돌려준다.
		return framework;
	}

	/** 기존 공시 기준 한 줄을 수정한다(이름·판·정렬). ADMIN 만 호출할 수 있고, 없는 코드면 거절한다. */
	@RequireRole(MemberRole.ADMIN)
	public Framework update(Framework framework) {
		// 1) 수정하려는 코드(framework.code())가 기준표에 있는지 저장소에 물어본다.
		// 2) 없는 코드이면 수정할 대상이 없으므로 404(FRAMEWORK_NOT_FOUND)로 거절한다.
		if (!frameworkRepository.existsByCode(framework.code())) {
			throw new CustomException(ErrorCode.FRAMEWORK_NOT_FOUND);
		}
		// 3) 있는 코드이면 수정된 값을 저장소에 그대로 저장한다.
		frameworkRepository.save(framework);
		// 4) 수정 요청에 썼던 framework 값을 그대로 응답으로 돌려준다.
		return framework;
	}
}
