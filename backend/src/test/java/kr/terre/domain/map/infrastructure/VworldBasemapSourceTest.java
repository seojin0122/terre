package kr.terre.domain.map.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicReference;
import kr.terre.domain.map.model.BasemapLayer;
import kr.terre.domain.map.model.BasemapSourceException;
import kr.terre.domain.map.model.TileCoords;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 실제 브이월드 대신 이 PC 안의 가짜 서버로 요청 주소 · 헤더 · 응답 처리를 확인한다(외부 호출 없음). */
class VworldBasemapSourceTest {

	static final String KEY = "TEST-KEY-0000";
	HttpServer server;
	String base;
	final AtomicReference<String> path = new AtomicReference<>();
	final AtomicReference<String> referer = new AtomicReference<>();
	volatile int status = 200;
	volatile String type = "image/jpeg";
	volatile byte[] body = { (byte) 0xFF, (byte) 0xD8, 7 };

	@BeforeEach
	void start() throws Exception {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", ex -> {
			path.set(ex.getRequestURI().getPath());
			referer.set(ex.getRequestHeaders().getFirst("Referer"));
			ex.getResponseHeaders().set("Content-Type", type);
			ex.sendResponseHeaders(status, body.length);
			ex.getResponseBody().write(body);
			ex.close();
		});
		server.start();
		base = "http://127.0.0.1:" + server.getAddress().getPort() + "/req/wmts/1.0.0/";
	}

	@AfterEach
	void stop() { server.stop(0); }

	@Test
	void WMTS_주소는_키_레이어_z_행_열_순서이고_그림을_그대로_돌려준다() {
		var source = new VworldBasemapSource(KEY, "", base);

		byte[] tile = source.tile(BasemapLayer.SATELLITE, new TileCoords(16, 55950, 25930));

		assertThat(tile).containsExactly(body);
		assertThat(path.get()).isEqualTo("/req/wmts/1.0.0/" + KEY + "/Satellite/16/25930/55950.jpeg");
		assertThat(referer.get()).as("등록 주소가 없으면 Referer 를 보내지 않는다").isNull();
	}

	@Test
	void 지명_겹침은_PNG_주소이고_등록한_서비스_주소를_Referer_로_보낸다() {
		type = "image/png";
		new VworldBasemapSource(KEY, "k15c107.p.ssafy.io", base).tile(BasemapLayer.HYBRID, new TileCoords(10, 872, 405));

		assertThat(path.get()).endsWith("/Hybrid/10/405/872.png");
		assertThat(referer.get()).isEqualTo("https://k15c107.p.ssafy.io/");
	}

	@Test
	void 인증_오류처럼_그림이_아닌_응답은_실패로_보고_오류_글에_키를_싣지_않는다() {
		type = "text/xml";
		body = "<error>INCORRECT_KEY</error>".getBytes();
		var source = new VworldBasemapSource(KEY, "", base);

		assertThatThrownBy(() -> source.tile(BasemapLayer.SATELLITE, new TileCoords(10, 872, 405)))
				.isInstanceOf(BasemapSourceException.class)
				.hasMessageNotContaining(KEY);

		status = 500;
		type = "image/jpeg";
		assertThatThrownBy(() -> source.tile(BasemapLayer.SATELLITE, new TileCoords(10, 872, 405)))
				.isInstanceOf(BasemapSourceException.class)
				.hasMessageNotContaining(KEY);
	}

	@Test
	void 연결할_수_없어도_오류_글에_키를_싣지_않는다() {
		server.stop(0);
		var source = new VworldBasemapSource(KEY, "", base);

		assertThatThrownBy(() -> source.tile(BasemapLayer.SATELLITE, new TileCoords(10, 872, 405)))
				.isInstanceOf(BasemapSourceException.class)
				.hasMessageNotContaining(KEY);
	}

	@Test
	void 키가_비어_있으면_쓰지_않고_요청도_보내지_않는다() {
		var source = new VworldBasemapSource("  ", "", base);

		assertThat(source.enabled()).isFalse();
		assertThatThrownBy(() -> source.tile(BasemapLayer.SATELLITE, new TileCoords(1, 0, 0)))
				.isInstanceOf(BasemapSourceException.class);
		assertThat(path.get()).isNull();
	}
}
