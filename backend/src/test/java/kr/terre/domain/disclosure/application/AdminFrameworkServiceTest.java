package kr.terre.domain.disclosure.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import kr.terre.domain.disclosure.model.Framework;
import kr.terre.domain.disclosure.model.FrameworkRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AdminFrameworkServiceTest {

	// 공시 기준 기준표 저장소 포트를 가짜로 대체한다.
	@Mock
	FrameworkRepository frameworkRepository;

	@Test
	void ADMIN이_새_기준코드로_등록하면_저장소에_그대로_저장된다() {
		// 준비(Given): 새로 등록할 공시 기준(아직 기준표에 없는 코드 "ISSB")
		Framework framework = new Framework("ISSB", "ISSB 기준", "2023", 5);
		// 준비(Given): "ISSB" 코드는 기준표에 아직 없다고 가짜 포트가 답하게 한다
		when(frameworkRepository.existsByCode("ISSB")).thenReturn(false);
		// 준비(Given): 테스트 대상 서비스를 가짜 포트로 만든다
		AdminFrameworkService service = new AdminFrameworkService(frameworkRepository);

		// 실행(When): ADMIN 이 새 공시 기준 등록을 요청한다
		service.register(framework);

		// 검증(Then): 등록은 기존 값을 덮지 않도록 INSERT 전용(insert)으로 요청한 값 그대로 한 번 저장해야 한다
		verify(frameworkRepository).insert(framework);
		// 검증(Then): 갱신까지 하는 save 는 등록에서 쓰면 안 된다
		verify(frameworkRepository, never()).save(any());
	}

	@Test
	void 이미_있는_기준코드로_등록하면_저장하지_않고_409로_거절한다() {
		// 준비(Given): 이미 기준표에 있는 코드("TNFD")로 등록을 시도하는 요청
		Framework framework = new Framework("TNFD", "TNFD 기준", "1.0", 1);
		// 준비(Given): "TNFD" 코드가 이미 기준표에 있다고 가짜 포트가 답하게 한다
		when(frameworkRepository.existsByCode("TNFD")).thenReturn(true);
		// 준비(Given): 테스트 대상 서비스를 가짜 포트로 만든다
		AdminFrameworkService service = new AdminFrameworkService(frameworkRepository);

		// 실행(When)+검증(Then): 이미 있는 코드이므로 업무 예외(CustomException)로 거절돼야 한다
		assertThatThrownBy(() -> service.register(framework))
				.isInstanceOfSatisfying(CustomException.class,
						// 검증(Then): 이미 존재하는 공시 기준이므로 오류 코드가 FRAMEWORK_ALREADY_EXISTS(409) 여야 한다
						error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.FRAMEWORK_ALREADY_EXISTS));

		// 검증(Then): 거절했으므로 저장소에 아무것도 추가하면 안 된다
		verify(frameworkRepository, never()).insert(any());
	}

	@Test
	void 구분자만으로_된_코드는_저장하지_않고_400으로_거절한다() {
		// 준비(Given): 밑줄만으로 된 코드("___"). 엑셀 검사에서 구분자를 지우면 빈 코드가 되어 어떤 행과도 맞출 수 없다
		Framework framework = new Framework("___", "구분자만 있는 기준", "1.0", 9);
		// 준비(Given): 테스트 대상 서비스를 가짜 포트로 만든다
		AdminFrameworkService service = new AdminFrameworkService(frameworkRepository);

		// 실행(When)+검증(Then): 쓸 수 없는 코드이므로 FRAMEWORK_CODE_INVALID(400)로 거절돼야 한다
		assertThatThrownBy(() -> service.register(framework))
				.isInstanceOfSatisfying(CustomException.class,
						error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.FRAMEWORK_CODE_INVALID));

		// 검증(Then): 거절했으므로 저장소에 아무것도 추가하면 안 된다
		verify(frameworkRepository, never()).insert(any());
	}

	@Test
	void 기존_코드와_대소문자_구분자만_다른_코드는_저장하지_않고_409로_거절한다() {
		// 준비(Given): 이미 "ESRS_E4"가 있는데 대소문자만 다른 "esrs_e4"를 등록하려 한다.
		//    엑셀 검사는 둘을 같은 코드로 보므로, 둘 다 있으면 기존 ESRS_E4 행까지 모호하다고 건너뛰게 된다
		Framework framework = new Framework("esrs_e4", "소문자 ESRS", "1.0", 9);
		// 준비(Given): 원문 그대로의 "esrs_e4"는 기준표에 없다고 가짜 포트가 답하게 한다
		when(frameworkRepository.existsByCode("esrs_e4")).thenReturn(false);
		// 준비(Given): 기준표에는 "ESRS_E4"가 이미 있다고 가짜 포트가 답하게 한다
		when(frameworkRepository.findAll()).thenReturn(List.of(new Framework("ESRS_E4", "ESRS E4", "2023", 3)));
		// 준비(Given): 테스트 대상 서비스를 가짜 포트로 만든다
		AdminFrameworkService service = new AdminFrameworkService(frameworkRepository);

		// 실행(When)+검증(Then): 정규화하면 같은 코드이므로 FRAMEWORK_CODE_CONFLICT(409)로 거절돼야 한다
		assertThatThrownBy(() -> service.register(framework))
				.isInstanceOfSatisfying(CustomException.class,
						error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.FRAMEWORK_CODE_CONFLICT));

		// 검증(Then): 거절했으므로 저장소에 아무것도 추가하면 안 된다
		verify(frameworkRepository, never()).insert(any());
	}

	@Test
	void ADMIN이_존재하는_기준코드를_수정하면_저장소에_그대로_저장된다() {
		// 준비(Given): 이미 기준표에 있는 코드("TNFD")를 다른 이름·판·정렬로 수정하는 요청
		Framework framework = new Framework("TNFD", "TNFD 기준(수정)", "2.0", 2);
		// 준비(Given): "TNFD" 코드가 기준표에 이미 있다고 가짜 포트가 답하게 한다
		when(frameworkRepository.existsByCode("TNFD")).thenReturn(true);
		// 준비(Given): 테스트 대상 서비스를 가짜 포트로 만든다
		AdminFrameworkService service = new AdminFrameworkService(frameworkRepository);

		// 실행(When): ADMIN 이 기존 공시 기준 수정을 요청한다
		Framework result = service.update(framework);

		// 검증(Then): 요청한 수정 값 그대로 저장소의 save 가 한 번 불려야 한다
		verify(frameworkRepository).save(framework);
		// 검증(Then): 반환 값도 요청에 쓴 수정된 framework 와 같아야 한다
		assertThat(result).isEqualTo(framework);
	}

	@Test
	void 존재하지_않는_기준코드를_수정하려_하면_저장하지_않고_404로_거절한다() {
		// 준비(Given): 기준표에 없는 코드("UNKNOWN")로 수정을 시도하는 요청
		Framework framework = new Framework("UNKNOWN", "없는 기준", "1.0", 1);
		// 준비(Given): "UNKNOWN" 코드는 기준표에 없다고 가짜 포트가 답하게 한다
		when(frameworkRepository.existsByCode("UNKNOWN")).thenReturn(false);
		// 준비(Given): 테스트 대상 서비스를 가짜 포트로 만든다
		AdminFrameworkService service = new AdminFrameworkService(frameworkRepository);

		// 실행(When)+검증(Then): 없는 코드이므로 업무 예외(CustomException)로 거절돼야 한다
		assertThatThrownBy(() -> service.update(framework))
				.isInstanceOfSatisfying(CustomException.class,
						// 검증(Then): 공시 기준을 찾을 수 없으므로 오류 코드가 FRAMEWORK_NOT_FOUND(404) 여야 한다
						error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.FRAMEWORK_NOT_FOUND));

		// 검증(Then): 거절했으므로 저장소의 save 는 한 번도 불리면 안 된다
		verify(frameworkRepository, never()).save(any());
	}
}
