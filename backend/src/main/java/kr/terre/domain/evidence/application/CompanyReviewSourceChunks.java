package kr.terre.domain.evidence.application;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import kr.terre.domain.evidence.model.CompanyEvidenceAnalyzer;
import kr.terre.domain.evidence.model.CompanyEvidenceReview.*;
import kr.terre.domain.evidence.model.CompanyReviewRules;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/** 한 항목의 출처를 모두 대조한 뒤 중간 판단을 종합한다. 원문 출처는 변경하지 않는다. */
@Service
@RequiredArgsConstructor
public class CompanyReviewSourceChunks {
    private static final int MAX_CHARS = 180_000;
    private static final int PIECE_CHARS = 20_000;
    private static final int MAX_REDUCTION_DEPTH = 3;
    private final CompanyEvidenceAnalyzer analyzer;
    private final ObjectMapper json;

    public record Output(Result result, List<String> issues) {}
    private record Note(Finding finding, boolean complete) {}

    public Output review(Request request, BooleanSupplier checkpoint) {
        var run = new Run(request, checkpoint);
        try {
            List<Note> notes = new ArrayList<>();
            int index = 0;
            for (var item : run.chunks(request.items().get(0))) {
                if (!checkpoint.getAsBoolean()) return null;
                var input = new Request(request.periodStart(), request.periodEnd(), List.of(item), false);
                try {
                    var response = run.call(input);
                    var finding = CompanyReviewRules.validate(input, response).get(0);
                    if (response.items().get(0).assessment() == Assessment.NOT_FOUND) {
                        finding = new Finding(item.indicator().id(), item.siteId(), Assessment.UNCLEAR,
                                "이 조각에서는 관련 자료를 찾지 못했습니다. 다른 조각과 함께 대조해야 합니다.",
                                List.of(), List.of(), new SuggestedTask(TaskKind.VERIFY_EVIDENCE,
                                "다른 출처와 대조", "조각의 부재 판단을 전체 자료의 결론으로 사용하지 마세요.", Priority.MEDIUM));
                    }
                    notes.add(new Note(finding, true));
                } catch (RuntimeException error) {
                    run.issues.add("REVIEW_SOURCE_CHUNK:" + index + ":" + run.failureCode(error));
                    notes.add(new Note(CompanyReviewRules.fallback(item,
                            "일부 출처 대조를 완료하지 못했습니다.", TaskKind.UPDATE_ANALYSIS), false));
                }
                index++;
            }
            if (notes.isEmpty()) return run.failed("REVIEW_CONTEXT_LIMIT");
            var result = run.merge(notes, 0);
            if (result == null) return null;
            return new Output(new Result(List.of(result.finding()), null), List.copyOf(run.issues));
        } catch (RuntimeException error) {
            return run.failed("REVIEW_CONTEXT_LIMIT");
        }
    }

    private final class Run {
        private final Request context;
        private final ReviewItem original;
        private final BooleanSupplier checkpoint;
        private final List<String> issues = new ArrayList<>();

        private Run(Request context, BooleanSupplier checkpoint) {
            this.context = context;
            this.original = context.items().get(0);
            this.checkpoint = checkpoint;
        }

        private Output failed(String code) {
            issues.add(code);
            return new Output(new Result(List.of(CompanyReviewRules.fallback(original,
                    "일부 출처를 종합하지 못했습니다. 미처리 자료를 먼저 확인해 주세요.", TaskKind.UPDATE_ANALYSIS)), null),
                    List.copyOf(issues));
        }

        private Request request(ReviewItem item, boolean complete) {
            return new Request(context.periodStart(), context.periodEnd(), List.of(item), complete);
        }

        private Result call(Request input) {
            var result = analyzer.review(input);
            if (result == null || result.errorCode() != null)
                throw new IllegalArgumentException(result == null ? "INVALID_REVIEW_OUTPUT" : result.errorCode());
            return result;
        }

