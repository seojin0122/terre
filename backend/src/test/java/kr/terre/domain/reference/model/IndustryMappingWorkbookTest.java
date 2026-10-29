package kr.terre.domain.reference.model;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import kr.terre.domain.reference.model.CompanyWorkbookData.IndustryLink;
import kr.terre.domain.reference.model.CompanyWorkbookData.Isic;
import kr.terre.domain.reference.model.CompanyWorkbookData.Source;
import kr.terre.domain.reference.model.IndustryMappingWorkbook.MappingPath;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class IndustryMappingWorkbookTest {
    private final Source source = new Source("KSIC11_ISIC5_MASTER", 2,
            Map.of("ksic11_code", 1, "isic5_code", 4, "isic5_title_un", 5));

    private IndustryLink link(String encoreMatch, String encoreRow, String version, LocalDate date) {
        return new IndustryLink("01110", "9001", encoreMatch, encoreRow, version, date, source);
    }

    private IndustryMappingWorkbook input(List<IndustryLink> links, Map<String, String> industries,
                                           List<MappingPath> paths) {
        return new IndustryMappingWorkbook(List.of(new Isic("9001", null, "Test title", source)), links,
                industries, paths, Map.of("KSIC11_ISIC5_MASTER", 1), List.of());
    }

    private List<MappingPath> paths() {
        return List.of(new MappingPath("01110", "0111", "9001", 2));
    }

    @Test
    void 직접_생성한_정상_모델도_같은_규칙으로_검증한다() {
        assertThat(input(List.of(link(null, null, null, null)), Map.of("01110", "시험"), paths()).validated().ok()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(ints = {4, 5})
    void 공통_국제_업종_검증은_전체_0_후보를_거절한다(int revision) {
        var problems = new ArrayList<WorkbookValidationError>();
        CompanyWorkbookValidator.validateMappings(List.of(new Isic("0000", "시험", "Test title", source)),
                List.of(new IndustryLink("01110", "0000", null, null, null, null, source)), Set.of("01110"), problems, revision);
        assertThat(problems).anyMatch(error -> error.code().equals("INVALID_VALUE"));
    }

    @ParameterizedTest
    @ValueSource(ints = {4, 5})
    void 직접_적용이나_복원할_연계_경로의_전체_0_국제_업종_코드를_거절한다(int zeroRevision) {
        String isic5 = zeroRevision == 5 ? "0000" : "9001";
        var mapping = new IndustryMappingWorkbook(List.of(new Isic(isic5, null, "Test title", source)),
                List.of(new IndustryLink("01110", isic5, null, null, null, null, source)), Map.of("01110", "시험"),
                List.of(new MappingPath("01110", zeroRevision == 4 ? "0000" : "0111", isic5, 2)),
                Map.of("KSIC11_ISIC5_MASTER", 1), List.of());
        assertThat(mapping.validated().errors()).anyMatch(error -> error.code().equals("INVALID_PATH"));
        assertThat(mapping.validated().ok()).isFalse();
    }

    @Test
    void 직접_적용이나_복원할_정상_0111_코드를_유지한다() {
        var mapping = new IndustryMappingWorkbook(List.of(new Isic("0111", null, "Test title", source)),
                List.of(new IndustryLink("01110", "0111", null, null, null, null, source)), Map.of("01110", "시험"),
                List.of(new MappingPath("01110", "0111", "0111", 2)), Map.of("KSIC11_ISIC5_MASTER", 1), List.of());
        var result = mapping.validated();
        assertThat(result.errors()).isEmpty();
        assertThat(result.isics()).singleElement().satisfies(isic -> assertThat(isic.code()).isEqualTo("0111"));
        assertThat(result.paths()).containsExactlyElementsOf(mapping.paths());
    }

    @Test
    void 직접_호출에서_후보가_없는_업종과_중복_연결을_거절한다() {
        var orphan = input(List.of(link(null, null, null, null)), Map.of("01110", "시험", "35119", "시험 발전업"), paths());
        assertThat(orphan.validated().errors()).anyMatch(error -> error.code().equals("UNMAPPED"));
        var duplicate = input(List.of(link(null, null, null, null), link(null, null, null, null)), Map.of("01110", "시험"), paths());
        assertThat(duplicate.validated().errors()).anyMatch(error -> error.code().equals("DUPLICATE_VALUE"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"encoreMatch", "encoreRow", "version", "refDate"})
    void 새_연결에_기존_ENCORE_메타데이터를_직접_복사해도_거절한다(String field) {
        var link = link(field.equals("encoreMatch") ? "class" : null,
                field.equals("encoreRow") ? "legacy-row" : null,
                field.equals("version") ? "legacy-v1" : null,
                field.equals("refDate") ? LocalDate.of(2026, 10, 22) : null);
        assertThat(input(List.of(link), Map.of("01110", "시험"), paths()).validated().errors())
                .anyMatch(error -> error.code().equals("UNSUPPORTED_METADATA"));
    }

    @Test
    void 원본_경로_누락과_삼중_경로_중복을_거절한다() {
        assertThat(input(List.of(link(null, null, null, null)), Map.of("01110", "시험"), List.of()).validated().errors())
                .anyMatch(error -> error.code().equals("INVALID_PATH"));
        var path = paths().get(0);
        assertThat(input(List.of(link(null, null, null, null)), Map.of("01110", "시험"), List.of(path, path)).validated().errors())
                .anyMatch(error -> error.code().equals("DUPLICATE_PATH"));
    }

    @Test
    void 연결에서_빠진_후보_목록도_직접_모델_검증에서_찾는다() {
        var initial = input(List.of(link(null, null, null, null)), Map.of("01110", "시험"), paths());
        var supplied = new IndustryMappingWorkbook(List.of(initial.isics().get(0),
                new Isic("9002", null, "Other title", source)), initial.links(), initial.industries(),
                initial.paths(), initial.rowCounts(), List.of());
        assertThat(supplied.validated().errors()).anyMatch(error -> error.code().equals("CANDIDATE_MISMATCH"));
    }

    @Test
    void 읽기_단계를_거치지_않아도_승인된_4711_명칭을_같게_적용한다() {
        String canonical = "Non-specialized retail sale with food, beverages or tobacco predominating";
        var mapping = new IndustryMappingWorkbook(List.of(new Isic("4711", null,
                "Non-specialized retail sale, with food, beverages or tobacco predominating", source)),
                List.of(new IndustryLink("01110", "4711", null, null, null, null, source)), Map.of("01110", "시험"),
                List.of(new MappingPath("01110", "0111", "4711", 2)), Map.of("KSIC11_ISIC5_MASTER", 1), List.of());
        assertThat(mapping.validated().errors()).isEmpty();
        assertThat(mapping.validated().isics()).singleElement().satisfies(isic -> assertThat(isic.nameEn()).isEqualTo(canonical));
    }
}
