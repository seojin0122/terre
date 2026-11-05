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

    @Test void 자료_등록과_요약표만으로_사업장_근거를_확정하지_않고_원출처를_유지한다() {
        for(String kind:List.of("SITE_MATERIAL","SURVEY_SUMMARY")) {
            var summary=new Source("survey:1:0",kind,"{\"reportScope\":\"사업지구 전체\",\"sourcePage\":37}",
                    true,"USER_RECORDED",9L,"REVIEW_REQUIRED",null,false);
            var req=request(List.of(summary),true);
            var reviewed=CompanyReviewRules.validate(req,new Result(
                    List.of(finding(Assessment.SUPPORT_FOUND,List.of(summary.ref()))),null)).get(0);
            assertThat(reviewed.assessment()).isEqualTo(Assessment.UNCLEAR);
            assertThat(reviewed.task().kind()).isEqualTo(TaskKind.VERIFY_EVIDENCE);
            assertThat(reviewed.sourceRefs()).containsExactly(summary.ref());
            assertThat(req.items().get(0).sources().get(0).content()).contains("사업지구 전체","37");
        }
    }

    @Test void 농도_요약표는_배출량_지표의_모델_입력에서_제외하고_정상_배출량_출처는_유지한다() {
        var definitions=List.of(
                new PdfAnalysis.Definition(71,"GRI","101-6-c","합성 항목","근거","file",true),
                new PdfAnalysis.Definition(71,"gri 101"," 101 – 6 – C ","합성 항목","근거","file",true),
                new PdfAnalysis.Definition(71,"TNFD","C2.1","합성 항목","근거","file",true),
                new PdfAnalysis.Definition(71,"tnfd"," c 2 . 4 ","합성 항목","근거","file",true),
                new PdfAnalysis.Definition(71,"TEST","CUSTOM","오염물질 배출량","연간 톤","file",true));
        for(var definition:definitions) for(String unit:List.of("mg/L","µg/m³","μg / m3","ppm","개/100mL")) {
            var concentration=new Source("survey:1:0","SURVEY_SUMMARY","{\"item\":\"주변 환경\",\"unit\":\""+unit+"\"}",
                    true,"USER_RECORDED",9L,"REVIEW_REQUIRED",null,false);
            var mass=source("mass",true,"VERIFIED","DOCUMENTED",9L);
            var snapshot=new Snapshot(new Criteria(LocalDate.of(2026,1,1),LocalDate.of(2026,12,31)),
                    List.of(new Target(definition,"corp")),List.of(new Site(9,"A",0)),List.of(),List.of(concentration,mass),"v");
            var item=CompanyReviewRules.items(snapshot,List.of()).get(0);
            assertThat(item.sources()).as("%s %s",definition.code(),unit).extracting(Source::ref).containsExactly("mass");
            assertThat(snapshot.sources()).hasSize(2);
        }
    }

    @Test void 환경_상태_지표에서는_농도_요약과_불검출_미측정_원문을_그대로_검토한다() {
        var definition=new PdfAnalysis.Definition(71,"GRI","101-7-a","환경 상태 변화","기준연도와 현재 조사값","file",true);
        var summary=new Source("survey:1:0","SURVEY_SUMMARY",
                "{\"period\":\"2026년 상반기\",\"baselineValue\":\"불검출\",\"currentValue\":\"미측정\",\"unit\":\"mg/L\",\"sourcePage\":3}",
                true,"USER_RECORDED",9L,"REVIEW_REQUIRED",null,false);
        var snapshot=new Snapshot(new Criteria(LocalDate.of(2026,1,1),LocalDate.of(2026,12,31)),
                List.of(new Target(definition,"corp")),List.of(new Site(9,"A",0)),List.of(),List.of(summary),"v");
        var item=CompanyReviewRules.items(snapshot,List.of()).get(0);
        assertThat(item.sources()).containsExactly(summary);
        var partial=CompanyReviewRules.validate(new Request("2026-01-01","2026-12-31",List.of(item),true),
                new Result(List.of(finding(Assessment.PARTIAL,List.of(summary.ref()))),null)).get(0);
        assertThat(partial.assessment()).isEqualTo(Assessment.PARTIAL);
        assertThat(partial.sourceRefs()).containsExactly(summary.ref());
    }

    @Test void 단위칸이_비어도_원문값의_농도와_붙여쓴_단위를_배출량으로_연결하지_않는다() {
        var definition=new PdfAnalysis.Definition(71,"GRI","101-6-c","오염물질 배출량","연간 배출 질량","file",true);
        for(String value:List.of("1~3 mg/L","200ppm","3 µg/m³","2 mg·L−1","4 mg L⁻¹","주변 환경 농도 미측정")) {
            var summary=new Source("survey:1:0","SURVEY_SUMMARY",
                    "{\"unit\":null,\"currentValue\":\""+value+"\"}",
                    true,"USER_RECORDED",9L,"REVIEW_REQUIRED",null,false);
            var mass=new Source("registered:1","REGISTERED_EVIDENCE","연간 오염물질 배출량 2 t",true,
                    "VERIFIED",9L,"DOCUMENTED",71L,true);
            var snapshot=new Snapshot(new Criteria(LocalDate.of(2026,1,1),LocalDate.of(2026,12,31)),
                    List.of(new Target(definition,"corp")),List.of(new Site(9,"A",0)),List.of(),List.of(summary,mass),"v");
            assertThat(CompanyReviewRules.items(snapshot,List.of()).get(0).sources())
                    .as(value).containsExactly(mass);
        }
    }

    @Test void 자유표기_요약은_단위를_추측하지_않고_배출량에서_제외하되_환경상태에는_남긴다() {
        var emissions=new PdfAnalysis.Definition(71,"GRI","101-6-c","합성 항목","연간 자료","file",true);
        var environmentalState=new PdfAnalysis.Definition(72,"GRI","101-7-a","환경 상태 변화","기준값과 현재값","file",true);
        for(String unit:List.of("mg/dm³","ng/mL","밀리그램/리터","미확정 원문 단위","kg")) {
            var summary=new Source("survey:1:0","SURVEY_SUMMARY",
                    "{\"item\":\"BOD\",\"currentValue\":\"1~3\",\"unit\":\""+unit+"\"}",
                    true,"USER_RECORDED",9L,"REVIEW_REQUIRED",null,false);
            var mass=source("mass",true,"VERIFIED","DOCUMENTED",9L);
            var snapshot=new Snapshot(new Criteria(LocalDate.of(2026,1,1),LocalDate.of(2026,12,31)),
                    List.of(new Target(emissions,"corp"),new Target(environmentalState,"corp")),
                    List.of(new Site(9,"A",0)),List.of(),List.of(summary,mass),"v");
            var items=CompanyReviewRules.items(snapshot,List.of());
            assertThat(items.get(0).sources()).as(unit).extracting(Source::ref).containsExactly("mass");
            assertThat(items.get(1).sources()).as(unit).extracting(Source::ref).containsExactly(summary.ref(),"mass");
        }
    }

    @Test void 배출량_요구_공통규칙은_코드와_한영_의미를_같이_확인한다() {
        assertThat(CompanyReviewRules.requiresEmissionQuantity("GRI","101 - 6 - C",null,null)).isTrue();
        assertThat(CompanyReviewRules.requiresEmissionQuantity("TNFD","C 2 . 1",null,null)).isTrue();
        assertThat(CompanyReviewRules.requiresEmissionQuantity("custom","A","배 출 량",null)).isTrue();
        assertThat(CompanyReviewRules.requiresEmissionQuantity("custom","A","Annual amount of pollutant emissions",null)).isTrue();
        assertThat(CompanyReviewRules.requiresEmissionQuantity("custom","A",null,"Emission mass by year")).isTrue();
        assertThat(CompanyReviewRules.requiresEmissionQuantity("GRI","101-7-a","환경 상태 변화","수질 농도")).isFalse();
        assertThat(CompanyReviewRules.requiresEmissionQuantity("custom","A","Emission control measures",null)).isFalse();
    }

    @Test void 환경상태_공식코드는_배출량_금지_안내가_있어도_조사자료를_허용한다() {
        for(String code:List.of("101-7-a","101-7-b")) {
            String requirements="주변 환경 농도이며 오염물질 배출량 지표로 사용하지 않음";
            assertThat(CompanyReviewRules.requiresEmissionQuantity("GRI",code,"환경 상태 및 조치",requirements)).isFalse();
            assertThat(CompanyReviewRules.requiresEmissionQuantity("custom","GRI "+code,"환경 상태 및 조치",requirements)).isFalse();
        }
        assertThat(CompanyReviewRules.requiresEmissionQuantity("GRI","101-6-c","배출량","주변 농도는 배출량으로 사용하지 않음")).isTrue();
        assertThat(CompanyReviewRules.requiresEmissionQuantity("custom","101-7-a","오염물질 배출량",null)).isTrue();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
            "TNFD,C2.1,true", "TNFD,C2.4-1,true", "TNFD,C2.1-1-2,true",
            "custom,TNFD-C2.1-1,true", "custom,TNFD-C2.4-1,true", "TNFD,ＴＮＦＤ－Ｃ２．１－１,true",
            "GRI,101-6-c,true", "GRI,101-6-c-1,true", "custom,GRI-101-6-c-1,true",
            "TNFD,C2.10,false", "TNFD,TNFD-C2.10-1,false", "TNFD,C2.40-1,false",
            "TNFD,C2.11,false", "custom,C2.1-1,false", "GRI,101-6-ca-1,false"
    })
    void 공식_배출량_세부코드는_중립_명칭에서도_구분하고_이웃코드와_섞지_않는다(
            String framework,String code,boolean expected) {
        assertThat(CompanyReviewRules.requiresEmissionQuantity(framework,code,"정의 항목","연간 자료"))
                .isEqualTo(expected);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
            "GRI,101-7-a", "GRI,101-7-b-1", "GRI,101-7-a-1-2",
            "custom,GRI-101-7-a-1", "custom,GRI-101-7-b-1", "GRI,ＧＲＩ－１０１－７－ａ－１"
    })
    void 공식_환경상태_세부코드도_부정형_배출량_안내문보다_우선한다(String framework,String code) {
        assertThat(CompanyReviewRules.requiresEmissionQuantity(framework,code,"환경 상태와 조치",
                "주변 환경 농도이며 오염물질 배출량 지표로 사용하지 않음")).isFalse();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
            "TNFD-C2.1-1,true", "TNFD-C2.4-1,true", "GRI-101-6-c-1,true",
            "GRI-101-7-a-1,false", "GRI-101-7-b-1,false", "TNFD-C2.10-1,false"
    })
    void 세부코드의_요약_근거_보고서_필터는_동일하고_일반근거와_원본은_유지한다(String code,boolean emission) {
        var definition=new PdfAnalysis.Definition(71,"custom",code,"정의 항목","연간 자료","file",true);
        var mass=source("mass",true,"VERIFIED","DOCUMENTED",9L);
        var survey=List.of("SURVEY_SUMMARY","SURVEY_EVIDENCE","SURVEY_REPORT").stream()
                .map(kind -> new Source(kind,kind,"BOD 2 mg/L",true,"USER_RECORDED",9L,"DOCUMENTED",71L,true)).toList();
        var original=new java.util.ArrayList<>(survey); original.add(mass);
        var snapshot=new Snapshot(new Criteria(LocalDate.of(2026,1,1),LocalDate.of(2026,12,31)),
                List.of(new Target(definition,"corp")),List.of(new Site(9,"A",0)),List.of(),List.copyOf(original),"v");
        assertThat(CompanyReviewRules.items(snapshot,List.of()).get(0).sources())
                .extracting(Source::ref).containsExactlyElementsOf(emission?List.of("mass"):original.stream().map(Source::ref).toList());
        assertThat(snapshot.sources()).containsExactlyElementsOf(original);
    }

    @Test void 사후조사_수동입력과_승인근거도_다른_배출량_지표로_재활용하지_않는다() {
        var state=new PdfAnalysis.Definition(70,"GRI","101-7-a","환경 상태 변화","기준값과 현재값","file",true);
        for(var emission:List.of(
                new PdfAnalysis.Definition(71,"GRI","101-6-c","배출량","연간 배출 질량","file",true),
                new PdfAnalysis.Definition(71,"TNFD","C2.1","배출량","연간 배출 질량","file",true),
                new PdfAnalysis.Definition(71,"TNFD","C2.4","배출량","연간 배출 질량","file",true))) {
            for(String kind:List.of("SURVEY_EVIDENCE","SURVEY_REPORT")) {
                var survey=new Source("evidence:40",kind,"BOD 2 mg/L",true,"USER_RECORDED",
                        9L,"DOCUMENTED",70L,true);
                var mass=source("mass",true,"VERIFIED","DOCUMENTED",9L);
                var snapshot=new Snapshot(new Criteria(LocalDate.of(2026,1,1),LocalDate.of(2026,12,31)),
                        List.of(new Target(state,"corp"),new Target(emission,"corp")),
                        List.of(new Site(9,"A",0)),List.of(),List.of(survey,mass),"v");
                var items=CompanyReviewRules.items(snapshot,List.of());
                assertThat(items.get(0).sources()).extracting(Source::ref).containsExactly("evidence:40","mass");
                assertThat(items.get(1).sources()).as("%s %s",emission.code(),kind).containsExactly(mass);
                assertThat(snapshot.sources()).containsExactly(survey,mass);
            }
        }
    }
}
