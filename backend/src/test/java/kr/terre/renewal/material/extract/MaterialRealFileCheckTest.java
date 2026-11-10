package kr.terre.renewal.material.extract;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * companyDataTest로 실제 내보내기 파일을 손으로 점검할 때만 실행한다. 파일은 저장소에 넣지 않는다.
 * 화면 · 로그에는 건수만 남기고, 값은 MATERIAL_REAL_OUT 폴더의 파일에만 쓴다. 그 파일도 저장소에 넣지 않는다.
 */
@Tag("company-data")
class MaterialRealFileCheckTest {

    @Test
    void readsRealExports() throws Exception {
        Path dir = requiredPath("MATERIAL_REAL_DIR");
        Path out = requiredPath("MATERIAL_REAL_OUT");
        if(!Files.isDirectory(dir)) throw new IllegalStateException("MATERIAL_REAL_DIR는 실제 자료가 있는 폴더여야 합니다.");
        if(out.startsWith(dir)) throw new IllegalStateException("MATERIAL_REAL_OUT은 원본 자료 폴더와 분리해 주세요.");
        Files.createDirectories(out);
        check("IBAT", new IbatWorkbookReader().read(dir.resolve("report_data.xlsx")), out);
        check("BRF", new BrfWorkbookReader().read(dir.resolve("rfs_export.xlsx")), out);
    }

    private static Path requiredPath(String variable) {
        String value=System.getenv(variable);
        if(value==null || value.isBlank()) throw new IllegalStateException(variable+" 환경 경로를 명시해야 회사 실자료 검사를 실행할 수 있습니다.");
        return Paths.get(value).toAbsolutePath().normalize();
    }

    private static void check(String name, Extraction e, Path out) throws Exception {
        long started = System.nanoTime();
        Map<String, Long> bySection = new TreeMap<>(e.values().stream().collect(Collectors.groupingBy(ExtractedValue::section, Collectors.counting())));
        Map<String, Long> byState = new TreeMap<>(e.values().stream().collect(Collectors.groupingBy(ExtractedValue::state, Collectors.counting())));
        long noPosition = e.values().stream().filter(v -> v.sheet() == null || v.cell() == null).count();
        System.out.println("[" + name + "] 기준=" + e.mappingVersion() + " 값=" + e.values().size() + " 묶음=" + bySection + " 상태=" + byState + " 위치없음=" + noPosition);
        Files.writeString(out.resolve("extract-" + name + ".json"), new ObjectMapper().writeValueAsString(List.copyOf(e.values())));
        assertThat(e.values()).isNotEmpty();
        assertThat(noPosition).isZero();
        System.out.println("[" + name + "] 기록 " + (System.nanoTime() - started) / 1_000_000 + "ms");
    }
}
