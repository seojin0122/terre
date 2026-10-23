package kr.terre.domain.site.infrastructure;

import java.util.Optional;
import kr.terre.domain.member.application.MeService;
import kr.terre.domain.member.model.MyProfile;
import kr.terre.domain.site.model.ActorLookup;
import kr.terre.domain.site.model.SiteActor;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 회원 정보를 얻는 포트의 구현(어댑터). 다른 도메인(member)은 공개 서비스(MeService)로만 부르고,
 * 결과를 사업장 기능이 쓰는 모양(SiteActor)으로 바꿔 준다. 업무 판단은 하지 않는다.
 */
@Component
@RequiredArgsConstructor
class MemberActorLookup implements ActorLookup {

	// 회원 도메인의 공개 서비스
	private final MeService meService;

	@Override
	public Optional<SiteActor> find(long memberId) {
		try {
			// 1) 회원 도메인에서 내 정보(회원 + 소속 기업)를 가져온다
			MyProfile profile = meService.me(memberId);
			// 2) 기업이 있으면 번호와 이름을, 없으면(CORP 가 아니거나 이름이 조회되지 않음) null 을 담는다
			Long orgId = profile.org() == null ? null : profile.org().id();
			String orgName = profile.org() == null ? null : profile.org().name();
			// 3) 역할은 이름(문자열)으로 바꿔 사업장 기능에 넘긴다
			return Optional.of(new SiteActor(profile.id(), profile.role().name(), orgId, orgName));
		} catch (CustomException e) {
			// 4) 회원이 없다는 오류만 "없음"으로 바꾸고, 다른 오류는 그대로 던진다
			if (e.getErrorCode() == ErrorCode.MEMBER_NOT_FOUND) {
				return Optional.empty();
			}
			throw e;
		}
	}
}
