package kr.terre.domain.report.infrastructure;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import kr.terre.TerreProperties;
import kr.terre.domain.report.model.ReportFileStorage;
import kr.terre.domain.report.model.ReportFormat;
import org.springframework.stereotype.Component;

/** 기업·작업 번호로만 경로를 만들고 임시 파일을 같은 디스크에서 완성본으로 바꾼다. */
@Component
public class LocalReportFileStorage implements ReportFileStorage {
    private final Path root;

    public LocalReportFileStorage(TerreProperties properties) {
        root = Path.of(properties.uploadDir()).toAbsolutePath().normalize().resolve("report-exports");
    }

    @Override
    public String save(long orgId, long id, ReportFormat format, byte[] content) throws IOException {
        var target = path(orgId, id, format);
        Files.createDirectories(target.getParent());
        ensureDirectory(target.getParent());
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) throw new FileAlreadyExistsException(target.toString());
        var temporary = Files.createTempFile(target.getParent(), ".export-", ".part");
        try {
            Files.write(temporary, content);
            // 작업은 한 번만 실행하므로 이미 있는 완료 파일을 덮어쓰지 않는다.
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
            return target.toString();
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    @Override
    public byte[] read(long orgId, long id, ReportFormat format, String storedPath) throws IOException {
        var expected = path(orgId, id, format);
        if (storedPath == null || !expected.equals(Path.of(storedPath).toAbsolutePath().normalize())) {
            throw new IOException("보고서 저장 위치 불일치");
        }
        ensureDirectory(expected.getParent());
        if (!Files.isRegularFile(expected, LinkOption.NOFOLLOW_LINKS)) throw new IOException("보고서 파일 없음");
        return Files.readAllBytes(expected);
    }

    @Override
    public void delete(long orgId, long id, ReportFormat format) throws IOException {
        var target = path(orgId, id, format);
        if (Files.exists(target.getParent())) {
            ensureDirectory(target.getParent());
            Files.deleteIfExists(target);
        }
    }

    private Path path(long orgId, long id, ReportFormat format) {
        if (orgId <= 0 || id <= 0) throw new IllegalArgumentException("보고서 번호");
        return root.resolve(Long.toString(orgId)).resolve(id + "." + format.name().toLowerCase(java.util.Locale.ROOT));
    }

    private void ensureDirectory(Path directory) throws IOException {
        if (!directory.toRealPath().startsWith(root.toRealPath()) || Files.isSymbolicLink(root)
                || Files.isSymbolicLink(directory)) throw new IOException("보고서 저장 위치 불일치");
    }
}
