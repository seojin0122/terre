package kr.terre.global.storage.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 내려받은 사본을 두는 캐시. 쓰는 중인 사본 보호 · 지운 뒤 차단 · 캐시 밖 쓰기 차단이 핵심이다.
 *
 * <p>{@code putAndAcquire} 와 {@code acquire} 는 사본을 쥔 채로 돌려준다. 정리 대상이 되게 하려면
 * {@code release} 해야 한다.
 */
class LocalFileCacheTest {

	@TempDir
	Path root;

	@Test
	void 담은_파일을_키로_다시_찾는다() throws Exception {
		byte[] content = "%PDF-1.7 합성".getBytes(StandardCharsets.UTF_8);
		LocalFileCache cache = cache(1024 * 1024);

		Path put = cache.putAndAcquire("7/a.pdf", new ByteArrayInputStream(content));

		assertThat(Files.readAllBytes(put)).isEqualTo(content);
		assertThat(cache.acquire("7/a.pdf")).contains(put);
	}

	@Test
	void 없는_키와_저장소_밖을_가리키는_키는_빈_값이다() {
		LocalFileCache cache = cache(1024 * 1024);

		assertThat(cache.acquire("7/없음.pdf")).isEmpty();
		assertThat(cache.acquire("../바깥.pdf")).isEmpty();
		assertThat(cache.acquire("")).isEmpty();
	}

	@Test
	void 받을_수_없는_키는_거절한다() {
		LocalFileCache cache = cache(1024 * 1024);

		assertThatThrownBy(() -> cache.putAndAcquire("../바깥.pdf", new ByteArrayInputStream(new byte[] { 1 })))
				.isInstanceOf(IOException.class);
	}

	@Test
	void 받다_끊기면_조각도_본_파일도_남기지_않는다() {
		LocalFileCache cache = cache(1024 * 1024);
		IOException failure = new IOException("합성 입력 중단");

		assertThatThrownBy(() -> cache.putAndAcquire("7/a.pdf", failsAfter(1024, failure))).isSameAs(failure);

		// 받던 임시 파일(.part)도, 본 파일도 남으면 안 된다
		assertThat(filesUnder(root)).isEmpty();
	}

	// ── 쓰는 중인 사본 보호 ──────────────────────────────────────

	@Test
	void 쓰는_중인_사본은_오래됐어도_지우지_않는다() throws Exception {
		// 시간 유예로는 긴 분석(최대 900초)을 보호할 수 없다. 쓰는 사람이 있으면 남겨야 한다
		LocalFileCache cache = cache(3000);
		Path keep = cache.putAndAcquire("7/쓰는중.pdf", new ByteArrayInputStream(new byte[1500]));
		age(keep, 30);

		fill(cache, "7/새것.pdf", 2000, 30);

		assertThat(keep).exists();
	}

	@Test
	void 마지막_사용자가_놓아_준_뒤에야_정리_대상이_된다() throws Exception {
		LocalFileCache cache = cache(3000);
		Path shared = cache.putAndAcquire("7/공유.pdf", new ByteArrayInputStream(new byte[1500]));
		cache.acquire("7/공유.pdf");
		age(shared, 30);

		// 한 명만 놓아 줬으면 아직 쓰는 중이다
		cache.release(shared);
		fill(cache, "7/채움1.pdf", 2000, 30);
		assertThat(shared).exists();

		// 마지막 사용자가 놓아 주면 그때부터 지울 수 있다
		cache.release(shared);
		fill(cache, "7/채움2.pdf", 2000, 30);
		assertThat(shared).doesNotExist();
	}

	// ── 지운 뒤 ────────────────────────────────────────────────

	@Test
	void 지우면_새로_열리지_않는다() throws Exception {
		LocalFileCache cache = cache(1024 * 1024);
		Path path = cache.putAndAcquire("7/지울것.pdf", new ByteArrayInputStream(new byte[10]));
		cache.release(path);

		cache.evict("7/지울것.pdf");

		assertThat(cache.acquire("7/지울것.pdf")).isEmpty();
		assertThat(path).doesNotExist();
	}

	@Test
	void 쓰는_중에_지우면_그_사본은_살아_있고_새로_열리지는_않는다() throws Exception {
		LocalFileCache cache = cache(1024 * 1024);
		Path held = cache.putAndAcquire("7/쓰는중삭제.pdf", new ByteArrayInputStream(new byte[10]));

		cache.evict("7/쓰는중삭제.pdf");

		// 쓰고 있던 쪽은 끝까지 읽을 수 있어야 한다
		assertThat(held).exists();
		// 새로 여는 것은 막힌다
		assertThat(cache.acquire("7/쓰는중삭제.pdf")).isEmpty();

		// 마지막 사용자가 놓아 주면 그때 실제로 지워진다
		cache.release(held);
		assertThat(held).doesNotExist();
	}

	@Test
	void 지워진_키는_다른_키의_사본에_영향을_주지_않는다() throws Exception {
		LocalFileCache cache = cache(1024 * 1024);
		Path keep = cache.putAndAcquire("7/남길것.pdf", new ByteArrayInputStream(new byte[10]));
		Path drop = cache.putAndAcquire("7/지울것.pdf", new ByteArrayInputStream(new byte[10]));
		cache.release(drop);

		cache.evict("7/지울것.pdf");

		assertThat(drop).doesNotExist();
		assertThat(keep).exists();
		assertThat(cache.acquire("7/남길것.pdf")).contains(keep);
	}

