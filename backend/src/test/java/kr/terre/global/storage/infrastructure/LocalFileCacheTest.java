package kr.terre.global.storage.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 내려받은 사본을 두는 캐시. 받다 끊긴 파일과 용량 정리가 핵심이다. */
class LocalFileCacheTest {

	@TempDir
	Path root;

	@Test
	void 담은_파일을_키로_다시_찾는다() throws Exception {
		byte[] content = "%PDF-1.7 합성".getBytes(StandardCharsets.UTF_8);
		LocalFileCache cache = cache(1024 * 1024);

		Path put = cache.put("7/a.pdf", new ByteArrayInputStream(content));

		assertThat(Files.readAllBytes(put)).isEqualTo(content);
		assertThat(cache.find("7/a.pdf")).contains(put);
	}

	@Test
	void 없는_키와_저장소_밖을_가리키는_키는_빈_값이다() {
		LocalFileCache cache = cache(1024 * 1024);

		assertThat(cache.find("7/없음.pdf")).isEmpty();
		assertThat(cache.find("../바깥.pdf")).isEmpty();
		assertThat(cache.find("")).isEmpty();
	}

	@Test
	void 캐시_안의_심볼릭_링크가_밖을_가리키면_읽지_않는다() throws Exception {
		Path outside = Files.write(Files.createDirectories(root.getParent().resolve("바깥")).resolve("비밀.pdf"),
				"바깥 파일".getBytes(StandardCharsets.UTF_8));
		Path dir = Files.createDirectories(root.resolve("7"));
		if (!link(dir.resolve("a.pdf"), outside)) {
			return;
		}

		// 키 모양은 멀쩡하고 파일도 있지만, 실제 경로가 캐시 밖이라 내용을 내주면 안 된다
		assertThat(cache(1024 * 1024).find("7/a.pdf")).isEmpty();
	}

	@Test
	void 부모_폴더가_밖을_가리키면_그곳에_쓰지_않는다() throws Exception {
		Path outsideDir = Files.createDirectories(root.getParent().resolve("바깥폴더"));
		if (!link(root.resolve("8"), outsideDir)) {
			return;
		}

		assertThatThrownBy(() -> cache(1024 * 1024).put("8/a.pdf", new ByteArrayInputStream(new byte[] { 1 })))
				.isInstanceOf(IOException.class);
		// 저장소 밖에 파일이 생기면 안 된다
		assertThat(filesUnder(outsideDir)).isEmpty();
	}

	/** 심볼릭 링크를 만든다. 윈도우는 권한이 없으면 못 만들어서 그때는 검사를 건너뛴다. */
	private static boolean link(Path link, Path target) {
		try {
			Files.createSymbolicLink(link, target);
			return true;
		} catch (IOException | UnsupportedOperationException e) {
			org.junit.jupiter.api.Assumptions.abort("심볼릭 링크를 만들 수 없는 환경입니다: " + e);
			return false;
		}
	}

	@Test
	void 받을_수_없는_키는_거절한다() {
		LocalFileCache cache = cache(1024 * 1024);

		assertThatThrownBy(() -> cache.put("../바깥.pdf", new ByteArrayInputStream(new byte[] { 1 })))
				.isInstanceOf(IOException.class);
	}

	@Test
	void 받다_끊기면_조각도_본_파일도_남기지_않는다() {
		LocalFileCache cache = cache(1024 * 1024);
		IOException failure = new IOException("합성 입력 중단");

		assertThatThrownBy(() -> cache.put("7/a.pdf", failsAfter(1024, failure))).isSameAs(failure);

		// 받던 임시 파일(.part)도, 본 파일도 남으면 안 된다. 남으면 다음 요청이 깨진 파일을 온전한 것으로 본다
		assertThat(filesUnder(root)).isEmpty();
	}

	@Test
	void 상한_안이면_아무것도_지우지_않는다() throws Exception {
		LocalFileCache cache = cache(10_000);

		cache.put("7/a.pdf", new ByteArrayInputStream(new byte[1000]));
		cache.put("7/b.pdf", new ByteArrayInputStream(new byte[1000]));

		assertThat(filesUnder(root)).hasSize(2);
	}

