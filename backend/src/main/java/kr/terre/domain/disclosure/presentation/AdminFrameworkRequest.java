package kr.terre.domain.disclosure.presentation;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import kr.terre.domain.disclosure.model.Framework;

/**
 * POST /api/v1/admin/frameworks 요청 본문. 새 공시 기준 한 줄을 등록할 때 쓴다.
 * frontend/src/lib/api.ts 의 Framework 와 칸 이름을 맞춘다(version · sort 포함).
 */
public record AdminFrameworkRequest(
		@NotBlank(message = "공시 기준 코드를 입력해 주세요.")
		@Size(max = 20, message = "공시 기준 코드는 20자 이하여야 합니다.")
		String code,
		@NotBlank(message = "공시 기준 이름을 입력해 주세요.")
		@Size(max = 100, message = "공시 기준 이름은 100자 이하여야 합니다.")
		String name,
		@Size(max = 40, message = "판(version)은 40자 이하여야 합니다.")
		String version,
		@NotNull(message = "정렬 순서를 입력해 주세요.")
		@PositiveOrZero(message = "정렬 순서는 0 이상이어야 합니다.")
		Integer sort) {

	/** 요청 값을 서비스가 받는 도메인 객체 Framework 로 바꾼다. */
	public Framework toFramework() {
		// 1) 요청의 code · name · version · sort 를 그대로 담아 Framework 를 만든다
		return new Framework(code, name, version, sort);
	}
}
