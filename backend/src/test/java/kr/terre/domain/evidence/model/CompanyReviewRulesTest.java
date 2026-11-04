package kr.terre.domain.evidence.model;

import static org.assertj.core.api.Assertions.*;
import java.time.LocalDate;
import java.util.List;
import kr.terre.domain.evidence.model.CompanyEvidenceReview.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CompanyReviewRulesTest {
    private PdfAnalysis.Definition def(boolean scoped) { return new PdfAnalysis.Definition(71,"TEST","A","합성 항목","연간 사업장 근거","file",scoped); }
    private Source source(String ref,boolean current,String verification,String state,Long site) {
        return new Source(ref,"REGISTERED_EVIDENCE","자료",current,verification,site,state,71L,true);
    }
    private Request request(List<Source> sources,boolean coverage) {
        return new Request("2026-01-01","2026-12-31",List.of(new ReviewItem(def(true),"corp",9L,"A",sources)),coverage);
    }
    private Finding finding(Assessment status,List<String> refs) {
        return new Finding(71,9L,status,"합성 결과",List.of(),refs,new SuggestedTask(TaskKind.VERIFY_EVIDENCE,"확인","확인",Priority.MEDIUM));
    }
    @Test void 사진만으로_현재_실적을_확정하지_않는다() {
        var request=request(List.of(source("photo",true,"VISUAL_UNVERIFIED","UNCLEAR",null)),true);
        var result=CompanyReviewRules.validate(request,new Result(List.of(finding(Assessment.SUPPORT_FOUND,List.of("photo"))),null));
        assertThat(result.get(0).assessment()).isEqualTo(Assessment.UNCLEAR);
    }
    @Test void 과거_보고서와_계획_부정_미측정은_실적이_아니다() {
        for(String state:List.of("PLANNED","NEGATIVE","NOT_MEASURED","HISTORICAL")) {
            var request=request(List.of(source("old",!state.equals("HISTORICAL"),"PREDICTED",state,null)),true);
            assertThat(CompanyReviewRules.validate(request,new Result(List.of(finding(Assessment.SUPPORT_FOUND,List.of("old"))),null)).get(0).assessment())
                    .isEqualTo(Assessment.UNCLEAR);
        }
    }
    @Test void 다른_자료에_있는_근거는_자료_없음으로_버리지_않는다() {
        var req=request(List.of(source("other-file",true,"PREDICTED","DOCUMENTED",null)),true);
        var result=CompanyReviewRules.validate(req,new Result(List.of(finding(Assessment.NOT_FOUND,List.of())),null)).get(0);
        assertThat(result.assessment()).isEqualTo(Assessment.UNCLEAR);
        assertThat(result.sourceRefs()).containsExactly("other-file");
        assertThat(result.task().kind()).isEqualTo(TaskKind.VERIFY_EVIDENCE);
    }
    @Test void 미처리_자료가_있으면_추가_자료_수집보다_분석_확인이_먼저다() {
        var result=CompanyReviewRules.validate(request(List.of(),false),new Result(List.of(finding(Assessment.NOT_FOUND,List.of())),null)).get(0);
        assertThat(result.assessment()).isEqualTo(Assessment.UNCLEAR);
        assertThat(result.task().kind()).isEqualTo(TaskKind.UPDATE_ANALYSIS);
    }
    @Test void 없는_출처_누락_다른_사업장_중복은_거부한다() {
        var req=request(List.of(),true);
        var normal=finding(Assessment.NOT_FOUND,List.of());
        for(var result:List.of(new Result(List.of(),null),new Result(List.of(finding(Assessment.PARTIAL,List.of("missing"))),null),
                new Result(List.of(normal,normal),null),new Result(List.of(new Finding(71,8L,Assessment.NOT_FOUND,"wrong",List.of(),List.of(),normal.task())),null)))
            assertThatThrownBy(() -> CompanyReviewRules.validate(req,result)).isInstanceOf(IllegalArgumentException.class);
    }
    @Test void 설명_완료는_현재_동일_항목의_설명이_있어야_한다() {
        var req=request(List.of(source("evidence",true,"VERIFIED","DOCUMENTED",9L)),true);
        assertThat(CompanyReviewRules.validate(req,new Result(List.of(finding(Assessment.EXPLAINED,List.of("evidence"))),null)).get(0).assessment())
                .isEqualTo(Assessment.UNCLEAR);
        var explanation=new Source("explanation","EXPLANATION","미측정 사유와 계획",true,"USER_RECORDED",9L,"NOT_MEASURABLE",71L,true);
        assertThat(CompanyReviewRules.validate(request(List.of(explanation),true),new Result(List.of(finding(Assessment.EXPLAINED,List.of("explanation"))),null)).get(0).assessment())
                .isEqualTo(Assessment.EXPLAINED);
    }
    @Test void 사업장별_집합과_회사_공통을_구분하고_다른_항목도_참고한다() {
        var snapshot=new Snapshot(new Criteria(LocalDate.of(2026,1,1),LocalDate.of(2026,12,31)),List.of(new Target(def(true),"corp")),
                List.of(new Site(9,"A",1),new Site(10,"B",2)),List.of(),List.of(source("A",true,"VERIFIED","SECURED",9L),
                source("B",true,"VERIFIED","SECURED",10L),source("common",true,"VERIFIED","SECURED",null)),"v");
        var items=CompanyReviewRules.items(snapshot,List.of());
        assertThat(items).hasSize(2);
        assertThat(items.get(0).sources()).extracting(Source::ref).containsExactly("A","common");
        assertThat(items.get(1).sources()).extracting(Source::ref).containsExactly("B","common");
    }
    @Test void 이미지와_텍스트_후보를_모두_출처로_보존한다() {
        var candidate=new PdfAnalysis.Candidate(71,1,"","사진 해석",PdfAnalysis.StatementKind.UNCLEAR,null,null,List.of(),
                PdfAnalysis.EvidenceType.IMAGE,List.of(new PdfAnalysis.VisualEvidence(1,"수조가 보임",null)));
        var snap=new Snapshot(new Criteria(LocalDate.of(2026,1,1),LocalDate.of(2026,12,31)),List.of(new Target(def(false),"corp")),List.of(),List.of(),List.of(),"v");
        var items=CompanyReviewRules.items(snap,List.of(new DocumentResult("UPLOAD:2#0","SUCCEEDED",3L,List.of(candidate),List.of(def(false)),null)));
        assertThat(items.get(0).sources().get(0).verification()).isEqualTo("VISUAL_UNVERIFIED");
        assertThat(items.get(0).sources().get(0).ref()).isEqualTo("pdf:UPLOAD:2#0:0");
    }
    @Test void 원문과_좌표를_대조한_OCR은_검토_전_텍스트_출처다() {
        var candidate=new PdfAnalysis.Candidate(71,1,"OCR source","OCR source",PdfAnalysis.StatementKind.DOCUMENTED,
                null,null,List.of(),PdfAnalysis.EvidenceType.OCR,List.of(),List.of(),List.of(List.of(0.1,0.2,0.3,0.4)));
        var snap=new Snapshot(new Criteria(LocalDate.of(2026,1,1),LocalDate.of(2026,12,31)),
                List.of(new Target(def(false),"corp")),List.of(),List.of(),List.of(),"v");
        var sources=CompanyReviewRules.sources(snap,List.of(new DocumentResult("UPLOAD:2#0","PARTIAL",3L,
                List.of(candidate),List.of(def(false)),null)));
        assertThat(sources.get(0).verification()).isEqualTo("PREDICTED");
        assertThat(sources.get(0).content()).contains("OCR source");
    }

    @ParameterizedTest
    @ValueSource(strings = {"UNAPPLIED_REDACTION", "VISUAL_PAGE_COUNT_MISMATCH"})
    void 원문_오류가_있는_이전_후보는_현재_종합_출처에서_제외한다(String sourceCode) {
        var candidate=new PdfAnalysis.Candidate(71,1,"previous source","previous source",
                PdfAnalysis.StatementKind.DOCUMENTED,null,null,List.of());
        var snap=new Snapshot(new Criteria(LocalDate.of(2026,1,1),LocalDate.of(2026,12,31)),
                List.of(new Target(def(false),"corp")),List.of(),List.of(),List.of(),"v");
        var sources=CompanyReviewRules.sources(snap,List.of(new DocumentResult("UPLOAD:2#0","PARTIAL",3L,
                List.of(candidate),List.of(def(false)),sourceCode)));
        assertThat(sources).isEmpty();
    }

    @Test void 지도_진단_자동_근거도_사업장별로_대조한다() {
        for(String rule:List.of("map","diag","site")) {
            var snap=new Snapshot(new Criteria(LocalDate.of(2026,1,1),LocalDate.of(2026,12,31)),List.of(new Target(def(false),rule)),
                    List.of(new Site(9,"A",1),new Site(10,"B",1)),List.of(),List.of(),"v");
            assertThat(CompanyReviewRules.items(snap,List.of())).extracting(ReviewItem::siteId).containsExactly(9L,10L);
        }
    }
}
