package kr.terre.domain.disclosure.presentation;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import kr.terre.domain.disclosure.model.Framework;

/**
 * PUT /api/v1/admin/frameworks/{code} 요청 본문. 이미 있는 공시 기준 한 줄을 수정할 때 쓴다.
 * code 는 경로 변수로 받으므로 본문에는 넣지 않는다.
 */
public record AdminFrameworkUpdateRequest(
		@NotBlank(message = "공시 기준 이름을 입력해 주세요.")
		@Size(max = 100, message = "공시 기준 이름은 100자 이하여야 합니다.")
		String name,
		@Size(max = 40, message = "판(version)은 40자 이하여야 합니다.")
		String version,
		@NotNull(message = "정렬 순서를 입력해 주세요.")
		@PositiveOrZero(message = "정렬 순서는 0 이상이어야 합니다.")
		Integer sort) {

	/** 경로에서 받은 code 와 요청 값을 합쳐 서비스가 받는 도메인 객체 Framework 로 바꾼다. */
	public Framework toFramework(String code) {
		// 1) 경로의 code 와 본문의 name · version · sort 를 합쳐 Framework 를 만든다
		return new Framework(code, name, version, sort);
	}
}
