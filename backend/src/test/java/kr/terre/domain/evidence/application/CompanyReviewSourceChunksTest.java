package kr.terre.domain.evidence.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import kr.terre.domain.evidence.model.CompanyEvidenceAnalyzer;
import kr.terre.domain.evidence.model.CompanyEvidenceReview.*;
import kr.terre.domain.evidence.model.PdfAnalysis;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

class CompanyReviewSourceChunksTest {
    private final ObjectMapper json = new ObjectMapper();
    private final CompanyEvidenceAnalyzer analyzer = mock(CompanyEvidenceAnalyzer.class);
    private final CompanyReviewSourceChunks chunks = new CompanyReviewSourceChunks(analyzer, json);
    private final List<Request> called = new ArrayList<>();

    @Test void 출처_595개를_모두_대조하고_원래_출처로_종합한다() {
        var input = request(595);
        when(analyzer.review(any())).thenAnswer(inv -> answer(inv.getArgument(0)));
        var output = chunks.review(input, () -> true);
        assertThat(output.issues()).isEmpty();
        assertThat(called).hasSize(3);
        assertThat(called.subList(0, 2)).allMatch(r -> !r.coverageComplete());
        assertThat(called.get(2).coverageComplete()).isTrue();
        assertThat(originalCalls().stream().flatMap(r -> r.items().get(0).sources().stream()).toList())
                .containsExactlyElementsOf(input.items().get(0).sources());
        var finding = output.result().items().get(0);
        assertThat(finding.assessment()).isEqualTo(Assessment.SUPPORT_FOUND);
        assertThat(finding.sourceRefs()).containsExactly("evidence:0", "evidence:500");
        assertThat(finding.sourceRefs()).noneMatch(ref -> ref.startsWith("review-chunk:"));
    }

    @Test void 긴_원문은_서로게이트를_깨거나_잘라_버리지_않고_모두_전달한다() {
        String content = "x".repeat(19_999) + "😀" + "가\"\\\n".repeat(15_000);
        var source = source(0, content);
        var input = request(List.of(source));
        when(analyzer.review(any())).thenAnswer(inv -> answer(inv.getArgument(0)));
        var output = chunks.review(input, () -> true);
        assertThat(output.issues()).isEmpty();
        var pieces = originalCalls().stream().flatMap(r -> r.items().get(0).sources().stream()).toList();
        assertThat(String.join("", pieces.stream().map(Source::content).toList())).isEqualTo(content);
        assertThat(pieces).allMatch(s -> s.ref().equals(source.ref()) && s.content().length() <= 20_000
                && !Character.isHighSurrogate(s.content().charAt(s.content().length() - 1))
                && !Character.isLowSurrogate(s.content().charAt(0)));
        assertThat(input.items().get(0).sources()).containsExactly(source);
        assertBounded();
    }

    @Test void 조각의_부재_판단을_회사_전체_부재나_자료_재요청으로_올리지_않는다() {
        when(analyzer.review(any())).thenAnswer(inv -> {
            Request input = inv.getArgument(0);
            called.add(input);
            var item = input.items().get(0);
            if (derived(input)) return result(item, Assessment.NOT_FOUND, List.of(), TaskKind.REQUEST_DOCUMENT);
            if (item.sources().get(0).ref().equals("evidence:0"))
                return result(item, Assessment.NOT_FOUND, List.of(), TaskKind.REQUEST_DOCUMENT);
            return result(item, Assessment.SUPPORT_FOUND, List.of(item.sources().get(0).ref()), null);
        });
        var output = chunks.review(request(501), () -> true);
        var finding = output.result().items().get(0);
        assertThat(finding.assessment()).isEqualTo(Assessment.UNCLEAR);
        assertThat(finding.task().kind()).isEqualTo(TaskKind.VERIFY_EVIDENCE);
        assertThat(called.get(2).items().get(0).sources().get(0).content()).doesNotContain("REQUEST_DOCUMENT");
    }

    @ParameterizedTest
    @ValueSource(strings={"REVIEW_TIMEOUT", "ANALYSIS_TIMEOUT"})
    void 실패한_조각이_있으면_긍정_종합도_부분_완료와_재분석_작업으로_남긴다(String code) {
        AtomicBoolean fail = new AtomicBoolean(true);
        when(analyzer.review(any())).thenAnswer(inv -> {
            Request input = inv.getArgument(0);
            if (!derived(input) && input.items().get(0).sources().get(0).ref().equals("evidence:500") && fail.get()) {
                called.add(input);
                return new Result(List.of(), code);
            }
            return answer(input);
        });
        var input = request(501);
        var first = chunks.review(input, () -> true);
        assertThat(first.issues()).contains("REVIEW_SOURCE_CHUNK:1:"+code);
        assertThat(first.result().items().get(0).assessment()).isEqualTo(Assessment.PARTIAL);
        assertThat(first.result().items().get(0).task().kind()).isEqualTo(TaskKind.UPDATE_ANALYSIS);
        assertThat(called.get(2).coverageComplete()).isFalse();
        fail.set(false);
        var retry = chunks.review(input, () -> true);
        assertThat(retry.issues()).isEmpty();
        assertThat(retry.result().items().get(0).assessment()).isEqualTo(Assessment.SUPPORT_FOUND);
        assertThat(input.items().get(0).sources()).hasSize(501);
    }

