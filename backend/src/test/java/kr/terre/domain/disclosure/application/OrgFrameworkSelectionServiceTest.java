package kr.terre.domain.disclosure.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.longThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import kr.terre.domain.disclosure.model.Framework;
import kr.terre.global.security.actor.MemberRole;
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

	@InjectMocks
	OrgFrameworkSelectionService service;

	// 3번 기업의 기업 담당자
	private final Actor corp = new Actor(10L, MemberRole.CORP, 3L);
	// 정렬 순서대로 된 목록 예시
	private final List<Framework> listed = List.of(new Framework("TNFD", "TNFD 권고 공시", "2023", 1));
	// 공개 계약은 도메인 모델 대신 코드 · 명칭 · 버전만 담는다.
	private final List<OrgFrameworkSelection> selected = List.of(
			new OrgFrameworkSelection("TNFD", "TNFD 권고 공시", "2023"));

	@Test
	void 기업_담당자는_자기_기업의_공시_기준을_바꾸고_바뀐_목록을_받는다() {
		// 준비(Given): 3번 기업을 ["TNFD"] 로 바꾸면 바뀐 목록이 온다고 답하게 한다
		when(orgFrameworkService.replaceFrameworks(3L, List.of("TNFD"))).thenReturn(listed);

		// 실행(When)+검증(Then): 자기 기업(3번) 것을 바꾸고 공개 항목으로 바꾼 목록을 돌려줘야 한다
		assertThat(service.change(corp, List.of("TNFD"))).isEqualTo(selected);
	}

	@Test
	void 컨설턴트_관리자_소속_기업_없는_담당자는_바꾸기가_403이고_아무것도_바꾸지_않는다() {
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
	void 기업_담당자는_org_를_생략하든_자기_기업_다른_기업_없는_기업을_주든_자기_기업_목록만_본다() {
		// 준비(Given): 3번 기업의 목록을 돌려주게 한다
		when(orgFrameworkService.frameworksOf(3L)).thenReturn(listed);

		// 실행(When)+검증(Then): org 생략 · 자기 기업(3) · 다른 기업(9) · 없는 기업(99999) 모두 3번 기업 목록이어야 한다
		assertThat(service.frameworks(corp, null)).isEqualTo(selected);
		assertThat(service.frameworks(corp, 3L)).isEqualTo(selected);
		assertThat(service.frameworks(corp, 9L)).isEqualTo(selected);
		assertThat(service.frameworks(corp, 99_999L)).isEqualTo(selected);
		// 검증(Then): 3번 기업 목록만 네 번 읽고, 다른 기업 목록은 한 번도 읽지 않는다
		verify(orgFrameworkService, times(4)).frameworksOf(3L);
		verify(orgFrameworkService, never()).frameworksOf(longThat(org -> org != 3L));
	}

	@Test
	void 소속_기업이_없는_기업_담당자는_조회가_403이다() {
		// 실행(When)+검증(Then): 소속 기업이 없으면 org 를 주어도 FORBIDDEN(403) 이어야 한다
		Actor noOrg = new Actor(40L, MemberRole.CORP, null);
		assertThatThrownBy(() -> service.frameworks(noOrg, 3L))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.FORBIDDEN);
		// 검증(Then): 어느 기업 목록도 읽지 않는다
		verifyNoInteractions(orgFrameworkService);
	}

	@Test
	void 직원이_기업을_고르지_않으면_400이다() {
		for (MemberRole role : List.of(MemberRole.CONSULTANT, MemberRole.ADMIN)) {
			// 실행(When)+검증(Then): 컨설턴트 · 관리자가 org 를 생략하면 INVALID_REQUEST(400) 와 안내 문구여야 한다
			assertThatThrownBy(() -> service.frameworks(new Actor(20L, role, null), null))
					.as("%s 의 조회", role)
					.isInstanceOf(CustomException.class)
					.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST)
					.hasMessage("기업을 먼저 골라 주세요.");
		}
		// 검증(Then): 어느 기업 목록도 읽지 않는다
		verifyNoInteractions(orgFrameworkService);
	}

	@Test
	void 직원은_고른_기업의_목록을_그대로_받고_없는_기업이면_빈_목록이다() {
		// 준비(Given): 5번 기업은 목록이 있고, 99번 기업은 없어서 고른 기준도 없다(빈 목록)고 답하게 한다
		when(orgFrameworkService.frameworksOf(5L)).thenReturn(listed);
		when(orgFrameworkService.frameworksOf(99L)).thenReturn(List.of());

		for (MemberRole role : List.of(MemberRole.CONSULTANT, MemberRole.ADMIN)) {
			Actor staff = new Actor(20L, role, null);
			// 실행(When)+검증(Then): 고른 기업(5번)의 목록이어야 한다
			assertThat(service.frameworks(staff, 5L)).as("%s 의 5번 기업 조회", role).isEqualTo(selected);
			// 실행(When)+검증(Then): 없는 기업(99번)은 거절하지 않고 빈 목록이어야 한다
			assertThat(service.frameworks(staff, 99L)).as("%s 의 없는 기업 조회", role).isEmpty();
		}
	}
}
