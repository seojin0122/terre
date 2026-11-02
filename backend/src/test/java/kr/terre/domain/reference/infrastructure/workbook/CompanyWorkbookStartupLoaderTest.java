package kr.terre.domain.reference.infrastructure.workbook;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import kr.terre.domain.disclosure.application.FrameworkService;
import kr.terre.domain.disclosure.model.Framework;
import kr.terre.domain.disclosure.model.FrameworkRepository;
import kr.terre.domain.reference.application.ApplyCompanyWorkbookService;
import kr.terre.domain.reference.application.ValidateCompanyWorkbookService;
import kr.terre.domain.reference.model.CompanyWorkbookApplyResult;
import kr.terre.domain.reference.model.WorkbookValidationResult;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.Banner;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@ExtendWith(OutputCaptureExtension.class)
class CompanyWorkbookStartupLoaderTest {
    @TempDir Path directory;

    private CompanyWorkbookStartupLoader loader(Path directory) {
        return loader(directory, noopApply());
    }

    private CompanyWorkbookStartupLoader loader(Path directory, ApplyCompanyWorkbookService apply) {
        return loader(directory, apply, "");
    }

    private CompanyWorkbookStartupLoader loader(Path directory, ApplyCompanyWorkbookService apply, String mappingFile) {
        return new CompanyWorkbookStartupLoader(new ValidateCompanyWorkbookService(WorkbookFixtures.reader()),
                apply, directory.toString(), mappingFile);
    }

    private static ApplyCompanyWorkbookService noopApply() {
        var apply = mock(ApplyCompanyWorkbookService.class);
        when(apply.bootstrap(any(), anyString())).thenAnswer(call -> new CompanyWorkbookApplyResult(false, Map.of(),
                ((WorkbookValidationResult) call.getArgument(0)).rowCounts()));
        return apply;
    }

    @Test
    void 최신_대조표를_선택하고_임시파일과_다른파일과_디렉터리는_제외한다() throws Exception {
        Path old = directory.resolve("이전대조표.xlsx");
        Path latest = directory.resolve("최신대조표.XLSX");
        WorkbookFixtures.write(old, "old");
        WorkbookFixtures.write(latest, "new");
        Files.setLastModifiedTime(old, FileTime.fromMillis(1000));
        Files.setLastModifiedTime(latest, FileTime.fromMillis(2000));
        WorkbookFixtures.write(directory.resolve("~$대조표.xlsx"), "temporary");
        WorkbookFixtures.write(directory.resolve("다른파일.xlsx"), "unrelated");
        Files.createDirectory(directory.resolve("폴더대조표.xlsx"));
        var result = loader(directory).validateNewest().orElseThrow();
        assertThat(result.ok()).isTrue();
        assertThat(result.data().dataVersion()).isEqualTo("new");
    }

    @ParameterizedTest
    @ValueSource(strings = {"absolute", "relative", "normalized"})
    void 최신_공식대조표는_제외하고_기존_전체_대조표를_선택한다(String form, CapturedOutput output) throws Exception {
        Path legacy = directory.resolve("기존대조표.xlsx");
        Path official = directory.resolve("공식대조표.xlsx");
        WorkbookFixtures.write(legacy, "legacy");
        Files.write(official, CompanyIndustryMappingFixtures.mapping(2, false, false));
        Files.setLastModifiedTime(legacy, FileTime.fromMillis(1000));
        Files.setLastModifiedTime(official, FileTime.fromMillis(2000));
        Files.createDirectory(directory.resolve("sub"));
        String configured = switch (form) {
            case "relative" -> Path.of("").toAbsolutePath().normalize().relativize(official.toAbsolutePath().normalize()).toString();
            case "normalized" -> directory.resolve("sub").resolve("..").resolve("공식대조표.xlsx").toString();
            default -> official.toAbsolutePath().toString();
        };
        var apply = noopApply();
        var loader = loader(directory, apply, configured);

        assertThat(loader.validateNewest().orElseThrow().data().dataVersion()).isEqualTo("legacy");
        loader.run(new DefaultApplicationArguments());

        verify(apply).bootstrap(any(), eq(CompanyWorkbookStartupLoader.sha256(Files.readAllBytes(legacy))));
        verify(apply, never()).applyMapping(any(), anyString());
        assertThat(output).doesNotContain(official.toString(), "공식대조표.xlsx");
    }