    @Test void 알수없는_외부_오류_원문은_고정_실패_코드로_바꾼다() {
        when(analyzer.review(any())).thenReturn(new Result(List.of(),"private original / secret key"));
        var output=chunks.review(request(501),()->true);
        assertThat(output.issues()).allMatch(issue -> issue.endsWith("INVALID_REVIEW_OUTPUT"));
        assertThat(json.writeValueAsString(output)).doesNotContain("private original","secret key");
    }

    @Test void 최종_모델이_없는_출처를_반환하면_거절한다() {
        when(analyzer.review(any())).thenAnswer(inv -> {
            Request input = inv.getArgument(0);
            if (derived(input)) {
                called.add(input);
                return result(input.items().get(0), Assessment.SUPPORT_FOUND, List.of("foreign"), null);
            }
            return answer(input);
        });
        var output = chunks.review(request(501), () -> true);
        assertThat(output.issues()).contains("REVIEW_SOURCE_MERGE:0:0:UNGROUNDED_REVIEW");
        assertThat(output.result().items().get(0).assessment()).isEqualTo(Assessment.UNCLEAR);
        assertThat(output.result().items().get(0).sourceRefs()).doesNotContain("foreign");
    }

    @Test void 조각의_불확실_판단으로_명시적_미이행을_만들지_않는다() {
        when(analyzer.review(any())).thenAnswer(inv -> {
            Request input=inv.getArgument(0);
            called.add(input);
            var item=input.items().get(0);
            return derived(input)?result(item,Assessment.EXPLICIT_GAP,List.of(item.sources().get(0).ref()),TaskKind.REQUEST_DOCUMENT)
                    :result(item,Assessment.UNCLEAR,List.of(item.sources().get(0).ref()),TaskKind.VERIFY_EVIDENCE);
        });
        var output=chunks.review(request(501),()->true);
        assertThat(output.result().items().get(0).assessment()).isEqualTo(Assessment.UNCLEAR);
        assertThat(output.result().items().get(0).task().kind()).isEqualTo(TaskKind.VERIFY_EVIDENCE);
    }

    @ParameterizedTest
    @EnumSource(value=Assessment.class, names={"SUPPORT_FOUND", "PARTIAL"})
    void 불확실한_조각만으로_긍정이나_부분_충족으로_올리지_않는다(Assessment assessment) {
        when(analyzer.review(any())).thenAnswer(inv -> {
            Request input=inv.getArgument(0);
            called.add(input);
            var item=input.items().get(0);
            return result(item,derived(input)?assessment:Assessment.UNCLEAR,
                    List.of(item.sources().get(0).ref()),TaskKind.VERIFY_EVIDENCE);
        });
        var output=chunks.review(request(501),()->true);
        assertThat(output.issues()).isEmpty();
        assertThat(called).hasSize(3);
        var finding=output.result().items().get(0);
        assertThat(finding.assessment()).isEqualTo(Assessment.UNCLEAR);
        assertThat(finding.task().kind()).isEqualTo(TaskKind.VERIFY_EVIDENCE);
        assertThat(finding.sourceRefs()).allMatch(ref -> ref.startsWith("evidence:"));
    }

    @ParameterizedTest
    @EnumSource(value=Assessment.class, names={"SUPPORT_FOUND", "PARTIAL"})
    void 인용하지_않은_다른_조각의_긍정_판단을_근거로_사용하지_않는다(Assessment assessment) {
        when(analyzer.review(any())).thenAnswer(inv -> {
            Request input=inv.getArgument(0);
            called.add(input);
            var item=input.items().get(0);
            if (derived(input)) return result(item,assessment,List.of(item.sources().get(0).ref()),TaskKind.VERIFY_EVIDENCE);
            return result(item,item.sources().get(0).ref().equals("evidence:0")?Assessment.UNCLEAR:Assessment.SUPPORT_FOUND,
                    List.of(item.sources().get(0).ref()),TaskKind.VERIFY_EVIDENCE);
        });
        var output=chunks.review(request(501),()->true);
        assertThat(output.issues()).isEmpty();
        assertThat(output.result().items().get(0).assessment()).isEqualTo(Assessment.UNCLEAR);
        assertThat(output.result().items().get(0).task().kind()).isEqualTo(TaskKind.VERIFY_EVIDENCE);
    }

