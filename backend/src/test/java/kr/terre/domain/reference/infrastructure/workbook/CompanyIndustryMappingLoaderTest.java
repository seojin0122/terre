package kr.terre.domain.reference.infrastructure.workbook;

import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import kr.terre.domain.reference.application.ApplyCompanyWorkbookService;
import kr.terre.domain.reference.model.CompanyIndustryMappingReader;
import kr.terre.domain.reference.model.CompanyWorkbookApplyResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(OutputCaptureExtension.class)
class CompanyIndustryMappingLoaderTest {
    @TempDir Path directory;
    private final ApplyCompanyWorkbookService service = mock(ApplyCompanyWorkbookService.class);

    @Test
    void 미지정이면_공식파일을_찾거나_적용하지_않는다() {
        var reader = mock(CompanyIndustryMappingReader.class);
        new CompanyIndustryMappingLoader(reader, service, "").run(new DefaultApplicationArguments());
        verifyNoInteractions(reader, service);
    }

    @Test
    void 지정한_파일의_동일바이트로_검증과_지문을_만들고_매핑만_갱신한다(CapturedOutput output) throws Exception {
        byte[] bytes = CompanyIndustryMappingFixtures.mapping(19, true, false);
        Path path = Files.write(directory.resolve("출력금지_시험파일.xlsx"), bytes);
        when(service.bootstrapMapping(any(), anyString())).thenReturn(new CompanyWorkbookApplyResult(true, Map.of(), Map.of()));

        loader(path).run(new DefaultApplicationArguments());

        verify(service).bootstrapMapping(argThat(data -> data.ok() && data.links().size() == 20
                && data.paths().size() == 21), eq(CompanyWorkbookStartupLoader.sha256(bytes)));
        verify(service, never()).apply(any(), anyString());
        assertThat(output).contains("성공=true", "후보=20").doesNotContain("출력금지", path.toString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing.xlsx", "wrong.csv", "empty.xlsx", "oversized.xlsx"})
    void 누락_형식_크기_오류이면_읽기와_저장을_하지_않는다(String name, CapturedOutput output) throws Exception {
        Path path = directory.resolve(name);
        if (!name.startsWith("missing")) Files.createFile(path);
        if (name.startsWith("oversized")) {
            try (var file = new RandomAccessFile(path.toFile(), "rw")) {
                file.setLength(10 * 1024 * 1024 + 1);
            }
        }
        var reader = mock(CompanyIndustryMappingReader.class);
        new CompanyIndustryMappingLoader(reader, service, path.toString()).run(new DefaultApplicationArguments());
        verifyNoInteractions(reader, service);
        assertThat(output).contains("공식 매핑 읽기 실패").doesNotContain(path.toString());
    }

    @Test
    void 잘못된_엑셀은_원본과_경로를_로그에_남기지_않는다(CapturedOutput output) throws Exception {
        Path path = Files.writeString(directory.resolve("출력금지_시험파일.xlsx"), "출력금지_원본");
        loader(path).run(new DefaultApplicationArguments());
        verifyNoInteractions(service);
        assertThat(output).contains("공식 매핑 읽기 실패").doesNotContain("출력금지", path.toString());
    }

    @Test
    void 후보_상태_검증이_실패하면_적용하지_않는다(CapturedOutput output) throws Exception {
        var rows = CompanyIndustryMappingFixtures.rows(2, false, false);
        var first = rows.get(0);
        rows.set(0, new CompanyIndustryMappingFixtures.MappingRow(first.ksic(), first.isic4(), first.isic5(), first.title(), false));
        Path path = Files.write(directory.resolve("input.xlsx"), CompanyIndustryMappingFixtures.mapping(rows));
        loader(path).run(new DefaultApplicationArguments());
        verifyNoInteractions(service);
        assertThat(output).contains("성공=false");
    }

    @Test
    void 저장_실패의_원본값과_예외문구는_출력하지_않는다(CapturedOutput output) throws Exception {
        Path path = Files.write(directory.resolve("출력금지_시험파일.xlsx"), CompanyIndustryMappingFixtures.mapping(2, false, false));
        when(service.bootstrapMapping(any(), anyString())).thenThrow(new IllegalStateException("출력금지_DB값"));
        loader(path).run(new DefaultApplicationArguments());
        assertThat(output).contains("이전 자료와 계산 기준을 유지").doesNotContain("출력금지", path.toString());
    }

    private CompanyIndustryMappingLoader loader(Path path) {
        return new CompanyIndustryMappingLoader(new PoiIndustryMappingWorkbookReader(), service, path.toString());
    }
}
