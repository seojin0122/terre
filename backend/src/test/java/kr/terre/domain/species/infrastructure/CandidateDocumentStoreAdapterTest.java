package kr.terre.domain.species.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;


import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import kr.terre.global.storage.AttachmentStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

/** 후보 첨부 읽기 규칙. 저장소 밖을 막는 일은 AttachmentStore 가 하므로 여기서는 확장자 · 크기만 본다. */
class CandidateDocumentStoreAdapterTest {

	@TempDir
	Path temp;

	@Test
	void PDF와_DOCX_원문_바이트를_그대로_읽는다() throws Exception {
		for (String extension : new String[] { "pdf", "docx" }) {
			byte[] bytes = ("synthetic " + extension + "\r\n\0").getBytes(StandardCharsets.UTF_8);
			String key = "1/sample." + extension;
			Files.createDirectories(temp.resolve("1"));
			Files.write(temp.resolve(key), bytes);

			var doc = new CandidateDocumentStoreAdapter(store()).read(key).orElseThrow();

			assertThat(doc.content()).isEqualTo(bytes);
			assertThat(doc.extension()).isEqualTo(extension);
		}
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = { " ", "1/missing.pdf", "1/note.txt", "1/sample.PNG" })
	void 없는_첨부와_받지_않는_확장자는_빈_값이다(String key) {
		assertThat(new CandidateDocumentStoreAdapter(store()).read(key)).isEmpty();
	}

	@Test
	void 빈_파일과_상한을_넘는_파일은_첨부로_주지_않는다() throws Exception {
		Files.write(temp.resolve("empty.pdf"), new byte[0]);
		Files.write(temp.resolve("large.pdf"), new byte[CandidateDocumentStoreAdapter.MAX_BYTES + 1]);
		var adapter = new CandidateDocumentStoreAdapter(store());

		assertThat(adapter.read("empty.pdf")).isEmpty();
		assertThat(adapter.read("large.pdf")).isEmpty();
	}

	/** 임시 폴더를 저장소로 보는 대역. 키를 그대로 상대 위치로 쓴다. */
	private AttachmentStore store() {
		return new AttachmentStore() {

			@Override
			public String fingerprint(Path path) {
				throw new UnsupportedOperationException();
			}

			@Override
			public Stored save(long orgId, String extension, InputStream content) {
				throw new UnsupportedOperationException();
			}

			@Override
			public void delete(String storageKey) {
				throw new UnsupportedOperationException();
			}

			@Override
			public Optional<LocalCopy> open(String storageKey) {
				Path path = temp.resolve(storageKey);
				if (!Files.isRegularFile(path)) {
					return Optional.empty();
				}
				return Optional.of(new LocalCopy() {

					@Override
					public Path path() {
						return path;
					}

					@Override
					public void close() {
					}
				});
			}
		};
	}
}