    @Test
    void 공식파일만_있으면_전체_대조표로_읽지_않는다(CapturedOutput output) throws Exception {
        Path official = Files.write(directory.resolve("공식대조표.xlsx"), CompanyIndustryMappingFixtures.mapping(2, false, false));
        var apply = noopApply();
        var loader = loader(directory, apply, official.toString());

        assertThat(loader.validateNewest()).isEmpty();
        loader.run(new DefaultApplicationArguments());

        verifyNoInteractions(apply);
        assertThat(output).contains("대조표 파일이 없습니다").doesNotContain(official.toString());
    }

    @Test
    void 공식파일의_하드링크도_전체_대조표_후보에서_제외한다() throws Exception {
        Path legacy = directory.resolve("기존대조표.xlsx");
        Path official = Files.write(directory.resolve("official.xlsx"), CompanyIndustryMappingFixtures.mapping(2, false, false));
        WorkbookFixtures.write(legacy, "legacy");
        try {
            Files.createLink(directory.resolve("최신공식대조표.xlsx"), official);
        } catch (IOException | UnsupportedOperationException | SecurityException e) {
            Assumptions.assumeTrue(false, "현재 파일 시스템의 링크 생성 조건이 충족되지 않습니다");
        }
        Files.setLastModifiedTime(legacy, FileTime.fromMillis(1000));
        Files.setLastModifiedTime(official, FileTime.fromMillis(2000));

        assertThat(loader(directory, noopApply(), official.toString()).validateNewest().orElseThrow()
                .data().dataVersion()).isEqualTo("legacy");
    }

