package kr.terre.domain.setting.model;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** 무료 기업에 열어 줄 이슈만 고른다. 저장된 진단 결과와 입력 목록은 바꾸지 않는다. */
public record FreeIssuePolicy(boolean paywallEnabled,List<String> freeIssueGroups,int freeIssueLimit,boolean valid) {
    private static final Set<String> GROUPS=Set.of("ALL","FIRST","CHECK","REFERENCE","INCALCULABLE");
    public record Issue(String id,int rank,String group) {
        public Issue {
            if(id==null || id.isBlank() || rank<1) throw new IllegalArgumentException("이슈 식별자와 순위를 확인해 주세요.");
        }
    }
    public FreeIssuePolicy {
        if(freeIssueGroups==null) throw invalid();
        if(valid && (freeIssueGroups.isEmpty() || freeIssueGroups.stream().anyMatch(g->g==null || !GROUPS.contains(g))
                || freeIssueGroups.stream().distinct().count()!=freeIssueGroups.size()
                || freeIssueGroups.contains("ALL") && freeIssueGroups.size()!=1 || freeIssueLimit<0 || freeIssueLimit>1000))
            throw invalid();
        freeIssueGroups=List.copyOf(freeIssueGroups);
    }

    public static FreeIssuePolicy validated(Boolean enabled,List<String> groups,BigDecimal limit) {
        if(enabled==null || limit==null || limit.signum()<0 || limit.compareTo(BigDecimal.valueOf(1000))>0
                || limit.stripTrailingZeros().scale()>0)
            throw invalid();
        return new FreeIssuePolicy(enabled,groups,limit.intValueExact(),true);
    }
    public static FreeIssuePolicy read(String enabled,String groups,String limit) {
        try {
            if(enabled!=null && !enabled.equals("true") && !enabled.equals("false")) throw new IllegalArgumentException();
            List<String> selected=groups==null ? List.of("FIRST") : groups.isBlank() ? List.of("ALL")
                    : Arrays.stream(groups.split(",",-1)).map(String::trim).toList();
            return validated(enabled!=null && enabled.equals("true"),selected,new BigDecimal(limit==null?"3":limit));
        } catch(RuntimeException ex) {
            // 잘못 저장된 정책이 무료 기업의 전체 열람으로 바뀌지 않게 닫는다.
            return new FreeIssuePolicy(true,List.of(),0,false);
        }
    }
    public List<String> openIssueIds(List<Issue> rows,boolean limited) {
        if(rows==null || rows.stream().anyMatch(java.util.Objects::isNull)
                || rows.stream().map(Issue::id).distinct().count()!=rows.size())
            throw new IllegalArgumentException("한 진단의 중복 없는 이슈 목록을 지정해 주세요.");
        if(!limited) return rows.stream().map(Issue::id).toList();
        if(!valid) return List.of();
        return rows.stream().filter(i->i.group()!=null && !"NOT_RELEVANT".equals(i.group())
                        && (freeIssueGroups.contains("ALL") || freeIssueGroups.contains(i.group())))
                .sorted(Comparator.comparingInt(Issue::rank)).limit(freeIssueLimit).map(Issue::id).toList();
    }
    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("무료 그룹과 0~1,000 범위의 정수 건수를 확인해 주세요.");
    }
}
