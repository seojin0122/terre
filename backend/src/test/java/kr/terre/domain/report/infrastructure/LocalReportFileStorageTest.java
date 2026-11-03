package kr.terre.domain.report.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import kr.terre.TerreProperties;
import kr.terre.domain.report.model.ReportFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalReportFileStorageTest {
    @TempDir Path directory;

    private LocalReportFileStorage storage() {
        var properties = mock(TerreProperties.class);
        when(properties.uploadDir()).thenReturn(directory.toString());
        return new LocalReportFileStorage(properties);
    }

    @Test
    void 기업과_작업별로_저장하고_완료파일을_덮어쓰지_않는다() throws Exception {
        var files = storage();
        String path = files.save(2, 3, ReportFormat.XLSX, new byte[] {1, 2, 3});
        assertThat(files.read(2, 3, ReportFormat.XLSX, path)).containsExactly(1, 2, 3);
        assertThatThrownBy(() -> files.save(2, 3, ReportFormat.XLSX, new byte[] {9})).isInstanceOf(IOException.class);
        assertThat(files.read(2, 3, ReportFormat.XLSX, path)).containsExactly(1, 2, 3);
        try (var paths = Files.walk(directory)) {
            assertThat(paths.filter(p -> p.toString().endsWith(".part")).toList()).isEmpty();
        }
    }

    @Test
    void 다른기업과_임의경로를_읽지_않는다() throws Exception {
        var files = storage();
        var path = files.save(2, 3, ReportFormat.XLSX, new byte[] {1});
        assertThatThrownBy(() -> files.read(4, 3, ReportFormat.XLSX, path)).isInstanceOf(IOException.class);
        assertThatThrownBy(() -> files.read(2, 3, ReportFormat.XLSX, directory.resolve("secret").toString()))
                .isInstanceOf(IOException.class);
        files.delete(2, 3, ReportFormat.XLSX);
        assertThatThrownBy(() -> files.read(2, 3, ReportFormat.XLSX, path)).isInstanceOf(IOException.class);
    }
}
