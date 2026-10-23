package kr.terre.domain.member.application;

import java.util.List;
import kr.terre.domain.disclosure.application.OrgFrameworkService;
import kr.terre.domain.member.model.Member;
import kr.terre.domain.member.model.MemberRepository;
import kr.terre.domain.member.model.UserType;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 첫 설정(온보딩) 유스케이스. */
@Service
@RequiredArgsConstructor
public class OnboardingService {

	// 회원 저장소 포트.
	private final MemberRepository memberRepository;
	// 공시 기준 저장은 disclosure 도메인의 application 공개 서비스로만 요청한다.
	private final OrgFrameworkService orgFrameworkService;

	/** 첫 설정을 저장한다. 공시 기준 저장과 회원 저장을 한 트랜잭션(DB 작업 묶음)으로 처리한다. */
	@Transactional
	public Member complete(long memberId, UserType userType, List<String> frameworkCodes) {
		// 1) 회원을 찾고, 권한이 없거나 이미 첫 설정을 마쳤으면 여기서 예외로 끝낸다(공시 기준 저장보다 먼저 확인)
		Member member = findMemberForOnboarding(memberId);
		// 2) 회원이 속한 기업의 공시 기준을 저장한다(예: orgId=3, codes=["TNFD","GRI101"])
		orgFrameworkService.saveFrameworks(member.orgId(), frameworkCodes);
		// 3) 첫 설정을 마친 상태(onboarded=true, userType=받은 값)의 새 회원을 만든다
		Member completed = member.completeOnboarding(userType);
		// 4) 저장하고, 저장된 회원을 호출한 쪽에 돌려준다
		return memberRepository.save(completed);
	}

	/** 첫 설정을 건너뛴다. 읽기와 저장을 한 트랜잭션(DB 작업 묶음)으로 처리한다. */
	@Transactional
	public Member skip(long memberId) {
		// 1) 회원을 찾고, 권한이 없거나 이미 첫 설정을 마쳤으면 여기서 예외로 끝낸다
		Member member = findMemberForOnboarding(memberId);
		// 2) 건너뛴 상태의 새 회원을 만든다(onboarded=true, userType=null, 나머지 그대로)
		Member skipped = member.skipOnboarding();
		// 3) 저장하고, 저장된 회원을 호출한 쪽에 돌려준다
		return memberRepository.save(skipped);
	}

	/** 회원을 찾되, 첫 설정 권한이 있고 아직 마치지 않은 회원만 돌려준다. */
	private Member findMemberForOnboarding(long memberId) {
		// 1) 번호로 회원 행을 잠그고 읽는다(트랜잭션이 끝날 때까지 같은 회원의 다른 요청은 여기서 기다리고, 풀린 뒤엔 onboarded=true 를 보고 409 가 된다). 없으면 Optional.empty() 라서 MEMBER_NOT_FOUND 예외로 끝난다
		Member member = memberRepository.findByIdForUpdate(memberId)
				.orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND));
		// 2) CORP 가 아니거나 기업이 없는 회원이면 FORBIDDEN(403)으로 거절한다(권한 확인이 먼저)
		if (!member.canOnboard()) {
			throw new CustomException(ErrorCode.FORBIDDEN);
		}
		// 3) onboarded 가 true 이면(이미 마친 회원) ALREADY_ONBOARDED(409)로 거절한다
		if (member.onboarded()) {
			throw new CustomException(ErrorCode.ALREADY_ONBOARDED);
		}
		// 4) 권한이 있고 아직 마치지 않은 회원이면 그대로 돌려준다
		return member;
	}
}
