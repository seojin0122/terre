package kr.terre.domain.member.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;

import java.util.Optional;
import kr.terre.domain.member.model.Member;
import kr.terre.domain.member.model.MemberRepository;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.member.model.MemberStatus;
import kr.terre.domain.member.model.MyProfile;
import kr.terre.domain.member.model.OrgRef;
import kr.terre.domain.organization.model.OrganizationRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class MeServiceTest {

	private static final Member CORP = new Member(1L, 10L, "corp@example.com", "hash", "기업담당", MemberRole.CORP,
			MemberStatus.ACTIVE, true, null, null);
	private static final Member ADMIN = new Member(2L, null, "admin@example.com", "hash", "관리자", MemberRole.ADMIN,
			MemberStatus.ACTIVE, false, null, null);

	@Mock
	MemberRepository memberRepository;
	@Mock
	OrganizationRepository organizationRepository;
	@InjectMocks
	MeService service;

	@Test
	void 기업_회원이면_소속_기관을_OrgRef로_담는다() {
		given(organizationRepository.findNameById(10L)).willReturn(Optional.of("테스트기업"));

		MyProfile profile = service.profileOf(CORP);

		assertThat(profile).isEqualTo(
				new MyProfile(1L, "corp@example.com", "기업담당", MemberRole.CORP, new OrgRef(10L, "테스트기업"), true));
	}

	@Test
	void 소속_기관이_없는_역할이면_org는_null이다() {
		assertThat(service.profileOf(ADMIN).org()).isNull();
	}

	@Test
	void 회원_번호로_조회하면_profileOf와_같은_결과를_돌려준다() {
		given(memberRepository.findById(1L)).willReturn(Optional.of(CORP));
		given(organizationRepository.findNameById(10L)).willReturn(Optional.of("테스트기업"));

		assertThat(service.me(1L)).isEqualTo(service.profileOf(CORP));
	}

	@Test
	void 없는_회원_번호면_CustomException() {
		given(memberRepository.findById(999L)).willReturn(Optional.empty());

		assertThatThrownBy(() -> service.me(999L)).isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.MEMBER_NOT_FOUND);
	}
}
