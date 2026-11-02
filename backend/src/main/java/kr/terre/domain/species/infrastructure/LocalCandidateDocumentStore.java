package kr.terre.domain.species.infrastructure;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;
import kr.terre.TerreProperties;
import kr.terre.domain.species.model.CandidateDocumentStore;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import org.springframework.stereotype.Component;

/** 첨부의 정규 경로와 실제 경로가 모두 업로드 저장소 내부인 PDF·DOCX만 반환한다. */
@Component
public class LocalCandidateDocumentStore implements CandidateDocumentStore {
    public static final int MAX_BYTES = 30 * 1024 * 1024;
    private final Path root;

    public LocalCandidateDocumentStore(TerreProperties properties) {
        root = Path.of(properties.uploadDir()).toAbsolutePath().normalize();
    }

    @Override
    public Optional<Document> read(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) return Optional.empty();
        try {
            Path relative = Path.of(relativePath);
            Path path = root.resolve(relative).normalize();
            String name = path.getFileName() == null ? "" : path.getFileName().toString().toLowerCase(Locale.ROOT);
            String extension = name.endsWith(".pdf") ? "pdf" : name.endsWith(".docx") ? "docx" : null;
            if (relative.isAbsolute() || !path.startsWith(root) || extension == null
                    || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) return Optional.empty();
            Path realRoot = root.toRealPath();
            Path realPath = path.toRealPath();
            if (!realPath.startsWith(realRoot)) return Optional.empty();
            try (var input = Files.newInputStream(realPath, LinkOption.NOFOLLOW_LINKS)) {
                byte[] content = input.readNBytes(MAX_BYTES + 1);
                return content.length == 0 || content.length > MAX_BYTES ? Optional.empty()
                        : Optional.of(new Document(content, extension));
            }
        } catch (NoSuchFileException | InvalidPathException e) {
            return Optional.empty();
        } catch (IOException | SecurityException e) {
            throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE);
        }
    }
}
