package kr.terre.domain.evidence.presentation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.SequenceInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import kr.terre.domain.member.model.PasswordHasher;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.ContentDisposition;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 근거 첨부를 실제 HTTP 로 확인한다(내장 서버 · 실제 가입 · 로그인 쿠키). MockMvc 의 multipart() 는 이미 나뉜 파일을 넘겨 서블릿의
 * multipart 해석을 거치지 않으므로, boundary 누락 · 깨진 본문 · 크기 초과는 여기서 본다.
 * 합성 자료만 쓰고, 이 테스트가 만든 행과 임시 업로드 폴더만 지운다.
 */
@Tag("integration")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class UploadHttpIntegrationTest {

	private static final String BOUNDARY = "it-boundary-60";
	private static final long PDF_MAX_BYTES = 500L * 1024 * 1024;
	private static final long OTHER_MAX_BYTES = 30L * 1024 * 1024;

	// 첨부 파일을 둘 임시 폴더(테스트가 끝나면 지워진다)
	@TempDir
	static Path uploadDir;

	@DynamicPropertySource
	static void 업로드_폴더(DynamicPropertyRegistry registry) {
		registry.add("terre.upload-dir", () -> uploadDir.toString());
	}

	@Value("${local.server.port}")
	int port;
	@Autowired JdbcTemplate jdbc;
	@Autowired ObjectMapper mapper;
	@Autowired PasswordHasher passwordHasher;

	private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
	private final List<Long> orgIds = new ArrayList<>();
	private final List<Long> memberIds = new ArrayList<>();
	private final List<Long> indicatorIds = new ArrayList<>();

	// 로그인 쿠키: 기업 A 담당자 · 기업 B 담당자 · 컨설턴트 · 관리자
	private String corpA;
	private String corpB;
	private String consultant;
	private String admin;
	private long orgA;

	@BeforeEach
	void 실제_가입과_로그인으로_세션을_준비한다() throws Exception {
		String emailA = 새_이메일();
		corpA = 가입(emailA);
		corpB = 가입(새_이메일());
		orgA = jdbc.queryForObject("select org_id from member where email = ?", Long.class, emailA);
		consultant = 직원_로그인("CONSULTANT");
		admin = 직원_로그인("ADMIN");
	}

	@AfterEach
	void 만든_행만_지운다() {
		for (Long org : orgIds) {
			jdbc.update("delete from evidence where org_id = ?", org);
			jdbc.update("delete from upload where org_id = ?", org);
		}
		for (Long id : indicatorIds) {
			jdbc.update("delete from indicator where id = ?", id);
		}
		for (Long id : memberIds) {
			jdbc.update("delete from member where id = ?", id);
		}
		for (Long id : orgIds) {
			jdbc.update("delete from organization where id = ?", id);
		}
	}

	// ── multipart 해석 ───────────────────────────────────────

	@Test
	void boundary_가_없는_multipart_요청은_400_과_팀_오류_본문이다() throws Exception {
		HttpResponse<String> response = postUploads(corpA, "multipart/form-data", "이건 multipart 가 아닙니다".getBytes(StandardCharsets.UTF_8));

		assertThat(response.statusCode()).isEqualTo(400);
		assertThat(json(response).get("code").asString()).isEqualTo("INVALID_REQUEST");
		assertThat(json(response).get("message").asString()).isEqualTo("업로드 요청을 읽지 못했습니다. 파일을 다시 골라 올려 주세요.");
		assertThat(디스크_파일_수()).isZero();
	}

	@Test
	void 본문이_깨진_multipart_요청은_400_과_팀_오류_본문이다() throws Exception {
		// 준비(Given): 파일 칸을 시작했지만 닫는 boundary 없이 끝나는 본문 · boundary 가 전혀 없는 본문
		byte[] truncated = ("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"a.pdf\"\r\n"
				+ "Content-Type: application/pdf\r\n\r\n%PDF-1.7 끊긴 내용").getBytes(StandardCharsets.UTF_8);
		byte[] noParts = "boundary 가 하나도 없는 본문".getBytes(StandardCharsets.UTF_8);

		for (byte[] body : List.of(truncated, noParts)) {
			HttpResponse<String> response = postUploads(corpA, "multipart/form-data; boundary=" + BOUNDARY, body);

			// 검증(Then): 500 이 아니라 400 과 {message, code} 다
			assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
			assertThat(json(response).get("code").asString()).isEqualTo("INVALID_REQUEST");
			assertThat(json(response).get("message").asString()).isNotBlank();
		}
		assertThat(디스크_파일_수()).isZero();
	}

	@Test
	void 정확히_500MiB인_PDF는_허용하고_저장_크기와_내려받은_바이트가_같다() throws Exception {
		// multipart 전체 본문은 파일 상한보다 크지만, 파일 자체가 정확히 상한이면 허용한다.
		HttpResponse<String> uploaded = 정해진_크기의_PDF를_올린다(PDF_MAX_BYTES);

		assertThat(uploaded.statusCode()).as(uploaded.body()).isEqualTo(201);
		long id = json(uploaded).get("id").asLong();
		assertThat(json(uploaded).get("sizeBytes").asLong()).isEqualTo(PDF_MAX_BYTES);
		assertThat(jdbc.queryForObject("select size_bytes from upload where id = ?", Long.class, id))
				.isEqualTo(PDF_MAX_BYTES);
		assertThat(디스크_파일_수()).isEqualTo(1);

		HttpResponse<InputStream> downloaded = http.send(요청("/api/v1/uploads/" + id + "/file", corpA).GET().build(),
				BodyHandlers.ofInputStream());
		assertThat(downloaded.statusCode()).isEqualTo(200);
		var actualHash = MessageDigest.getInstance("SHA-256");
		try (var content = new DigestInputStream(downloaded.body(), actualHash)) {
			assertThat(content.transferTo(OutputStream.nullOutputStream())).isEqualTo(PDF_MAX_BYTES);
		}
		var expectedHash = MessageDigest.getInstance("SHA-256");
		try (var original = new DigestInputStream(new SequenceInputStream(new ByteArrayInputStream(pdf()),
				영으로_채운_스트림(PDF_MAX_BYTES - pdf().length)), expectedHash)) {
			original.transferTo(OutputStream.nullOutputStream());
		}
		assertThat(actualHash.digest()).isEqualTo(expectedHash.digest());
	}

	@Test
	void 파일_상한보다_1바이트_큰_PDF는_413이고_행과_파일을_남기지_않는다() throws Exception {
		// 전체 요청은 502MiB 이하여도 PDF 파일별 500MiB 제한은 적용한다.
		HttpResponse<String> response = 정해진_크기의_PDF를_올린다(PDF_MAX_BYTES + 1);

		assertThat(response.statusCode()).as(response.body()).isEqualTo(413);
		assertThat(json(response).get("code").asString()).isEqualTo("UPLOAD_TOO_LARGE");
		assertThat(jdbc.queryForObject("select count(*) from upload where org_id = ?", Long.class, orgA)).isZero();
		assertThat(디스크_파일_수()).isZero();
	}

	@Test
	void CSV는_30MiB_경계를_유지하고_초과한_파일은_저장하지_않는다() throws Exception {
		HttpResponse<String> accepted = 정해진_크기의_파일을_올린다("boundary.csv", "text/csv", OTHER_MAX_BYTES, true);
		assertThat(accepted.statusCode()).as(accepted.body()).isEqualTo(201);
		assertThat(json(accepted).get("sizeBytes").asLong()).isEqualTo(OTHER_MAX_BYTES);
		HttpResponse<String> rejected = 정해진_크기의_파일을_올린다("large.csv", "text/csv", OTHER_MAX_BYTES + 1, true);
		assertThat(rejected.statusCode()).as(rejected.body()).isEqualTo(413);
		assertThat(json(rejected).get("code").asString()).isEqualTo("UPLOAD_TOO_LARGE");
		assertThat(jdbc.queryForObject("select count(*) from upload where org_id = ?", Long.class, orgA)).isEqualTo(1);
		assertThat(디스크_파일_수()).isEqualTo(1);
	}

	@Test
	void 제한_크기를_넘으면_서블릿_해석에서_막혀_413_과_팀_오류_본문이다() throws Exception {
		// 전체 길이를 모르는 스트림도 실제 500MiB를 넘으면 서블릿에서 거절한다.
		HttpResponse<String> response = 정해진_크기의_파일을_올린다("큰 파일.pdf", "application/pdf",
				PDF_MAX_BYTES + 512 * 1024, false);

		assertThat(response.statusCode()).as(response.body()).isEqualTo(413);
		assertThat(json(response).get("code").asString()).isEqualTo("UPLOAD_TOO_LARGE");
		assertThat(디스크_파일_수()).isZero();
	}

	@Test
	void 브라우저처럼_길이를_밝힌_크기_초과_요청도_413_본문을_끝까지_받는다() throws Exception {
		// 준비(Given): 전체 요청은 502MiB 이하지만, 파일별 500MiB 상한을 넘는 Content-Length 요청이다.
		// multipart 해석 중 파일 크기를 확인해 거절해도 응답 본문을 끝까지 받을 수 있어야 한다.
		// 앞단 nginx 상한(502MiB) 아래에서도 거절된 본문을 읽고 버려야 응답이 끊기지 않는다.
		for (long size : new long[] { PDF_MAX_BYTES + 512 * 1024, 502L * 1024 * 1024 - 4096 }) {

			// 실행(When): 응답 본문까지 끝까지 읽는다(끊기면 여기서 IOException 이 난다)
			HttpResponse<String> response = 정해진_크기의_PDF를_올린다(size);

			// 검증(Then): 413 과 {message, code} 를 온전히 받고, 저장된 파일은 없다
			assertThat(response.statusCode()).as(response.body()).isEqualTo(413);
			assertThat(json(response).get("code").asString()).isEqualTo("UPLOAD_TOO_LARGE");
		}
		assertThat(디스크_파일_수()).isZero();
	}

	// ── 올리기 · 내려받기 ────────────────────────────────────

	@Test
	void 한글_이름_파일을_올리고_근거에_붙여_다시_저장한_뒤_같은_이름_형식_바이트로_내려받는다() throws Exception {
		// 준비(Given): 파일을 받는 기업 입력 근거항목
		long fileItem = 파일_근거항목();
		byte[] content = pdf();

		// 실행(When)+검증(Then): 실제 multipart 로 올리면 201 과 원래 이름을 돌려준다
		HttpResponse<String> uploaded = 올린다(corpA, "한글 근거 자료.pdf", "application/pdf", content);
		assertThat(uploaded.statusCode()).as(uploaded.body()).isEqualTo(201);
		long id = json(uploaded).get("id").asLong();
		assertThat(json(uploaded).get("fileName").asString()).isEqualTo("한글 근거 자료.pdf");
		assertThat(json(uploaded).get("sizeBytes").asLong()).isEqualTo(content.length);

		// 실행(When)+검증(Then): 근거에 붙여 저장 · 다시 저장해도 같은 파일 이름이 남는다
		for (int i = 0; i < 2; i++) {
			HttpResponse<String> saved = http.send(요청("/api/v1/report/items/" + fileItem + "/evidence", corpA)
					.header("Content-Type", "application/json")
					.PUT(BodyPublishers.ofString("{\"valueText\":\"첨부 근거\",\"uploadId\":" + id + "}")).build(),
					BodyHandlers.ofString());
			assertThat(saved.statusCode()).as(saved.body()).isEqualTo(200);
			assertThat(json(saved).get("evidence").get("fileName").asString()).isEqualTo("한글 근거 자료.pdf");
			assertThat(json(saved).get("evidence").get("verification").asString()).isEqualTo("POTENTIAL");
		}

		// 실행(When)+검증(Then): 내려받으면 원래 이름 · 형식 · 바이트가 같고, 내부 저장 위치는 어디에도 없다
		HttpResponse<byte[]> download = 내려받는다(corpA, id);
		assertThat(download.statusCode()).isEqualTo(200);
		assertThat(download.body()).isEqualTo(content);
		assertThat(download.headers().firstValue("Content-Type").orElseThrow()).startsWith("application/pdf");
		String disposition = download.headers().firstValue("Content-Disposition").orElseThrow();
		assertThat(ContentDisposition.parse(disposition).isAttachment()).isTrue();
		assertThat(ContentDisposition.parse(disposition).getFilename()).isEqualTo("한글 근거 자료.pdf");
		String storagePath = jdbc.queryForObject("select storage_path from upload where id = ?", String.class, id);
		assertThat(download.headers().map().toString()).doesNotContain(storagePath).doesNotContain(uploadDir.toString());
		assertThat(uploaded.body()).doesNotContain("storage").doesNotContain(uploadDir.getFileName().toString());
	}

	@Test
	void 다른_기업은_404이고_컨설턴트와_관리자는_내려받으며_로그인하지_않으면_401이다() throws Exception {
		byte[] content = pdf();
		long id = json(올린다(corpA, "근거.pdf", "application/pdf", content)).get("id").asLong();

		// 검증(Then): 다른 기업 담당자는 파일이 있어도 404 UPLOAD_NOT_FOUND 다
		HttpResponse<byte[]> other = 내려받는다(corpB, id);
		assertThat(other.statusCode()).isEqualTo(404);
		assertThat(mapper.readTree(other.body()).get("code").asString()).isEqualTo("UPLOAD_NOT_FOUND");
		// 검증(Then): 컨설턴트 · 관리자는 받는다(기업 담당자가 아니면 모든 기업 파일을 본다)
		for (String staff : List.of(consultant, admin)) {
			HttpResponse<byte[]> download = 내려받는다(staff, id);
			assertThat(download.statusCode()).isEqualTo(200);
			assertThat(download.body()).isEqualTo(content);
		}
		// 검증(Then): 로그인하지 않으면 401 이다
		assertThat(내려받는다(null, id).statusCode()).isEqualTo(401);
	}

	@Test
	void 없는_번호나_디스크에서_사라진_파일은_404다() throws Exception {
		// 검증(Then): 없는 번호는 404 UPLOAD_NOT_FOUND 다
		long missing = jdbc.queryForObject("select coalesce(max(id), 0) + 1000 from upload", Long.class);
		HttpResponse<byte[]> none = 내려받는다(corpA, missing);
		assertThat(none.statusCode()).isEqualTo(404);
		assertThat(mapper.readTree(none.body()).get("code").asString()).isEqualTo("UPLOAD_NOT_FOUND");
	}

	@Test
	void 범위를_지정해_부분만_내려받을_수_있다() throws Exception {
		// 500MiB PDF 의 이어받기가 이 길을 쓴다. 응답 타입을 바꾸면서 조용히 깨지기 쉽다
		byte[] content = pdf();
		long id = json(올린다(corpA, "근거.pdf", "application/pdf", content)).get("id").asLong();

		HttpResponse<byte[]> part = 부분_내려받는다(corpA, id, "bytes=0-2");

		assertThat(part.statusCode()).isEqualTo(206);
		assertThat(part.body()).isEqualTo(java.util.Arrays.copyOfRange(content, 0, 3));
		assertThat(part.headers().firstValue("Content-Range"))
				.contains("bytes 0-2/" + content.length);

		// 파일 크기를 넘는 범위는 416
		assertThat(부분_내려받는다(corpA, id, "bytes=" + (content.length + 10) + "-").statusCode()).isEqualTo(416);
		// 범위를 안 주면 그대로 200 전체
		assertThat(내려받는다(corpA, id).statusCode()).isEqualTo(200);
	}

	@Test
	void 디스크에서_파일이_사라지면_404다() throws Exception {
		// 준비(Given): 올린 뒤 디스크에서 파일이 사라졌다
		long id = json(올린다(corpA, "근거.pdf", "application/pdf", pdf())).get("id").asLong();
		String storagePath = jdbc.queryForObject("select storage_path from upload where id = ?", String.class, id);
		// storagePath 는 저장소 키(상대 위치)다. 실제 파일은 저장소 폴더에서 키로 찾아 지운다
		Files.delete(uploadDir.toAbsolutePath().normalize().resolve(storagePath));

		// 실행(When)+검증(Then): 표에 줄이 있어도 404 이고, 응답에 내부 저장 위치가 없다
		HttpResponse<byte[]> gone = 내려받는다(corpA, id);
		assertThat(gone.statusCode()).isEqualTo(404);
		assertThat(new String(gone.body(), StandardCharsets.UTF_8)).doesNotContain(storagePath);
	}

	// ── 도우미 ───────────────────────────────────────────────

	private HttpRequest.Builder 요청(String path, String cookie) {
		HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
		return cookie == null ? builder : builder.header("Cookie", cookie);
	}

	private HttpResponse<String> postUploads(String cookie, String contentType, byte[] body) throws Exception {
		return http.send(요청("/api/v1/uploads", cookie).header("Content-Type", contentType)
				.POST(BodyPublishers.ofByteArray(body)).build(), BodyHandlers.ofString());
	}

	private HttpResponse<String> 올린다(String cookie, String fileName, String mime, byte[] content) throws Exception {
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		body.write(파일_칸_머리(fileName, mime));
		body.write(content);
		body.write(("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8));
		return postUploads(cookie, "multipart/form-data; boundary=" + BOUNDARY, body.toByteArray());
	}

	/** 실제 파일 크기와 multipart 부가 크기를 분리하고 Content-Length 를 명시해 전송한다. */
	private HttpResponse<String> 정해진_크기의_PDF를_올린다(long fileSize) throws Exception {
		return 정해진_크기의_파일을_올린다("상한 근거.pdf", "application/pdf", fileSize, true);
	}

	private HttpResponse<String> 정해진_크기의_파일을_올린다(String name, String mime, long fileSize, boolean knownLength) throws Exception {
		byte[] head = 파일_칸_머리(name, mime);
		byte[] tail = ("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.UTF_8);
		byte[] prefix = name.endsWith(".pdf") ? pdf() : "value\n".getBytes(StandardCharsets.UTF_8);
		try (InputStream body = new SequenceInputStream(Collections.enumeration(List.of(new ByteArrayInputStream(head),
				new ByteArrayInputStream(prefix), 영으로_채운_스트림(fileSize - prefix.length), new ByteArrayInputStream(tail))))) {
			var stream = BodyPublishers.ofInputStream(() -> body);
			var publisher = knownLength ? BodyPublishers.fromPublisher(stream, head.length + fileSize + tail.length) : stream;
			return http.send(요청("/api/v1/uploads", corpA).header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
					.POST(publisher).build(), BodyHandlers.ofString());
		}
	}

	private HttpResponse<byte[]> 내려받는다(String cookie, long id) throws Exception {
		return http.send(요청("/api/v1/uploads/" + id + "/file", cookie).GET().build(), BodyHandlers.ofByteArray());
	}

	/** Range 머리를 달아 부분만 받는다(이어받기·대용량 PDF 가 쓰는 길). */
	private HttpResponse<byte[]> 부분_내려받는다(String cookie, long id, String range) throws Exception {
		return http.send(요청("/api/v1/uploads/" + id + "/file", cookie).header("Range", range).GET().build(),
				BodyHandlers.ofByteArray());
	}

	/** 브라우저처럼 파일 이름을 UTF-8 그대로 싣는다. */
	private static byte[] 파일_칸_머리(String fileName, String mime) {
		return ("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + fileName + "\"\r\n"
				+ "Content-Type: " + mime + "\r\n\r\n").getBytes(StandardCharsets.UTF_8);
	}

	private static byte[] pdf() {
		return "%PDF-1.7\n시험용 근거 파일\n".getBytes(StandardCharsets.UTF_8);
	}

	private static String 새_이메일() {
		return UUID.randomUUID() + "@it.test";
	}

	/** 실제 가입 API 로 기업과 담당자를 만들고 로그인 쿠키를 돌려준다. */
	private String 가입(String email) throws Exception {
		String password = "it-" + UUID.randomUUID();
		String body = mapper.writeValueAsString(Map.of("email", email, "password", password, "name", "시험 담당자",
				"orgName", "시험 기업 " + UUID.randomUUID(), "agreedTerms", true));
		HttpResponse<String> response = http.send(요청("/api/v1/auth/signup", null)
				.header("Content-Type", "application/json").POST(BodyPublishers.ofString(body)).build(),
				BodyHandlers.ofString());
		assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
		memberIds.add(jdbc.queryForObject("select id from member where email = ?", Long.class, email));
		orgIds.add(jdbc.queryForObject("select org_id from member where email = ?", Long.class, email));
		return 쿠키(response);
	}

	/** 직원 회원을 만들고 실제 로그인 API 로 로그인 쿠키를 받는다. */
	private String 직원_로그인(String role) throws Exception {
		String email = 새_이메일();
		String password = "it-" + UUID.randomUUID();
		memberIds.add(jdbc.queryForObject("insert into member (org_id, email, password_hash, name, role, status) "
				+ "values (null, ?, ?, 'it-staff', ?, 'ACTIVE') returning id", Long.class, email,
				passwordHasher.hash(password), role));
		String body = mapper.writeValueAsString(Map.of("email", email, "password", password));
		HttpResponse<String> response = http.send(요청("/api/v1/auth/login", null)
				.header("Content-Type", "application/json").POST(BodyPublishers.ofString(body)).build(),
				BodyHandlers.ofString());
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return 쿠키(response);
	}

	/** Set-Cookie 헤더들에서 이름=값만 모아 Cookie 헤더로 만든다. */
	private static String 쿠키(HttpResponse<?> response) {
		return response.headers().allValues("Set-Cookie").stream()
				.map(value -> value.split(";", 2)[0])
				.collect(Collectors.joining("; "));
	}

	private long 파일_근거항목() {
		Long id = jdbc.queryForObject("""
				insert into indicator (framework_code, code, name, evidence_rule, input_type, sort, active, site_scoped)
				values ('TNFD', ?, '시험 파일 근거항목', 'corp', 'file', 9999, true, false) returning id""", Long.class,
				"IT60H-" + UUID.randomUUID().toString().substring(0, 8));
		indicatorIds.add(id);
		return id;
	}

	private JsonNode json(HttpResponse<String> response) {
		return mapper.readTree(response.body());
	}

	private long 디스크_파일_수() throws IOException {
		Path dir = uploadDir.toAbsolutePath().normalize().resolve(String.valueOf(orgA));
		if (!Files.exists(dir)) {
			return 0;
		}
		try (Stream<Path> files = Files.list(dir)) {
			return files.count();
		}
	}

	/** 메모리에 올리지 않고 size 바이트를 0 으로 채워 읽히는 스트림. */
	private static InputStream 영으로_채운_스트림(long size) {
		return new InputStream() {
			private long left = size;

			@Override
			public int read() {
				if (left <= 0) {
					return -1;
				}
				left--;
				return 0;
			}

			@Override
			public int read(byte[] buffer, int offset, int length) {
				if (left <= 0) {
					return -1;
				}
				int n = (int) Math.min(length, left);
				Arrays.fill(buffer, offset, offset + n, (byte) 0);
				left -= n;
				return n;
			}
		};
	}
}