	@Test
	void 상한을_넘으면_오래_안_쓴_것부터_지운다() throws Exception {
		LocalFileCache cache = cache(3000);
		cache.put("7/old.pdf", new ByteArrayInputStream(new byte[1000]));
		cache.put("7/mid.pdf", new ByteArrayInputStream(new byte[1000]));
		// 방금 쓴 파일은 정리에서 빼므로, 오래된 것으로 보이게 시각을 과거로 돌린다
		age("7/old.pdf", 10);
		age("7/mid.pdf", 5);

		cache.put("7/new.pdf", new ByteArrayInputStream(new byte[2000]));

		var left = filesUnder(root).stream().map(p -> p.getFileName().toString()).toList();
		assertThat(left).contains("new.pdf").doesNotContain("old.pdf");
	}

	@Test
	void 쓰는_중인_사본은_오래됐어도_지우지_않는다() throws Exception {
		// 시간 유예(60초)로는 긴 분석(최대 900초)을 보호할 수 없다. 쓰는 사람이 있으면 남겨야 한다
		LocalFileCache cache = cache(3000);
		Path keep = cache.put("7/쓰는중.pdf", new ByteArrayInputStream(new byte[1500]));
		age("7/쓰는중.pdf", 30);
		cache.acquire(keep);

		cache.put("7/새것.pdf", new ByteArrayInputStream(new byte[2000]));

		assertThat(keep).exists();
	}

	@Test
	void 마지막_사용자가_놓아_준_뒤에야_정리_대상이_된다() throws Exception {
		LocalFileCache cache = cache(3000);
		Path shared = cache.put("7/공유.pdf", new ByteArrayInputStream(new byte[1500]));
		age("7/공유.pdf", 30);
		cache.acquire(shared);
		cache.acquire(shared);

		// 한 명만 놓아 줬으면 아직 쓰는 중이다
		cache.release(shared);
		cache.put("7/채움1.pdf", new ByteArrayInputStream(new byte[2000]));
		assertThat(shared).exists();

		// 마지막 사용자가 놓아 주면 그때부터 지울 수 있다
		cache.release(shared);
		age("7/채움1.pdf", 30);
		cache.put("7/채움2.pdf", new ByteArrayInputStream(new byte[2000]));
		assertThat(shared).doesNotExist();
	}

	@Test
	void 받는_중인_조각은_정리_대상이_아니다() throws Exception {
		LocalFileCache cache = cache(1000);
		Path dir = Files.createDirectories(root.resolve("7"));
		Path part = Files.write(dir.resolve("b.pdf." + java.util.UUID.randomUUID() + ".part"), new byte[5000]);
		age(root.relativize(part).toString().replace('\\', '/'), 10);

		// 상한을 한참 넘는 상태에서 정리가 돌게 한다
		cache.put("7/a.pdf", new ByteArrayInputStream(new byte[900]));

		// 다른 요청이 쓰고 있는 .part 를 지우면 그 요청의 이동이 깨진다
		assertThat(part).exists();
	}

	private LocalFileCache cache(long maxBytes) {
		return new LocalFileCache(root, maxBytes);
	}

	/**
	 * 정리 대상이 되도록 마지막 사용 시각을 과거로 돌린다.
	 *
	 * <p>캐시는 접근 시각과 수정 시각 중 큰 값을 보므로 둘 다 돌려야 한다. 수정 시각만 돌리면
	 * 방금 만들어진 접근 시각이 그대로 남아 여전히 "방금 쓴 파일"로 보인다.
	 */
	private void age(String key, int minutes) throws IOException {
		Path path = root.resolve(key);
		FileTime when = FileTime.fromMillis(System.currentTimeMillis() - minutes * 60_000L);
		Files.getFileAttributeView(path, java.nio.file.attribute.BasicFileAttributeView.class)
				.setTimes(when, when, null);
	}

	private static java.util.List<Path> filesUnder(Path dir) {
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
