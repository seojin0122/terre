package kr.terre.renewal.docai;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.IntFunction;

/** 저장한 분석 이력은 그대로 두고, 권한 확인을 마친 상세 응답의 강조 위치만 다시 구한다. */
final class DocAnalysisDisplayRegions {
    private DocAnalysisDisplayRegions() {
    }

    /**
     * 저장 OCR 블록을 페이지마다 한 번 읽어 순수 좌표 계산을 요청한다. 인식/외부 AI를 다시 실행하지 않는다.
     * 원문·판정·승인 정보나 저장소 갱신 함수는 받지 않으며, 계산 실패 시 옛 큰 상자를 되살리지 않는다.
     */
    static DocAnalysisViews.Detail project(DocAnalysisViews.Detail detail,
                                          IntFunction<Optional<String>> storedBlocks,
                                          Function<Map<String, Object>, JsonNode> projector,
                                          ObjectMapper json) {
        if (detail.candidates().stream().noneMatch(c -> "IMAGE".equals(c.source()))) return detail;
        Map<Integer, List<DocAnalysisViews.CandidateView>> pages = new LinkedHashMap<>();
        for (var candidate : detail.candidates()) {
            if ("IMAGE".equals(candidate.source()) && ("OCR_MATCHED".equals(candidate.checkState())
                    || "OCR_NUMBERS".equals(candidate.checkState())
                    || "OCR_MISMATCH".equals(candidate.checkState()))) {
                pages.computeIfAbsent(candidate.page(), ignored -> new ArrayList<>()).add(candidate);
            }
        }
        Map<Integer, JsonNode> projected = new HashMap<>();
        for (var page : pages.entrySet()) {
            try {
                var stored = storedBlocks.apply(page.getKey());
                if (stored.isEmpty()) continue;
                JsonNode blocks = json.readTree(stored.get());
                if (!blocks.isArray() || blocks.isEmpty() || blocks.size() > 5000 || page.getValue().size() > 300) continue;
                List<Map<String, Object>> candidates = new ArrayList<>();
                for (var candidate : page.getValue()) {
                    Map<String, Object> value = new LinkedHashMap<>();
                    value.put("ordinal", candidate.ordinal());
                    value.put("quote", candidate.quote());
                    value.put("source", candidate.source());
                    value.put("checkState", candidate.checkState());
                    candidates.add(value);
                }
                JsonNode response = projector.apply(Map.of("page", page.getKey(), "candidates", candidates,
                        "blocks", blocks, "displayOnly", true));
                if (response == null || !response.path("results").isArray()) continue;
                Map<Integer, JsonNode> valid = new HashMap<>();
                for (JsonNode result : response.path("results")) {
                    if (!result.path("ordinal").isInt()) continue;
                    int ordinal = result.path("ordinal").asInt();
                    if (page.getValue().stream().noneMatch(c -> c.ordinal() == ordinal)) continue;
                    valid.put(ordinal, safeRegions(result.path("regions"), json));
                }
                projected.putAll(valid);
            } catch (DocScreeningClient.ScreeningFailure ignored) {
                // 좌표 서비스가 내려갔으면 페이지 수만큼 시간 초과를 반복하지 않는다.
                break;
            } catch (RuntimeException ignored) {
                // 저장 OCR/좌표 서비스가 없거나 손상돼도 분석은 열고 원문에서 직접 확인할 수 있게 한다.
            }
        }
        List<DocAnalysisViews.CandidateView> views = detail.candidates().stream().map(candidate -> {
            if (!"IMAGE".equals(candidate.source())) return candidate;
            return withRegions(candidate, projected.getOrDefault(candidate.ordinal(), json.createArrayNode()));
        }).toList();
        return new DocAnalysisViews.Detail(detail.brief(), detail.indicators(), detail.pages(), detail.units(), views,
                detail.usage(), detail.attempts(), detail.analyzerVersion(), detail.imageBlocks());
    }

    private static JsonNode safeRegions(JsonNode regions, ObjectMapper json) {
        if (!regions.isArray() || regions.size() > 5000) return json.createArrayNode();
        var safe = json.createArrayNode();
        for (JsonNode region : regions) {
            if (!region.isArray() || region.size() != 4) return json.createArrayNode();
            for (JsonNode coordinate : region) {
                double value = coordinate.asDouble();
                if (!coordinate.isNumber() || !Double.isFinite(value) || value < 0 || value > 1) return json.createArrayNode();
            }
            if (region.get(0).asDouble() >= region.get(2).asDouble()
                    || region.get(1).asDouble() >= region.get(3).asDouble()) return json.createArrayNode();
            safe.add(region.deepCopy());
        }
        return safe;
    }

    private static DocAnalysisViews.CandidateView withRegions(DocAnalysisViews.CandidateView candidate, JsonNode regions) {
        return new DocAnalysisViews.CandidateView(candidate.ordinal(), candidate.indicatorId(), candidate.page(),
                candidate.quote(), candidate.reason(), candidate.valueText(), candidate.statementKind(), candidate.period(),
                candidate.scope(), candidate.measurements(), candidate.ranges(), candidate.source(), candidate.checkState(),
                regions, candidate.ocrReading(), candidate.reviewNotes(), candidate.dismissed(), candidate.approvedAt());
    }
}
