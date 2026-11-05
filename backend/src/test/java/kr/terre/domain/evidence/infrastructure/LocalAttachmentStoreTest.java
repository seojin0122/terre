package kr.terre.domain.evidence.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mockStatic;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.UUID;
import kr.terre.TerreProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.MockedStatic;

class LocalAttachmentStoreTest {

	@TempDir
	Path root;

	@Test
	void 정상_저장하면_상대_키와_바이트_크기_SHA256_을_유지한다() throws Exception {
		byte[] content = "%PDF-1.7\n합성 근거 파일".getBytes(StandardCharsets.UTF_8);
		LocalAttachmentStore store = store();

		var saved = store.save(7L, "pdf", new ByteArrayInputStream(content));

		// 서버 디스크 경로가 아니라 저장소 안의 상대 키를 돌려준다(오브젝트 스토리지로 바꿔도 같은 값)
		assertThat(saved.storagePath()).startsWith("7/").endsWith(".pdf");
		assertThat(Path.of(saved.storagePath())).isRelative();
		assertThat(saved.sizeBytes()).isEqualTo(content.length);
		assertThat(saved.sha256()).isEqualTo(HexFormat.of().formatHex(
				MessageDigest.getInstance("SHA-256").digest(content)));
		// 돌려준 키로 바로 열 수 있어야 한다
		try (var opened = store.open(saved.storagePath()).orElseThrow()) {
			assertThat(Files.readAllBytes(opened.path())).isEqualTo(content);
		}
	}

	@Test
	void 복사_도중_입출력_오류가_나면_부분_파일만_지우고_기존_파일은_남긴다() throws Exception {
		Path orgDir = Files.createDirectories(root.resolve("7"));
		Path existing = Files.writeString(orgDir.resolve("existing.pdf"), "기존 합성 파일");
		IOException failure = new IOException("합성 입력 중단");

		assertThatThrownBy(() -> store().save(7L, "pdf", failsAfter8192Bytes(failure)))
				.isSameAs(failure);

		try (var files = Files.list(orgDir)) {
			assertThat(files.toList()).containsExactly(existing);
		}
		assertThat(Files.readString(existing)).isEqualTo("기존 합성 파일");
	}

	@Test
	void 복사_도중_런타임_오류가_나도_부분_파일을_지우고_처음_오류를_전달한다() throws Exception {
		IllegalStateException failure = new IllegalStateException("합성 스트림 오류");

		assertThatThrownBy(() -> store().save(7L, "pdf", failsAfter8192Bytes(failure)))
				.isSameAs(failure);

		try (var files = Files.list(root.resolve("7"))) {
			assertThat(files.toList()).isEmpty();
		}
	}

	@Test
	void 저장명이_겹쳐_파일을_만들지_못하면_기존_파일을_삭제하지_않는다() throws Exception {
		UUID id = UUID.fromString("00000000-0000-0000-0000-000000000007");
		Path orgDir = Files.createDirectories(root.resolve("7"));
		Path existing = Files.writeString(orgDir.resolve(id + ".pdf"), "기존 합성 파일");

		try (MockedStatic<UUID> uuids = mockStatic(UUID.class)) {
			uuids.when(UUID::randomUUID).thenReturn(id);
			assertThatThrownBy(() -> store().save(7L, "pdf", new ByteArrayInputStream(new byte[] { 1 })))
					.isInstanceOf(FileAlreadyExistsException.class);
		}

		assertThat(Files.readString(existing)).isEqualTo("기존 합성 파일");
		try (var files = Files.list(orgDir)) {
			assertThat(files.toList()).containsExactly(existing);
		}
	}

	@Test
	void 상대_키로_저장한_파일을_열어_읽을_수_있다() throws Exception {
		byte[] content = "%PDF-1.7\n합성 근거 파일".getBytes(StandardCharsets.UTF_8);
		Files.createDirectories(root.resolve("7"));
		Files.write(root.resolve("7").resolve("a1b2.pdf"), content);

		try (var opened = store().open("7/a1b2.pdf").orElseThrow()) {
			assertThat(Files.readAllBytes(opened.path())).isEqualTo(content);
		}
	}

	@Test
	void 저장소_밖을_가리키는_키는_열리지_않는다() throws Exception {
		Files.write(Files.createDirectories(root.getParent().resolve("바깥")).resolve("비밀.pdf"),
				"바깥 파일".getBytes(StandardCharsets.UTF_8));
		Files.createDirectories(root.resolve("7"));
		LocalAttachmentStore store = store();

		assertThat(store.open("../바깥/비밀.pdf")).isEmpty();
		assertThat(store.open("7/../../바깥/비밀.pdf")).isEmpty();
		assertThat(store.open("7\\..\\..\\바깥\\비밀.pdf")).isEmpty();
		assertThat(store.open(root.getParent().resolve("바깥").resolve("비밀.pdf").toString())).isEmpty();
	}

	@Test
	void 저장소_안의_심볼릭_링크가_밖을_가리키면_열리지_않는다() throws Exception {
		Path outside = Files.write(Files.createDirectories(root.getParent().resolve("바깥")).resolve("비밀.pdf"),
				"바깥 파일".getBytes(StandardCharsets.UTF_8));
		Path dir = Files.createDirectories(root.resolve("7"));
		Path link = dir.resolve("link.pdf");
		try {
			Files.createSymbolicLink(link, outside);
		} catch (IOException | UnsupportedOperationException e) {
			// 윈도우는 권한이 없으면 심링크를 못 만든다. 그 환경에서는 이 검사를 건너뛴다
			org.junit.jupiter.api.Assumptions.abort("심볼릭 링크를 만들 수 없는 환경입니다: " + e);
			return;
		}

		// 키 모양은 멀쩡하고 파일도 있지만, 실제 경로가 저장소 밖이라 열어 주면 안 된다
		assertThat(store().open("7/link.pdf")).isEmpty();
	}

	@Test
	void 없는_키나_폴더를_가리키는_키는_빈_값이다() throws Exception {
		Files.createDirectories(root.resolve("7"));
		LocalAttachmentStore store = store();

		assertThat(store.open("7/없는파일.pdf")).isEmpty();
		assertThat(store.open("7")).isEmpty();
		assertThat(store.open("")).isEmpty();
	}

	private LocalAttachmentStore store() {
		return new LocalAttachmentStore(new TerreProperties("unused-test-key", 30, 14, false,
				null, null, root.toString(), null, null, null));
	}

	/** 한 번 실제 디스크에 쓸 분량을 반환한 다음, 지정한 오류를 던지는 합성 입력. */
	private static InputStream failsAfter8192Bytes(Exception failure) {
		return new InputStream() {
			private int sent;

			@Override
			public int read() throws IOException {
				if (sent >= 8192) {
					fail();
				}
				sent++;
				return 65;
			}

			@Override
			public int read(byte[] bytes, int offset, int length) throws IOException {
				if (length == 0) {
					return 0;
				}
				if (sent >= 8192) {
					fail();
				}
				int size = Math.min(length, 8192 - sent);
				Arrays.fill(bytes, offset, offset + size, (byte) 65);
				sent += size;
				return size;
			}

			private void fail() throws IOException {
				if (failure instanceof IOException ioFailure) {
					throw ioFailure;
				}
				throw (RuntimeException) failure;
			}
		};
	}
}