    @Test
    void 공식파일_동일성_확인의_IO오류도_원본경로를_노출하지_않는다(CapturedOutput output) {
        Path candidate = directory.resolve("기존대조표.xlsx");
        Path official = directory.resolve("출력금지_공식.xlsx").toAbsolutePath().normalize();
        var loader = loader(directory, noopApply(), official.toString());
        try (var files = mockStatic(Files.class)) {
            files.when(() -> Files.list(directory)).thenAnswer(invocation -> Stream.of(candidate));
            files.when(() -> Files.isRegularFile(candidate)).thenReturn(true);
            files.when(() -> Files.exists(official)).thenReturn(true);
            files.when(() -> Files.isSameFile(candidate, official)).thenThrow(new IOException("출력금지_원본경로"));
            assertThatThrownBy(loader::validateNewest).isInstanceOfSatisfying(CustomException.class,
                    e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.COMPANY_WORKBOOK_ACCESS_FAILED));
            loader.run(new DefaultApplicationArguments());
        }
        assertThat(output).contains("COMPANY_WORKBOOK_ACCESS_FAILED").doesNotContain("출력금지", official.toString());
    }

    @Test
    void 파일이_없으면_경고하고_시작을_유지한다(CapturedOutput output) {
        assertThat(loader(directory).validateNewest()).isEmpty();
        assertThat(loader(directory.resolve("없는폴더")).validateNewest()).isEmpty();
        assertThatCode(() -> loader(directory).run(new DefaultApplicationArguments())).doesNotThrowAnyException();
        assertThat(output).contains("대조표 파일이 없습니다");
    }

    @Test
    void 손상된_최신파일에서_이전_파일로_몰래_돌아가지_않는다(CapturedOutput output) throws Exception {
        Path old = directory.resolve("이전대조표.xlsx");
        WorkbookFixtures.write(old, "old");
        Files.setLastModifiedTime(old, FileTime.fromMillis(1000));
        Files.writeString(directory.resolve("최신대조표.xlsx"), "출력하면 안 되는 시험 원문");
        assertThatThrownBy(() -> loader(directory).validateNewest()).isInstanceOfSatisfying(CustomException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.COMPANY_WORKBOOK_UNREADABLE));
        assertThatCode(() -> loader(directory).run(new DefaultApplicationArguments())).doesNotThrowAnyException();
        assertThat(output).contains("COMPANY_WORKBOOK_UNREADABLE").doesNotContain("출력하면 안 되는 시험 원문");
    }

    @Test
    void 폴더_접근실패를_공통_오류로_바꾼다() throws Exception {
        Path file = Files.writeString(directory.resolve("폴더가아님"), "시험");
        assertThatThrownBy(() -> loader(file).validateNewest()).isInstanceOfSatisfying(CustomException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.COMPANY_WORKBOOK_ACCESS_FAILED));
    }

    @Test
    void 폴더_순회중_IO_실패도_안전하게_기록하고_시작을_유지한다(CapturedOutput output) {
        var loader = loader(directory);
        try (var files = mockStatic(Files.class)) {
            files.when(() -> Files.list(directory)).thenAnswer(invocation -> Stream.<Path>generate(() -> {
                throw new UncheckedIOException(new IOException("출력금지_시험경로"));
            }));
            assertThatThrownBy(loader::validateNewest).isInstanceOfSatisfying(CustomException.class, error -> {
                assertThat(error.getErrorCode()).isEqualTo(ErrorCode.COMPANY_WORKBOOK_ACCESS_FAILED);
                assertThat(error.getMessage()).doesNotContain("출력금지");
            });
            assertThatCode(() -> loader.run(new DefaultApplicationArguments())).doesNotThrowAnyException();
        }
        assertThat(output).contains("COMPANY_WORKBOOK_ACCESS_FAILED").doesNotContain("출력금지");
    }

    @Test
    void 빈파일과_크기_한도를_넘는_파일은_읽지_않는다() throws Exception {
        Path file = Files.createFile(directory.resolve("시험대조표.xlsx"));
        assertThatThrownBy(() -> loader(directory).validateNewest()).isInstanceOf(CustomException.class);
        try (var oversized = new RandomAccessFile(file.toFile(), "rw")) {
            oversized.setLength(10L * 1024 * 1024 + 1);
        }
        assertThatThrownBy(() -> loader(directory).validateNewest()).isInstanceOfSatisfying(CustomException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.COMPANY_WORKBOOK_UNREADABLE));
    }

    @Test
    void 검증_오류의_위치는_기록하고_원본_값은_기록하지_않는다(CapturedOutput output) throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("02_업종-압력");
            sheet.getRow(1).getCell(WorkbookFixtures.column(sheet, "P04")).setCellValue("출력금지_시험값");
            Files.write(directory.resolve("시험대조표.xlsx"), WorkbookFixtures.bytes(workbook));
        }
        loader(directory).run(new DefaultApplicationArguments());
        assertThat(output).contains("02_업종-압력!H2", "성공=false").doesNotContain("출력금지_시험값");
    }

    @Test
    void 실제_시작_과정에서_설정한_폴더를_읽고_시트별_행수를_남긴다(CapturedOutput output) throws Exception {
        WorkbookFixtures.write(directory.resolve("시험대조표.xlsx"), "startup-test");
        try (var context = new SpringApplicationBuilder(StartupConfiguration.class).web(WebApplicationType.NONE)
                .bannerMode(Banner.Mode.OFF).run("--terre.company-dir=" + directory)) {
            assertThat(context.getBean(CompanyWorkbookStartupLoader.class)).isNotNull();
            assertThat(output).contains("시트=02_업종-압력 행 수=2", "시트=06_이슈-활동 행 수=2", "시트=07_프레임워크지표 행 수=2", "성공=true");
        }
    }

    @Test
    void 임의의_중복_헤더_값은_오류안내와_시작로그에_남기지_않는다(CapturedOutput output) throws Exception {
        String rawHeader = "출력금지_시험용_중복헤더";
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("02_업종-압력");
            var header = sheet.getRow(0);
            int column = header.getLastCellNum();
            header.createCell(column).setCellValue(rawHeader);
            header.createCell(column + 1).setCellValue(rawHeader);
            Files.write(directory.resolve("시험대조표.xlsx"), WorkbookFixtures.bytes(workbook));

            var result = loader(directory).validateNewest().orElseThrow();
            assertThat(result.ok()).isFalse();
            var duplicate = result.errors().stream().filter(error -> error.code().equals("DUPLICATE_COLUMN"))
                    .findFirst().orElseThrow();
            assertThat(duplicate.row()).isEqualTo(1);
            assertThat(duplicate.column()).isEqualTo(column + 2);
            assertThat(duplicate.columnName()).doesNotContain(rawHeader);
            assertThat(duplicate.location()).contains("!X1").doesNotContain(rawHeader);
            assertThat(duplicate.message()).doesNotContain(rawHeader);
        }
        loader(directory).run(new DefaultApplicationArguments());
        assertThat(output).contains("02_업종-압력!X1", "같은 열 이름이 두 번 나옵니다").doesNotContain(rawHeader);
    }

    @Test
    void 접두어로_찾은_열의_원본_설명도_시작로그에_남기지_않는다(CapturedOutput output) throws Exception {
        String description = "출력금지_시험용_헤더설명";
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("06_이슈-활동");
            sheet.getRow(0).getCell(3).setCellValue("location_trigger(" + description + ")");
            sheet.getRow(2).getCell(3).setCellValue("출력금지_다른위치설명");
            Files.write(directory.resolve("시험대조표.xlsx"), WorkbookFixtures.bytes(workbook));
            var result = loader(directory).validateNewest().orElseThrow();
            assertThat(result.errors()).anySatisfy(error -> {
                assertThat(error.columnName()).isEqualTo("location_trigger");
                assertThat(error.location()).isEqualTo("06_이슈-활동!D3 (location_trigger)");
            });
        }
        loader(directory).run(new DefaultApplicationArguments());
        assertThat(output).contains("06_이슈-활동!D3").doesNotContain(description, "출력금지_다른위치설명");
    }

    @Test
    void 검증한_바이트의_지문으로_한번만_적용한다() throws Exception {
        Path file = directory.resolve("시험대조표.xlsx");
        WorkbookFixtures.write(file, "test-version");
        String expected = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
        var apply = noopApply();
        loader(directory, apply).run(new DefaultApplicationArguments());
        verify(apply, times(1)).bootstrap(any(), eq(expected));
    }

    @Test
    void 검증_실패는_적용하지_않는다() throws Exception {
        try (var workbook = WorkbookFixtures.workbook()) {
            var sheet = workbook.getSheet("02_업종-압력");
            sheet.getRow(1).getCell(WorkbookFixtures.column(sheet, "P04")).setCellValue("틀린 수준");
            Files.write(directory.resolve("시험대조표.xlsx"), WorkbookFixtures.bytes(workbook));
        }
        var apply = noopApply();
        loader(directory, apply).run(new DefaultApplicationArguments());
        verifyNoInteractions(apply);
    }

    @Test
    void DB_실패의_원문을_노출하지_않고_시작을_유지한다(CapturedOutput output) throws Exception {
        WorkbookFixtures.write(directory.resolve("시험대조표.xlsx"), "test-version");
        var apply = noopApply();
        doThrow(new IllegalStateException("출력금지_시험값_경로")).when(apply).bootstrap(any(), anyString());
        assertThatCode(() -> loader(directory, apply).run(new DefaultApplicationArguments())).doesNotThrowAnyException();
        assertThat(output).contains("대조표 DB 적용 실패", "이전 유효 기준을 유지합니다").doesNotContain("출력금지_시험값_경로");
    }

    @Configuration(proxyBeanMethods = false)
    @Import({CompanyWorkbookStartupLoader.class, ValidateCompanyWorkbookService.class, PoiCompanyWorkbookReader.class,
            FrameworkService.class})
    static class StartupConfiguration {
        @Bean
        ApplyCompanyWorkbookService applyCompanyWorkbookService() {
            return noopApply();
        }

        // PoiCompanyWorkbookReader 가 FrameworkService 를 거쳐 쓰는 저장소. DB 없이 WorkbookFixtures 와 같은 기본 4개만 준다
        // (빈 목록이면 07 시트 지표가 전부 UNKNOWN_FRAMEWORK 로 건너뛰어져서 기동 실패를 못 잡아낸다).
        @Bean
        FrameworkRepository frameworkRepository() {
            var repository = mock(FrameworkRepository.class);
            when(repository.findAll()).thenReturn(List.of(
                    new Framework("TNFD", "TNFD", null, 1),
                    new Framework("GRI101", "GRI101", null, 2),
                    new Framework("ESRS_E4", "ESRS_E4", null, 3),
                    new Framework("CDSB", "CDSB", null, 4)));
            return repository;
        }
    }
}
