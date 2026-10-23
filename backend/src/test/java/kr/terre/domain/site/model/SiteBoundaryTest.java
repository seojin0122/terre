package kr.terre.domain.site.model;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class SiteBoundaryTest {

	@Test
	void 고리의_첫_점과_마지막_점이_다르면_영역을_만들_수_없다() {
		// 준비(Given): 사각형 모양이지만 마지막 점(126.979, 37.566)이 첫 점(126.978, 37.566)과 달라 닫히지 않은 고리. 점은 5개라 개수 규칙은 통과한다.
		List<Position> openRing = List.of(
				new Position(126.978, 37.566), new Position(126.980, 37.566), new Position(126.980, 37.5675),
				new Position(126.978, 37.5675), new Position(126.979, 37.566));

		// 실행(When) + 검증(Then): 고리 1개짜리 폴리곤 1개로 영역을 만들면 IllegalArgumentException(잘못된 값이라는 뜻의 자바 예외)이 나야 한다.
		// 현재는 검증이 없어 예외 없이 만들어지므로 이 단언에서 실패한다.
		assertThatThrownBy(() -> new SiteBoundary(List.of(List.of(openRing))))
				.isInstanceOf(IllegalArgumentException.class);
	}
}
