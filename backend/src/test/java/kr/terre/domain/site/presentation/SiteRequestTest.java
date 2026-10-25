package kr.terre.domain.site.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import kr.terre.domain.site.application.SiteCommand;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 사업장 요청의 위치 규칙: 영역이 있으면 위도 · 경도를 비워도 되고, 영역이 없으면 위도 · 경도가 꼭 있어야 한다. */
class SiteRequestTest {

	// 컨트롤러의 @Valid 와 같은 입력 검증기. Spring 없이 직접 만든다.
	private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

	// JSON 글자를 JsonNode 로 읽어 주는 Jackson 도구.
	private final ObjectMapper objectMapper = new ObjectMapper();

	// 이름과 위치 · 영역만 바꿔 요청을 만드는 도우미 (나머지 칸은 모두 비운다)
	private static SiteRequest request(Double lat, Double lng, JsonNode boundary) {
		return new SiteRequest("본사 공장", lat, lng, null, null, boundary, null, null, null, null, null, null);
	}

	@Test
	void 영역이_있으면_위도_경도를_비워도_입력_검증을_통과하고_명령이_만들어진다() {
		// 준비(Given): 서울 시청 근처 직사각형 GeoJSON Polygon (좌표는 [경도, 위도], 처음 점 = 끝 점)
		JsonNode boundary = objectMapper.readTree("""
				{"type":"Polygon","coordinates":[[[126.978,37.566],[126.980,37.566],[126.980,37.5675],[126.978,37.5675],[126.978,37.566]]]}
				""");
		// 준비(Given): 영역만 넣고 위도 · 경도 · 면적은 비운 요청
		SiteRequest request = request(null, null, boundary);

		// 실행(When) · 검증(Then): 컨트롤러의 @Valid 단계에서 거절되면 안 된다(위치는 서버가 영역에서 계산한다)
		assertThat(validator.validate(request)).isEmpty();
		// 실행(When): 서비스가 받는 명령으로 바꾼다
		SiteCommand command = request.toCommand();
		// 검증(Then): 영역은 담기고, 위도 · 경도는 0.0 같은 가짜 값이 아니라 비어(null) 있어야 한다
		assertThat(command.boundary()).isNotNull();
		assertThat(command.lat()).isNull();
		assertThat(command.lng()).isNull();
	}

	@Test
	void 영역도_위도_경도도_없으면_INVALID_REQUEST_로_거절한다() {
		// 준비(Given): 위치를 정할 값이 하나도 없는 요청 (영역 없음, 위도 · 경도 없음)
		SiteRequest request = request(null, null, null);

		// 실행(When) · 검증(Then): 사업장 위치를 알 수 없으므로 잘못된 요청(INVALID_REQUEST, 400) 이어야 한다
		assertThatThrownBy(request::toCommand)
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST);
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = {"null"})
	void 영역이_없거나_JSON_null이어도_좌표가_있으면_명령을_만든다(String json) {
		JsonNode boundary = json == null ? null : objectMapper.readTree(json);

		SiteCommand command = request(37.5, 127.0, boundary).toCommand();

		assertThat(command.boundary()).isNull();
		assertThat(command.lat()).isEqualTo(37.5);
		assertThat(command.lng()).isEqualTo(127.0);
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"1", "\"Polygon\"", "true", "[]", "{}",
			"{\"type\":null}", "{\"type\":1}", "{\"type\":true}",
			"{\"type\":{}}", "{\"type\":[]}", "{\"type\":\"Point\"}"
	})
	void 영역이나_type의_자료형이_틀리면_INVALID_REQUEST로_거절한다(String json) {
		SiteRequest request = request(37.5, 127.0, objectMapper.readTree(json));

		assertThatThrownBy(request::toCommand)
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST);
	}
}
