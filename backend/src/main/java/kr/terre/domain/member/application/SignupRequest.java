package kr.terre.domain.member.application;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;

/**
 * 가입 요청. 가입 화면에서 받은 값을 그대로 담는다.
 * 각 칸의 검증 규칙은 어노테이션(검증 표시)으로 적고, 어긴 칸의 message 가 400 응답의 이유 문구가 된다.
 */
public record SignupRequest(
		// 이메일: 길이는 DB 칸(320자)을 넘지 않아야 한다(@Size). null 이면 @NotNull, 빈 값·형식 오류면 @Pattern 이 걸린다. 두 문구를 같게 해서 어느 쪽이 먼저 뽑혀도 같다.
		// 정규식은 "공백 없는 글자 + @ + 공백 없는 글자 + . + 공백 없는 글자" 모양이다. 예: "a@b.com" 통과, "not-an-email" 거절.
		@NotNull(message = "이메일 형식이 맞지 않습니다.")
		@Pattern(regexp = "^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$", message = "이메일 형식이 맞지 않습니다.")
		@Size(max = 320, message = "이메일은 320자 이하여야 합니다.")
		String email,
		// 비밀번호: null 은 @NotNull, 8자 미만(예: "1234567")은 @Size 가 걸린다. 문구는 같다.
		@NotNull(message = "비밀번호는 8자 이상이어야 합니다.")
		@Size(min = 8, message = "비밀번호는 8자 이상이어야 합니다.")
		String password,
		// 이름: null · 빈 문자열 · 공백뿐("   ")이면 거절하고, DB 칸(100자)을 넘으면 거절한다.
		@NotBlank(message = "이름을 적어 주세요.")
		@Size(max = 100, message = "이름은 100자 이하로 적어 주세요.")
		String name,
		// 회사 이름: 이름과 같은 방식으로 거절하고, DB 칸(200자)을 넘으면 거절한다.
		@NotBlank(message = "회사 이름을 적어 주세요.")
		@Size(max = 200, message = "회사 이름은 200자 이하로 적어 주세요.")
		String orgName,
		// 약관 동의: false 면 거절한다(@AssertTrue 는 true 만 통과시킨다).
		@AssertTrue(message = "이용약관과 개인정보 처리방침에 동의해 주세요.")
		boolean agreedTerms) {

	/**
	 * 비밀번호는 BCrypt 가 받을 수 있는 한계(UTF-8 72바이트) 이하여야 한다. 넘으면 BCrypt 가 예외를 던져 500 이 되므로 여기서 400 으로 거절한다.
	 * 영문은 1자가 1바이트라 72자, 한글은 1자가 3바이트라 24자까지다. null 은 @NotNull 이 따로 거절하므로 이 검사는 통과시킨다.
	 */
	@AssertTrue(message = "비밀번호는 영문 기준 72자(72바이트) 이하여야 합니다.")
	public boolean isPasswordWithinBcryptLimit() {
		// 1) 비밀번호가 없으면(null) @NotNull 이 거절하니 여기서는 통과(true)시킨다
		// 2) UTF-8 로 바꾼 바이트 수가 72 이하일 때만 통과시킨다. 예: 영문 72자 true, 영문 73자 false, 한글 24자(72바이트) true, 한글 25자(75바이트) false
		return password == null || password.getBytes(StandardCharsets.UTF_8).length <= 72;
	}
}
