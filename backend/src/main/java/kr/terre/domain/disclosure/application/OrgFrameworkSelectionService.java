package kr.terre.domain.disclosure.application;

import java.util.List;
import kr.terre.domain.disclosure.model.Framework;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.domain.organization.application.OrganizationService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 보고서에서 쓸 기업의 공시 기준을 바꾸고 보는 유스케이스.
 * 요청한 사람(Actor)으로 어느 기업의 것을 다룰지와 권한을 정하고, 검사·저장 규칙은 OrgFrameworkService(첫 설정과 같은 규칙)에 맡긴다.
 */
@Service
@RequiredArgsConstructor
public class OrgFrameworkSelectionService {

	// 기업 공시 기준의 검사·저장 규칙을 가진 서비스(첫 설정과 같은 규칙)
	private final OrgFrameworkService orgFrameworkService;
	// 직원이 고른 기업이 실제로 있는지 확인할 때 쓰는 기업 공개 서비스
	private final OrganizationService organizationService;

	/**
	 * 보고서의 공시 기준을 바꾼다. 기업 담당자(소속 기업 있음)만 자기 기업 것을 바꿀 수 있다. 컨설턴트 · 관리자는 403 이다.
	 * 지우기와 넣기를 한 트랜잭션으로 묶어, 검사에서 거절되거나 저장 중 실패하면 바꾸기 전 목록이 그대로 남는다.
	 */
	@Transactional
	public List<Framework> change(Actor actor, List<String> frameworkCodes) {
		// 1) 기업 담당자가 아니거나 소속 기업이 없으면 403 으로 거절한다(검사 · 저장보다 먼저 확인)
		if (actor.role() != MemberRole.CORP || actor.orgId() == null) {
			throw new CustomException(ErrorCode.FORBIDDEN, "기업 담당자만 공시 기준을 바꿀 수 있습니다.");
		}
		// 2) 자기 기업의 공시 기준을 받은 목록으로 바꾸고, 바뀐 목록을 정렬 순서대로 돌려준다
		return orgFrameworkService.replaceFrameworks(actor.orgId(), frameworkCodes);
	}

	/**
	 * 보고서에서 볼 기업의 공시 기준을 정렬 순서(sort) 순으로 돌려준다. 첫 설정을 건너뛰어 고른 것이 없으면 빈 목록이다.
	 * 기업 담당자는 자기 기업, 컨설턴트 · 관리자는 org 로 고른 기업의 것을 본다.
	 */
	@Transactional(readOnly = true)
	public List<Framework> frameworks(Actor actor, Long org) {
		// 1) 어느 기업의 것을 볼지 정하고(권한이 없으면 여기서 끝난다) 2) 그 기업의 목록을 돌려준다
		return orgFrameworkService.frameworksOf(targetOrg(actor, org));
	}

	/** 볼 기업 번호. 기업 담당자는 자기 기업만, 직원은 org 로 고른 기업(실제로 있는 기업)이다. */
	private long targetOrg(Actor actor, Long org) {
		// 1) 기업 담당자이면
		if (actor.role() == MemberRole.CORP) {
			// 1-1) 소속 기업이 없으면 볼 보고서가 없으므로 403 으로 거절한다
			if (actor.orgId() == null) {
				throw new CustomException(ErrorCode.FORBIDDEN);
			}
			// 1-2) 다른 기업 번호를 주면 403 으로 거절한다. 예: 소속 3, org=9
			if (org != null && !org.equals(actor.orgId())) {
				throw new CustomException(ErrorCode.FORBIDDEN, "다른 기업의 보고서는 볼 수 없습니다.");
			}
			// 1-3) 자기 기업 번호를 쓴다
			return actor.orgId();
		}
		// 2) 직원(컨설턴트 · 관리자)이 기업을 고르지 않았거나 없는 기업 번호를 주면 400 으로 거절한다
		//    (다른 고객사의 예시를 대신 보여 주지 않는다)
		if (org == null || organizationService.nameOf(org).isEmpty()) {
			throw new CustomException(ErrorCode.INVALID_REQUEST, "기업을 먼저 골라 주세요.");
		}
		// 3) 고른 기업 번호를 쓴다
		return org;
	}
}
