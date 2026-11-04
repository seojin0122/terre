package kr.terre.domain.evidence.infrastructure;

import static org.assertj.core.api.Assertions.*;
import java.util.List;
import kr.terre.domain.evidence.model.PdfAnalysis;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

class PdfAnalysisUnitJsonTest {
    private final ObjectMapper json = new ObjectMapper();

    @ParameterizedTest
    @ValueSource(strings = {"", ",\"attempts\":null", ",\"attempts\":0"})
    void 이전_단위_JSON의_누락과_null_시도수는_0으로_읽는다(String attempts) {
        String stored = "{\"firstPage\":1,\"lastPage\":1,\"indicatorIds\":[1],\"status\":\"FAILED\","
                + "\"errorCode\":\"ANALYSIS_TIMEOUT\"" + attempts + "}";
        var unit = json.readValue(stored, PdfAnalysisUnitJson.class).toModel();
        assertThat(unit).isEqualTo(new PdfAnalysis.AnalysisUnit(1,1,List.of(1L),PdfAnalysis.UnitStatus.FAILED,"ANALYSIS_TIMEOUT"));
    }

    @Test void 저장용_JSON_왕복은_단위_상태_오류와_시도수의_동일성을_유지한다() {
        var original = new PdfAnalysis.AnalysisUnit(1,2,List.of(1L,2L),PdfAnalysis.UnitStatus.FAILED,"ANALYSIS_TIMEOUT",3);
        String stored = json.writeValueAsString(List.of(PdfAnalysisUnitJson.from(original)));
        List<PdfAnalysisUnitJson> read = json.readValue(stored,
                json.getTypeFactory().constructCollectionType(List.class, PdfAnalysisUnitJson.class));
        assertThat(read.stream().map(PdfAnalysisUnitJson::toModel).toList()).containsExactly(original);
        assertThat(json.readTree(stored).get(0).get("attempts").asInt()).isEqualTo(3);
    }

    @Test void 이전_JSON도_도메인의_음수_시도수_검증을_우회하지_못한다() {
        var wire = new PdfAnalysisUnitJson(1,1,List.of(1L),PdfAnalysis.UnitStatus.FAILED,"ANALYSIS_TIMEOUT",-1);
        assertThatThrownBy(wire::toModel).isInstanceOf(IllegalArgumentException.class);
    }
}