        private String failureCode(RuntimeException error) {
            String code = error.getMessage();
            return code != null && Set.of("REVIEW_CONTEXT_LIMIT", "REVIEW_REFERENCE_LIMIT", "REVIEW_TIMEOUT",
                    "REVIEW_UNAVAILABLE", "REVIEW_INTERRUPTED", "INVALID_REVIEW_OUTPUT", "UNGROUNDED_REVIEW",
                    "INVALID_SUGGESTED_TASK", "MISSING_SUGGESTED_TASK", "ANALYSIS_TIMEOUT", "INCOMPLETE_ANALYSIS",
                    "ANALYZER_NOT_CONFIGURED", "ANALYZER_UNAVAILABLE", "UPSTREAM_REJECTED", "INVALID_ANALYZER_OUTPUT",
                    "ANALYSIS_REFUSED").contains(code) ? code : "INVALID_REVIEW_OUTPUT";
        }

        private ReviewItem item(List<Source> sources) {
            return new ReviewItem(original.indicator(), original.evidenceRule(), original.siteId(), original.siteName(), List.copyOf(sources));
        }

        private List<ReviewItem> chunks(ReviewItem item) {
            List<ReviewItem> chunks = new ArrayList<>();
            List<Source> current = new ArrayList<>();
            for (var source : item.sources()) {
                for (var piece : pieces(source)) {
                    current.add(piece);
                    if (!fits(current)) {
                        current.remove(current.size() - 1);
                        if (current.isEmpty()) throw new IllegalArgumentException("REVIEW_CONTEXT_LIMIT");
                        chunks.add(item(current));
                        current = new ArrayList<>(List.of(piece));
                        if (!fits(current)) throw new IllegalArgumentException("REVIEW_CONTEXT_LIMIT");
                    }
                }
            }
            if (!current.isEmpty()) chunks.add(item(current));
            return List.copyOf(chunks);
        }

        private boolean fits(List<Source> sources) {
            if (sources.size() > 500) return false;
            String body = json.writeValueAsString(request(item(sources), false));
            return body.codePointCount(0, body.length()) <= MAX_CHARS;
        }

