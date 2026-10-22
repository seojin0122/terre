package kr.terre.domain.reference.infrastructure.workbook;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;
import kr.terre.domain.reference.application.ValidateCompanyWorkbookService;
import kr.terre.domain.reference.model.WorkbookValidationResult;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class CompanyWorkbookStartupLoader implements ApplicationRunner {
    private static final long MAX_FILE_BYTES = 10L * 1024 * 1024;
    private final ValidateCompanyWorkbookService service;
    private final Path directory;

    public CompanyWorkbookStartupLoader(ValidateCompanyWorkbookService service,
                                        @Value("${terre.company-dir:./data/company}") String directory) {
        this.service = service;
        this.directory = Path.of(directory);
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            Optional<WorkbookValidationResult> result = validateNewest();
            if (result.isEmpty()) {
                log.warn("대조표 파일이 없습니다. terre.company-dir에 대조표 엑셀(.xlsx)을 준비해 주세요");
                return;
            }
            var validation = result.get();
            validation.rowCounts().forEach((sheet, count) -> log.info("대조표 읽기: 시트={} 행 수={}", safe(sheet), count));
            validation.warnings().forEach(warning -> log.warn("대조표 경고: {} {}", safe(warning.location()), warning.message()));
            validation.errors().forEach(error -> log.warn("대조표 오류: {} {}", safe(error.location()), error.message()));
            log.info("대조표 검증: 성공={} 오류={} 경고={}", validation.ok(), validation.errors().size(), validation.warnings().size());
        } catch (CustomException e) {
            // ApplicationRunner에는 HTTP 예외 처리기가 적용되지 않는다. 공통 코드와 안전한 안내만 기록한다.
            log.warn("대조표 읽기 실패: {} {}", e.getErrorCode().name(), e.getErrorCode().getMessage());
        }
    }

    Optional<WorkbookValidationResult> validateNewest() {
        Optional<Path> file = newestWorkbook();
        if (file.isEmpty()) {
            return Optional.empty();
        }
        try {
            long size = Files.size(file.get());
            if (size == 0 || size > MAX_FILE_BYTES) {
                throw new CustomException(ErrorCode.COMPANY_WORKBOOK_UNREADABLE);
            }
            try (var input = Files.newInputStream(file.get())) {
                return Optional.of(service.validate(input));
            }
        } catch (IOException e) {
            throw new CustomException(ErrorCode.COMPANY_WORKBOOK_ACCESS_FAILED);
        }
    }

    private Optional<Path> newestWorkbook() {
        if (Files.notExists(directory)) {
            return Optional.empty();
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(Files::isRegularFile).filter(path -> {
                String name = path.getFileName().toString();
                return !name.startsWith("~$") && name.contains("대조표") && name.toLowerCase(Locale.ROOT).endsWith(".xlsx");
            }).max(Comparator.comparing(this::modifiedAt).thenComparing(path -> path.getFileName().toString()));
        } catch (IOException | UncheckedIOException e) {
            throw new CustomException(ErrorCode.COMPANY_WORKBOOK_ACCESS_FAILED);
        }
    }

    private java.nio.file.attribute.FileTime modifiedAt(Path path) {
        try {
            return Files.getLastModifiedTime(path);
        } catch (IOException e) {
            throw new CustomException(ErrorCode.COMPANY_WORKBOOK_ACCESS_FAILED);
        }
    }

    private static String safe(String value) {
        return value.replaceAll("[\\r\\n\\t]", " ");
    }
}
