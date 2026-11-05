package kr.terre.domain.member.model;

import kr.terre.global.security.actor.MemberRole;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class MemberTest {

	@Test
	void ACTIVE_회원만_로그인할_수_있다() {
		// 준비(Given): 같은 회원에서 상태만 다른 두 명(사용 중, 정지)
		Member active = new Member(1L, 3L, "user@example.com", "hashed", "홍길동", MemberRole.CORP,
				MemberStatus.ACTIVE, false, null, null);
		Member disabled = new Member(1L, 3L, "user@example.com", "hashed", "홍길동", MemberRole.CORP,
				MemberStatus.DISABLED, false, null, null);

		// 검증(Then): 사용 중(ACTIVE)이면 로그인할 수 있다
		assertThat(active.canLogin()).isTrue();
		// 검증(Then): 정지(DISABLED)이면 로그인할 수 없다
		assertThat(disabled.canLogin()).isFalse();
	}
}
