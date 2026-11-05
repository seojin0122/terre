package kr.terre.domain.member.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.List;
import java.util.Optional;
import kr.terre.domain.disclosure.application.OrgFrameworkService;
import kr.terre.domain.member.model.Member;
import kr.terre.domain.member.model.MemberRepository;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.member.model.MemberStatus;
import kr.terre.domain.member.model.UserType;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OnboardingServiceTest {

	// 회원 저장소 포트를 가짜로 대체한다.
	@Mock
	MemberRepository memberRepository;

	// 공시 기준 저장 서비스(disclosure 도메인)를 가짜로 대체한다.
	@Mock
	OrgFrameworkService orgFrameworkService;

	@Test
	void 첫_설정을_저장하면_공시_기준을_저장하고_회원을_마친_상태로_저장한다() {
		// 준비(Given): 아직 첫 설정을 안 한 회원(번호 7, 기업 3, 사용자 유형 없음)이 저장소에 있다고 가정한다
		Member before = new Member(7L, 3L, "user@example.com", "hashed", "홍길동", MemberRole.CORP,
				MemberStatus.ACTIVE, false, "ESG팀", null);
		given(memberRepository.findByIdForUpdate(7L)).willReturn(Optional.of(before));
		// 준비(Given): 저장하면 넘긴 회원과 다른 객체(저장 결과)가 돌아온다고 가정한다
		Member stored = new Member(7L, 3L, "user@example.com", "hashed", "홍길동", MemberRole.CORP,
				MemberStatus.ACTIVE, true, "ESG팀", UserType.PLANNING);
		given(memberRepository.save(any(Member.class))).willReturn(stored);
		// 준비(Given): 사용자가 고른 공시 기준 코드 목록
		List<String> codes = List.of("TNFD", "GRI101");
		// 준비(Given): 테스트 대상 서비스를 가짜들로 만든다
		OnboardingService service = new OnboardingService(memberRepository, orgFrameworkService);

		// 실행(When): 7번 회원이 사용자 유형 PLANNING 과 공시 기준 2개로 첫 설정을 저장한다
		Member result = service.complete(7L, UserType.PLANNING, codes);

		// 검증(Then): 회원이 속한 기업(3번)의 공시 기준으로 같은 코드 목록이 한 번 저장 요청돼야 한다
		verify(orgFrameworkService).saveFrameworks(3L, codes);
		// 검증(Then): 저장소에 실제로 넘어간 회원을 붙잡는다
		ArgumentCaptor<Member> saved = ArgumentCaptor.forClass(Member.class);
		// 검증(Then): save 가 한 번 호출됐고 그때의 인자를 captor 에 담는다
		verify(memberRepository).save(saved.capture());
		// 검증(Then): 첫 설정을 마친 것으로 저장돼야 다시 안내하지 않는다
		assertThat(saved.getValue().onboarded()).isTrue();
		// 검증(Then): 받은 사용자 유형(PLANNING)이 그대로 저장돼야 한다
		assertThat(saved.getValue().userType()).isEqualTo(UserType.PLANNING);
		// 검증(Then): onboarded · userType 외의 값은 바뀌면 안 된다
		assertThat(saved.getValue()).usingRecursiveComparison().ignoringFields("onboarded", "userType")
				.isEqualTo(before);
		// 검증(Then): 호출한 쪽에는 저장소가 돌려준 회원(저장 결과)이 그대로 돌아와야 한다
		assertThat(result).isSameAs(stored);
	}

	@Test
	void 첫_설정을_건너뛰면_마친_상태로_저장하고_나머지_값은_그대로다() {
		// 준비(Given): 사용자 유형이 이미 들어 있는 회원(번호 7, 기업 3)이 저장소에 있다고 가정한다(건너뛰면 이 값이 지워져야 한다)
		Member before = new Member(7L, 3L, "user@example.com", "hashed", "홍길동", MemberRole.CORP,
				MemberStatus.ACTIVE, false, "ESG팀", UserType.ESG);
		given(memberRepository.findByIdForUpdate(7L)).willReturn(Optional.of(before));
		// 준비(Given): 저장하면 넘긴 회원과 다른 객체(저장 결과)가 돌아온다고 가정한다
		Member stored = new Member(7L, 3L, "user@example.com", "hashed", "홍길동", MemberRole.CORP,
				MemberStatus.ACTIVE, true, "ESG팀", null);
		given(memberRepository.save(any(Member.class))).willReturn(stored);
		// 준비(Given): 테스트 대상 서비스를 가짜 저장소로 만든다
		OnboardingService service = new OnboardingService(memberRepository, orgFrameworkService);

		// 실행(When): 7번 회원이 첫 설정을 건너뛴다
		Member result = service.skip(7L);

		// 검증(Then): 저장소에 실제로 넘어간 회원을 붙잡는다
		ArgumentCaptor<Member> saved = ArgumentCaptor.forClass(Member.class);
		// 검증(Then): save 가 한 번 호출됐고 그때의 인자를 captor 에 담는다
		verify(memberRepository).save(saved.capture());
		// 검증(Then): 건너뛰어도 첫 설정을 마친 것으로 저장돼야 다시 안내하지 않는다
		assertThat(saved.getValue().onboarded()).isTrue();
		// 검증(Then): 건너뛰기이므로 사용자 유형은 정해지지 않은 채(null)여야 한다
		assertThat(saved.getValue().userType()).isNull();
		// 검증(Then): onboarded · userType 외의 값(번호·기업·이메일·해시·이름·역할·상태·부서)은 바뀌면 안 된다
		assertThat(saved.getValue()).usingRecursiveComparison().ignoringFields("onboarded", "userType")
				.isEqualTo(before);
		// 검증(Then): 호출한 쪽에는 저장소가 돌려준 회원(저장 결과)이 그대로 돌아와야 한다
		assertThat(result).isSameAs(stored);
	}

	@Test
	void 이미_첫_설정을_마친_회원이_다시_호출하면_ALREADY_ONBOARDED로_거절하고_저장하지_않는다() {
		// 준비(Given): 이미 첫 설정을 마친(onboarded=true) 회원(번호 7, 기업 3)이 저장소에 있다고 가정한다
		Member done = new Member(7L, 3L, "user@example.com", "hashed", "홍길동", MemberRole.CORP,
				MemberStatus.ACTIVE, true, "ESG팀", UserType.ESG);
		given(memberRepository.findByIdForUpdate(7L)).willReturn(Optional.of(done));
		// 준비(Given): 테스트 대상 서비스를 가짜들로 만든다
		OnboardingService service = new OnboardingService(memberRepository, orgFrameworkService);

		// 실행(When) + 검증(Then): 건너뛰기는 CustomException(ALREADY_ONBOARDED)으로 거절돼야 한다(한 번만 하는 규칙)
		assertThatThrownBy(() -> service.skip(7L)).isInstanceOf(CustomException.class)
				.extracting(e -> ((CustomException) e).getErrorCode()).isEqualTo(ErrorCode.ALREADY_ONBOARDED);
		// 실행(When) + 검증(Then): 저장도 같은 이유로 CustomException(ALREADY_ONBOARDED)으로 거절돼야 한다
		assertThatThrownBy(() -> service.complete(7L, UserType.PLANNING, List.of("TNFD")))
				.isInstanceOf(CustomException.class)
				.extracting(e -> ((CustomException) e).getErrorCode()).isEqualTo(ErrorCode.ALREADY_ONBOARDED);
		// 검증(Then): 거절됐으니 회원은 저장되면 안 된다
		verify(memberRepository, never()).save(any(Member.class));
		// 검증(Then): 거절됐으니 공시 기준 저장 서비스는 전혀 호출되면 안 된다
		verifyNoInteractions(orgFrameworkService);
	}

	@Test
	void 회원이_없으면_건너뛰기도_저장도_MEMBER_NOT_FOUND로_거절하고_저장하지_않는다() {
		// 준비(Given): 7번 회원이 저장소에 없다고 가정한다
		given(memberRepository.findByIdForUpdate(7L)).willReturn(Optional.empty());
		// 준비(Given): 테스트 대상 서비스를 가짜들로 만든다
		OnboardingService service = new OnboardingService(memberRepository, orgFrameworkService);

		// 실행(When) + 검증(Then): 건너뛰기는 MEMBER_NOT_FOUND 로 거절돼야 한다
		assertThatThrownBy(() -> service.skip(7L)).isInstanceOf(CustomException.class)
				.extracting(e -> ((CustomException) e).getErrorCode()).isEqualTo(ErrorCode.MEMBER_NOT_FOUND);
		// 실행(When) + 검증(Then): 저장도 같은 이유로 MEMBER_NOT_FOUND 로 거절돼야 한다
		assertThatThrownBy(() -> service.complete(7L, UserType.PLANNING, List.of("TNFD")))
				.isInstanceOf(CustomException.class)
				.extracting(e -> ((CustomException) e).getErrorCode()).isEqualTo(ErrorCode.MEMBER_NOT_FOUND);
		// 검증(Then): 거절됐으니 회원도 공시 기준도 저장되면 안 된다
		verify(memberRepository, never()).save(any(Member.class));
		verifyNoInteractions(orgFrameworkService);
	}

	@Test
	void 공시_기준_저장이_거절되면_회원을_마친_상태로_저장하지_않는다() {
		// 준비(Given): 아직 첫 설정을 안 한 기업 담당자(번호 7, 기업 3)가 저장소에 있다고 가정한다
		Member before = new Member(7L, 3L, "user@example.com", "hashed", "홍길동", MemberRole.CORP,
				MemberStatus.ACTIVE, false, "ESG팀", null);
		given(memberRepository.findByIdForUpdate(7L)).willReturn(Optional.of(before));
		// 준비(Given): 공시 기준 저장이 "없는 공시 기준입니다." 400 으로 거절된다고 가정한다
		doThrow(new CustomException(ErrorCode.INVALID_REQUEST, "없는 공시 기준입니다."))
				.when(orgFrameworkService).saveFrameworks(3L, List.of("NOPE"));
		// 준비(Given): 테스트 대상 서비스를 가짜들로 만든다
		OnboardingService service = new OnboardingService(memberRepository, orgFrameworkService);

		// 실행(When) + 검증(Then): 저장 요청은 공시 기준 거절이 그대로 올라와 실패해야 한다
		assertThatThrownBy(() -> service.complete(7L, UserType.PLANNING, List.of("NOPE")))
				.isInstanceOf(CustomException.class).hasMessage("없는 공시 기준입니다.");
		// 검증(Then): 공시 기준이 거절됐으니 회원을 첫 설정을 마친 상태로 저장하면 안 된다
		verify(memberRepository, never()).save(any(Member.class));
	}

	@Test
	void 관리자는_첫_설정을_할_수_없어_FORBIDDEN으로_거절한다() {
		// 준비(Given): 관리자(ADMIN)는 소속 기업이 없다(orgId=null)
		Member admin = new Member(7L, null, "admin@example.com", "hashed", "관리자", MemberRole.ADMIN,
				MemberStatus.ACTIVE, false, null, null);

		// 실행(When) + 검증(Then): skip · complete 모두 FORBIDDEN 으로 거절되고 아무것도 저장되지 않아야 한다
		assertForbiddenAndNothingSaved(admin);
	}

	@Test
	void 컨설턴트는_첫_설정을_할_수_없어_FORBIDDEN으로_거절한다() {
		// 준비(Given): 컨설턴트(CONSULTANT)는 기업(3번)이 있어도 기업 담당자가 아니다
		Member consultant = new Member(7L, 3L, "consultant@example.com", "hashed", "컨설턴트", MemberRole.CONSULTANT,
				MemberStatus.ACTIVE, false, null, null);

		// 실행(When) + 검증(Then): skip · complete 모두 FORBIDDEN 으로 거절되고 아무것도 저장되지 않아야 한다
		assertForbiddenAndNothingSaved(consultant);
	}

	@Test
	void 기업이_없는_기업_담당자는_첫_설정을_할_수_없어_FORBIDDEN으로_거절한다() {
		// 준비(Given): 기업 담당자(CORP)이지만 소속 기업이 없다(orgId=null)
		Member noOrg = new Member(7L, null, "user@example.com", "hashed", "홍길동", MemberRole.CORP,
				MemberStatus.ACTIVE, false, "ESG팀", null);

		// 실행(When) + 검증(Then): skip · complete 모두 FORBIDDEN 으로 거절되고 아무것도 저장되지 않아야 한다
		assertForbiddenAndNothingSaved(noOrg);
	}

	@Test
	void 이미_마쳤어도_권한이_없으면_ALREADY_ONBOARDED가_아니라_FORBIDDEN이다() {
		// 준비(Given): 이미 첫 설정을 마쳤지만(onboarded=true) 컨설턴트라 권한이 없는 회원
		Member doneConsultant = new Member(7L, 3L, "consultant@example.com", "hashed", "컨설턴트",
				MemberRole.CONSULTANT, MemberStatus.ACTIVE, true, null, null);

		// 실행(When) + 검증(Then): 권한 확인이 먼저이므로 409 가 아니라 FORBIDDEN 이어야 한다
		assertForbiddenAndNothingSaved(doneConsultant);
	}

	// 7번 회원으로 skip · complete 를 호출해 둘 다 FORBIDDEN 이고 저장이 없는지 확인한다
	private void assertForbiddenAndNothingSaved(Member member) {
		// 준비(Given): 저장소가 7번으로 넘겨받은 회원을 돌려준다
		given(memberRepository.findByIdForUpdate(7L)).willReturn(Optional.of(member));
		// 준비(Given): 테스트 대상 서비스를 가짜들로 만든다
		OnboardingService service = new OnboardingService(memberRepository, orgFrameworkService);

		// 실행(When) + 검증(Then): 건너뛰기는 CustomException(FORBIDDEN)으로 거절돼야 한다
		assertThatThrownBy(() -> service.skip(7L)).isInstanceOf(CustomException.class)
				.extracting(e -> ((CustomException) e).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
		// 실행(When) + 검증(Then): 저장도 같은 이유로 CustomException(FORBIDDEN)으로 거절돼야 한다
		assertThatThrownBy(() -> service.complete(7L, UserType.PLANNING, List.of("TNFD")))
				.isInstanceOf(CustomException.class)
				.extracting(e -> ((CustomException) e).getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN);
		// 검증(Then): 거절됐으니 회원은 저장되면 안 된다
		verify(memberRepository, never()).save(any(Member.class));
		// 검증(Then): 거절됐으니 공시 기준 저장 서비스는 전혀 호출되면 안 된다
		verifyNoInteractions(orgFrameworkService);
	}
}
