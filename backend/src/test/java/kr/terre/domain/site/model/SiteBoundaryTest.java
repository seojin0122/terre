package kr.terre.domain.site.model;

import static org.assertj.core.api.Assertions.assertThat;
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

	// 아래부터는 RED 없이 바로 통과하는 보강 테스트다(구현을 한 번에 넣었기 때문에 처음부터 통과한다).

	@Test
	void 고리의_점이_4개_미만이면_영역을_만들_수_없다() {
		// 준비(Given): 첫 점과 마지막 점은 같아 닫혀 있지만 점이 3개뿐인 고리(선분에 가까워 면이 되지 못한다).
		List<Position> shortRing = List.of(
				new Position(126.978, 37.566), new Position(126.980, 37.566), new Position(126.978, 37.566));

		// 실행(When) + 검증(Then): 점 개수 규칙(4개 이상)을 어겼으므로 IllegalArgumentException 이 나야 한다.
		assertThatThrownBy(() -> new SiteBoundary(List.of(List.of(shortRing))))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void 경도나_위도가_범위를_벗어나면_영역을_만들_수_없다() {
		// 준비(Given): 닫혀 있고 점도 5개지만 경도가 180 을 넘는 고리(경도는 -180~180 이어야 한다).
		List<Position> lngOutOfRange = squareRing(180.1, 37.566);
		// 준비(Given): 닫혀 있고 점도 5개지만 위도가 90 을 넘는 고리(위도는 -90~90 이어야 한다).
		List<Position> latOutOfRange = squareRing(126.978, 90.1);

		// 실행(When) + 검증(Then): 경도 위반은 예외가 나야 한다.
		assertThatThrownBy(() -> new SiteBoundary(List.of(List.of(lngOutOfRange))))
				.isInstanceOf(IllegalArgumentException.class);
		// 실행(When) + 검증(Then): 위도 위반도 예외가 나야 한다.
		assertThatThrownBy(() -> new SiteBoundary(List.of(List.of(latOutOfRange))))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void 폴리곤_목록이_비어_있으면_영역을_만들_수_없다() {
		// 준비(Given) + 실행(When) + 검증(Then): 폴리곤이 하나도 없는 빈 목록은 "영역 없음"이므로 예외가 나야 한다.
		assertThatThrownBy(() -> new SiteBoundary(List.of()))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void 닫힌_정상_사각형은_영역이_되고_값이_그대로_담긴다() {
		// 준비(Given): 첫 점과 마지막 점이 같은 닫힌 사각형(점 5개), 좌표는 모두 범위 안이다.
		List<Position> ring = squareRing(126.978, 37.566);
		// 준비(Given): 고리 1개 → 폴리곤 1개 → 영역에 넣을 폴리곤 목록.
		List<List<List<Position>>> polygons = List.of(List.of(ring));

		// 실행(When): 규칙을 모두 지키므로 예외 없이 만들어져야 한다.
		SiteBoundary boundary = new SiteBoundary(polygons);

		// 검증(Then): 넣은 폴리곤 목록이 변형 없이 그대로 담겨 있어야 한다.
		assertThat(boundary.polygons()).isEqualTo(polygons);
	}

	/** 왼쪽 아래 (lng, lat) 에서 시작하는 작은 닫힌 사각형 고리(점 5개, 마지막 점 = 첫 점)를 만든다. */
	private static List<Position> squareRing(double lng, double lat) {
		// 첫 점에서 시작해 한 바퀴 돌고 다시 첫 점으로 돌아오는 점 목록을 돌려준다.
		return List.of(
				new Position(lng, lat), new Position(lng + 0.001, lat), new Position(lng + 0.001, lat + 0.001),
				new Position(lng, lat + 0.001), new Position(lng, lat));
	}
}
