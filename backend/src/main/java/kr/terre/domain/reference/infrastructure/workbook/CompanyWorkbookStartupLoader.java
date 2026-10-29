package kr.terre.domain.reference.infrastructure.workbook;

import java.io.IOException;
import java.io.ByteArrayInputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.InvalidPathException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import kr.terre.domain.reference.application.ApplyCompanyWorkbookService;
import kr.terre.domain.reference.application.ValidateCompanyWorkbookService;
import kr.terre.domain.reference.model.WorkbookValidationResult;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.core.annotation.Order;

@Slf4j
@Component
@Order(0)
public class CompanyWorkbookStartupLoader implements ApplicationRunner {
    private static final long MAX_FILE_BYTES = 10L * 1024 * 1024;
    private final ValidateCompanyWorkbookService service;
    private final ApplyCompanyWorkbookService applyService;
    private final Path directory;
    private final String mappingFile;

    public CompanyWorkbookStartupLoader(ValidateCompanyWorkbookService service,
                                        ApplyCompanyWorkbookService applyService,
                                        @Value("${terre.company-dir:./data/company}") String directory,
                                        @Value("${terre.company-mapping-file:}") String mappingFile) {
        this.service = service;
        this.applyService = applyService;
        this.directory = Path.of(directory);
        this.mappingFile = mappingFile;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            Optional<ReadWorkbook> result = readNewest();
            if (result.isEmpty()) {
                log.warn("대조표 파일이 없습니다. terre.company-dir에 대조표 엑셀(.xlsx)을 준비해 주세요");
                return;
            }
            var validation = result.get().validation();
            validation.rowCounts().forEach((sheet, count) -> log.info("대조표 읽기: 시트={} 행 수={}", safe(sheet), count));
            validation.warnings().forEach(warning -> log.warn("대조표 경고: {} {}", safe(warning.location()), warning.message()));
            validation.errors().forEach(error -> log.warn("대조표 오류: {} {}", safe(error.location()), error.message()));
            log.info("대조표 검증: 성공={} 오류={} 경고={}", validation.ok(), validation.errors().size(), validation.warnings().size());
            if (validation.ok()) {
                var applied = applyService.apply(validation, result.get().sha256());
                log.info("대조표 적용: 변경={} 버전 수={} 파일 지문={}",
                        applied.applied(), applied.versions().size(), result.get().sha256());
            }
        } catch (CustomException e) {
            // ApplicationRunner에는 HTTP 예외 처리기가 적용되지 않는다. 공통 코드와 안전한 안내만 기록한다.
            log.warn("대조표 읽기 실패: {} {}", e.getErrorCode().name(), e.getErrorCode().getMessage());
        } catch (RuntimeException e) {
            // DB 예외에는 원본 값이 포함될 수 있다. 트랜잭션 롤백 뒤 고정 문구만 남긴다.
            log.warn("대조표 DB 적용 실패: 이전 유효 기준을 유지합니다");
        }
    }

    Optional<WorkbookValidationResult> validateNewest() {
        return readNewest().map(ReadWorkbook::validation);
    }

    private Optional<ReadWorkbook> readNewest() {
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
                // 검증과 지문이 같은 바이트를 사용하게 하고, 읽는 중 파일이 커져도 한도를 지킨다.
                byte[] bytes = input.readNBytes((int) MAX_FILE_BYTES + 1);
                if (bytes.length == 0 || bytes.length > MAX_FILE_BYTES) {
                    throw new CustomException(ErrorCode.COMPANY_WORKBOOK_UNREADABLE);
                }
                var validation = service.validate(new ByteArrayInputStream(bytes));
                return Optional.of(new ReadWorkbook(validation, sha256(bytes)));
            }
        } catch (IOException e) {
            throw new CustomException(ErrorCode.COMPANY_WORKBOOK_ACCESS_FAILED);
        }
    }

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("파일 지문을 계산할 수 없습니다");
        }
    }

    private record ReadWorkbook(WorkbookValidationResult validation, String sha256) {}

    private Optional<Path> newestWorkbook() {
        if (Files.notExists(directory)) {
            return Optional.empty();
        }
        try (Stream<Path> files = Files.list(directory)) {
            Path excluded = mappingFile.isBlank() ? null : Path.of(mappingFile).toAbsolutePath().normalize();
            return files.filter(Files::isRegularFile).filter(path -> {
                String name = path.getFileName().toString();
                return !name.startsWith("~$") && name.contains("대조표") && name.toLowerCase(Locale.ROOT).endsWith(".xlsx");
            }).filter(path -> !isMappingFile(path, excluded))
                    .max(Comparator.comparing(this::modifiedAt).thenComparing(path -> path.getFileName().toString()));
        } catch (IOException | UncheckedIOException | InvalidPathException | SecurityException e) {
            throw new CustomException(ErrorCode.COMPANY_WORKBOOK_ACCESS_FAILED);
        }
    }

    /** 공식 파일의 경로 별칭도 제외해 처음 기동할 때 압력 대조표로 잘못 선택하지 않는다. */
    private boolean isMappingFile(Path candidate, Path excluded) {
        if (excluded == null) {
            return false;
        }
        if (candidate.toAbsolutePath().normalize().equals(excluded)) {
            return true;
        }
        try {
            return Files.exists(excluded) && Files.isSameFile(candidate, excluded);
        } catch (IOException e) {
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
