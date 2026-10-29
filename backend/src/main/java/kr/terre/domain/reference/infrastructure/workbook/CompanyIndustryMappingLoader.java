package kr.terre.domain.reference.infrastructure.workbook;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import kr.terre.domain.reference.application.ApplyCompanyWorkbookService;
import kr.terre.domain.reference.model.CompanyIndustryMappingReader;
import kr.terre.global.exception.CustomException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** 명시한 공식 연계 파일을 기존 대조표 적용 다음에 읽는다. 별도 관리 API는 만들지 않는다. */
@Slf4j
@Component
@Order(1)
public class CompanyIndustryMappingLoader implements ApplicationRunner {
    private static final int MAX_BYTES = 10 * 1024 * 1024;
    private final CompanyIndustryMappingReader reader;
    private final ApplyCompanyWorkbookService service;
    private final String file;

    public CompanyIndustryMappingLoader(CompanyIndustryMappingReader reader, ApplyCompanyWorkbookService service,
            @Value("${terre.company-mapping-file:}") String file) {
        this.reader = reader;
        this.service = service;
        this.file = file;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (file.isBlank()) {
            return;
        }
        try {
            Path path = Path.of(file);
            if (!path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".xlsx")
                    || !Files.isRegularFile(path) || Files.size(path) < 1 || Files.size(path) > MAX_BYTES) {
                log.warn("공식 매핑 읽기 실패: 10MiB 이하의 XLSX 파일을 확인해 주세요");
                return;
            }
            byte[] bytes;
            try (var input = Files.newInputStream(path)) {
                bytes = input.readNBytes(MAX_BYTES + 1);
            }
            if (bytes.length < 1 || bytes.length > MAX_BYTES) {
                log.warn("공식 매핑 읽기 실패: 입력 크기가 허용 범위를 벗어났습니다");
                return;
            }
            var validation = reader.read(new ByteArrayInputStream(bytes)).validated();
            log.info("공식 매핑 검증: 성공={} 오류={}", validation.ok(), validation.errors().size());
            validation.errors().stream().limit(100).forEach(error ->
                    log.warn("공식 매핑 오류: 행={} 열={} 종류={}", error.row(), error.column(), error.code()));
            if (validation.ok()) {
                var result = service.applyMapping(validation, CompanyWorkbookStartupLoader.sha256(bytes));
                log.info("공식 매핑 적용: 변경={} 업종={} 후보={}", result.applied(),
                        validation.industries().size(), validation.links().size());
            }
        } catch (CustomException e) {
            log.warn("공식 매핑 읽기 실패: {}", e.getErrorCode().name());
        } catch (IOException | RuntimeException e) {
            // 원본 값·파일명·경로·DB 예외는 출력하지 않는다. 적용 중 실패는 기존 트랜잭션이 원복한다.
            log.warn("공식 매핑 적용 실패: 이전 자료와 계산 기준을 유지합니다");
        }
    }
}