    @ParameterizedTest
    @CsvSource({"PARTIAL,PARTIAL", "PARTIAL,SUPPORT_FOUND", "SUPPORT_FOUND,PARTIAL", "SUPPORT_FOUND,SUPPORT_FOUND"})
    void 원문_조각에_긍정_근거가_있으면_부분_충족과_긍정_종합을_보존한다(
            Assessment original,Assessment merged) {
        when(analyzer.review(any())).thenAnswer(inv -> {
            Request input=inv.getArgument(0);
            called.add(input);
            var item=input.items().get(0);
            return result(item,derived(input)?merged:original,
                    derived(input)?item.sources().stream().map(Source::ref).toList():List.of(item.sources().get(0).ref()),
                    TaskKind.VERIFY_EVIDENCE);
        });
        var output=chunks.review(request(501),()->true);
        assertThat(output.issues()).isEmpty();
        var finding=output.result().items().get(0);
        assertThat(finding.assessment()).isEqualTo(merged);
        assertThat(finding.sourceRefs()).containsExactly("evidence:0","evidence:500");
    }

    @Test void 중간_요약도_크면_원문과_같은_한도로_분할해_종합한다() {
        when(analyzer.review(any())).thenAnswer(inv -> {
            Request input = inv.getArgument(0);
            called.add(input);
            var item = input.items().get(0);
            var refs = item.sources().stream().map(Source::ref).distinct().toList();
            if (!derived(input)) return new Result(List.of(new Finding(1, null, Assessment.PARTIAL,
                    "요약".repeat(1000), java.util.Collections.nCopies(20, "나".repeat(3000)), List.of(refs.get(0)),
                    task(TaskKind.VERIFY_EVIDENCE))), null);
            return result(item, Assessment.PARTIAL, refs, TaskKind.VERIFY_EVIDENCE);
        });
        var output = chunks.review(request(1_200), () -> true);
        assertThat(output.issues()).isEmpty();
        assertThat(called.size()).isGreaterThan(5);
        assertBounded();
        assertThat(output.result().items().get(0).sourceRefs()).allMatch(ref -> ref.startsWith("evidence:"));
    }

    @Test void 원본_출처_확장이_100개를_넘으면_확정_답변으로_축약하지_않는다() {
        when(analyzer.review(any())).thenAnswer(inv -> {
            Request input = inv.getArgument(0);
            called.add(input);
            return result(input.items().get(0), Assessment.PARTIAL,
                    input.items().get(0).sources().stream().map(Source::ref).distinct().limit(100).toList(), TaskKind.VERIFY_EVIDENCE);
        });
        var output = chunks.review(request(600), () -> true);
        assertThat(output.issues()).contains("REVIEW_SOURCE_MERGE:0:0:REVIEW_REFERENCE_LIMIT");
        assertThat(output.result().items().get(0).assessment()).isEqualTo(Assessment.UNCLEAR);
        assertThat(output.result().items().get(0).task().kind()).isEqualTo(TaskKind.UPDATE_ANALYSIS);
    }

    @Test void 임대가_끝나면_다음_조각_호출을_진행하지_않는다() {
        when(analyzer.review(any())).thenAnswer(inv -> answer(inv.getArgument(0)));
        AtomicInteger checks = new AtomicInteger();
        assertThat(chunks.review(request(501), () -> checks.getAndIncrement() == 0)).isNull();
        assertThat(called).hasSize(1);
    }

    private Result answer(Request input) {
        called.add(input);
        var item = input.items().get(0);
        return result(item, derived(input) ? Assessment.SUPPORT_FOUND : Assessment.PARTIAL,
                derived(input) ? item.sources().stream().map(Source::ref).distinct().toList() : List.of(item.sources().get(0).ref()),
                derived(input) ? null : TaskKind.VERIFY_EVIDENCE);
    }

    private Result result(ReviewItem item, Assessment assessment, List<String> refs, TaskKind task) {
        return new Result(List.of(new Finding(item.indicator().id(), item.siteId(), assessment,
                "기존 자료를 대조한 검토 제안", List.of(), refs, task == null ? null : task(task))), null);
    }

    private SuggestedTask task(TaskKind kind) {
        return new SuggestedTask(kind, "원문 대조", "기존 자료와 대조해 주세요.", Priority.MEDIUM);
    }

    private boolean derived(Request request) {
        return request.items().get(0).sources().get(0).kind().equals("DERIVED_REVIEW");
    }

    private List<Request> originalCalls() {
        return called.stream().filter(r -> !derived(r)).toList();
    }

    private void assertBounded() {
        assertThat(called).allMatch(r -> r.items().get(0).sources().size() <= 500
                && r.items().get(0).sources().stream().allMatch(s -> s.content().length() <= 30_000)
                && json.writeValueAsString(r).codePointCount(0, json.writeValueAsString(r).length()) <= 180_000);
    }

    private Request request(int count) {
        return request(java.util.stream.IntStream.range(0, count).mapToObj(i -> source(i, "등록된 합성 자료 " + i)).toList());
    }

    private Request request(List<Source> sources) {
        return new Request("2025-01-01", "2025-12-31", List.of(new ReviewItem(new PdfAnalysis.Definition(1,
                "TNFD", "TEST", "합성 지표", "원문을 대조한다", "text", false), "corp", null, null, sources)), true);
    }

    private Source source(int id, String text) {
        return new Source("evidence:" + id, "REGISTERED_EVIDENCE", text, true, "VERIFIED", null, "DOCUMENTED", 1L, true);
    }
}
