package kr.terre.renewal.docai;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class DocAnalysisDisplayRegionsTest {
    private final ObjectMapper json = new ObjectMapper();
    private static final String BLOCKS = "[{\"text\":\"공개 시험 문장 2022년\",\"region\":[0.1,0.2,0.4,0.22]}]";

    private DocAnalysisViews.CandidateView candidate(int ordinal, int page, String source, String state) {
        return new DocAnalysisViews.CandidateView(ordinal, 11, page, "공개 시험 문장 2022년", "이유", "기존 값", "DOCUMENTED",
                "2022년", "기존 대상", json.readTree("[{\"value\":\"12\",\"unit\":\"kg\"}]"), json.createArrayNode(),
                source, state, json.readTree("[[0.05,0.2,0.95,0.8]]"), "예전 판독", json.readTree("[\"예전 메모\"]"),
                false, "2026-11-01T00:00:00Z");
    }

    private DocAnalysisViews.Detail detail(List<DocAnalysisViews.CandidateView> candidates) {
        return new DocAnalysisViews.Detail(null, json.readTree("[{\"id\":11}]"), List.of(), List.of(), candidates,
                new DocAnalysisViews.Usage(4, 200, 100), 2, "saved-version", json.createArrayNode());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> withoutRegions(DocAnalysisViews.CandidateView candidate) {
        Map<String, Object> fields = new HashMap<>(json.convertValue(candidate, Map.class));
        fields.remove("regions");
        return fields;
    }

    @Test
    void 같은_페이지는_한번만_계산하고_이력의_다른_필드는_그대로_둔다() {
        var original = detail(List.of(candidate(0, 1, "IMAGE", "OCR_NUMBERS"), candidate(1, 1, "IMAGE", "OCR_MATCHED"),
                candidate(2, 1, "TEXT", "TEXT_MATCHED"), candidate(3, 1, "IMAGE", "OCR_MISMATCH")));
        String stored = json.writeValueAsString(original);
        AtomicInteger blockReads = new AtomicInteger(), requests = new AtomicInteger();
        var result = DocAnalysisDisplayRegions.project(original, page -> {
            assertEquals(1, page);
            blockReads.incrementAndGet();
            return Optional.of(BLOCKS);
        }, body -> {
            requests.incrementAndGet();
            assertEquals(true, body.get("displayOnly"));
            assertEquals(3, ((List<?>) body.get("candidates")).size());
            assertFalse(body.containsKey("filePath"));
            return json.readTree("""
                    {"results":[
                      {"ordinal":0,"regions":[[0.2,0.2,0.23,0.22]],"quote":"바꾸면 안 됨","checkState":"OCR_MATCHED"},
                      {"ordinal":1,"regions":[[0.1,0.2,0.4,0.22]]},
                      {"ordinal":3,"regions":[[0.1,0.2,0.39,0.22]],"quote":"변경 금지","checkState":"OCR_MATCHED"},
                      {"ordinal":999,"regions":[[0.1,0.2,0.9,0.8]]}
                    ]}
                    """);
        }, json);
        assertEquals(1, blockReads.get());
        assertEquals(1, requests.get());
        assertEquals(stored, json.writeValueAsString(original));
        for (int i = 0; i < original.candidates().size(); i++) {
            assertEquals(withoutRegions(original.candidates().get(i)), withoutRegions(result.candidates().get(i)));
        }
        assertEquals(json.readTree("[[0.2,0.2,0.23,0.22]]"), result.candidates().get(0).regions());
        assertSame(original.candidates().get(2), result.candidates().get(2));
        assertEquals(json.readTree("[[0.1,0.2,0.39,0.22]]"), result.candidates().get(3).regions());
        assertEquals("OCR_MISMATCH", result.candidates().get(3).checkState());
        assertSame(original.usage(), result.usage());
        assertEquals(original.analyzerVersion(), result.analyzerVersion());
    }

    @Test
    void 좌표_서비스가_실패해도_옛_큰_상자를_다시_쓰지_않는다() {
        var original = detail(List.of(candidate(0, 1, "IMAGE", "OCR_NUMBERS"), candidate(1, 1, "TEXT", "TEXT_MATCHED")));
        var result = DocAnalysisDisplayRegions.project(original, page -> Optional.of(BLOCKS), body -> {
            throw new DocScreeningClient.ScreeningFailure(503, "SCREENING_UNAVAILABLE");
        }, json);
        assertTrue(result.candidates().get(0).regions().isEmpty());
        assertEquals("OCR_NUMBERS", result.candidates().get(0).checkState());
        assertSame(original.candidates().get(1), result.candidates().get(1));
        assertFalse(original.candidates().get(0).regions().isEmpty());
    }

    @Test
    void 서비스_장애에서는_페이지수만큼_시간초과를_반복하지_않는다() {
        var original = detail(List.of(candidate(0, 1, "IMAGE", "OCR_MATCHED"), candidate(1, 2, "IMAGE", "OCR_MATCHED")));
        AtomicInteger requests = new AtomicInteger();
        var result = DocAnalysisDisplayRegions.project(original, page -> Optional.of(BLOCKS), body -> {
            requests.incrementAndGet();
            throw new DocScreeningClient.ScreeningFailure(504, "ANALYSIS_TIMEOUT");
        }, json);
        assertEquals(1, requests.get());
        assertTrue(result.candidates().stream().allMatch(c -> c.regions().isEmpty()));
    }

    @Test
    void 저장된_OCR이_없거나_손상되면_강조하지_않고_원문을_열게_한다() {
        var original = detail(List.of(candidate(0, 1, "IMAGE", "OCR_MATCHED")));
        for (Optional<String> stored : List.of(Optional.<String>empty(), Optional.of("{}"), Optional.of("[]"), Optional.of("bad json"))) {
            var result = DocAnalysisDisplayRegions.project(original, page -> stored, body -> fail("계산 요청 불필요"), json);
            assertTrue(result.candidates().get(0).regions().isEmpty());
            assertEquals("OCR_MATCHED", result.candidates().get(0).checkState());
        }
    }

    @Test
    void 응답의_범위밖_역전_또는_잘못된_좌표는_받지_않는다() {
        var original = detail(List.of(candidate(0, 1, "IMAGE", "OCR_MATCHED")));
        for (String regions : List.of("[[0.1,0.2,1.2,0.8]]", "[[0.5,0.2,0.1,0.8]]", "[[0.1,0.5,0.4,0.2]]",
                "[[0.1,0.2,0.4]]", "[[0.1,0.2,\"0.4\",0.8]]", "null")) {
            var result = DocAnalysisDisplayRegions.project(original, page -> Optional.of(BLOCKS),
                    body -> json.readTree("{\"results\":[{\"ordinal\":0,\"regions\":" + regions + "}]}"), json);
            assertTrue(result.candidates().get(0).regions().isEmpty());
        }
    }

    @Test
    void 페이지별로_자기_OCR만_연결하고_텍스트_후보에는_요청하지_않는다() {
        var original = detail(List.of(candidate(0, 3, "IMAGE", "OCR_MATCHED"), candidate(1, 5, "IMAGE", "OCR_NUMBERS"),
                candidate(2, 8, "TEXT", "TEXT_MATCHED")));
        List<Integer> pages = new ArrayList<>();
        var result = DocAnalysisDisplayRegions.project(original, page -> {
            pages.add(page);
            return Optional.of(BLOCKS);
        }, body -> json.readTree("{\"results\":[{\"ordinal\":" + ((int) body.get("page") == 3 ? 0 : 1)
                + ",\"regions\":[[0.1,0.2,0.3,0.4]]}]}"), json);
        assertEquals(List.of(3, 5), pages);
        assertEquals(3, result.candidates().size());
        assertSame(original.candidates().get(2), result.candidates().get(2));
    }

    @Test
    void 텍스트_분석이나_기존_독립_글자읽기는_그대로_돌려준다() {
        var text = detail(List.of(candidate(0, 1, "TEXT", "TEXT_MATCHED")));
        var empty = detail(List.of());
        for (var original : List.of(text, empty)) {
            assertSame(original, DocAnalysisDisplayRegions.project(original, page -> fail("OCR 조회 불필요"),
                    body -> fail("서버 요청 불필요"), json));
        }
    }
}
