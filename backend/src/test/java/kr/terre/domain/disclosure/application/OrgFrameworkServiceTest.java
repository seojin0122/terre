package kr.terre.domain.disclosure.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import kr.terre.domain.disclosure.model.Framework;
import kr.terre.domain.disclosure.model.FrameworkRepository;
import kr.terre.domain.disclosure.model.OrgFrameworkRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OrgFrameworkServiceTest {

	// 공시 기준 기준표 포트를 가짜로 대체한다.
	@Mock
	FrameworkRepository frameworkRepository;

	// 기업의 공시 기준 저장 포트를 가짜로 대체한다.
	@Mock
	OrgFrameworkRepository orgFrameworkRepository;

	@Test
	void 받은_코드를_그_기업의_공시_기준으로_저장한다() {
		// 준비(Given): 사용자가 고른 공시 기준 코드 목록
		List<String> codes = List.of("TNFD", "GRI101");
		// 준비(Given): 두 코드 모두 기준표에 있다고 가짜 포트가 답하게 한다 (없는 코드 확인을 통과시키려고)
		when(frameworkRepository.findExistingCodes(codes)).thenReturn(Set.of("TNFD", "GRI101"));
		// 준비(Given): 테스트 대상 서비스를 가짜 포트 두 개로 만든다
		OrgFrameworkService service = new OrgFrameworkService(frameworkRepository, orgFrameworkRepository);

		// 실행(When): 3번 기업의 공시 기준으로 두 코드를 저장한다
		service.saveFrameworks(3L, codes);

		// 검증(Then): 첫 설정도 기준 변경과 같은 기업 잠금을 얻은 뒤 저장해야 한다.
		InOrder order = inOrder(orgFrameworkRepository);
		order.verify(orgFrameworkRepository).lockOrg(3L);
		order.verify(orgFrameworkRepository).saveAll(3L, List.of("TNFD", "GRI101"));
	}

	@Test
	void 기준표에_없는_코드가_하나라도_있으면_400으로_거절하고_저장하지_않는다() {
		// 준비(Given): 한 개는 있고 한 개("NOPE")는 기준표에 없는 코드 목록
		List<String> codes = List.of("TNFD", "NOPE");
		// 준비(Given): 기준표 조회 결과는 실제 있는 "TNFD" 하나만 돌려주게 한다
		when(frameworkRepository.findExistingCodes(codes)).thenReturn(Set.of("TNFD"));
		// 준비(Given): 테스트 대상 서비스를 가짜 포트 두 개로 만든다
		OrgFrameworkService service = new OrgFrameworkService(frameworkRepository, orgFrameworkRepository);

		// 실행(When)+검증(Then): 없는 코드가 있으면 업무 예외(CustomException)로 거절돼야 한다
		assertThatThrownBy(() -> service.saveFrameworks(3L, codes))
				.isInstanceOf(CustomException.class)
				// 검증(Then): 없는 코드는 잘못된 요청이므로 에러 코드가 INVALID_REQUEST(400) 여야 한다
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST)
				// 검증(Then): 사용자에게 보일 문구가 정해진 그대로여야 한다
				.hasMessage("없는 공시 기준입니다.");
		// 검증(Then): 거절했으므로 기업의 공시 기준 저장소는 한 번도 불리면 안 된다
		verifyNoInteractions(orgFrameworkRepository);
	}

	@Test
	void 코드_목록이_null_이거나_비어_있으면_400으로_거절하고_포트를_부르지_않는다() {
		// 준비(Given): 테스트 대상 서비스를 가짜 포트 두 개로 만든다
		OrgFrameworkService service = new OrgFrameworkService(frameworkRepository, orgFrameworkRepository);

		// 실행(When)+검증(Then): 목록이 null 이면 INVALID_REQUEST(400) 와 안내 문구로 거절돼야 한다
		assertThatThrownBy(() -> service.saveFrameworks(3L, null))
				// 검증(Then): 던져진 것이 업무 예외(CustomException)여야 한다
				.isInstanceOf(CustomException.class)
				// 검증(Then): 잘못된 요청이므로 오류 코드가 INVALID_REQUEST 여야 한다
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST)
				// 검증(Then): 사용자에게 보일 문구가 정해진 그대로여야 한다
				.hasMessage("공시 기준을 하나 이상 골라 주세요.");

		// 실행(When)+검증(Then): 빈 목록 [] 도 똑같이 거절돼야 한다
		assertThatThrownBy(() -> service.saveFrameworks(3L, List.of()))
				// 검증(Then): 업무 예외여야 한다
				.isInstanceOf(CustomException.class)
				// 검증(Then): 오류 코드가 INVALID_REQUEST 여야 한다
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST)
				// 검증(Then): 문구가 같아야 한다
				.hasMessage("공시 기준을 하나 이상 골라 주세요.");

		// 검증(Then): 입력이 틀렸으니 기준표 조회 포트는 한 번도 불리면 안 된다
		verifyNoInteractions(frameworkRepository);
		// 검증(Then): 저장 포트도 한 번도 불리면 안 된다
		verifyNoInteractions(orgFrameworkRepository);
	}

	@Test
	void 목록에_null_원소가_있으면_없는_공시_기준으로_400_거절하고_포트를_부르지_않는다() {
		// 준비(Given): 두 번째 원소가 null 인 목록 ["TNFD", null]
		List<String> codes = Arrays.asList("TNFD", null);
		// 준비(Given): 테스트 대상 서비스를 가짜 포트 두 개로 만든다
		OrgFrameworkService service = new OrgFrameworkService(frameworkRepository, orgFrameworkRepository);

		// 실행(When)+검증(Then): null 원소는 없는 공시 기준으로 보고 거절돼야 한다
		assertThatThrownBy(() -> service.saveFrameworks(3L, codes))
				// 검증(Then): 업무 예외여야 한다 (NPE 같은 다른 예외면 안 된다)
				.isInstanceOf(CustomException.class)
				// 검증(Then): 오류 코드가 INVALID_REQUEST(400) 여야 한다
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST)
				// 검증(Then): 문구가 "없는 공시 기준입니다." 여야 한다
				.hasMessage("없는 공시 기준입니다.");

		// 검증(Then): 기준표 조회 포트는 불리면 안 된다
		verifyNoInteractions(frameworkRepository);
		// 검증(Then): 저장 포트도 불리면 안 된다
		verifyNoInteractions(orgFrameworkRepository);
	}

	@Test
	void 중복_코드는_순서를_지키며_없애고_확인과_저장을_한다() {
		// 준비(Given): "TNFD" 가 두 번 들어 있는 목록
		List<String> codes = List.of("TNFD", "TNFD", "GRI101");
		// 준비(Given): 중복을 없앤 ["TNFD","GRI101"] 로 물을 때만 두 코드가 모두 있다고 답하게 한다 (중복이 남은 채 부르면 stub 이 안 맞는다)
		when(frameworkRepository.findExistingCodes(List.of("TNFD", "GRI101"))).thenReturn(Set.of("TNFD", "GRI101"));
		// 준비(Given): 테스트 대상 서비스를 가짜 포트 두 개로 만든다
		OrgFrameworkService service = new OrgFrameworkService(frameworkRepository, orgFrameworkRepository);

		// 실행(When): 에러 없이 저장돼야 한다
		service.saveFrameworks(3L, codes);

		// 검증(Then): 3번 기업에 중복이 없고 입력 순서가 유지된 목록이 저장 요청돼야 한다
		verify(orgFrameworkRepository).saveAll(3L, List.of("TNFD", "GRI101"));
	}

	@Test
	void 바꾸기는_검사를_통과하면_잠그고_바꾼_뒤_바뀐_목록을_돌려준다() {
		// 준비(Given): "TNFD" 가 두 번 들어 있는 새 목록
		List<String> codes = List.of("ESRS_E4", "TNFD", "TNFD");
		// 준비(Given): 중복을 없앤 목록으로 물을 때 두 코드가 모두 있다고 답하게 한다
		when(frameworkRepository.findExistingCodes(List.of("ESRS_E4", "TNFD"))).thenReturn(Set.of("ESRS_E4", "TNFD"));
		// 준비(Given): 바꾼 뒤 다시 읽으면 정렬 순서(sort)대로 TNFD(1), ESRS_E4(3) 가 온다고 답하게 한다
		List<Framework> saved = List.of(new Framework("TNFD", "TNFD 권고 공시", "2023", 1),
				new Framework("ESRS_E4", "ESRS E4", "2023", 3));
		when(orgFrameworkRepository.findByOrgId(3L)).thenReturn(saved);
		// 준비(Given): 테스트 대상 서비스를 가짜 포트 두 개로 만든다
		OrgFrameworkService service = new OrgFrameworkService(frameworkRepository, orgFrameworkRepository);

		// 실행(When): 3번 기업의 공시 기준을 바꾼다
		List<Framework> result = service.replaceFrameworks(3L, codes);

		// 검증(Then): 잠금 → 바꾸기(중복 없는 목록) → 다시 읽기 순서로 불려야 한다(잠그기 전에 바꾸면 동시 요청이 섞인다)
		InOrder order = inOrder(orgFrameworkRepository);
		order.verify(orgFrameworkRepository).lockOrg(3L);
		order.verify(orgFrameworkRepository).replaceAll(3L, List.of("ESRS_E4", "TNFD"));
		order.verify(orgFrameworkRepository).findByOrgId(3L);
		// 검증(Then): 다시 읽은 목록을 그대로 돌려줘야 한다
		assertThat(result).isEqualTo(saved);
		// 검증(Then): 바꾸기는 첫 설정의 추가 저장(saveAll)을 쓰지 않는다(뺀 기준이 남으면 안 되므로)
		verify(orgFrameworkRepository, never()).saveAll(anyLong(), anyList());
	}

	@Test
	void 바꾸기에서_입력이_틀리면_첫_설정과_같은_400으로_거절하고_잠그지도_바꾸지도_않는다() {
		// 준비(Given): 기준표에는 "TNFD" 만 있다고 답하게 한다
		when(frameworkRepository.findExistingCodes(List.of("TNFD", "NOPE"))).thenReturn(Set.of("TNFD"));
		// 준비(Given): 테스트 대상 서비스를 가짜 포트 두 개로 만든다
		OrgFrameworkService service = new OrgFrameworkService(frameworkRepository, orgFrameworkRepository);

		// 실행(When)+검증(Then): 빈 목록 · null · null 원소 · 없는 코드 모두 첫 설정과 같은 문구의 INVALID_REQUEST 여야 한다
		assertThatThrownBy(() -> service.replaceFrameworks(3L, List.of()))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST)
				.hasMessage("공시 기준을 하나 이상 골라 주세요.");
		assertThatThrownBy(() -> service.replaceFrameworks(3L, null))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST)
				.hasMessage("공시 기준을 하나 이상 골라 주세요.");
		assertThatThrownBy(() -> service.replaceFrameworks(3L, Arrays.asList("TNFD", null)))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST)
				.hasMessage("없는 공시 기준입니다.");
		assertThatThrownBy(() -> service.replaceFrameworks(3L, List.of("TNFD", "NOPE")))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST)
				.hasMessage("없는 공시 기준입니다.");

		// 검증(Then): 거절했으므로 기업 공시 기준 저장소(잠금 · 바꾸기 · 읽기)는 한 번도 불리면 안 된다
		verifyNoInteractions(orgFrameworkRepository);
	}

	@Test
	void 기업이_고른_공시_기준은_저장소가_준_정렬_순서_그대로_돌려준다() {
		// 준비(Given): 3번 기업이 고른 기준이 정렬 순서대로 하나 있다고 답하게 한다
		List<Framework> saved = List.of(new Framework("GRI101", "GRI 101", "2024", 2));
		when(orgFrameworkRepository.findByOrgId(3L)).thenReturn(saved);
		// 준비(Given): 테스트 대상 서비스를 가짜 포트 두 개로 만든다
		OrgFrameworkService service = new OrgFrameworkService(frameworkRepository, orgFrameworkRepository);

		// 실행(When)+검증(Then): 저장소가 준 목록을 그대로 돌려줘야 한다
		assertThat(service.frameworksOf(3L)).isEqualTo(saved);
		// 검증(Then): 읽기만 하므로 기준표 조회 포트는 불리면 안 된다
		verifyNoInteractions(frameworkRepository);
	}
}