        private List<Source> pieces(Source source) {
            List<Source> result = new ArrayList<>();
            String text = source.content();
            for (int start = 0; start < text.length();) {
                int end = Math.min(start + PIECE_CHARS, text.length());
                if (end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))
                        && Character.isLowSurrogate(text.charAt(end))) end--;
                result.add(new Source(source.ref(), source.kind(), text.substring(start, end), source.current(),
                        source.verification(), source.siteId(), source.state(), source.indicatorId(), source.direct()));
                start = end;
            }
            return result.isEmpty() ? List.of(source) : result;
        }

        private Note merge(List<Note> notes, int depth) {
            if (notes.size() == 1) return notes.get(0);
            if (depth >= MAX_REDUCTION_DEPTH) {
                issues.add("REVIEW_REDUCTION_LIMIT");
                return new Note(CompanyReviewRules.fallback(original,
                        "중간 검토를 모두 종합하지 못했습니다. 기존 자료를 먼저 대조해 주세요.", TaskKind.UPDATE_ANALYSIS), false);
            }
            Map<String, Note> provenance = new LinkedHashMap<>();
            List<Source> derived = new ArrayList<>();
            for (int index = 0; index < notes.size(); index++) {
                var note = notes.get(index);
                String ref = "review-chunk:" + depth + ":" + index;
                provenance.put(ref, note);
                derived.add(new Source(ref, "DERIVED_REVIEW", json.writeValueAsString(note.finding()), false,
                        "DERIVED_UNVERIFIED", original.siteId(), note.complete() ? "COMPLETE_CHUNK" : "INCOMPLETE_CHUNK",
                        original.indicator().id(), false));
            }
            var batches = chunks(item(derived));
            boolean complete = context.coverageComplete() && notes.stream().allMatch(Note::complete);
            List<Note> reduced = new ArrayList<>();
            int index = 0;
            for (var batch : batches) {
                if (!checkpoint.getAsBoolean()) return null;
                try {
                    var input = request(batch, batches.size() == 1 && complete);
                    var response = call(input);
                    if (response == null || response.errorCode() != null || response.items() == null || response.items().size() != 1)
                        throw new IllegalArgumentException("INVALID_REVIEW_OUTPUT");
                    var finding = response.items().get(0);
                    var refs = new LinkedHashSet<String>();
                    if (finding.sourceRefs() == null || finding.sourceRefs().size() > 100 || finding.sourceRefs().stream().anyMatch(ref ->
                            batch.sources().stream().noneMatch(s -> s.ref().equals(ref))))
                        throw new IllegalArgumentException("UNGROUNDED_REVIEW");
                    for (var ref : finding.sourceRefs()) refs.addAll(provenance.get(ref).finding().sourceRefs());
                    if (refs.size() > 100) throw new IllegalArgumentException("REVIEW_REFERENCE_LIMIT");
                    var mapped = new Finding(finding.indicatorId(), finding.siteId(), finding.assessment(), finding.summary(),
                            finding.missingFacts(), List.copyOf(refs), finding.task());
                    var safe = CompanyReviewRules.validate(request(original, batches.size() == 1 && complete),
                            new Result(List.of(mapped), null)).get(0);
                    boolean chunkComplete = batch.sources().stream().allMatch(s -> provenance.get(s.ref()).complete());
                    if (!chunkComplete) safe = incomplete(safe);
                    if (List.of(Assessment.SUPPORT_FOUND, Assessment.PARTIAL).contains(safe.assessment())
                            && finding.sourceRefs().stream().noneMatch(ref ->
                            List.of(Assessment.SUPPORT_FOUND, Assessment.PARTIAL).contains(provenance.get(ref).finding().assessment())))
                        safe = CompanyReviewRules.fallback(original,
                                "중간 판단만으로 긍정 근거를 확인할 수 없습니다. 원문을 먼저 대조해 주세요.", TaskKind.VERIFY_EVIDENCE);
                    if (safe.assessment() == Assessment.EXPLICIT_GAP && finding.sourceRefs().stream().noneMatch(ref ->
                            provenance.get(ref).finding().assessment() == Assessment.EXPLICIT_GAP))
                        safe = CompanyReviewRules.fallback(original,
                                "원문 조각에서 확인되지 않은 미이행을 확정할 수 없습니다. 기존 출처를 먼저 대조해 주세요.", TaskKind.VERIFY_EVIDENCE);
                    reduced.add(new Note(safe, chunkComplete));
                } catch (RuntimeException error) {
                    issues.add("REVIEW_SOURCE_MERGE:" + depth + ":" + index + ":" + failureCode(error));
                    reduced.add(new Note(CompanyReviewRules.fallback(original,
                            "중간 검토 종합에 실패했습니다. 미처리 출처를 먼저 확인해 주세요.", TaskKind.UPDATE_ANALYSIS), false));
                }
                index++;
            }
            return merge(reduced, depth + 1);
        }

        private Finding incomplete(Finding finding) {
            var assessment = List.of(Assessment.SUPPORT_FOUND, Assessment.PARTIAL).contains(finding.assessment())
                    ? Assessment.PARTIAL : Assessment.UNCLEAR;
            return new Finding(finding.indicatorId(), finding.siteId(), assessment,
                    "일부 출처 대조가 미완료입니다. 확인된 후보와 미처리 원문을 먼저 대조해 주세요.", List.of("미처리 출처를 먼저 확인해야 합니다."),
                    finding.sourceRefs(), new SuggestedTask(TaskKind.UPDATE_ANALYSIS, "미처리 출처 확인",
                    "이미 등록된 자료를 보존하고 실패한 출처 대조를 먼저 완료해 주세요.", Priority.HIGH));
        }
    }
}
