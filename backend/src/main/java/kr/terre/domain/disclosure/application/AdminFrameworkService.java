package kr.terre.domain.disclosure.application;

import java.util.List;
import java.util.Set;
import kr.terre.domain.disclosure.model.Framework;
import kr.terre.domain.disclosure.model.FrameworkRepository;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.permission.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 공시 기준 기준표 등록 유스케이스(관리자용).
 * ADMIN 권한 확인 → 중복 코드 확인 → 저장 순서로 처리한다.
 */
@Service
@RequiredArgsConstructor
public class AdminFrameworkService {

	// 공시 기준 기준표 저장소 포트
	private final FrameworkRepository frameworkRepository;

	/** 새 공시 기준 한 줄을 등록한다. ADMIN 만 호출할 수 있고, 이미 있는 코드면 거절한다. */
	@RequireRole(MemberRole.ADMIN)
	public Framework register(Actor actor, Framework framework) {
		// 1) 등록하려는 코드(framework.code())가 기준표에 이미 있는지 저장소에 물어본다.
		//    예: framework.code() = "TNFD" 이면 {"TNFD"} 처럼 이미 있는 코드만 모은 집합이 돌아온다.
		Set<String> existingCodes = frameworkRepository.findExistingCodes(List.of(framework.code()));
		// 2) 이미 있는 코드이면(집합이 비어 있지 않으면) 저장하지 않고 409(FRAMEWORK_ALREADY_EXISTS)로 거절한다.
		if (!existingCodes.isEmpty()) {
			throw new CustomException(ErrorCode.FRAMEWORK_ALREADY_EXISTS);
		}
		// 3) 새 코드이면 저장소에 그대로 저장한다.
		frameworkRepository.save(framework);
		// 4) 등록 요청에 썼던 framework 값을 그대로 응답으로 돌려준다.
		return framework;
	}
}
