package kr.terre.domain.map.infrastructure;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import kr.terre.domain.map.model.BasemapLayer;
import kr.terre.domain.map.model.BasemapSource;
import kr.terre.domain.map.model.BasemapSourceException;
import kr.terre.domain.map.model.TileCoords;
import kr.terre.global.http.BoundedHttpExchange;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 브이월드 WMTS(배경지도 영상 · 하이브리드)를 서버의 인증키로 받아 그대로 넘긴다.
 * 인증키는 서버 환경변수(VWORLD_API_KEY)에만 두고 브라우저에 보내지 않는다. 받은 그림은 메모리에서 바로 응답하고 저장하지 않는다.
 */
@Component
public class VworldBasemapSource implements BasemapSource {

	private static final String BASE = "https://api.vworld.kr/req/wmts/1.0.0/";
	private static final Duration TIMEOUT = Duration.ofSeconds(8);
	private static final int MAX_BYTES = 2 * 1024 * 1024;

	private final String key;
	private final String domain;
	private final String base;
	private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
			.connectTimeout(Duration.ofSeconds(4)).followRedirects(HttpClient.Redirect.NEVER).build();

	@Autowired
	public VworldBasemapSource(@Value("${terre.vworld-api-key:}") String key, @Value("${terre.vworld-domain:}") String domain) {
		this(key, domain, BASE);
	}

	VworldBasemapSource(String key, String domain, String base) {
		this.key = key == null ? "" : key.trim();
		this.domain = domain == null ? "" : domain.trim();
		this.base = base;
	}

	@Override
	public boolean enabled() { return !key.isEmpty(); }

	@Override
	public byte[] tile(BasemapLayer layer, TileCoords c) {
		if (!enabled()) throw new BasemapSourceException("브이월드 인증키가 설정되지 않았습니다.");
		HttpRequest.Builder req = HttpRequest.newBuilder(uri(layer, c)).timeout(TIMEOUT).GET();
		// 인증키를 발급받을 때 등록한 서비스 주소(VWORLD_DOMAIN)가 있으면 그 주소에서 부른 요청으로 보낸다
		String referer = referer();
		if (referer != null) req.header("Referer", referer);
		try {
			return BoundedHttpExchange.send(http, req.build(), TIMEOUT, MAX_BYTES, res -> body(res, layer));
		} catch (Exception e) {
			Throwable cause = e.getCause() != null ? e.getCause() : e;
			if (cause instanceof BasemapSourceException known) throw known;
			// 예외 글에 주소(인증키 포함)를 싣지 않는다
			throw new BasemapSourceException("브이월드 타일을 받지 못했습니다: " + cause.getClass().getSimpleName());
		}
	}

	/** WMTS 주소: {키}/{레이어}/{z}/{행 y}/{열 x}.{형식} */
	URI uri(BasemapLayer layer, TileCoords c) {
		return URI.create(base + key + "/" + layer.wmtsName() + "/" + c.z() + "/" + c.y() + "/" + c.x() + "." + layer.extension());
	}

	String referer() {
		if (domain.isEmpty()) return null;
		return domain.startsWith("http://") || domain.startsWith("https://") ? domain : "https://" + domain + "/";
	}

	private static byte[] body(HttpResponse<byte[]> res, BasemapLayer layer) {
		String type = res.headers().firstValue("Content-Type").orElse("");
		// 인증 오류 등은 그림이 아닌 글(XML · JSON)로 온다
		if (res.statusCode() != 200 || !type.startsWith("image/")) {
			throw new BasemapSourceException("브이월드 응답 " + res.statusCode() + " " + type + " (" + layer.wmtsName() + ")");
		}
		return res.body();
	}
}
