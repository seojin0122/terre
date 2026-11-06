package kr.terre.domain.member.application;

import kr.terre.domain.member.model.Member;
import kr.terre.domain.member.model.MemberRepository;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.member.model.MyProfile;
import kr.terre.domain.member.model.OrgRef;
import kr.terre.domain.organization.model.OrganizationRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 내 정보 조회 유스케이스. */
@Service
@RequiredArgsConstructor
public class MeService {

	private final MemberRepository members;
	private final OrganizationRepository organizations;

	public MyProfile profileOf(Member member) {
		OrgRef org = null;
		// CORP 이고 소속 기관이 있을 때만 기관 정보를 담는다. 이름이 조회되지 않으면 org 는 null.
		if (member.role() == MemberRole.CORP && member.orgId() != null) {
			org = organizations.findNameById(member.orgId())
					.map(name -> new OrgRef(member.orgId(), name))
					.orElse(null);
		}
		return new MyProfile(member.id(), member.email(), member.name(), member.role(), org, member.onboarded());
	}

	public MyProfile me(long memberId) {
		Member member = members.findById(memberId)
				.orElseThrow(() -> new CustomException(ErrorCode.MEMBER_NOT_FOUND));
		return profileOf(member);
	}
}