	@Test
	void 없는_키를_지워도_문제가_없고_나중에_다시_받을_수_있다() throws Exception {
		LocalFileCache cache = cache(1024 * 1024);

		cache.evict("7/없는것.pdf");
		cache.evict("7/없는것.pdf");

		// 표식이 남아 영영 못 쓰게 되면 안 된다(사용자도 받는 작업도 없으면 치운다)
		assertThat(cache.putAndAcquire("7/없는것.pdf", new ByteArrayInputStream(new byte[10]))).exists();
	}

	// ── 캐시 밖 쓰기 ───────────────────────────────────────────

	@Test
	void 캐시_안의_심볼릭_링크가_밖을_가리키면_읽지_않는다() throws Exception {
		Path outside = Files.write(Files.createDirectories(root.getParent().resolve("바깥")).resolve("비밀.pdf"),
				"바깥 파일".getBytes(StandardCharsets.UTF_8));
		Path dir = Files.createDirectories(root.resolve("7"));
		link(dir.resolve("a.pdf"), outside);

		assertThat(cache(1024 * 1024).acquire("7/a.pdf")).isEmpty();
	}

	@Test
	void 부모_폴더가_밖을_가리키면_바깥에_아무것도_만들지_않는다() throws Exception {
		Path outsideDir = Files.createDirectories(root.getParent().resolve("바깥폴더"));
		link(root.resolve("8"), outsideDir);

		assertThatThrownBy(() -> cache(1024 * 1024).putAndAcquire("8/하위/a.pdf",
				new ByteArrayInputStream(new byte[] { 1 }))).isInstanceOf(IOException.class);

		// 거절되기 전에 바깥에 폴더가 생기면 안 된다(먼저 만들고 나중에 확인하면 이미 늦다)
		assertThat(outsideDir.resolve("하위")).doesNotExist();
		assertThat(filesUnder(outsideDir)).isEmpty();
	}

	@Test
	void 중첩된_폴더도_정상이면_만든다() throws Exception {
		LocalFileCache cache = cache(1024 * 1024);

		Path put = cache.putAndAcquire("9/하위/더하위/a.pdf", new ByteArrayInputStream(new byte[] { 7 }));

		assertThat(put).exists();
		assertThat(put.startsWith(root)).isTrue();
	}

	// ── 보조 ──────────────────────────────────────────────────

	private LocalFileCache cache(long maxBytes) {
		return new LocalFileCache(root, maxBytes);
	}

	@Test void 루트_부모가_링크면_그_밖에_캐시_폴더를_만들지_않는다() throws Exception {
		Path outside=Files.createDirectory(root.resolve("outside"));
		Path parent=root.resolve("linked-parent");
		link(parent,outside);
		var cache=new LocalFileCache(parent.resolve("missing-cache"),1024);
		assertThatThrownBy(()->cache.putAndAcquire("7/a.pdf",new ByteArrayInputStream(new byte[]{1})))
				.isInstanceOf(IOException.class);
		assertThat(outside.resolve("missing-cache")).doesNotExist();
	}

	/** 정리를 돌리려고 캐시를 채운다. 넣은 사본은 바로 놓아 주고 오래된 것으로 만든다. */
	private void fill(LocalFileCache cache, String key, int size, int minutes) throws IOException {
		Path path = cache.putAndAcquire(key, new ByteArrayInputStream(new byte[size]));
		cache.release(path);
		age(path, minutes);
	}

	/**
	 * 정리 대상이 되도록 마지막 사용 시각을 과거로 돌린다.
	 *
	 * <p>캐시는 접근 시각과 수정 시각 중 큰 값을 보므로 둘 다 돌려야 한다.
	 */
	private static void age(Path path, int minutes) throws IOException {
		FileTime when = FileTime.fromMillis(System.currentTimeMillis() - minutes * 60_000L);
		Files.getFileAttributeView(path, BasicFileAttributeView.class).setTimes(when, when, null);
	}

	/** 심볼릭 링크를 만든다. 윈도우는 권한이 없으면 못 만들어서 그때는 검사를 건너뛴다. */
	private static void link(Path link, Path target) {
		try {
			Files.createSymbolicLink(link, target);
		} catch (IOException | UnsupportedOperationException e) {
			Assumptions.abort("심볼릭 링크를 만들 수 없는 환경입니다: " + e);
		}
	}

	private static List<Path> filesUnder(Path dir) {
		try (Stream<Path> files = Files.walk(dir)) {
			return files.filter(Files::isRegularFile).toList();
		} catch (IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
	}

	/** 지정한 분량을 준 다음 오류를 던지는 합성 입력. */
	private static InputStream failsAfter(int bytes, IOException failure) {
		return new InputStream() {
			private int sent;

			@Override
			public int read() throws IOException {
				if (sent >= bytes) {
					throw failure;
				}
				sent++;
				return 65;
			}

			@Override
			public int read(byte[] buffer, int offset, int length) throws IOException {
				if (length == 0) {
					return 0;
				}
				if (sent >= bytes) {
					throw failure;
				}
				int size = Math.min(length, bytes - sent);
				java.util.Arrays.fill(buffer, offset, offset + size, (byte) 65);
				sent += size;
				return size;
			}
		};
	}
}
