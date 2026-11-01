package kr.terre.domain.disclosure.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import kr.terre.domain.disclosure.model.Framework;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.domain.organization.application.OrganizationService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OrgFrameworkSelectionServiceTest {

	// 검사 · 저장 규칙을 가진 서비스를 가짜로 대체한다(이 테스트는 권한과 대상 기업만 본다).
	@Mock
	OrgFrameworkService orgFrameworkService;

	// 기업이 있는지 묻는 기업 공개 서비스를 가짜로 대체한다.
	@Mock
	OrganizationService organizationService;

	@InjectMocks
	OrgFrameworkSelectionService service;

	// 3번 기업의 기업 담당자
	private final Actor corp = new Actor(10L, MemberRole.CORP, 3L);
	// 정렬 순서대로 바뀐 목록 예시
	private final List<Framework> changed = List.of(new Framework("TNFD", "TNFD 권고 공시", "2023", 1));

	@Test
	void 기업_담당자는_자기_기업의_공시_기준을_바꾸고_바뀐_목록을_받는다() {
		// 준비(Given): 3번 기업을 ["TNFD"] 로 바꾸면 바뀐 목록이 온다고 답하게 한다
		when(orgFrameworkService.replaceFrameworks(3L, List.of("TNFD"))).thenReturn(changed);

		// 실행(When)+검증(Then): 자기 기업(3번) 것을 바꾸고 바뀐 목록을 그대로 돌려줘야 한다
		assertThat(service.change(corp, List.of("TNFD"))).isEqualTo(changed);
	}

	@Test
	void 컨설턴트_관리자_소속_기업_없는_담당자는_403이고_아무것도_바꾸지_않는다() {
		// 준비(Given): 바꿀 권한이 없는 세 사람
		List<Actor> denied = List.of(new Actor(20L, MemberRole.CONSULTANT, null),
				new Actor(30L, MemberRole.ADMIN, null), new Actor(40L, MemberRole.CORP, null));

		for (Actor actor : denied) {
			// 실행(When)+검증(Then): 모두 FORBIDDEN(403) 과 정해진 문구로 거절돼야 한다
			assertThatThrownBy(() -> service.change(actor, List.of("TNFD")))
					.as("%s 의 바꾸기", actor)
					.isInstanceOf(CustomException.class)
					.hasFieldOrPropertyWithValue("errorCode", ErrorCode.FORBIDDEN)
					.hasMessage("기업 담당자만 공시 기준을 바꿀 수 있습니다.");
		}
		// 검증(Then): 권한이 없으면 검사 · 저장 서비스는 한 번도 불리면 안 된다
		verifyNoInteractions(orgFrameworkService);
	}

	@Test
	void 기업_담당자는_org_를_주지_않거나_자기_기업_번호를_주면_자기_기업_목록을_본다() {
		// 준비(Given): 3번 기업의 목록을 돌려주게 한다
		when(orgFrameworkService.frameworksOf(3L)).thenReturn(changed);

		// 실행(When)+검증(Then): org 없이도, org=3 으로도 같은 목록이어야 한다
		assertThat(service.frameworks(corp, null)).isEqualTo(changed);
		assertThat(service.frameworks(corp, 3L)).isEqualTo(changed);
		// 검증(Then): 기업 담당자는 기업이 있는지 따로 묻지 않는다(소속 기업이 곧 대상)
		verifyNoInteractions(organizationService);
	}

	@Test
	void 기업_담당자가_다른_기업_번호를_주면_403이다() {
		// 실행(When)+검증(Then): 소속 3번이 org=9 를 보려 하면 FORBIDDEN(403) 이어야 한다
		assertThatThrownBy(() -> service.frameworks(corp, 9L))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.FORBIDDEN)
				.hasMessage("다른 기업의 보고서는 볼 수 없습니다.");
		// 검증(Then): 다른 기업의 목록은 읽지 않는다
		verifyNoInteractions(orgFrameworkService);
	}

	@Test
	void 직원은_고른_기업의_목록을_보고_기업을_고르지_않았거나_없는_기업이면_400이다() {
		// 준비(Given): 컨설턴트 한 명, 5번 기업은 있고 99번 기업은 없다고 답하게 한다
		Actor consultant = new Actor(20L, MemberRole.CONSULTANT, null);
		when(organizationService.nameOf(5L)).thenReturn(Optional.of("테르전자"));
		when(organizationService.nameOf(99L)).thenReturn(Optional.empty());
		when(orgFrameworkService.frameworksOf(5L)).thenReturn(changed);

		// 실행(When)+검증(Then): 있는 기업(5번)을 고르면 그 기업의 목록이어야 한다
		assertThat(service.frameworks(consultant, 5L)).isEqualTo(changed);
		// 실행(When)+검증(Then): 기업을 고르지 않으면 INVALID_REQUEST(400) 와 안내 문구여야 한다
		assertThatThrownBy(() -> service.frameworks(consultant, null))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST)
				.hasMessage("기업을 먼저 골라 주세요.");
		// 실행(When)+검증(Then): 없는 기업 번호도 같은 400 이어야 한다(다른 고객사 예시를 대신 보여 주지 않는다)
		assertThatThrownBy(() -> service.frameworks(consultant, 99L))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST)
				.hasMessage("기업을 먼저 골라 주세요.");
		// 검증(Then): 목록은 있는 기업(5번)에 대해서만 읽었어야 한다
		verify(orgFrameworkService).frameworksOf(5L);
	}
}
