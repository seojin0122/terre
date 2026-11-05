package kr.terre.domain.evidence.model;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.text.Normalizer;
import kr.terre.domain.evidence.model.CompanyEvidenceReview.*;

/** 작업 제안은 기존 설명·근거를 없다고 바꾸거나 미처리 자료를 검토 완료로 바꾸지 않는다. */
public final class CompanyReviewRules {
    private CompanyReviewRules() {}
    public static String key(long indicator,Long site) { return indicator+":"+site; }

    public static List<Source> sources(Snapshot snapshot,List<DocumentResult> documents) {
        List<Source> sources=new ArrayList<>(snapshot.sources());
        for(var d:documents) for(int n=0;n<d.candidates().size();n++) {
            if (PdfAnalysis.sourceError(d.errorCode())) continue;
            var c=d.candidates().get(n);
            String content="문서="+d.ref()+", 페이지="+c.page()+", 원문="+c.quote()+", 후보="+c.valueText()
                    +", 기간="+c.period()+", 범위="+c.scope()+", 수치="+c.measurements()+", 사진="+c.visualEvidence();
            sources.add(new Source("pdf:"+d.ref()+":"+n,"PDF_CANDIDATE",content,true,
                    (c.evidenceType()==PdfAnalysis.EvidenceType.TEXT || c.evidenceType()==PdfAnalysis.EvidenceType.OCR)?"PREDICTED":"VISUAL_UNVERIFIED",
                    null,c.statementKind().name(),c.indicatorId(),true));
        }
        return List.copyOf(sources);
    }

    public static List<ReviewItem> items(Snapshot snapshot,List<DocumentResult> documents) {
        var sources=sources(snapshot,documents);
        List<ReviewItem> items=new ArrayList<>();
        for(var target:snapshot.targets()) {
            var d=target.indicator();
            if((d.siteScoped() || automatic(target.evidenceRule())) && !snapshot.sites().isEmpty()) {
                for(var site:snapshot.sites()) items.add(item(target,site.id(),site.name(),sources));
            } else items.add(item(target,null,null,sources));
        }
        return List.copyOf(items);
    }

    private static boolean automatic(String rule) { return rule!=null && Set.of("map","diag","site").contains(rule); }
    private static ReviewItem item(Target target,Long site,String name,List<Source> sources) {
        var d=target.indicator();
        List<Source> applicable=sources.stream()
                .filter(s -> s.siteId()==null || site==null || Objects.equals(s.siteId(),site))
                .filter(s -> !surveyForEmissions(d,s))
                // 다른 항목 자료도 함께 대조하되, 그 항목에 직접 연결된 것으로 표시하지 않는다.
                .map(s -> new Source(s.ref(),s.kind(),s.content(),s.current(),s.verification(),s.siteId(),s.state(),
                        s.indicatorId(),s.direct() && Objects.equals(s.indicatorId(),d.id())
                        && (s.siteId()==null || Objects.equals(s.siteId(),site))))
                .toList();
        return new ReviewItem(d,target.evidenceRule(),site,name,applicable);
    }

