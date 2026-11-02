package kr.terre.domain.species.infrastructure;

import static org.assertj.core.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import kr.terre.TerreProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class LocalCandidateDocumentStoreTest {
    @TempDir Path temp;

    @Test void PDF와_DOCX_원문_바이트를_그대로_읽는다() throws Exception {
        Path root = Files.createDirectories(temp.resolve("uploads/candidates/1"));
        for (String extension : new String[]{"pdf", "docx"}) {
            byte[] bytes = ("synthetic " + extension + "\r\n\0").getBytes(java.nio.charset.StandardCharsets.UTF_8);
            Files.write(root.resolve("sample." + extension), bytes);
            var doc = store(temp.resolve("uploads")).read("candidates/1/sample." + extension).orElseThrow();
            assertThat(doc.content()).isEqualTo(bytes);
            assertThat(doc.extension()).isEqualTo(extension);
        }
    }

    @ParameterizedTest @NullAndEmptySource @ValueSource(strings={" ", "missing.pdf", "bad\0.pdf"})
    void 없는_첨부와_잘못된_경로는_파일을_만들지_않는다(String path) {
        assertThat(store(temp.resolve("missing-root")).read(path)).isEmpty();
        assertThat(temp.resolve("missing-root")).doesNotExist();
    }

    @Test void 상위경로와_절대경로는_저장소밖_파일이_있어도_읽지_않는다() throws Exception {
        Path root = Files.createDirectory(temp.resolve("uploads"));
        Path outside = Files.writeString(temp.resolve("outside.pdf"), "synthetic private document");
        assertThat(store(root).read("../outside.pdf")).isEmpty();
        assertThat(store(root).read(outside.toString())).isEmpty();
    }

    @Test void 폴더_다른확장자_빈파일_상한초과는_첨부로_반환하지_않는다() throws Exception {
        Path root = Files.createDirectory(temp.resolve("uploads"));
        Files.createDirectory(root.resolve("folder.pdf"));
        Files.writeString(root.resolve("note.txt"), "synthetic");
        Files.write(root.resolve("empty.pdf"), new byte[0]);
        Files.write(root.resolve("large.pdf"), new byte[LocalCandidateDocumentStore.MAX_BYTES+1]);
        for (String path : new String[]{"folder.pdf", "note.txt", "empty.pdf", "large.pdf"})
            assertThat(store(root).read(path)).isEmpty();
    }

    private LocalCandidateDocumentStore store(Path root) {
        return new LocalCandidateDocumentStore(new TerreProperties("test",30,14,false,null,null,root.toString(),null,null,null));
    }
}