    private static String normalized(String value) {
        return Normalizer.normalize(Objects.toString(value,""),Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
    }

    private static boolean surveyForEmissions(PdfAnalysis.Definition definition,Source source) {
        if(!Set.of("SURVEY_SUMMARY","SURVEY_EVIDENCE","SURVEY_REPORT").contains(source.kind())) return false;
        return requiresEmissionQuantity(definition.framework(),definition.code(),definition.name(),definition.requirements());
    }

    /** 조사 요약은 단위 표기를 추측해 배출량 근거로 바꾸지 않는다. */
    public static boolean requiresEmissionQuantity(String frameworkValue,String codeValue,String name,String requirements) {
        String code=normalized(codeValue).replaceAll("\\s+","").replaceAll("[\\p{Pd}\\u2212]","-");
        String framework=normalized(frameworkValue).replaceAll("[^a-z0-9]","");
        boolean gri=framework.contains("gri") || code.startsWith("gri");
        boolean tnfd=framework.contains("tnfd") || code.startsWith("tnfd");
        String griCode=code.replaceFirst("^gri[-_:]?","");
        String tnfdCode=code.replaceFirst("^tnfd[-_:]?","");
        String quantity=normalized(Objects.toString(name,"")+" "+Objects.toString(requirements,""));
        String compact=quantity.replaceAll("\\s+","");
        // 세부 항목은 구분자 뒤에서만 이어져 C2.1과 C2.10의 의미가 섞이지 않는다.
        if ((gri && griCode.matches("101[-._]?6[-._]?c(?:[-._][a-z0-9]+)*"))
                || (tnfd && tnfdCode.matches("c2\\.[14](?:[-._][a-z0-9]+)*"))) return true;
        // 고객사가 요약표·조치의 연결 대상으로 정한 코드는 안내문의 배출량 언급과 구분한다.
        if (gri && griCode.matches("101[-._]?7[-._]?[ab](?:[-._][a-z0-9]+)*")) return false;
        return compact.contains("배출량") || compact.contains("배출질량")
                || quantity.matches("(?s).*\\bemissions?\\b.*\\b(?:mass|amount|quantity)\\b.*")
                || quantity.matches("(?s).*\\b(?:mass|amount|quantity)\\b.*\\bemissions?\\b.*");
    }

    public static List<Finding> validate(Request request,Result result) {
        if(result==null || result.errorCode()!=null || result.items()==null || result.items().size()!=request.items().size())
            throw new IllegalArgumentException("INVALID_REVIEW_OUTPUT");
        Set<String> seen=new HashSet<>();
        List<Finding> safe=new ArrayList<>();
        for(var f:result.items()) {
            var input=request.items().stream().filter(i -> i.indicator().id()==f.indicatorId() && Objects.equals(i.siteId(),f.siteId()))
                    .findFirst().orElseThrow(() -> new IllegalArgumentException("INVALID_REVIEW_OUTPUT"));
            if(!seen.add(key(f.indicatorId(),f.siteId())) || f.assessment()==null || f.summary()==null || f.summary().isBlank()
                    || f.summary().length()>3000 || f.sourceRefs()==null || f.missingFacts()==null
                    || f.sourceRefs().size()>100 || f.missingFacts().size()>20
                    || f.missingFacts().stream().anyMatch(x -> x==null || x.isBlank() || x.length()>3000)
                    || f.sourceRefs().stream().anyMatch(ref -> input.sources().stream().noneMatch(s -> s.ref().equals(ref))))
                throw new IllegalArgumentException("UNGROUNDED_REVIEW");
            if(Set.of(Assessment.SUPPORT_FOUND,Assessment.PARTIAL,Assessment.EXPLAINED,Assessment.EXPLICIT_GAP).contains(f.assessment())
                    && f.sourceRefs().isEmpty()) throw new IllegalArgumentException("UNGROUNDED_REVIEW");
            var direct=input.sources().stream().filter(s -> s.direct() && s.current()
                    && !Set.of("EMPTY","CORP_INPUT").contains(Objects.toString(s.state(),""))).toList();
            if((input.indicator().siteScoped() || automatic(input.evidenceRule())) && input.siteId()==null) {
                safe.add(fallback(input,"사업장 등록과 검토 범위를 먼저 확인해 주세요.",TaskKind.CONFIRM_SCOPE));
            } else if(f.assessment()==Assessment.NOT_FOUND && (!request.coverageComplete() || !direct.isEmpty())) {
                safe.add(fallback(input,!direct.isEmpty()?"이미 등록된 자료·설명을 먼저 검토해 주세요.":"미처리 자료를 먼저 확인해 주세요.",
                        !direct.isEmpty()?TaskKind.VERIFY_EVIDENCE:TaskKind.UPDATE_ANALYSIS));
            } else if(f.assessment()==Assessment.SUPPORT_FOUND && f.sourceRefs().stream()
                    .map(ref -> input.sources().stream().filter(s -> s.ref().equals(ref)).findFirst().orElseThrow())
                    .noneMatch(s -> s.current() && !"VISUAL_UNVERIFIED".equals(s.verification())
                            && !Set.of("SITE_MATERIAL","SURVEY_SUMMARY").contains(s.kind())
                            && (!"SITE_REGISTRATION".equals(s.kind()) || "site".equals(input.evidenceRule()))
                            && !Set.of("NEGATIVE","PLANNED","NOT_MEASURED").contains(Objects.toString(s.state(),"")))) {
                var fallback=fallback(input,"인용한 자료만으로는 이 항목의 현재 근거를 확인할 수 없습니다.",TaskKind.VERIFY_EVIDENCE);
                safe.add(new Finding(fallback.indicatorId(),fallback.siteId(),fallback.assessment(),fallback.summary(),
                        fallback.missingFacts(),f.sourceRefs(),fallback.task()));
            } else if(f.assessment()==Assessment.EXPLAINED && input.sources().stream().noneMatch(s ->
                    f.sourceRefs().contains(s.ref()) && s.current() && "EXPLANATION".equals(s.kind()) && s.direct())) {
                safe.add(fallback(input,"적용 가능한 기존 설명인지 먼저 확인해 주세요.",TaskKind.REVIEW_EXPLANATION));
            } else if(f.task()!=null && (f.task().kind()==null || f.task().priority()==null || f.task().title()==null
                    || f.task().title().isBlank() || f.task().title().length()>300 || f.task().description()==null
                    || f.task().description().isBlank() || f.task().description().length()>3000)) {
                throw new IllegalArgumentException("INVALID_SUGGESTED_TASK");
            } else if(f.assessment()!=Assessment.SUPPORT_FOUND && f.task()==null) {
                throw new IllegalArgumentException("MISSING_SUGGESTED_TASK");
            } else safe.add(f);
        }
        return List.copyOf(safe);
    }

    public static Finding fallback(ReviewItem input,String reason,TaskKind task) {
        return new Finding(input.indicator().id(),input.siteId(),Assessment.UNCLEAR,reason,List.of(reason),
                input.sources().stream().filter(Source::direct).limit(100).map(Source::ref).toList(),
                new SuggestedTask(task,input.indicator().name()+" 확인",reason,Priority.MEDIUM));
    }
}
